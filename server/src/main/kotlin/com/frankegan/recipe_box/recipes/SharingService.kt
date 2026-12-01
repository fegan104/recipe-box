package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.auth.InviteCodes
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Changes
import com.frankegan.recipe_box.db.Invites
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.db.Users
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.db.requireMember
import com.frankegan.recipe_box.model.Invite
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.User
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Clock
import java.time.Duration
import java.util.UUID

/** Inviting people to a box, joining one, and who's in it. Any member can invite. */
class SharingService(
    private val db: Database,
    private val changes: Changes = Changes(),
    private val clock: Clock = Clock.systemUTC(),
    private val inviteLifetime: Duration = Duration.ofDays(7),
) {
    suspend fun createInvite(userId: UUID, boxId: UUID): Invite = db.query {
        requireMember(userId, boxId)
        val now = clock.instant()
        val code = InviteCodes.generate()
        Invites.insert {
            it[token] = code
            it[createdBy] = userId
            it[Invites.boxId] = boxId
            it[createdAt] = now
            it[expiresAt] = now + inviteLifetime
        }
        Invite(InviteCodes.display(code), boxId.toString(), (now + inviteLifetime).toString())
    }

    /** A code that lets someone create an account, without joining any box. Anyone signed in can make one. */
    suspend fun createAppInvite(userId: UUID): Invite = db.query {
        val now = clock.instant()
        val code = InviteCodes.generate()
        Invites.insert {
            it[token] = code
            it[createdBy] = userId
            it[createdAt] = now
            it[expiresAt] = now + inviteLifetime
        }
        Invite(InviteCodes.display(code), boxId = null, expiresAt = (now + inviteLifetime).toString())
    }

    /** Adds the user to the invite's box. Joining a box you're already in is fine. */
    suspend fun join(userId: UUID, code: String): RecipeBox = changes.record(db) { write ->
        val invite = Invites.selectAll()
            .where { (Invites.token eq InviteCodes.normalize(code)) and (Invites.expiresAt greater clock.instant()) }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "That invite code isn't valid or has expired.")
        val boxId = invite[Invites.boxId]
            ?: throw ApiException(HttpStatusCode.BadRequest, "That code is for creating an account, not joining a box.")
        write.touch(boxId.value)
        BoxMembers.insertIgnore {
            it[BoxMembers.boxId] = boxId
            it[BoxMembers.userId] = userId
            it[joinedAt] = clock.instant()
            it[version] = write.version
        }
        val box = RecipeBoxes.selectAll().where { RecipeBoxes.id eq boxId }.single()
        RecipeBox(boxId.value.toString(), box[RecipeBoxes.name], box[RecipeBoxes.ownerId].value.toString())
    }

    suspend fun members(userId: UUID, boxId: UUID): List<User> = db.query {
        requireMember(userId, boxId)
        (Users innerJoin BoxMembers)
            .selectAll()
            .where { BoxMembers.boxId eq boxId }
            .orderBy(Users.displayName.lowerCase())
            .map { User(it[Users.id].value.toString(), it[Users.username], it[Users.displayName]) }
    }

    /**
     * Leaving is removing yourself. Only the owner removes others, and the owner can't leave.
     * The removed person's apps drop the box when it's missing from what they can see.
     */
    suspend fun removeMember(userId: UUID, boxId: UUID, memberId: UUID) = changes.record(db) { write ->
        val ownerId = requireMember(userId, boxId)[RecipeBoxes.ownerId].value
        when {
            memberId == ownerId ->
                throw ApiException(HttpStatusCode.BadRequest, "The owner can't leave their own box. Delete it instead.")
            memberId != userId && userId != ownerId ->
                throw ApiException(HttpStatusCode.Forbidden, "Only the box's owner can remove people.")
        }
        write.touch(boxId)
        BoxMembers.deleteWhere { (BoxMembers.boxId eq boxId) and (BoxMembers.userId eq memberId) }
    }
}
