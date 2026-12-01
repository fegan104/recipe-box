package com.frankegan.recipe_box.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.Connection

object DatabaseFactory {
    fun connect(url: String): Pair<Database, HikariDataSource> {
        val dataSource = HikariDataSource(HikariConfig().apply {
            jdbcUrl = url
            maximumPoolSize = 5
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_READ_COMMITTED"
        })
        return Database.connect(dataSource) to dataSource
    }

    /**
     * Creates any missing tables and indexes, and adds columns that came later. It never alters
     * or drops existing columns.
     */
    fun createSchema(db: Database) = transaction(db) {
        SchemaUtils.create(*allTables)
        versionedTables.forEach { exec("ALTER TABLE ${it.tableName} ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0") }
        SyncClock.insertIgnore {
            it[id] = 1
            it[version] = 0
        }
    }
}

/** Runs a blocking Exposed transaction off the request thread. */
suspend fun <T> Database.query(block: JdbcTransaction.() -> T): T =
    withContext(Dispatchers.IO) { transaction(this@query) { block() } }

/** Reads everything from one consistent snapshot, so a change committed partway through is either all there or not at all. */
suspend fun <T> Database.snapshot(block: JdbcTransaction.() -> T): T = withContext(Dispatchers.IO) {
    transaction(this@snapshot, transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { block() }
}
