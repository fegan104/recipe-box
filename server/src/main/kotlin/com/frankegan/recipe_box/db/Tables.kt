package com.frankegan.recipe_box.db

import com.frankegan.recipe_box.model.Aisle
import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import com.frankegan.recipe_box.model.RecipeContent
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.java.UUIDTable
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.json.jsonb

private val dbJson = Json { ignoreUnknownKeys = true }

object Users : UUIDTable("users") {
    /** Stored lowercase; unique. */
    val username = varchar("username", 32).uniqueIndex()
    val displayName = varchar("display_name", 64)
    val createdAt = timestamp("created_at")
}

/** A passkey: the public half of a key pair whose private half stays on someone's device. */
object PasskeyCredentials : Table("passkey_credentials") {
    /** The credential ID, base64url. */
    val credentialId = varchar("credential_id", 1400)
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE).index()
    /** COSE-encoded public key. */
    val publicKey = binary("public_key")
    /** Counts up with each use on some devices; a counter going backwards suggests a cloned key. */
    val signCount = long("sign_count")
    val createdAt = timestamp("created_at")
    val lastUsedAt = timestamp("last_used_at").nullable()
    override val primaryKey = PrimaryKey(credentialId)
}

/**
 * A passkey prompt waiting for the device's answer: the request (with its one-time
 * challenge) as Yubico's JSON. Used once, then deleted; expires after a few minutes.
 */
object PasskeyCeremonies : Table("passkey_ceremonies") {
    val id = javaUUID("id")
    val request = text("request")
    /**
     * The account a new passkey is for. When signing up, the account doesn't exist yet:
     * this is its id-to-be, and [signUp] holds the rest. Null when signing in.
     */
    val userId = javaUUID("user_id").nullable()
    val signUp = jsonb<PasskeySignUpRequest>("sign_up", dbJson).nullable()
    val expiresAt = timestamp("expires_at")
    override val primaryKey = PrimaryKey(id)
}

object Sessions : Table("sessions") {
    /** SHA-256 of the bearer token; the raw token is never stored. */
    val tokenHash = varchar("token_hash", 64)
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)
    val createdAt = timestamp("created_at")
    val expiresAt = timestamp("expires_at")
    override val primaryKey = PrimaryKey(tokenHash)
}

object RecipeBoxes : UUIDTable("recipe_boxes") {
    val name = varchar("name", 100)
    val ownerId = reference("owner_id", Users, onDelete = ReferenceOption.CASCADE)
    val createdAt = timestamp("created_at")
    val version = syncVersion()
}

object BoxMembers : Table("box_members") {
    val boxId = reference("box_id", RecipeBoxes, onDelete = ReferenceOption.CASCADE)
    val userId = reference("user_id", Users, onDelete = ReferenceOption.CASCADE)
    val joinedAt = timestamp("joined_at")
    /** When the user joined, so their apps know to download the whole box. */
    val version = syncVersion()
    override val primaryKey = PrimaryKey(boxId, userId)
}

/**
 * Invite codes; anyone can use one until it expires. A code with a [boxId] adds
 * whoever uses it to that box. A code without one, made by a user, only creates an
 * account (an "invite to the app"). The code with neither a box nor a creator is
 * the first-run invite, which only works while there are no users.
 */
object Invites : Table("invites") {
    /** Normalized code: uppercase letters and digits, no dash. */
    val token = varchar("token", 64)
    val createdBy = reference("created_by", Users, onDelete = ReferenceOption.CASCADE).nullable()
    val boxId = reference("box_id", RecipeBoxes, onDelete = ReferenceOption.CASCADE).nullable()
    val createdAt = timestamp("created_at")
    val expiresAt = timestamp("expires_at")
    override val primaryKey = PrimaryKey(token)
}

