package com.frankegan.recipe_box.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import com.frankegan.recipe_box.data.Store
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import recipe_box.app.shared.generated.resources.search
import recipe_box.app.shared.generated.resources.shopping_cart

/** The recipes in one box. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScreen(
    api: RecipeBoxApi,
    store: Store,
    opened: RecipeBox,
    myId: String,
    onOpenRecipe: (Recipe) -> Unit,
    onNewRecipe: () -> Unit,
    onImported: (ImportResult) -> Unit,
    onShopping: () -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
) {
    // The box as it is now (renamed, say), or as it was opened until it's on the device.
    val box = store.box(opened.id).collectAsState(initial = opened).value ?: opened
    val recipes by store.recipes(box.id).collectAsState(initial = null)
    val snackbar = remember { SnackbarHostState() }
    ShowSyncErrors(store, snackbar)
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
                    IconButton(onClick = onSearch) { Icon(Res.drawable.search, "Search this box") }
                    IconButton(onClick = onShopping) { Icon(Res.drawable.shopping_cart, "Shopping list") }
                    val items = listOfNotNull(
                        MenuItem("Invite people") { inviting = true },
                        MenuItem("People") { showingMembers = true },
                        MenuItem("Rename") { renaming = true },
                        if (isOwner) MenuItem("Delete box", destructive = true) { deleting = true } else null,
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
        Loaded(recipes, Modifier.padding(padding)) { list ->
            if (list.isEmpty()) {
                EmptyBox(Modifier.padding(padding), onAdd = { adding = true })
                return@Loaded
            }
            val inset = readableInset()
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = inset, end = inset, top = padding.calculateTopPadding(), bottom = 96.dp)) {
                item { Box(Modifier.fillMaxWidth().height(6.dp).background(accentFor(box.id))) }
                items(list, key = { it.id }) { recipe ->
                    RecipeCardRow(recipe, onClick = { onOpenRecipe(recipe) })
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
        MembersDialog(api, box, myId, onLeft = { showingMembers = false; store.requestSync(); onBack() }, onDismiss = { showingMembers = false })
    }
    if (renaming) {
        TextDialog(
            title = "Rename box",
            initial = box.name,
            confirm = "Save",
            onConfirm = { name ->
                renaming = false
                scope.launch { store.renameBox(box, name) }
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
                scope.launch {
                    store.deleteBox(box.id)
                    onBack()
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

/** A recipe in a box's list: its title, and yield and time in the typewriter face. */
@Composable
private fun RecipeCardRow(recipe: Recipe, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(recipe.content.title, style = MaterialTheme.typography.titleMedium)
            val source = recipe.content.sourceUrl?.substringAfter("://")?.substringBefore("/")
            Text(
                listOfNotNull(recipe.content.summary(), source).joinToString("  ·  ").uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** What an empty box says: a little kitchen still life, and a nudge to add the first recipe. */
@Composable
private fun EmptyBox(modifier: Modifier, onAdd: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KitchenStillLife()
        Text("NOTHING IN THIS BOX YET", style = MaterialTheme.typography.labelLarge)
        Text(
            "Paste a link to a recipe you love, or type in one from memory.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAdd, shape = MaterialTheme.shapes.small) { Text("Add a recipe") }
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
