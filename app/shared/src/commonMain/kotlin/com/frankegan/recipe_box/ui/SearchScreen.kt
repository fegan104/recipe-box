package com.frankegan.recipe_box.ui

import recipe_box.app.shared.generated.resources.close
import recipe_box.app.shared.generated.resources.Res
import androidx.compose.material3.IconButton
import androidx.compose.runtime.collectAsState
import com.frankegan.recipe_box.data.Store
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox

/**
 * Search recipes by title, description, ingredients or steps: across all your boxes,
 * or within [box]. Results update as you type.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(store: Store, box: RecipeBox?, onOpenRecipe: (Recipe) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Searches the recipes on the device, so it works offline and keeps up as you type.
    val results by remember(query, box?.id) { store.search(query, box?.id) }.collectAsState(initial = null)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Search")
                        Text(
                            (box?.name ?: "All your boxes").uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        val inset = readableInset()
        LazyColumn(Modifier.padding(padding).fillMaxWidth(), contentPadding = PaddingValues(start = inset, end = inset, bottom = 32.dp)) {
            item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    KitchenTextField(
                        query, { query = it },
                        Modifier.fillMaxWidth().focusRequester(focus),
                        placeholder = { Text("Pancakes, chocolate, cumin…") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        trailingIcon = if (query.isEmpty()) null else {
                            { IconButton(onClick = { query = ""; focus.requestFocus() }) { Icon(Res.drawable.close, "Clear search") } }
                        },
                    )
                }
            }
            val list = results
            when {
                query.isBlank() -> item { Hint("Searches titles, ingredients and steps.") }
                list == null -> Unit // Still waiting for the first answer.
                list.isEmpty() -> item { Hint("Nothing matches “${query.trim()}”.") }
                else -> items(list, key = { it.recipe.id }) { result ->
                    Column(Modifier.fillMaxWidth().clickable { onOpenRecipe(result.recipe) }) {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(result.recipe.content.title, style = MaterialTheme.typography.titleMedium)
                            // Which box it's in matters when searching all of them.
                            Text(
                                listOfNotNull(if (box == null) result.boxName else null, result.recipe.content.summary())
                                    .joinToString("  ·  ").uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(32.dp),
)
