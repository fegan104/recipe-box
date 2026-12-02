package com.frankegan.recipe_box.data

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.frankegan.recipe_box.data.local.BoxRow
import com.frankegan.recipe_box.data.local.LocalDatabase
import com.frankegan.recipe_box.data.local.PendingRow
import com.frankegan.recipe_box.data.local.RecipeRow
import com.frankegan.recipe_box.data.local.ShoppingRow
import com.frankegan.recipe_box.data.local.SyncStateRow
import com.frankegan.recipe_box.model.Aisle
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.RecipeSearchResult
import com.frankegan.recipe_box.model.ShoppingItem
import com.frankegan.recipe_box.model.SyncChanges
import com.frankegan.recipe_box.model.aisleKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.uuid.Uuid

/**
 * The app's data, offline first. Screens read from the local database, so they never wait
 * on the network, and every change is saved there straight away and queued for the server.
 *
 * Syncing sends the queue in order, then downloads what changed since the server version the
 * local copy has and merges it in, but only if nothing new was queued meanwhile: a newer local
 * change always wins on screen, and the next sync brings the server's copy, which by then includes it.
 */
class Store(private val db: LocalDatabase, private val api: RecipeBoxApi, private val myId: () -> String?) {
    private val dao = db.dao()
    private val format = Json { ignoreUnknownKeys = true }
    private val problems = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val downloadedOnce = MutableStateFlow(false)
    /** Asks [run] for another round. Requests made while a round is running fold into one more. */
    private val syncRequests = Channel<Unit>(Channel.CONFLATED)
    /** What the next round should do beyond sending the queue; see [NextSync]. */
    private val nextSync = MutableStateFlow(NextSync())

    /**
     * Why the next sync round should download, collected from callers until a round takes it. One value
     * changed atomically, because callers set it from other threads while [run] reads and resets it.
     */
    private data class NextSync(
        /** Download even if nothing seems new: on starting, on pull to refresh, or when the server can't say what we missed. */
        val forced: Boolean = false,
        /** The newest version the server has announced; download if the local copy is older. */
        val serverVersion: Long = 0,
    )

    /** Changes the server turned down, to tell the user about. */
    val errors: SharedFlow<String> = problems

    /** True once this session has downloaded from the server, so an empty list really is empty. */
    val synced: StateFlow<Boolean> = downloadedOnce

    /** How many changes haven't reached the server yet. */
    val waiting: Flow<Int> = dao.pendingCountFlow()

    // Reading

    fun boxes(): Flow<List<RecipeBox>> = dao.boxes().map { rows -> rows.map { it.toBox() } }
    fun box(id: String): Flow<RecipeBox?> = dao.box(id).map { it?.toBox() }
    fun recipes(boxId: String): Flow<List<Recipe>> = dao.recipes(boxId).map { rows -> rows.map { it.toRecipe() } }
    fun recipe(id: String): Flow<Recipe?> = dao.recipe(id).map { it?.toRecipe() }
    fun shopping(boxId: String): Flow<List<ShoppingItem>> = dao.shopping(boxId).map { rows -> rows.map { it.toItem() } }

