package com.frankegan.recipe_box

import kotlinx.coroutines.flow.first
import com.frankegan.recipe_box.ui.PredictiveBackHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.key
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Job
import com.frankegan.recipe_box.data.local.LocalDatabase
import com.frankegan.recipe_box.data.Store
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.data.SavedString
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.ui.BoxScreen
import com.frankegan.recipe_box.ui.BoxesScreen
import com.frankegan.recipe_box.ui.EditRecipeScreen
import com.frankegan.recipe_box.ui.ImportSharedScreen
import com.frankegan.recipe_box.ui.KitchenTheme
import com.frankegan.recipe_box.ui.RecipeScreen
import com.frankegan.recipe_box.ui.SearchScreen
import com.frankegan.recipe_box.ui.ShoppingScreen
import com.frankegan.recipe_box.ui.SignInScreen
import com.frankegan.recipe_box.ui.SyncBrowserHistory
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** Where the user is. The last entry of [AppViewModel.backStack] is on screen. */
sealed interface Screen {
    data object Boxes : Screen
    data class Box(val box: RecipeBox) : Screen
    /** [notice] is shown once when the screen opens. */
    data class RecipeDetail(val recipeId: String, val notice: String? = null) : Screen
    /** [recipe] is null when creating a new recipe in [boxId], starting from [draft] if it was imported. */
    data class EditRecipe(val boxId: String, val recipe: Recipe?, val draft: RecipeContent? = null) : Screen
    /** Search recipes in all your boxes, or only in [box]. */
    data class Search(val box: RecipeBox?) : Screen
    /** A box's shared shopping list. */
    data class Shopping(val box: RecipeBox) : Screen
    /** Text shared from another app, waiting for the user to pick a box. */
    data class ImportShared(val text: String) : Screen
}

/**
 * The app's state: who's signed in and which screens are open. [lastBox] remembers the box last
 * opened on this device, and the app starts inside it, since switching boxes is the unusual case.
 */
class AppViewModel(
    serverUrl: String,
    private val sessions: SavedString,
    private val lastBox: SavedString,
    database: LocalDatabase,
) : ViewModel() {
    var session by mutableStateOf(sessions.load()?.let { runCatching { Json.decodeFromString<SessionResponse>(it) }.getOrNull() })
        private set

    /** The box the app reopened at launch, if any; checked once the boxes have synced, in case it's gone. */
    private val restoredBox = if (session == null) null else lastBox.load()?.let { runCatching { Json.decodeFromString<RecipeBox>(it) }.getOrNull() }

    val backStack = mutableStateListOf<Screen>(Screen.Boxes).apply { restoredBox?.let { add(Screen.Box(it)) } }

    /** Screens left by going back, newest last, so the browser's forward button can reopen them. */
    private val forwardStack = mutableListOf<Screen>()

    val api = RecipeBoxApi(serverUrl, token = { session?.token }, onUnauthorized = ::forget)
    val store = Store(database, api, myId = { session?.user?.id })
    private var syncing: Job? = null

    init {
        if (session != null) startSyncing()
        // If the box the app reopened was deleted or left elsewhere, go back to the list of boxes.
        restoredBox?.let { box ->
            viewModelScope.launch {
                store.synced.first { it }
                if (store.boxes().first().none { it.id == box.id }) {
                    lastBox.save(null)
                    backStack.removeAll { it is Screen.Box && it.box.id == box.id }
                    if (backStack.isEmpty()) backStack.add(Screen.Boxes)
                }
            }
        }
    }

    fun signedIn(newSession: SessionResponse) {
        sessions.save(Json.encodeToString(newSession))
        session = newSession
        startSyncing()
    }

    private fun startSyncing() {
        syncing?.cancel()
        syncing = viewModelScope.launch { store.run() }
    }

    /**
     * Keeps the offline copy current while the app is on screen: syncs whenever the server says something
     * changed, until cancelled. The UI calls this only while it's visible, so an idle phone doesn't hold
     * a connection open (and keep the server awake).
     */
    suspend fun listenForSyncChanges() = api.events().collect(store::serverChanged)

    fun signOut() {
        viewModelScope.launch {
            val _ = runCatching { api.logout() } // Offline or not, signing out here goes ahead.
            forget()
        }
    }

    private fun forget() {
        sessions.save(null)
        lastBox.save(null)
        forwardStack.clear()
        session = null
        syncing?.cancel()
        viewModelScope.launch { store.clear() }
        backStack.clear()
        backStack.add(Screen.Boxes)
    }

    fun open(screen: Screen) {
        forwardStack.clear() // like a browser: going somewhere new drops the way forward
        if (screen is Screen.Box) lastBox.save(Json.encodeToString(screen.box))
        backStack.add(screen)
    }

    fun back() {
        if (backStack.size > 1) forwardStack.add(backStack.removeLast())
    }

    /** Reopens the screen last gone back from; false if there isn't one. */
    fun forward(): Boolean {
        backStack.add(forwardStack.removeLastOrNull() ?: return false)
        return true
    }

    /** After an import: review the draft, or open the copy the box already has. */
    fun imported(boxId: String, result: ImportResult) {
        val existing = result.existingRecipeId
        open(
            if (existing != null) Screen.RecipeDetail(existing, notice = "This recipe is already in the box.")
            else Screen.EditRecipe(boxId, recipe = null, draft = result.content)
        )
    }
}

