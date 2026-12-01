package com.frankegan.recipe_box.db

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.updateReturning
import java.util.UUID

/** Something in [boxId] changed at [version]; [userIds] are its members (before and after), whose apps should sync. */
data class Change(val boxId: UUID, val userIds: Set<UUID>, val version: Long)

/**
 * One change being made: rows it writes are stamped with its [version], and it says which boxes it
 * [touches][touch] and what it [deleted], so apps can catch up on just that.
 */
class Write internal constructor(val version: Long, private val transaction: JdbcTransaction) {
    internal val touched = mutableMapOf<UUID, MutableSet<UUID>>()

    /** Call before deleting anything, so the people who could see it are still on the list. */
    fun touch(boxId: UUID) {
        touched.getOrPut(boxId) { mutableSetOf() } += with(transaction) { membersOf(boxId) }
    }

    /** Records that these rows of [boxId] are gone, so apps delete their copies. */
    fun deleted(kind: Deleted, boxId: UUID, ids: Collection<UUID>) = with(transaction) {
        Deletions.batchUpsert(ids) { id ->
            this[Deletions.id] = id
            this[Deletions.kind] = kind
            this[Deletions.boxId] = boxId
            this[Deletions.version] = version
        }
    }
}

/**
 * Every change to what the apps keep offline goes through [record], which numbers it and then
 * announces it, so open apps can fetch it straight away.
 *
 * The announcements live in this server's memory, so they reach everyone only
 * while the app runs as a single instance (Cloud Run max-instances=1, which a
 * family app never outgrows).
 */
class Changes {
    private val flow = MutableSharedFlow<Change>(extraBufferCapacity = 64)
    val all: SharedFlow<Change> = flow

    /**
     * Runs [block] in a transaction as the next numbered change, then announces every box it touched.
     *
     * The number comes from bumping the one [SyncClock] row, which stays locked until the change
     * commits, so changes commit in number order. (A sequence wouldn't do that: change 11 could commit
     * before 10, and an app that synced in between would have 11 and never ask for 10.) The cost is
     * that changes are made one at a time, which takes milliseconds; never wait on the network in [block].
     */
    suspend fun <T> record(db: Database, block: JdbcTransaction.(Write) -> T): T {
        lateinit var write: Write
        val result = db.query {
            val number = SyncClock.updateReturning(listOf(SyncClock.version), where = { SyncClock.id eq 1 }) {
                it[SyncClock.version] = SyncClock.version + 1L
            }.single()[SyncClock.version]
            write = Write(number, this)
            val result = block(write)
            write.touched.forEach { (boxId, users) -> users += membersOf(boxId) }
            result
        }
        write.touched.forEach { (boxId, users) -> flow.tryEmit(Change(boxId, users, write.version)) }
        return result
    }
}

private fun JdbcTransaction.membersOf(boxId: UUID): Set<UUID> =
    BoxMembers.select(BoxMembers.userId).where { BoxMembers.boxId eq boxId }.map { it[BoxMembers.userId].value }.toSet()
