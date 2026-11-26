package com.frankegan.recipe_box

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.jetbrains.exposed.v1.jdbc.Database

/** One real Postgres per test run, started on first use. No Docker needed. */
object TestDatabase {
    private val postgres: EmbeddedPostgres by lazy { EmbeddedPostgres.start() }
    private val db: Database by lazy { Database.connect(postgres.postgresDatabase) }

    /** Returns the database with every table dropped, so each test starts empty. */
    fun fresh(): Database {
        postgres.postgresDatabase.connection.use { conn ->
            conn.createStatement().use { it.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public;") }
        }
        return db
    }
}