@Composable
fun App(
    serverUrl: String,
    session: SavedString,
    lastBox: SavedString,
    database: LocalDatabase,
    sharedText: String? = null,
    onSharedTextUsed: () -> Unit = {},
) {
    KitchenTheme {
        val app = viewModel { AppViewModel(serverUrl, session, lastBox, database) }
        val session = app.session
        // On the web, the browser's back and forward buttons move through screens.
        SyncBrowserHistory(
            depth = if (session == null) 0 else app.backStack.size - 1,
            onBack = { app.back() },
            onForward = { app.forward() },
        )
        if (session == null) {
            SignInScreen(app.api, onSignedIn = app::signedIn)
            return@KitchenTheme
        }

        // Something shared from another app (like a recipe link from Chrome) waits until you're signed in.
        LaunchedEffect(sharedText) {
            if (sharedText != null) {
                app.open(Screen.ImportShared(sharedText))
                onSharedTextUsed()
            }
        }
        // While the app is on screen, keep its copy in step with the server.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(session.token) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { app.listenForSyncChanges() }
        }
        // Swiping back peeks at the screen underneath (Android's predictive back), then goes there on release.
        var backProgress by remember { mutableFloatStateOf(0f) }
        PredictiveBackHandler(
            enabled = app.backStack.size > 1,
            onProgress = { backProgress = it },
            onCancel = { backProgress = 0f },
            onBack = { backProgress = 0f; app.back() },
        )
        val stack = app.backStack
        val peeking = backProgress > 0f && stack.size > 1
        Box(Modifier.fillMaxSize()) {
            for (index in (if (peeking) stack.lastIndex - 1 else stack.lastIndex)..stack.lastIndex) {
                // Keyed by place in the stack, so the screen underneath stays put when the top one goes.
                key(index, stack[index]) {
                    val top = index == stack.lastIndex
                    Box(if (top && peeking) Modifier.fillMaxSize().peek(backProgress) else Modifier.fillMaxSize()) {
                        AppScreen(app, session, stack[index])
                    }
                }
            }
        }
    }
}

/** The top screen shrinking and sliding away as a back swipe goes on, like Android's own back animation. */
private fun Modifier.peek(progress: Float): Modifier = graphicsLayer {
    val scale = 1f - 0.1f * progress
    scaleX = scale
    scaleY = scale
    translationX = size.width * 0.06f * progress
    shape = RoundedCornerShape(32.dp * progress)
    clip = true
}

/** One screen of the app. */
@Composable
private fun AppScreen(app: AppViewModel, session: SessionResponse, screen: Screen) {
    when (screen) {
        Screen.Boxes -> BoxesScreen(
            api = app.api,
            store = app.store,
            user = session.user,
            onOpen = { app.open(Screen.Box(it)) },
            onSearch = { app.open(Screen.Search(box = null)) },
            onSignOut = app::signOut,
        )
        is Screen.Box -> BoxScreen(
            api = app.api,
            store = app.store,
            opened = screen.box,
            myId = session.user.id,
            onOpenRecipe = { app.open(Screen.RecipeDetail(it.id)) },
            onNewRecipe = { app.open(Screen.EditRecipe(screen.box.id, recipe = null)) },
            onImported = { app.imported(screen.box.id, it) },
            onShopping = { app.open(Screen.Shopping(screen.box)) },
            onSearch = { app.open(Screen.Search(screen.box)) },
            onBack = app::back,
        )
        is Screen.RecipeDetail -> RecipeScreen(
            store = app.store,
            recipeId = screen.recipeId,
            notice = screen.notice,
            onEdit = { app.open(Screen.EditRecipe(it.boxId, it)) },
            onBack = app::back,
        )
        is Screen.EditRecipe -> EditRecipeScreen(
            api = app.api,
            store = app.store,
            boxId = screen.boxId,
            recipe = screen.recipe,
            draft = screen.draft,
            onSaved = { saved ->
                app.back()
                if (screen.recipe == null) app.open(Screen.RecipeDetail(saved.id))
            },
            onBack = app::back,
        )
        is Screen.Search -> SearchScreen(
            store = app.store,
            box = screen.box,
            onOpenRecipe = { app.open(Screen.RecipeDetail(it.id)) },
            onBack = app::back,
        )
        is Screen.Shopping -> ShoppingScreen(store = app.store, box = screen.box, onBack = app::back)
        is Screen.ImportShared -> ImportSharedScreen(
            api = app.api,
            store = app.store,
            text = screen.text,
            onImported = { boxId, result ->
                app.back()
                app.imported(boxId, result)
            },
            onBack = app::back,
        )
    }
}
