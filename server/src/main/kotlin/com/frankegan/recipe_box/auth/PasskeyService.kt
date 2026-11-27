package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.config.SignInConfig
import com.frankegan.recipe_box.db.PasskeyCeremonies
import com.frankegan.recipe_box.db.PasskeyCredentials
import com.frankegan.recipe_box.db.Users
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.model.PasskeyCeremony
import com.frankegan.recipe_box.model.PasskeyFinish
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.yubico.webauthn.AssertionRequest
import com.yubico.webauthn.CredentialRepository
import com.yubico.webauthn.FinishAssertionOptions
import com.yubico.webauthn.FinishRegistrationOptions
import com.yubico.webauthn.RegisteredCredential
import com.yubico.webauthn.RelyingParty
import com.yubico.webauthn.StartAssertionOptions
import com.yubico.webauthn.StartRegistrationOptions
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria
import com.yubico.webauthn.data.PublicKeyCredential
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor
import com.yubico.webauthn.data.PublicKeyCredentialParameters
import com.yubico.webauthn.data.RelyingPartyIdentity
import com.yubico.webauthn.data.ResidentKeyRequirement
import com.yubico.webauthn.data.UserIdentity
import com.yubico.webauthn.data.UserVerificationRequirement
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.net.URI
import java.nio.ByteBuffer
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Optional
import java.util.UUID
import com.yubico.webauthn.data.ByteArray as Bytes

/**
 * Passkey sign-up, sign-in, and adding a passkey to an account. Each is two steps:
 * `start` returns options for the device's passkey prompt (with a one-time challenge),
 * and `finish` checks the device's answer. Yubico's library does the checking.
 */
