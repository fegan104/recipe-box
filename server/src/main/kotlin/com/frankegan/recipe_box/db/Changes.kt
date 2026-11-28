package com.frankegan.recipe_box.db

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.select
import java.util.UUID

/** Something in [boxId] changed; [userIds] are its members (before and after), whose apps should sync. */
data class Change(val boxId: UUID, val userIds: Set<UUID>)

/**
 * Announces changes so open apps can fetch them straight away.
 *
 * The announcements live in this server's memory, so they reach everyone only
 * while the app runs as a single instance (Cloud Run max-instances=1, which a
 * family app never outgrows).
 */
class Changes {
    private val flow = MutableSharedFlow<Change>(extraBufferCapacity = 64)
    val all: SharedFlow<Change> = flow

    /**
     * Runs [block] in a transaction and then announces every box it [touched][block]. Call touch
     * before deleting anything, so the people who could see it are still on the list.
     */
    suspend fun <T> record(db: Database, block: JdbcTransaction.(touch: (UUID) -> Unit) -> T): T {
        val touched = mutableMapOf<UUID, MutableSet<UUID>>()
        val result = db.query {
            touched.clear()
            val result = block { boxId -> touched.getOrPut(boxId) { mutableSetOf() } += membersOf(boxId) }
            touched.forEach { (boxId, users) -> users += membersOf(boxId) }
            result
        }
        touched.forEach { (boxId, users) -> flow.tryEmit(Change(boxId, users)) }
        return result
    }
}

private fun membersOf(boxId: UUID): Set<UUID> =
    BoxMembers.select(BoxMembers.userId).where { BoxMembers.boxId eq boxId }.map { it[BoxMembers.userId].value }.toSet()
