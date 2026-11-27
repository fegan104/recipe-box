package com.frankegan.recipe_box.model

import kotlinx.serialization.Serializable

@Serializable
data class User(
    val id: String,
    val username: String,
    val displayName: String,
)

/** Creates an account from an invite. Signup is invite-only. */
@Serializable
data class RegisterRequest(
    val inviteCode: String,
    val username: String,
    val displayName: String,
    val password: String,
)

/** Returned by register and login. Send [token] as `Authorization: Bearer <token>`. */
@Serializable
data class SessionResponse(
    val token: String,
    val user: User,
)

@Serializable
data class ApiError(val message: String)

/** A code typed on the sign-in screen: an invite, or the app-review code. */
@Serializable
data class CodeRequest(val code: String)

/**
 * What a code turned out to be. The review code signs straight in, so [session] is set.
 * A valid invite leaves it null: go on to choose a name and make a passkey.
 */
@Serializable
data class CodeResult(val session: SessionResponse? = null)

/** Starts creating an account with a passkey. */
@Serializable
data class PasskeySignUpRequest(
    val inviteCode: String,
    val username: String,
    val displayName: String,
)

/**
 * One passkey prompt. [options] is the WebAuthn options JSON to hand to the device as-is;
 * send its answer back with [ceremonyId].
 */
@Serializable
data class PasskeyCeremony(val ceremonyId: String, val options: String)

/** The device's answer to a [PasskeyCeremony], as WebAuthn JSON. */
@Serializable
data class PasskeyFinish(val ceremonyId: String, val credential: String)