class PasskeyService(
    private val db: Database,
    private val auth: AuthService,
    config: SignInConfig,
    private val clock: Clock = Clock.systemUTC(),
    private val ceremonyLifetime: Duration = Duration.ofMinutes(5),
) {
    private val site = URI(config.publicUrl)

    /** Where a passkey prompt may come from: the website, or the Android app signed with one of our keys. */
    private val origins: Set<String> =
        setOf(site.toString().trimEnd('/')) + config.androidCertSha256.map { "android:apk-key-hash:" + apkKeyHash(it) }

    private val relyingParty = RelyingParty.builder()
        .identity(RelyingPartyIdentity.builder().id(site.host).name("Recipe Box").build())
        .credentialRepository(Credentials())
        .origins(origins)
        // The key types phones and browsers use. (Yubico's default list also offers post-quantum
        // types this JVM can't check yet, so a device choosing one would fail.)
        .preferredPubkeyParams(listOf(PublicKeyCredentialParameters.ES256, PublicKeyCredentialParameters.EdDSA, PublicKeyCredentialParameters.RS256))
        .build()

    /** Checks the invite and username, then asks for a new passkey for an account that's made on [finishSignUp]. */
    suspend fun startSignUp(request: PasskeySignUpRequest): PasskeyCeremony {
        val (username, displayName) = auth.checkNewAccount(request.username, request.displayName)
        return db.query {
            with(auth) {
                validInvite(request.inviteCode, clock.instant())
                requireFreeUsername(username)
            }
            startRegistration(UUID.randomUUID(), username, displayName, signUp = request.copy(username = username, displayName = displayName))
        }
    }

    suspend fun finishSignUp(answer: PasskeyFinish): SessionResponse = db.query {
        val ceremony = takeCeremony(answer.ceremonyId)
        val signUp = ceremony[PasskeyCeremonies.signUp] ?: throw invalidCeremony()
        val userId = ceremony[PasskeyCeremonies.userId] ?: throw invalidCeremony()
        val now = clock.instant()
        val registered = finishRegistration(ceremony[PasskeyCeremonies.request], answer.credential)
        // The invite and username are checked again: either may have changed during the prompt.
        val user = with(auth) { createAccount(signUp.inviteCode, signUp.username, signUp.displayName, now, id = userId) }
        saveCredential(registered, userId, now)
        SessionResponse(token = with(auth) { createSession(user.id, now) }, user = user.toDto())
    }

    /** Asks for another passkey for someone already signed in. */
    suspend fun startAdding(user: UserPrincipal): PasskeyCeremony = db.query {
        startRegistration(user.id, user.username, user.displayName, signUp = null)
    }

    suspend fun finishAdding(user: UserPrincipal, answer: PasskeyFinish) = db.query {
        val ceremony = takeCeremony(answer.ceremonyId)
        if (ceremony[PasskeyCeremonies.userId] != user.id || ceremony[PasskeyCeremonies.signUp] != null) throw invalidCeremony()
        val registered = finishRegistration(ceremony[PasskeyCeremonies.request], answer.credential)
        saveCredential(registered, user.id, clock.instant())
    }

    /** Asks for any passkey for this site; the device offers the ones it has, so no username is needed. */
    suspend fun startSignIn(): PasskeyCeremony = db.query {
        val request = relyingParty.startAssertion(
            StartAssertionOptions.builder().userVerification(UserVerificationRequirement.PREFERRED).build()
        )
        val id = saveCeremony(request.toJson(), userId = null, signUp = null)
        PasskeyCeremony(id.toString(), publicKeyOptions(request.toCredentialsGetJson()))
    }

    suspend fun finishSignIn(answer: PasskeyFinish): SessionResponse = db.query {
        val ceremony = takeCeremony(answer.ceremonyId)
        if (ceremony[PasskeyCeremonies.userId] != null) throw invalidCeremony()
        val result = try {
            relyingParty.finishAssertion(
                FinishAssertionOptions.builder()
                    .request(AssertionRequest.fromJson(ceremony[PasskeyCeremonies.request]))
                    .response(PublicKeyCredential.parseAssertionResponseJson(answer.credential))
                    .build()
            )
        } catch (e: Exception) {
            throw ApiException(HttpStatusCode.BadRequest, "That passkey isn't one this app knows.")
        }
        if (!result.isSuccess) throw ApiException(HttpStatusCode.BadRequest, "That passkey isn't one this app knows.")
        val now = clock.instant()
        PasskeyCredentials.update({ PasskeyCredentials.credentialId eq result.credential.credentialId.base64Url }) {
            it[signCount] = result.signatureCount
            it[lastUsedAt] = now
        }
        val user = with(auth) { user(userIdOf(result.credential.userHandle)) } ?: throw invalidCeremony()
        SessionResponse(token = with(auth) { createSession(user.id, now) }, user = user.toDto())
    }

    private fun JdbcTransaction.startRegistration(
        userId: UUID,
        username: String,
        displayName: String,
        signUp: PasskeySignUpRequest?,
    ): PasskeyCeremony {
        val request = relyingParty.startRegistration(
            StartRegistrationOptions.builder()
                .user(UserIdentity.builder().name(username).displayName(displayName).id(userHandleOf(userId)).build())
                .authenticatorSelection(
                    AuthenticatorSelectionCriteria.builder()
                        // Saved on the device (and synced), so signing in needs no username.
                        .residentKey(ResidentKeyRequirement.REQUIRED)
                        .userVerification(UserVerificationRequirement.PREFERRED)
                        .build()
                )
                .build()
        )
        val id = saveCeremony(request.toJson(), userId, signUp)
        return PasskeyCeremony(id.toString(), publicKeyOptions(request.toCredentialsCreateJson()))
    }

    private fun finishRegistration(requestJson: String, credentialJson: String) = try {
        relyingParty.finishRegistration(
            FinishRegistrationOptions.builder()
                .request(PublicKeyCredentialCreationOptions.fromJson(requestJson))
                .response(PublicKeyCredential.parseRegistrationResponseJson(credentialJson))
                .build()
        )
    } catch (e: Exception) {
        throw ApiException(HttpStatusCode.BadRequest, "That passkey couldn't be checked. Try again.")
    }

    private fun JdbcTransaction.saveCredential(registered: com.yubico.webauthn.RegistrationResult, userId: UUID, now: Instant) {
        PasskeyCredentials.insert {
            it[credentialId] = registered.keyId.id.base64Url
            it[PasskeyCredentials.userId] = userId
            it[publicKey] = registered.publicKeyCose.bytes
            it[signCount] = registered.signatureCount
            it[createdAt] = now
        }
    }

    private fun JdbcTransaction.saveCeremony(request: String, userId: UUID?, signUp: PasskeySignUpRequest?): UUID {
        val now = clock.instant()
        // Clear out prompts nobody answered.
        PasskeyCeremonies.deleteWhere { expiresAt lessEq now }
        val id = UUID.randomUUID()
        PasskeyCeremonies.insert {
            it[PasskeyCeremonies.id] = id
            it[PasskeyCeremonies.request] = request
            it[PasskeyCeremonies.userId] = userId
            it[PasskeyCeremonies.signUp] = signUp
            it[expiresAt] = now + ceremonyLifetime
        }
        return id
    }

    /** The ceremony, deleted so its challenge can't be answered twice. */
    private fun JdbcTransaction.takeCeremony(id: String) =
        runCatching { UUID.fromString(id) }.getOrNull()
            ?.let { uuid ->
                PasskeyCeremonies.selectAll().where { PasskeyCeremonies.id eq uuid }.singleOrNull()
                    ?.also { PasskeyCeremonies.deleteWhere { PasskeyCeremonies.id eq uuid } }
            }
            ?.takeIf { it[PasskeyCeremonies.expiresAt] > clock.instant() }
            ?: throw invalidCeremony()

    private fun invalidCeremony() = ApiException(HttpStatusCode.BadRequest, "That took too long. Try again.")

    /** Yubico's lookups, answered from the database. They run inside the caller's transaction. */
    private inner class Credentials : CredentialRepository {
        override fun getCredentialIdsForUsername(username: String): Set<PublicKeyCredentialDescriptor> = transaction(db) {
            (PasskeyCredentials innerJoin Users).selectAll().where { Users.username eq username }
                .map { PublicKeyCredentialDescriptor.builder().id(Bytes.fromBase64Url(it[PasskeyCredentials.credentialId])).build() }
                .toSet()
        }

        override fun getUserHandleForUsername(username: String): Optional<Bytes> = transaction(db) {
            Optional.ofNullable(
                Users.selectAll().where { Users.username eq username }.singleOrNull()?.let { userHandleOf(it[Users.id].value) }
            )
        }

        override fun getUsernameForUserHandle(userHandle: Bytes): Optional<String> = transaction(db) {
            val id = runCatching { userIdOf(userHandle) }.getOrNull()
            Optional.ofNullable(id?.let { Users.selectAll().where { Users.id eq it }.singleOrNull()?.get(Users.username) })
        }

        override fun lookup(credentialId: Bytes, userHandle: Bytes): Optional<RegisteredCredential> =
            Optional.ofNullable(lookupAll(credentialId).firstOrNull { it.userHandle == userHandle })

        override fun lookupAll(credentialId: Bytes): Set<RegisteredCredential> = transaction(db) {
            PasskeyCredentials.selectAll().where { PasskeyCredentials.credentialId eq credentialId.base64Url }
                .map {
                    RegisteredCredential.builder()
                        .credentialId(credentialId)
                        .userHandle(userHandleOf(it[PasskeyCredentials.userId].value))
                        .publicKeyCose(Bytes(it[PasskeyCredentials.publicKey]))
                        .signatureCount(it[PasskeyCredentials.signCount])
                        .build()
                }
                .toSet()
        }
    }

    companion object {
        /** A passkey's user handle is the account's UUID as 16 bytes, so it reveals nothing about the person. */
        fun userHandleOf(id: UUID): Bytes =
            Bytes(ByteBuffer.allocate(16).putLong(id.mostSignificantBits).putLong(id.leastSignificantBits).array())

        fun userIdOf(handle: Bytes): UUID = ByteBuffer.wrap(handle.bytes).let { UUID(it.long, it.long) }

        /** Android names the app making a passkey request by its signing certificate's SHA-256, base64url. */
        fun apkKeyHash(fingerprint: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(fingerprintBytes(fingerprint))

        fun fingerprintBytes(fingerprint: String): kotlin.ByteArray =
            fingerprint.split(":").map { it.toInt(16).toByte() }.toByteArray()

        /**
         * Yubico wraps the options as `{"publicKey": {...}}`, the shape `navigator.credentials` takes.
         * Android's Credential Manager and the browser's JSON parser both want the inner object.
         */
        private fun publicKeyOptions(json: String): String =
            Json.parseToJsonElement(json).jsonObject.getValue("publicKey").toString()
    }
}
