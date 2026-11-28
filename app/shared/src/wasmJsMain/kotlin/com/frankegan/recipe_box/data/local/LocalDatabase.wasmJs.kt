@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.data.local

import androidx.room3.Room
import androidx.sqlite.driver.web.WebWorkerSQLiteDriver
import org.w3c.dom.Worker

/** The app's local database, kept in the browser's private file storage by a web worker (web-worker/worker.js). */
fun localDatabase(): LocalDatabase =
    Room.databaseBuilder<LocalDatabase>(LOCAL_DATABASE_NAME)
        .setDriver(WebWorkerSQLiteDriver(sqliteWorker()))
        // It's only a copy of what's on the server, so a schema change can start it afresh.
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()

private fun sqliteWorker(): Worker =
    js("""new Worker(new URL("@androidx/sqlite-web-worker/worker.js", import.meta.url))""")
