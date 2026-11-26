package com.frankegan.recipe_box.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add

/** The recipes in one box. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScreen(
    api: RecipeBoxApi,
    box: RecipeBox,
    myId: String,
    onOpenRecipe: (Recipe) -> Unit,
    onNewRecipe: () -> Unit,
    onImported: (ImportResult) -> Unit,
    onRenamed: (RecipeBox) -> Unit,
    onBack: () -> Unit,
) {
    val recipes = rememberLoadable(box.id) { api.recipes(box.id) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val isOwner = box.ownerId == myId
    var adding by rememberSaveable { mutableStateOf(false) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    var showingMembers by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(box.name) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    val items = listOfNotNull(
                        "Invite people" to { inviting = true },
                        "People" to { showingMembers = true },
                        "Rename" to { renaming = true },
                        if (isOwner) "Delete box" to { deleting = true } else null,
                    )
                    OverflowMenu(*items.toTypedArray())
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                modifier = Modifier.flatOutline(),
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                onClick = { adding = true },
                icon = { Icon(Res.drawable.add, null) },
                text = { Text("New recipe") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LoadedContent(recipes, Modifier.padding(padding)) { list ->
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("No recipes yet.", style = MaterialTheme.typography.bodyLarge)
                }
            }
            LazyColumn(contentPadding = padding) {
                items(list, key = { it.id }) { recipe ->
                    ListItem(
                        headlineContent = { Text(recipe.content.title) },
                        supportingContent = { Text(recipe.content.summary()) },
                        modifier = Modifier.clickable { onOpenRecipe(recipe) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (adding) {
        NewRecipeDialog(
            api = api,
            boxId = box.id,
            onTypeIt = { adding = false; onNewRecipe() },
            onImported = { adding = false; onImported(it) },
            onDismiss = { adding = false },
        )
    }
    if (inviting) InviteDialog(api, box, onDismiss = { inviting = false })
    if (showingMembers) {
        MembersDialog(api, box, myId, onLeft = { showingMembers = false; onBack() }, onDismiss = { showingMembers = false })
    }
    if (renaming) {
        TextDialog(
            title = "Rename box",
            initial = box.name,
            confirm = "Save",
            onConfirm = { name ->
                renaming = false
                scope.attempt(snackbar) { onRenamed(api.renameBox(box.id, name)) }
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = "Delete ${box.name}?",
            message = "This deletes the box and every recipe in it, for everyone it's shared with. It can't be undone.",
            confirm = "Delete",
            onConfirm = {
                deleting = false
                scope.attempt(snackbar) {
                    api.deleteBox(box.id)
                    onBack()
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

/** "Yield 4 · 45 min" */
fun RecipeContent.summary(): String {
    val minutes = listOfNotNull(prepMinutes, cookMinutes).takeIf { it.isNotEmpty() }?.sum()
    return listOfNotNull("Yield $servings", minutes?.let { formatMinutes(it) }).joinToString(" · ")
}

fun formatMinutes(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} hr"
    else -> "${minutes / 60} hr ${minutes % 60} min"
}
