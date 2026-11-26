package com.frankegan.recipe_box.config

import java.io.File

data class AppConfig(
    val port: Int,
    /** Neon's JDBC connection string, with user and password in the query. */
    val databaseUrl: String,
    /** Recipe import is turned off when this is missing. */
    val geminiApiKey: String? = null,
    val geminiModel: String = "gemini-3.5-flash-lite",
) {
    companion object {
        /** Real environment variables win over `.env`, so Cloud Run never reads a file. */
        fun fromEnv(env: Map<String, String> = dotEnv() + System.getenv()) = AppConfig(
            // Cloud Run provides PORT.
            port = env["PORT"]?.toInt() ?: 8080,
            databaseUrl = env["DATABASE_URL"] ?: error("DATABASE_URL is not set."),
            geminiApiKey = env["GEMINI_API_KEY"]?.ifBlank { null },
            geminiModel = env["GEMINI_MODEL"]?.ifBlank { null } ?: "gemini-3.5-flash-lite",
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
