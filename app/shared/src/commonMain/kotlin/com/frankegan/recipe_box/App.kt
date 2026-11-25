package com.frankegan.recipe_box

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.ui.BackHandler
import com.frankegan.recipe_box.ui.BoxScreen
import com.frankegan.recipe_box.ui.BoxesScreen
import com.frankegan.recipe_box.ui.EditRecipeScreen
import com.frankegan.recipe_box.ui.RecipeScreen
import com.frankegan.recipe_box.ui.SignInScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** Where the user is. The last entry of [AppViewModel.backStack] is on screen. */
sealed interface Screen {
    data object Boxes : Screen
    data class Box(val box: RecipeBox) : Screen
    data class RecipeDetail(val recipeId: String) : Screen
    /** [recipe] is null when creating a new recipe in [boxId]. */
    data class EditRecipe(val boxId: String, val recipe: Recipe?) : Screen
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
}

@Composable
fun App(serverUrl: String, sessionStore: SessionStore) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        val app = viewModel { AppViewModel(serverUrl, sessionStore) }
        val session = app.session
        if (session == null) {
            SignInScreen(app.api, onSignedIn = app::signedIn)
            return@MaterialTheme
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
                isOwner = screen.box.ownerId == session.user.id,
                onOpenRecipe = { app.open(Screen.RecipeDetail(it.id)) },
                onNewRecipe = { app.open(Screen.EditRecipe(screen.box.id, recipe = null)) },
                onRenamed = { app.replace(Screen.Box(it)) },
                onBack = app::back,
            )
            is Screen.RecipeDetail -> RecipeScreen(
                api = app.api,
                recipeId = screen.recipeId,
                onEdit = { app.open(Screen.EditRecipe(it.boxId, it)) },
                onBack = app::back,
            )
            is Screen.EditRecipe -> EditRecipeScreen(
                api = app.api,
                boxId = screen.boxId,
                recipe = screen.recipe,
                onSaved = { saved ->
                    app.back()
                    if (screen.recipe == null) app.open(Screen.RecipeDetail(saved.id))
                },
                onBack = app::back,
            )
        }
    }
}