object Recipes : UUIDTable("recipes") {
    val boxId = reference("box_id", RecipeBoxes, onDelete = ReferenceOption.CASCADE).index()
    val title = varchar("title", 200)
    val description = text("description").nullable()
    val servings = integer("servings")
    val prepMinutes = integer("prep_minutes").nullable()
    val cookMinutes = integer("cook_minutes").nullable()
    val sourceUrl = text("source_url").nullable()
    val ingredients = jsonb<List<Ingredient>>("ingredients", dbJson)
    val steps = jsonb<List<String>>("steps", dbJson)
    /** Set when a recipe was copied from another box; not a foreign key, so the original can be deleted. */
    val copiedFromRecipeId = javaUUID("copied_from_recipe_id").nullable()
    val createdBy = reference("created_by", Users, onDelete = ReferenceOption.SET_NULL).nullable()
    val createdAt = timestamp("created_at")
    val updatedAt = timestamp("updated_at")
    val version = syncVersion()
}

/**
 * Parsed imports, keyed by cleaned URL, so a page is only sent to the LLM once.
 * One page can have several rows (the link as shared, where it redirected, its
 * canonical URL), all holding the same draft.
 */
object ImportCache : Table("import_cache") {
    val url = text("url")
    val content = jsonb<RecipeContent>("content", dbJson)
    /** Rows from an older parser version are ignored, so improving the prompt re-parses pages. */
    val parserVersion = integer("parser_version")
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(url)
}

/** Each box's shopping list. [position] orders it, top to bottom. */
object ShoppingItems : UUIDTable("shopping_items") {
    val boxId = reference("box_id", RecipeBoxes, onDelete = ReferenceOption.CASCADE).index()
    val text = varchar("text", 300)
    val checked = bool("checked").default(false)
    val position = integer("position")
    /** Not a foreign key, so deleting a recipe keeps what was already added to the list. */
    val recipeId = javaUUID("recipe_id").nullable()
    val createdBy = reference("created_by", Users, onDelete = ReferenceOption.SET_NULL).nullable()
    val createdAt = timestamp("created_at")
    val version = syncVersion()
}

/** Which aisle a shopping-list item is in, remembered by its [aisleKey][com.frankegan.recipe_box.model.aisleKey] ("flour"), so each is only asked about once. */
object ItemAisles : Table("item_aisles") {
    val key = varchar("key", 100)
    val aisle = enumerationByName<Aisle>("aisle", 20)
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(key)
}

/**
 * Counts changes to what the apps keep offline. Every change takes the next number, and every row
 * it writes is stamped with it (a `version` column), so an app can ask for just what's newer than
 * what it has. One row; see [Changes] for why it's a row rather than a sequence.
 */
object SyncClock : Table("sync_clock") {
    val id = integer("id")
    val version = long("version")
    override val primaryKey = PrimaryKey(id)
}

/** What a deleted row was. */
enum class Deleted { RECIPE, SHOPPING_ITEM }

/**
 * Recipes and shopping-list items that were deleted, so apps can delete their copies. Kept forever:
 * they're tiny. A deleted box needs no row here, since apps drop any box they can no longer see.
 */
object Deletions : Table("deletions") {
    val id = javaUUID("id")
    val kind = enumerationByName<Deleted>("kind", 20)
    /** Not a foreign key: the box may be deleted later too. */
    val boxId = javaUUID("box_id").index()
    val version = long("version")
    override val primaryKey = PrimaryKey(id)
}

/** The [SyncClock] version of the change that last wrote this row. */
private fun Table.syncVersion() = long("version").default(0)

val allTables = arrayOf(
    Users, PasskeyCredentials, PasskeyCeremonies, Sessions, RecipeBoxes, BoxMembers, Invites, Recipes,
    ImportCache, ShoppingItems, ItemAisles, SyncClock, Deletions,
)

/** Tables that gained a version column after they were first created. */
internal val versionedTables = listOf(RecipeBoxes, BoxMembers, Recipes, ShoppingItems)
