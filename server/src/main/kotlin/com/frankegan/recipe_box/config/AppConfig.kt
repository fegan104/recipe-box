package com.frankegan.recipe_box.config

import java.io.File

data class AppConfig(
    val port: Int,
    /** Neon's JDBC connection string, with user and password in the query. */
    val databaseUrl: String,
    /** Recipe import is turned off when this is missing. */
    val geminiApiKey: String? = null,
    val geminiModel: String = "gemini-3.5-flash-lite",
    val signIn: SignInConfig = SignInConfig(),
) {
    companion object {
        /** Real environment variables win over `.env`, so Cloud Run never reads a file. */
        fun fromEnv(env: Map<String, String> = dotEnv() + System.getenv()) = AppConfig(
            // Cloud Run provides PORT.
            port = env["PORT"]?.toInt() ?: 8080,
            databaseUrl = env["DATABASE_URL"] ?: error("DATABASE_URL is not set."),
            geminiApiKey = env["GEMINI_API_KEY"]?.ifBlank { null },
            geminiModel = env["GEMINI_MODEL"]?.ifBlank { null } ?: "gemini-3.5-flash-lite",
            signIn = SignInConfig(
                publicUrl = env["PUBLIC_URL"]?.ifBlank { null } ?: SignInConfig().publicUrl,
                androidCertSha256 = env["ANDROID_CERT_SHA256"].orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() },
                reviewCode = env["REVIEW_CODE"]?.ifBlank { null },
            ),
        )

        /**
         * Reads the nearest `.env` at or above the working directory, so it's found
         * whether the server runs from the project root, `server/`, Gradle or the IDE.
         */
        private fun dotEnv(): Map<String, String> =
            generateSequence(File("").absoluteFile) { it.parentFile }
                .map { File(it, ".env") }
                .firstOrNull { it.isFile }
                ?.let { parseDotEnv(it.readText()) }
                .orEmpty()

        /** `KEY=value` lines; blank lines and `#` comments are skipped, surrounding quotes removed. */
        internal fun parseDotEnv(text: String): Map<String, String> =
            text.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
                .associate { line ->
                    val (key, value) = line.split("=", limit = 2).map { it.trim() }
                    key to value.removeSurrounding("\"").removeSurrounding("'")
                }
    }
}

/**
 * Passkeys belong to one site, so the server needs to know which.
 *
 * @property publicUrl the address people use, e.g. "https://recipes.frankegan.com". Its host
 *   is the passkeys' site; changing it later strands every passkey made before.
 * @property androidCertSha256 SHA-256 fingerprints ("AB:CD:…") of the certificates the
 *   Android app is signed with (Play's app signing key). The app may use passkeys for this
 *   site only if it's signed with one of these.
 * @property reviewCode a code that signs into a throwaway review account, for app-store
 *   reviewers who can't make a passkey. Off when null.
 */
data class SignInConfig(
    val publicUrl: String = "http://localhost:8080",
    val androidCertSha256: List<String> = emptyList(),
    val reviewCode: String? = null,
)