    /** Recipes (in every box, or just [boxId]) with every word of [query] somewhere in them; title matches first. */
    fun search(query: String, boxId: String?): Flow<List<RecipeSearchResult>> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(8)
        return combine(dao.allRecipes(), dao.boxes()) { recipes, boxes ->
            if (words.isEmpty()) return@combine emptyList<RecipeSearchResult>()
            val names = boxes.associate { it.id to it.name }
            recipes.asSequence()
                .filter { boxId == null || it.boxId == boxId }
                .map { it.toRecipe() }
                .filter { recipe -> recipe.searchText().let { text -> words.all { it in text } } }
                .sortedWith(compareBy<Recipe> { r -> words.count { it !in r.content.title.lowercase() } }.thenBy { it.content.title.lowercase() })
                .map { RecipeSearchResult(it, names[it.boxId].orEmpty()) }
                .toList()
        }
    }

    // Changing. Each saves locally and queues the change in one transaction, then asks for a sync.

    suspend fun createBox(name: String): RecipeBox {
        val box = RecipeBox(newId(), name.trim(), myId().orEmpty())
        change(Pending.CreateBox(box.id, box.name)) { dao.upsertBoxes(listOf(box.toRow())) }
        return box
    }

    suspend fun renameBox(box: RecipeBox, name: String): RecipeBox {
        val renamed = box.copy(name = name.trim())
        change(Pending.RenameBox(box.id, renamed.name)) { dao.updateBox(renamed.toRow()) }
        return renamed
    }

    suspend fun deleteBox(boxId: String) = change(Pending.DeleteBox(boxId)) {
        dao.deleteRecipesIn(boxId)
        dao.deleteShoppingIn(boxId)
        dao.deleteBox(boxId)
    }

    suspend fun createRecipe(boxId: String, content: RecipeContent): Recipe {
        val recipe = newRecipe(boxId, content, copiedFrom = null)
        change(Pending.CreateRecipe(recipe.id, boxId, content)) { dao.upsertRecipes(listOf(recipe.toRow())) }
        return recipe
    }

    suspend fun updateRecipe(recipe: Recipe, content: RecipeContent): Recipe {
        val updated = recipe.copy(content = content, updatedAt = now())
        change(Pending.UpdateRecipe(recipe.id, content)) { dao.updateRecipe(updated.toRow()) }
        return updated
    }

    suspend fun deleteRecipe(recipeId: String) = change(Pending.DeleteRecipe(recipeId)) { dao.deleteRecipe(recipeId) }

    suspend fun copyRecipe(recipe: Recipe, toBoxId: String): Recipe {
        val copy = newRecipe(toBoxId, recipe.content, copiedFrom = recipe.id)
        change(Pending.CopyRecipe(copy.id, recipe.id, toBoxId)) { dao.upsertRecipes(listOf(copy.toRow())) }
        return copy
    }

    suspend fun addToShopping(boxId: String, texts: List<String>, recipeId: String? = null) {
        val lines = texts.map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return
        val ids = lines.map { newId() }
        change(Pending.AddShopping(boxId, lines, ids, recipeId)) {
            val next = (dao.shoppingNow(boxId).maxOfOrNull { it.position } ?: -1) + 1
            val aisles = knownAisles()
            dao.upsertShopping(lines.mapIndexed { i, text -> ShoppingRow(ids[i], boxId, next + i, text, false, recipeId, aisles.guess(text)) })
        }
    }

    suspend fun checkShoppingItem(itemId: String, checked: Boolean) = editShoppingItem(itemId, checked = checked)
    suspend fun renameShoppingItem(itemId: String, text: String) = editShoppingItem(itemId, text = text.trim())

    private suspend fun editShoppingItem(itemId: String, text: String? = null, checked: Boolean? = null) =
        change(Pending.UpdateShopping(itemId, text, checked)) {
            val row = dao.shoppingItem(itemId) ?: return@change
            val aisle = if (text != null && text != row.text) knownAisles().guess(text) else row.aisle
            dao.updateShopping(listOf(row.copy(text = text ?: row.text, checked = checked ?: row.checked, aisle = aisle)))
        }

    /**
     * Drops an item into another [aisle] at its place in [order], the whole list top to bottom. Items like
     * it ("flour") move too, and the server remembers that aisle for them from now on.
     */
    suspend fun moveShoppingItem(boxId: String, itemId: String, aisle: Aisle, order: List<String>) =
        change(Pending.UpdateShopping(itemId, text = null, checked = null, aisle = aisle), Pending.ReorderShopping(boxId, order)) {
            val moved = dao.shoppingItem(itemId) ?: return@change
            val key = aisleKey(moved.text)
            val rows = dao.shoppingNow(boxId).map { if (aisleKey(it.text) == key) it.copy(aisle = aisle.name) else it }.associateBy { it.id }
            val ordered = order.mapNotNull { rows[it] } + rows.values.filter { it.id !in order }
            dao.updateShopping(ordered.mapIndexed { i, row -> row.copy(position = i) })
        }

    suspend fun deleteShoppingItem(itemId: String) = change(Pending.DeleteShopping(itemId)) { dao.deleteShoppingItem(itemId) }

    suspend fun reorderShopping(boxId: String, itemIds: List<String>) = change(Pending.ReorderShopping(boxId, itemIds)) {
        val rows = dao.shoppingNow(boxId).associateBy { it.id }
        val ordered = itemIds.mapNotNull { rows[it] } + rows.values.filter { it.id !in itemIds }
        dao.updateShopping(ordered.mapIndexed { i, row -> row.copy(position = i) })
    }

    suspend fun clearShopping(boxId: String, onlyChecked: Boolean) = change(Pending.ClearShopping(boxId, onlyChecked)) {
        if (onlyChecked) dao.deleteCheckedIn(boxId) else dao.deleteShoppingIn(boxId)
    }

    // Syncing
    //
    // A sync round has two steps:
    //  1. Upload: send every queued change to the server, oldest first.
    //  2. Download: fetch what changed on the server since the version the local copy has, and apply it.
    // Rounds run one at a time in [run]; anything that wants one sends a sync request.

    /** Asks for a sync round soon that downloads even if nothing seems new, e.g. on pull to refresh. */
    fun requestSync() {
        nextSync.update { it.copy(forced = true) }
        syncRequests.trySend(Unit)
    }

    /**
     * The server says it's now at [version], or null if it can't say what we missed (say, on reconnecting).
     * Downloads unless the local copy already has that version, as it usually does after a change made here.
     */
    fun serverChanged(version: Long?) {
        if (version == null) return requestSync()
        nextSync.update { it.copy(serverVersion = maxOf(it.serverVersion, version)) }
        syncRequests.trySend(Unit)
    }

    /** Runs a sync round whenever woken, until cancelled. */
    suspend fun run() {
        requestSync()
        for (request in syncRequests) {
            // Take this round's reasons, leaving the server version for later rounds to compare against.
            val reasons = nextSync.getAndUpdate { it.copy(forced = false) }
            try {
                syncOnce(reasons)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Never let one bad round stop syncing; the next request tries again.
                problems.tryEmit("Couldn't sync: ${e.message}")
            }
        }
    }

    /** Forgets everything, e.g. on signing out. */
    suspend fun clear() {
        db.clearAllTables()
        downloadedOnce.value = false
        nextSync.value = NextSync()
    }

    private suspend fun syncOnce(reasons: NextSync) {
        // 1. Upload.
        val upload = sendQueue()
        if (upload == Upload.OFFLINE) return // The connection coming back sends a request again.

        // 2. Download, only if the server may have something we don't:
        //    - the round was forced,
        //    - we just sent changes (the server may have added to them, e.g. sorted new items into aisles),
        //    - or the server announced a version newer than the one we have.
        val localVersion = dao.syncedVersion() ?: 0
        val mayHaveNews = reasons.forced || upload == Upload.SENT || reasons.serverVersion > localVersion
        if (!mayHaveNews) return
        val changes = try {
            api.changes(since = localVersion)
        } catch (e: ApiException) {
            return
        }
        if (!applyDownload(changes)) {
            // A change was queued while downloading. Go round again: it gets sent, then we download afresh.
            syncRequests.trySend(Unit)
        }
        downloadedOnce.value = true
    }

    private enum class Upload { NOTHING_QUEUED, SENT, OFFLINE }

    /** Sends the queued changes, oldest first, stopping if offline. */
    private suspend fun sendQueue(): Upload {
        var result = Upload.NOTHING_QUEUED
        while (true) {
            val row = dao.nextPending() ?: return result
            try {
                send(format.decodeFromString<Pending>(row.json))
            } catch (e: ApiException) {
                if (e.offline) return Upload.OFFLINE
                // The server turned it down (say, someone deleted the box meanwhile). Drop it; the download puts things right.
                problems.tryEmit("Couldn't save a change: ${e.message}")
            }
            dao.removePending(row.seq)
            result = Upload.SENT
        }
    }

    /**
     * Applies downloaded [changes] and remembers their version, all in one transaction, unless a change was
     * queued while downloading: that change must stay on screen, so it skips this download and returns false.
     */
    private suspend fun applyDownload(changes: SyncChanges): Boolean = db.useWriterConnection { connection ->
        connection.immediateTransaction {
            if (dao.pendingCount() > 0) return@immediateTransaction false
            // Full: the server couldn't send just the changes (first sync, or our version is one it never reached).
            if (changes.full) replaceAll(changes) else merge(changes)
            dao.saveSyncState(SyncStateRow(version = changes.version))
            true
        }
    }

    private suspend fun replaceAll(changes: SyncChanges) {
        dao.clearBoxes()
        dao.clearRecipes()
        dao.clearShopping()
        save(changes)
    }

    private suspend fun merge(changes: SyncChanges) {
        // Boxes the user left, was removed from, or that were deleted.
        dao.keepOnlyBoxes(changes.boxIds)
        dao.keepOnlyRecipesIn(changes.boxIds)
        dao.keepOnlyShoppingIn(changes.boxIds)
        save(changes)
        dao.deleteRecipes(changes.deletedRecipes)
        dao.deleteShoppingItems(changes.deletedItems)
    }

    private suspend fun save(changes: SyncChanges) {
        dao.upsertBoxes(changes.boxes.map { it.toRow() })
        dao.upsertRecipes(changes.recipes.map { it.toRow() })
        dao.upsertShopping(changes.shopping.map { (boxId, position, item) ->
            ShoppingRow(item.id, boxId, position, item.text, item.checked, item.recipeId, item.aisle.name)
        })
    }

    private suspend fun send(change: Pending) {
        when (change) {
            is Pending.CreateBox -> api.createBox(change.name, change.id)
            is Pending.RenameBox -> api.renameBox(change.id, change.name)
            is Pending.DeleteBox -> api.deleteBox(change.id)
            is Pending.CreateRecipe -> api.createRecipe(change.boxId, change.content, change.id)
            is Pending.UpdateRecipe -> api.updateRecipe(change.id, change.content)
            is Pending.DeleteRecipe -> api.deleteRecipe(change.id)
            is Pending.CopyRecipe -> api.copyRecipe(change.fromId, change.toBoxId, change.id)
            is Pending.AddShopping -> api.addToShopping(change.boxId, change.texts, change.recipeId, change.ids)
            is Pending.UpdateShopping -> api.updateShoppingItem(change.id, change.text, change.checked, change.aisle)
            is Pending.DeleteShopping -> api.deleteShoppingItem(change.id)
            is Pending.ReorderShopping -> api.reorderShopping(change.boxId, change.itemIds)
            is Pending.ClearShopping -> api.clearShopping(change.boxId, change.onlyChecked)
        }
    }

    private suspend fun change(vararg pending: Pending, local: suspend () -> Unit) {
        db.useWriterConnection { connection ->
            connection.immediateTransaction {
                local()
                pending.forEach { dao.addPending(PendingRow(json = format.encodeToString<Pending>(it))) }
            }
        }
        syncRequests.trySend(Unit) // Sending it downloads too; see syncOnce.
    }

    private fun newRecipe(boxId: String, content: RecipeContent, copiedFrom: String?): Recipe {
        val now = now()
        return Recipe(newId(), boxId, content, copiedFromRecipeId = copiedFrom, createdBy = myId(), createdAt = now, updatedAt = now)
    }

    private fun RecipeBox.toRow() = BoxRow(id, name, ownerId)
    private fun BoxRow.toBox() = RecipeBox(id, name, ownerId)
    private fun Recipe.toRow() = RecipeRow(id, boxId, content.title, format.encodeToString(this))
    private fun RecipeRow.toRecipe() = format.decodeFromString<Recipe>(json)
    private fun ShoppingRow.toItem() =
        ShoppingItem(id, text, checked, recipeId, Aisle.entries.firstOrNull { it.name == aisle } ?: Aisle.OTHER)

    /**
     * The aisles of items already sorted, by what they are, so something added offline lands in the
     * same aisle as last time; anything new waits in "Other" until the server sorts it.
     */
    private suspend fun knownAisles(): Map<String, String> = dao.sortedShopping().associate { aisleKey(it.text) to it.aisle }
    private fun Map<String, String>.guess(text: String) = this[aisleKey(text)] ?: Aisle.OTHER.name
}

