package com.frankegan.recipe_box.auth

import at.favre.lib.crypto.bcrypt.BCrypt
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object Passwords {
    private const val COST = 12
    /** bcrypt only looks at the first 72 bytes, so longer passwords are rejected. */
    const val MAX_BYTES = 72
    const val MIN_LENGTH = 8

    // Hash of a random password, checked when a username doesn't exist so a
    // failed login takes the same time either way.
    private val dummyHash = hash(Tokens.random())

    fun hash(password: String): String =
        BCrypt.withDefaults().hashToString(COST, password.toCharArray())

    fun verify(password: String, hash: String?): Boolean {
        val result = BCrypt.verifyer().verify(password.toCharArray(), hash ?: dummyHash)
        return hash != null && result.verified
    }
}

object Tokens {
    private val random = SecureRandom()

    /** 256 random bits, URL-safe base64. */
    fun random(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256(token: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
