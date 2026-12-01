package com.frankegan.recipe_box.data.local

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

/**
 * The app's offline copy of everything the user can see, plus the changes they've made
 * that haven't reached the server yet. Screens read only from here.
 */
@Database(
    entities = [BoxRow::class, RecipeRow::class, ShoppingRow::class, PendingRow::class, SyncStateRow::class],
    version = 3,
    // Migrations keep changes that are still waiting to be sent; a destructive reset would lose them.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
@ConstructedBy(LocalDatabaseConstructor::class)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun dao(): LocalDao
}

// The Room compiler generates the `actual` implementations.
@Suppress("KotlinNoActualForExpect")
expect object LocalDatabaseConstructor : RoomDatabaseConstructor<LocalDatabase> {
    override fun initialize(): LocalDatabase
}

const val LOCAL_DATABASE_NAME = "recipe-box.db"

@Entity(tableName = "boxes")
data class BoxRow(@PrimaryKey val id: String, val name: String, val ownerId: String)

/** A recipe, kept whole as JSON ([json] is a [com.frankegan.recipe_box.model.Recipe]); [title] is for sorting. */
@Entity(tableName = "recipes")
data class RecipeRow(@PrimaryKey val id: String, val boxId: String, val title: String, val json: String)

@Entity(tableName = "shopping")
data class ShoppingRow(
    @PrimaryKey val id: String,
    val boxId: String,
    val position: Int,
    val text: String,
    val checked: Boolean,
    val recipeId: String?,
    /** An [com.frankegan.recipe_box.model.Aisle] name. */
    @ColumnInfo(defaultValue = "OTHER") val aisle: String,
)

/** A change waiting to be sent to the server, oldest first. [json] is a [com.frankegan.recipe_box.data.Pending]. */
@Entity(tableName = "pending")
data class PendingRow(@PrimaryKey(autoGenerate = true) val seq: Long = 0, val json: String)

/** The server's version this copy is up to date with, so syncing only fetches what's newer. One row. */
@Entity(tableName = "sync_state")
data class SyncStateRow(@PrimaryKey val id: Int = 0, val version: Long)

@Dao
interface LocalDao {
    @Query("SELECT * FROM boxes ORDER BY name COLLATE NOCASE")
    fun boxes(): Flow<List<BoxRow>>

    @Query("SELECT * FROM boxes WHERE id = :id")
    fun box(id: String): Flow<BoxRow?>

    @Query("SELECT * FROM recipes WHERE boxId = :boxId ORDER BY title COLLATE NOCASE")
    fun recipes(boxId: String): Flow<List<RecipeRow>>

    @Query("SELECT * FROM recipes ORDER BY title COLLATE NOCASE")
    fun allRecipes(): Flow<List<RecipeRow>>

    @Query("SELECT * FROM recipes WHERE id = :id")
    fun recipe(id: String): Flow<RecipeRow?>

    @Query("SELECT * FROM shopping WHERE boxId = :boxId ORDER BY position")
    fun shopping(boxId: String): Flow<List<ShoppingRow>>

    @Query("SELECT * FROM shopping WHERE boxId = :boxId ORDER BY position")
    suspend fun shoppingNow(boxId: String): List<ShoppingRow>

    @Query("SELECT * FROM shopping WHERE id = :id")
    suspend fun shoppingItem(id: String): ShoppingRow?

    /** Every item whose aisle is known, to guess the aisle of something added offline. */
    @Query("SELECT * FROM shopping WHERE aisle != 'OTHER'")
    suspend fun sortedShopping(): List<ShoppingRow>

    // Replace rather than @Upsert, which tries inserting first and logs the failure on the web.
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertBoxes(rows: List<BoxRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRecipes(rows: List<RecipeRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertShopping(rows: List<ShoppingRow>)

    // Plain updates for rows that are already there (an upsert would try inserting first).
    @Update suspend fun updateBox(row: BoxRow)
    @Update suspend fun updateRecipe(row: RecipeRow)
    @Update suspend fun updateShopping(rows: List<ShoppingRow>)

    @Query("DELETE FROM boxes WHERE id = :id") suspend fun deleteBox(id: String)
    @Query("DELETE FROM recipes WHERE boxId = :boxId") suspend fun deleteRecipesIn(boxId: String)
    @Query("DELETE FROM recipes WHERE id = :id") suspend fun deleteRecipe(id: String)
    @Query("DELETE FROM shopping WHERE boxId = :boxId") suspend fun deleteShoppingIn(boxId: String)
    @Query("DELETE FROM shopping WHERE boxId = :boxId AND checked = 1") suspend fun deleteCheckedIn(boxId: String)
    @Query("DELETE FROM shopping WHERE id = :id") suspend fun deleteShoppingItem(id: String)
    @Query("DELETE FROM recipes WHERE id IN (:ids)") suspend fun deleteRecipes(ids: List<String>)
    @Query("DELETE FROM shopping WHERE id IN (:ids)") suspend fun deleteShoppingItems(ids: List<String>)

    /** Drops every box but [boxIds], with its recipes and shopping list. */
    @Query("DELETE FROM boxes WHERE id NOT IN (:boxIds)") suspend fun keepOnlyBoxes(boxIds: List<String>)
    @Query("DELETE FROM recipes WHERE boxId NOT IN (:boxIds)") suspend fun keepOnlyRecipesIn(boxIds: List<String>)
    @Query("DELETE FROM shopping WHERE boxId NOT IN (:boxIds)") suspend fun keepOnlyShoppingIn(boxIds: List<String>)

    @Query("DELETE FROM boxes") suspend fun clearBoxes()
    @Query("DELETE FROM recipes") suspend fun clearRecipes()
    @Query("DELETE FROM shopping") suspend fun clearShopping()

    @Insert suspend fun addPending(row: PendingRow)
    @Query("SELECT * FROM pending ORDER BY seq LIMIT 1") suspend fun nextPending(): PendingRow?
    @Query("DELETE FROM pending WHERE seq = :seq") suspend fun removePending(seq: Long)
    @Query("SELECT COUNT(*) FROM pending") suspend fun pendingCount(): Int
    @Query("SELECT COUNT(*) FROM pending") fun pendingCountFlow(): Flow<Int>

    @Query("SELECT version FROM sync_state WHERE id = 0") suspend fun syncedVersion(): Long?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveSyncState(row: SyncStateRow)
}
