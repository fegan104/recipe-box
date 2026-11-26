package com.frankegan.recipe_box.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.displayText
import com.frankegan.recipe_box.model.scaledBy
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add
import recipe_box.app.shared.generated.resources.edit
import recipe_box.app.shared.generated.resources.remove

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeScreen(api: RecipeBoxApi, recipeId: String, notice: String?, onEdit: (Recipe) -> Unit, onBack: () -> Unit) {
    val recipe = rememberLoadable(recipeId) { api.recipe(recipeId) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var copying by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var noticeShown by rememberSaveable { mutableStateOf(false) }
    /** The servings being viewed (and printed); null means as written. */
    var servings by rememberSaveable(recipeId) { mutableStateOf<Int?>(null) }
    val print = rememberPrint()
    LaunchedEffect(notice) {
        if (notice != null && !noticeShown) {
            noticeShown = true
            snackbar.showSnackbar(notice)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { BackButton(onBack) },
                actions = {
                    recipe.value?.let { loaded ->
                        IconButton(onClick = { onEdit(loaded) }) { Icon(Res.drawable.edit, "Edit") }
                        val items = listOfNotNull(
                            print?.let { "Print or save as PDF" to { it(loaded.content.title, printPage(loaded.content, servings ?: loaded.content.servings)) } },
                            "Copy to another box" to { copying = true },
                            "Delete" to { deleting = true },
                        )
                        OverflowMenu(*items.toTypedArray())
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LoadedContent(recipe, Modifier.padding(padding)) {
            RecipeDetails(it, servings ?: it.content.servings, { servings = it }, Modifier.padding(padding))
        }
    }

    val loaded = recipe.value ?: return
    if (copying) {
        CopyDialog(
            api = api,
            fromBoxId = loaded.boxId,
            onCopy = { box ->
                copying = false
                scope.attempt(snackbar) {
                    api.copyRecipe(loaded.id, box.id)
                    snackbar.showSnackbar("Copied to ${box.name}")
                }
            },
            onDismiss = { copying = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = "Delete ${loaded.content.title}?",
            message = "This removes it from the box for everyone. It can't be undone.",
            confirm = "Delete",
            onConfirm = {
                deleting = false
                scope.attempt(snackbar) {
                    api.deleteRecipe(loaded.id)
                    onBack()
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun RecipeDetails(recipe: Recipe, servings: Int, onServings: (Int) -> Unit, modifier: Modifier) {
    val content = recipe.content
    val factor = servings.toDouble() / content.servings
    val uriHandler = LocalUriHandler.current

    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text(content.title, style = MaterialTheme.typography.headlineMedium) }
        content.description?.let { item { Text(it, style = MaterialTheme.typography.bodyLarge) } }
        item {
            val times = listOfNotNull(
                content.prepMinutes?.let { "Prep ${formatMinutes(it)}" },
                content.cookMinutes?.let { "Cook ${formatMinutes(it)}" },
            )
            if (times.isNotEmpty()) Text(times.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Servings", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                // Reset sits left of the stepper so the − and + buttons never move under your thumb.
                if (servings != content.servings) TextButton(onClick = { onServings(content.servings) }) { Text("Reset") }
                IconButton(onClick = { onServings(servings - 1) }, enabled = servings > 1) { Icon(Res.drawable.remove, "Fewer servings") }
                Text(
                    "$servings",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 32.dp),
                )
                IconButton(onClick = { onServings(servings + 1) }) { Icon(Res.drawable.add, "More servings") }
            }
        }
        item { SectionTitle("Ingredients") }
        items(content.ingredients) { ingredient ->
            Text("• ${ingredient.scaledBy(factor).displayText()}", style = MaterialTheme.typography.bodyLarge)
        }
        item { SectionTitle("Steps") }
        itemsIndexed(content.steps) { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${index + 1}.", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text(step, style = MaterialTheme.typography.bodyLarge)
            }
        }
        content.sourceUrl?.let { url ->
            item {
                Text(
                    "Source: $url",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 16.dp).clickable { uriHandler.openUri(url) },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))

/** Picks one of the user's other boxes to copy into. */
@Composable
private fun CopyDialog(api: RecipeBoxApi, fromBoxId: String, onCopy: (RecipeBox) -> Unit, onDismiss: () -> Unit) {
    val boxes = rememberLoadable(Unit) { api.boxes().filter { it.id != fromBoxId } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Copy to…") },
        text = {
            Column {
                val list = boxes.value
                when {
                    list == null -> Text(boxes.error ?: "Loading…")
                    list.isEmpty() -> Text("You don't have another box yet.")
                    else -> list.forEach { box ->
                        ListItem(
                            headlineContent = { Text(box.name) },
                            modifier = Modifier.selectable(selected = false, onClick = { onCopy(box) }),
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
