package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Invites
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.db.RecoveryCodes
import com.frankegan.recipe_box.db.Sessions
import com.frankegan.recipe_box.db.Users
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.model.CodeResult
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.User
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** The signed-in user, attached to each authenticated request. */
data class UserPrincipal(val id: UUID, val username: String, val displayName: String) {
    fun toDto() = User(id.toString(), username, displayName)
}

/** The account the review code signs into. Nobody can sign up with this name. */
const val REVIEW_USERNAME = "app-review"

/**
 * Signs app-store reviewers into the review account, since they can't make a passkey.
 * The account is an ordinary one with full access (app stores require that), but it only
 * sees its own box. Change the code here after a review, or if it ever leaks.
 */
const val REVIEW_CODE = "REVIEW-H7KQ-M3XP"

class AuthService(
    private val db: Database,
    private val clock: Clock = Clock.systemUTC(),
    private val sessionLifetime: Duration = Duration.ofDays(90),
    private val inviteLifetime: Duration = Duration.ofDays(1),
) {
    private val usernameRegex = Regex("^[a-z0-9._-]{3,32}$")

    /**
     * A code typed on the sign-in screen. The review code and recovery codes sign straight
     * in; a valid invite returns an empty result, so the app asks for a name next.
     */
    suspend fun checkCode(code: String): CodeResult = db.query {
        val now = clock.instant()
        val normalized = InviteCodes.normalize(code)
        val user = when {
            Tokens.same(normalized, InviteCodes.normalize(REVIEW_CODE)) ->
                Users.selectAll().where { Users.username eq REVIEW_USERNAME }.singleOrNull()?.toPrincipal()
                    ?: createUser(REVIEW_USERNAME, "App Review", now)
            else -> useRecoveryCode(normalized, now)
        }
        if (user != null) return@query CodeResult(SessionResponse(token = createSession(user.id, now), user = user.toDto()))
        validInvite(code, now)
        CodeResult()
    }

    /** The user a recovery code is for, using it up. Null if it isn't one, or has expired. */
    private fun JdbcTransaction.useRecoveryCode(code: String, now: Instant): UserPrincipal? {
        val row = RecoveryCodes.selectAll()
            .where { (RecoveryCodes.token eq code) and (RecoveryCodes.expiresAt greater now) }
            .singleOrNull() ?: return null
        RecoveryCodes.deleteWhere { token eq code }
        return user(row[RecoveryCodes.userId].value)
    }

    /**
     * A one-time code that signs [username] in for the next day, so someone who lost every
     * device can add a new passkey. Null if there's no such user.
     */
    suspend fun createRecoveryCode(username: String): String? = db.query {
        val userId = Users.selectAll().where { Users.username eq username.trim().lowercase() }.singleOrNull()?.get(Users.id)
            ?: return@query null
        val now = clock.instant()
        RecoveryCodes.deleteWhere { expiresAt lessEq now }
        val code = InviteCodes.generate()
        RecoveryCodes.insert {
            it[token] = code
            it[RecoveryCodes.userId] = userId
            it[expiresAt] = now + Duration.ofDays(1)
        }
        InviteCodes.display(code)
    }

    /** Trims and checks a new account's username and display name, returning both. */
    fun checkNewAccount(username: String, displayName: String): Pair<String, String> {
        val name = username.trim().lowercase()
        val display = displayName.trim()
        if (!usernameRegex.matches(name)) {
            throw ApiException(HttpStatusCode.BadRequest, "Username must be 3–32 characters: letters, numbers, '.', '_' or '-'.")
        }
        if (name == REVIEW_USERNAME) throw ApiException(HttpStatusCode.Conflict, "That username is taken.")
        if (display.isEmpty() || display.length > 64) {
            throw ApiException(HttpStatusCode.BadRequest, "Display name must be 1–64 characters.")
        }
        return name to display
    }

    /** Fails unless [username] is free, so sign-up can say so before the passkey prompt. */
    fun JdbcTransaction.requireFreeUsername(username: String) {
        if (Users.selectAll().where { Users.username eq username }.any()) {
            throw ApiException(HttpStatusCode.Conflict, "That username is taken.")
        }
    }

    /** The invite row for [code], or 403 if it isn't one that can make an account right now. */
    fun JdbcTransaction.validInvite(code: String, now: Instant): ResultRow {
        val invite = Invites.selectAll()
            .where { (Invites.token eq InviteCodes.normalize(code)) and (Invites.expiresAt greater now) }
            .singleOrNull()
        // The first-run invite (no box, made by no one) stops working once someone has signed up.
        val firstRun = invite != null && invite[Invites.boxId] == null && invite[Invites.createdBy] == null
        if (invite == null || (firstRun && Users.selectAll().any())) {
            throw ApiException(HttpStatusCode.Forbidden, "That invite code isn't valid or has expired.")
        }
        return invite
    }

    /**
     * Creates an account from an invite: the user, their own box, and the invite's box if
     * it has one. [id] lets a passkey sign-up use the id its passkey was made for.
     */
    fun JdbcTransaction.createAccount(
        inviteCode: String,
        username: String,
        displayName: String,
        now: Instant,
        id: UUID? = null,
    ): UserPrincipal {
        val invite = validInvite(inviteCode, now)
        requireFreeUsername(username)
        val user = createUser(username, displayName, now, id)
        invite[Invites.boxId]?.let { sharedBox ->
            BoxMembers.insert {
                it[BoxMembers.boxId] = sharedBox
                it[BoxMembers.userId] = user.id
                it[joinedAt] = now
            }
        }
        return user
    }

    /** A user with a box of their own; everyone starts with one. */
    private fun JdbcTransaction.createUser(username: String, displayName: String, now: Instant, id: UUID? = null): UserPrincipal {
        val userId = Users.insertAndGetId {
            if (id != null) it[Users.id] = id
            it[Users.username] = username
            it[Users.displayName] = displayName
            it[createdAt] = now
        }
        val boxId = RecipeBoxes.insertAndGetId {
            it[name] = "$displayName's Recipes"
            it[ownerId] = userId
            it[createdAt] = now
        }
        BoxMembers.insert {
            it[BoxMembers.boxId] = boxId
            it[BoxMembers.userId] = userId
            it[joinedAt] = now
        }
        return UserPrincipal(userId.value, username, displayName)
    }

    /** Looks up a user by id. */
    fun JdbcTransaction.user(id: UUID): UserPrincipal? =
        Users.selectAll().where { Users.id eq id }.singleOrNull()?.toPrincipal()

    suspend fun userForToken(token: String): UserPrincipal? = db.query {
        (Sessions innerJoin Users)
            .selectAll()
            .where { (Sessions.tokenHash eq Tokens.sha256(token)) and (Sessions.expiresAt greater clock.instant()) }
            .singleOrNull()
            ?.toPrincipal()
    }

    /**
     * Deletes an account and everything that's only theirs: passkeys, sessions, invites they
     * made, and boxes nobody else is in. A box they own that others share passes to whoever
     * joined it first, so nobody loses shared recipes. Recipes and shopping items they added
     * to shared boxes stay in those boxes, no longer credited to anyone.
     */
    suspend fun deleteAccount(userId: UUID) = db.query {
        RecipeBoxes.selectAll().where { RecipeBoxes.ownerId eq userId }.forEach { box ->
            val boxId = box[RecipeBoxes.id]
            val heir = BoxMembers.selectAll()
                .where { (BoxMembers.boxId eq boxId) and (BoxMembers.userId neq userId) }
                .orderBy(BoxMembers.joinedAt)
                .firstOrNull()
            if (heir == null) RecipeBoxes.deleteWhere { id eq boxId }
            else RecipeBoxes.update({ RecipeBoxes.id eq boxId }) { it[ownerId] = heir[BoxMembers.userId] }
        }
        // The rest (passkeys, sessions, memberships, invites) goes with the user.
        Users.deleteWhere { id eq userId }
    }

    suspend fun logout(token: String) {
        db.query { Sessions.deleteWhere { tokenHash eq Tokens.sha256(token) } }
    }

    /**
     * Signup is invite-only, so the very first user needs a way in. While there
     * are no users, each start replaces the first-run invite with a fresh code
     * for the server to log. Returns null once anyone has signed up.
     */
    suspend fun bootstrapInvite(): String? = db.query {
        if (Users.selectAll().any()) return@query null
        val now = clock.instant()
        // Replace only earlier first-run invites; app invites made by people are left alone.
        Invites.deleteWhere { boxId.isNull() and createdBy.isNull() }
        val code = InviteCodes.generate()
        Invites.insert {
            it[token] = code
            it[createdAt] = now
            it[expiresAt] = now + inviteLifetime
        }
        InviteCodes.display(code)
    }

    fun JdbcTransaction.createSession(userId: UUID, now: Instant): String {
        // Clean up this user's expired sessions while we're here.
        Sessions.deleteWhere { (Sessions.userId eq userId) and (expiresAt lessEq now) }
        val token = Tokens.random()
        Sessions.insert {
            it[tokenHash] = Tokens.sha256(token)
            it[Sessions.userId] = userId
            it[createdAt] = now
            it[expiresAt] = now + sessionLifetime
        }
        return token
    }

    private fun ResultRow.toPrincipal() =
        UserPrincipal(this[Users.id].value, this[Users.username], this[Users.displayName])
}
