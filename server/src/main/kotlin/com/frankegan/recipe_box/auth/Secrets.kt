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

    /** Compares two secrets in constant time, so timing doesn't reveal how much matched. */
    fun same(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    fun sha256(token: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
}

/** Short codes people can read aloud or type on a phone, like "K7MQ-4XPR". */
object InviteCodes {
    // No 0/O or 1/I, so codes can't be misread.
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()

    /** A new code in its stored form, e.g. "K7MQ4XPR". */
    fun generate(): String = (1..8).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** Accepts any case, with or without the dash or spaces. */
    fun normalize(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }

    fun display(code: String): String = code.chunked(4).joinToString("-")
}
