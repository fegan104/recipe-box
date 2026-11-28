package com.frankegan.recipe_box.model

import kotlinx.serialization.Serializable

@Serializable
data class User(
    val id: String,
    val username: String,
    val displayName: String,
)

@Serializable
data class SessionResponse(
    val token: String,
    val user: User,
)

@Serializable
data class ApiError(val message: String)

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
