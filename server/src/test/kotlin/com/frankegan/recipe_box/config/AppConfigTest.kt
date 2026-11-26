package com.frankegan.recipe_box.config

import kotlin.test.Test
import kotlin.test.assertEquals

class AppConfigTest {
    @Test
    fun parsesDotEnv() {
        val env = AppConfig.parseDotEnv(
            """
            # comment
            DATABASE_URL='jdbc:postgresql://host/db?user=u&password=a=b'

            PORT = "9000"
            """.trimIndent()
        )
        assertEquals(mapOf("DATABASE_URL" to "jdbc:postgresql://host/db?user=u&password=a=b", "PORT" to "9000"), env)
    }

}
