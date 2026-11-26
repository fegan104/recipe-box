package com.frankegan.recipe_box

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import com.frankegan.recipe_box.data.SessionStore
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.ui.BackHandler
import com.frankegan.recipe_box.ui.BoxScreen
import com.frankegan.recipe_box.ui.BoxesScreen
import com.frankegan.recipe_box.ui.EditRecipeScreen
import com.frankegan.recipe_box.ui.ImportSharedScreen
import com.frankegan.recipe_box.ui.RecipeScreen
import com.frankegan.recipe_box.ui.SignInScreen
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
    /** Text shared from another app, waiting for the user to pick a box. */
    data class ImportShared(val text: String) : Screen
}

class AppViewModel(serverUrl: String, private val store: SessionStore) : ViewModel() {
    var session by mutableStateOf(store.load()?.let { runCatching { Json.decodeFromString<SessionResponse>(it) }.getOrNull() })
        private set

    val backStack = mutableStateListOf<Screen>(Screen.Boxes)

    val api = RecipeBoxApi(serverUrl, token = { session?.token }, onUnauthorized = ::forget)

    fun signedIn(newSession: SessionResponse) {
        store.save(Json.encodeToString(newSession))
        session = newSession
    }

    fun signOut() {
        viewModelScope.launch {
            runCatching { api.logout() }
            forget()
        }
    }

    private fun forget() {
        store.save(null)
        session = null
        backStack.clear()
        backStack.add(Screen.Boxes)
    }

    fun open(screen: Screen) = backStack.add(screen)
    fun back() = backStack.removeLastOrNull()
    fun replace(screen: Screen) { backStack[backStack.lastIndex] = screen }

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
fun App(serverUrl: String, sessionStore: SessionStore, sharedText: String? = null, onSharedTextUsed: () -> Unit = {}) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        val app = viewModel { AppViewModel(serverUrl, sessionStore) }
        val session = app.session
        if (session == null) {
            SignInScreen(app.api, onSignedIn = app::signedIn)
            return@MaterialTheme
        }

        // Something shared from another app (like a recipe link from Chrome) waits until you're signed in.
        LaunchedEffect(sharedText) {
            if (sharedText != null) {
                app.open(Screen.ImportShared(sharedText))
                onSharedTextUsed()
            }
        }
        BackHandler(enabled = app.backStack.size > 1) { app.back() }
        when (val screen = app.backStack.last()) {
            Screen.Boxes -> BoxesScreen(
                api = app.api,
                user = session.user,
                onOpen = { app.open(Screen.Box(it)) },
                onSignOut = app::signOut,
            )
            is Screen.Box -> BoxScreen(
                api = app.api,
                box = screen.box,
                myId = session.user.id,
                onOpenRecipe = { app.open(Screen.RecipeDetail(it.id)) },
                onNewRecipe = { app.open(Screen.EditRecipe(screen.box.id, recipe = null)) },
                onImported = { app.imported(screen.box.id, it) },
                onRenamed = { app.replace(Screen.Box(it)) },
                onBack = app::back,
            )
            is Screen.RecipeDetail -> RecipeScreen(
                api = app.api,
                recipeId = screen.recipeId,
                notice = screen.notice,
                onEdit = { app.open(Screen.EditRecipe(it.boxId, it)) },
                onBack = app::back,
            )
            is Screen.EditRecipe -> EditRecipeScreen(
                api = app.api,
                boxId = screen.boxId,
                recipe = screen.recipe,
                draft = screen.draft,
                onSaved = { saved ->
                    app.back()
                    if (screen.recipe == null) app.open(Screen.RecipeDetail(saved.id))
                },
                onBack = app::back,
            )
            is Screen.ImportShared -> ImportSharedScreen(
                api = app.api,
                text = screen.text,
                onImported = { boxId, result ->
                    app.back()
                    app.imported(boxId, result)
                },
                onBack = app::back,
            )
        }
    }
}
