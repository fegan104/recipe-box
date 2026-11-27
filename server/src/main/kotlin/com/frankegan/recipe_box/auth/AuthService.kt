package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Invites
import com.frankegan.recipe_box.db.PasswordCredentials
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.db.Sessions
import com.frankegan.recipe_box.db.Users
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.model.CodeResult
import com.frankegan.recipe_box.model.RegisterRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.User
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** The signed-in user, attached to each authenticated request. */
data class UserPrincipal(val id: UUID, val username: String, val displayName: String) {
    fun toDto() = User(id.toString(), username, displayName)

    /** The app-review account, which can look around but can't invite anyone. */
    val isReviewer get() = username == REVIEW_USERNAME
}

/** The account the review code signs into. Nobody can sign up with this name. */
const val REVIEW_USERNAME = "app-review"

/**
 * Signs app-store reviewers into the review account, since they can't make a passkey.
 * It's not a secret worth guarding: the account has only its own box and can't invite
 * anyone. Change it here if it ever needs turning over.
 */
const val REVIEW_CODE = "REVIEW-H7KQ-M3XP"

class AuthService(
    private val db: Database,
    private val clock: Clock = Clock.systemUTC(),
    private val sessionLifetime: Duration = Duration.ofDays(90),
    private val inviteLifetime: Duration = Duration.ofDays(1),
) {
    private val usernameRegex = Regex("^[a-z0-9._-]{3,32}$")

    suspend fun register(request: RegisterRequest): SessionResponse {
        val (username, displayName) = checkNewAccount(request.username, request.displayName)
        if (request.password.length < Passwords.MIN_LENGTH) {
            throw ApiException(HttpStatusCode.BadRequest, "Password must be at least ${Passwords.MIN_LENGTH} characters.")
        }
        if (request.password.toByteArray().size > Passwords.MAX_BYTES) {
            throw ApiException(HttpStatusCode.BadRequest, "Password is too long.")
        }
        // Hash before opening the transaction; bcrypt is slow on purpose.
        val passwordHash = Passwords.hash(request.password)

        return db.query {
            val now = clock.instant()
            val user = createAccount(request.inviteCode, username, displayName, now)
            PasswordCredentials.insert {
                it[PasswordCredentials.userId] = user.id
                it[PasswordCredentials.passwordHash] = passwordHash
                it[updatedAt] = now
            }
            SessionResponse(token = createSession(user.id, now), user = user.toDto())
        }
    }

    /**
     * A code typed on the sign-in screen. The review code signs into the review account;
     * a valid invite returns an empty result, so the app asks for a name next.
     */
    suspend fun checkCode(code: String): CodeResult = db.query {
        val now = clock.instant()
        if (Tokens.same(InviteCodes.normalize(code), InviteCodes.normalize(REVIEW_CODE))) {
            val user = Users.selectAll().where { Users.username eq REVIEW_USERNAME }.singleOrNull()?.toPrincipal()
                ?: createUser(REVIEW_USERNAME, "App Review", now)
            return@query CodeResult(SessionResponse(token = createSession(user.id, now), user = user.toDto()))
        }
        validInvite(code, now)
        CodeResult()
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

    /** Checks a username and password. Returns null if either is wrong. */
    suspend fun verifyPassword(username: String, password: String): UserPrincipal? {
        val row = db.query {
            (Users innerJoin PasswordCredentials)
                .selectAll()
                .where { Users.username eq username.trim().lowercase() }
                .singleOrNull()
        }
        val ok = Passwords.verify(password, row?.get(PasswordCredentials.passwordHash))
        return if (ok) row!!.toPrincipal() else null
    }

    suspend fun login(user: UserPrincipal): SessionResponse = db.query {
        SessionResponse(token = createSession(user.id, clock.instant()), user = user.toDto())
    }

    suspend fun userForToken(token: String): UserPrincipal? = db.query {
        (Sessions innerJoin Users)
            .selectAll()
            .where { (Sessions.tokenHash eq Tokens.sha256(token)) and (Sessions.expiresAt greater clock.instant()) }
            .singleOrNull()
            ?.toPrincipal()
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
