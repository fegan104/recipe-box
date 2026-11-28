package com.frankegan.recipe_box.data.local

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

private var instance: LocalDatabase? = null

/** The app's one local database, kept in its private storage. */
fun localDatabase(context: Context): LocalDatabase = instance ?: synchronized(LocalDatabase::class) {
    instance ?: Room.databaseBuilder<LocalDatabase>(
        context = context.applicationContext,
        name = context.applicationContext.getDatabasePath(LOCAL_DATABASE_NAME).absolutePath,
    )
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        // It's only a copy of what's on the server, so a schema change can start it afresh.
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
        .also { instance = it }
}
