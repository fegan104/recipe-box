package com.frankegan.recipe_box.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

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
     * Creates any missing tables and indexes. It never alters or drops existing
     * columns; use exposed-migration for that once there's real data.
     */
    fun createSchema(db: Database) = transaction(db) {
        SchemaUtils.create(*allTables)
    }
}

/** Runs a blocking Exposed transaction off the request thread. */
suspend fun <T> Database.query(block: JdbcTransaction.() -> T): T =
    withContext(Dispatchers.IO) { transaction(this@query) { block() } }
