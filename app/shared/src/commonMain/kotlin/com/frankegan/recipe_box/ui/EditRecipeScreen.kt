package com.frankegan.recipe_box.ui

import com.frankegan.recipe_box.data.Store
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeContent
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add
import recipe_box.app.shared.generated.resources.close

private val formSaver = Saver<RecipeForm, String>({ Json.encodeToString(it) }, { Json.decodeFromString(it) })

/** Creates a recipe in [boxId], or edits [recipe]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRecipeScreen(
    api: RecipeBoxApi,
    store: Store,
    boxId: String,
    recipe: Recipe?,
    draft: RecipeContent?,
    onSaved: (Recipe) -> Unit,
    onBack: () -> Unit,
) {
    var form by rememberSaveable(recipe?.id, stateSaver = formSaver) {
        mutableStateOf((recipe?.content ?: draft)?.let { RecipeForm.from(it) } ?: RecipeForm())
    }
    var saving by remember { mutableStateOf(false) }
    /** The ingredient open in the sheet; the list's size means a new one. */
    var editingIngredient by rememberSaveable { mutableStateOf<Int?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    /** Asks the server to read an imported page again, skipping its cache, when the first read came out wrong. */
    fun reread(url: String) {
        saving = true
        scope.attempt(snackbar) {
            try {
                form = RecipeForm.from(api.importRecipe(boxId, url, fresh = true).content)
            } finally {
                saving = false
            }
        }
    }

    fun save() {
        val content = form.toContent().getOrElse {
            scope.launch { snackbar.showSnackbar(it.message ?: "Check the recipe.") }
            return
        }
        saving = true
        scope.launch {
            try {
                onSaved(if (recipe == null) store.createRecipe(boxId, content) else store.updateRecipe(recipe, content))
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (recipe != null) "Edit recipe" else if (draft != null) "Check the import" else "New recipe") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Res.drawable.close, "Cancel") } },
                actions = {
                    TextButton(onClick = ::save, enabled = !saving) { Text("Save") }
                    draft?.sourceUrl?.let { url -> OverflowMenu(MenuItem("Read the page again") { reread(url) }) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val inset = readableInset()
        LazyColumn(
            Modifier.padding(padding).imePadding().fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp + inset, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Field("Title", form.title) { form = form.copy(title = it) } }
            item { Field("Description", form.description, singleLine = false) { form = form.copy(description = it) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Yield", form.servings, Modifier.weight(1f), KeyboardType.Number) { form = form.copy(servings = it) }
                    Field("Prep (min)", form.prepMinutes, Modifier.weight(1f), KeyboardType.Number) { form = form.copy(prepMinutes = it) }
                    Field("Cook (min)", form.cookMinutes, Modifier.weight(1f), KeyboardType.Number) { form = form.copy(cookMinutes = it) }
                }
            }
            item { Field("Source link", form.sourceUrl, keyboard = KeyboardType.Uri) { form = form.copy(sourceUrl = it) } }

            item { Heading("Ingredients") }
            itemsIndexed(form.ingredients, key = { _, row -> row.key }) { index, row ->
                Column(Modifier.fillMaxWidth().clickable { editingIngredient = index }) {
                    IngredientLine(
                        item = row.item,
                        amount = listOf(row.amount, row.unit).filter { it.isNotBlank() }.joinToString(" "),
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            item { AddButton("Add ingredient") { editingIngredient = form.ingredients.size } }

            item { Heading("Steps") }
            itemsIndexed(form.steps, key = { _, row -> row.key }) { index, row ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Step ${index + 1}", row.text, Modifier.weight(1f), singleLine = false) {
                        form = form.copy(steps = form.steps.replaced(index, row.copy(text = it)))
                    }
                    RemoveButton { form = form.copy(steps = form.steps.removed(index)) }
                }
            }
            item { AddButton("Add step") { form = form.copy(steps = form.steps + StepRow()) } }
        }
    }

    editingIngredient?.let { index ->
        val existing = form.ingredients.getOrNull(index)
        IngredientSheet(
            initial = existing,
            onSave = { row ->
                form = form.copy(ingredients = if (existing == null) form.ingredients + row else form.ingredients.replaced(index, row))
                editingIngredient = null
            },
            onRemove = existing?.let { { form = form.copy(ingredients = form.ingredients.removed(index)); editingIngredient = null } },
            onDismiss = { editingIngredient = null },
        )
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) = KitchenTextField(
    value = value,
    onValueChange = onChange,
    modifier = modifier,
    label = { Text(label, maxLines = 1) },
    singleLine = singleLine,
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
)

@Composable
private fun Heading(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))

@Composable
private fun RemoveButton(onClick: () -> Unit) = IconButton(onClick = onClick) { Icon(Res.drawable.close, "Remove") }

@Composable
private fun AddButton(label: String, onClick: () -> Unit) = TextButton(onClick = onClick) {
    Icon(Res.drawable.add, null)
    Text(label, Modifier.padding(start = 8.dp))
}

private fun <T> List<T>.replaced(index: Int, value: T) = toMutableList().also { it[index] = value }
private fun <T> List<T>.removed(index: Int) = toMutableList().also { it.removeAt(index) }
