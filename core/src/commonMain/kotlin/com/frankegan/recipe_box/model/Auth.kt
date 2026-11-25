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
    val inviteToken: String,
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