private fun newId() = Uuid.random().toString()
private fun now() = Clock.System.now().toString()

private fun Recipe.searchText(): String = buildString {
    append(content.title).append('\n')
    content.description?.let { append(it).append('\n') }
    content.ingredients.forEach { append(it.item).append(' ').append(it.unit.orEmpty()).append('\n') }
    content.steps.forEach { append(it).append('\n') }
}.lowercase()

/** A change made in the app that hasn't reached the server yet. */
@Serializable
sealed interface Pending {
    @Serializable @SerialName("createBox") data class CreateBox(val id: String, val name: String) : Pending
    @Serializable @SerialName("renameBox") data class RenameBox(val id: String, val name: String) : Pending
    @Serializable @SerialName("deleteBox") data class DeleteBox(val id: String) : Pending
    @Serializable @SerialName("createRecipe") data class CreateRecipe(val id: String, val boxId: String, val content: RecipeContent) : Pending
    @Serializable @SerialName("updateRecipe") data class UpdateRecipe(val id: String, val content: RecipeContent) : Pending
    @Serializable @SerialName("deleteRecipe") data class DeleteRecipe(val id: String) : Pending
    @Serializable @SerialName("copyRecipe") data class CopyRecipe(val id: String, val fromId: String, val toBoxId: String) : Pending
    @Serializable @SerialName("addShopping")
    data class AddShopping(val boxId: String, val texts: List<String>, val ids: List<String>, val recipeId: String?) : Pending
    @Serializable @SerialName("updateShopping")
    data class UpdateShopping(val id: String, val text: String?, val checked: Boolean?, val aisle: Aisle? = null) : Pending
    @Serializable @SerialName("deleteShopping") data class DeleteShopping(val id: String) : Pending
    @Serializable @SerialName("reorderShopping") data class ReorderShopping(val boxId: String, val itemIds: List<String>) : Pending
    @Serializable @SerialName("clearShopping") data class ClearShopping(val boxId: String, val onlyChecked: Boolean) : Pending
}
