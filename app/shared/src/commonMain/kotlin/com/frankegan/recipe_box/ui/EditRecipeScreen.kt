package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add
import recipe_box.app.shared.generated.resources.close

private val formSaver = Saver<RecipeForm, String>({ Json.encodeToString(it) }, { Json.decodeFromString(it) })

/** Creates a recipe in [boxId], or edits [recipe]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRecipeScreen(api: RecipeBoxApi, boxId: String, recipe: Recipe?, onSaved: (Recipe) -> Unit, onBack: () -> Unit) {
    var form by rememberSaveable(recipe?.id, stateSaver = formSaver) {
        mutableStateOf(recipe?.let { RecipeForm.from(it.content) } ?: RecipeForm())
    }
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun save() {
        val content = form.toContent().getOrElse {
            scope.launch { snackbar.showSnackbar(it.message ?: "Check the recipe.") }
            return
        }
        saving = true
        scope.attempt(snackbar) {
            try {
                onSaved(if (recipe == null) api.createRecipe(boxId, content) else api.updateRecipe(recipe.id, content))
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (recipe == null) "New recipe" else "Edit recipe") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Res.drawable.close, "Cancel") } },
                actions = { TextButton(onClick = ::save, enabled = !saving) { Text("Save") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Field("Title", form.title) { form = form.copy(title = it) } }
            item { Field("Description", form.description, singleLine = false) { form = form.copy(description = it) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Servings", form.servings, Modifier.weight(1f), KeyboardType.Number) { form = form.copy(servings = it) }
                    Field("Prep (min)", form.prepMinutes, Modifier.weight(1f), KeyboardType.Number) { form = form.copy(prepMinutes = it) }
                    Field("Cook (min)", form.cookMinutes, Modifier.weight(1f), KeyboardType.Number) { form = form.copy(cookMinutes = it) }
                }
            }
            item { Field("Source link", form.sourceUrl, keyboard = KeyboardType.Uri) { form = form.copy(sourceUrl = it) } }

            item { Heading("Ingredients") }
            itemsIndexed(form.ingredients, key = { _, row -> row.key }) { index, row ->
                fun update(changed: IngredientRow) { form = form.copy(ingredients = form.ingredients.replaced(index, changed)) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Amount", row.amount, Modifier.width(96.dp)) { update(row.copy(amount = it)) }
                    Field("Unit", row.unit, Modifier.width(80.dp)) { update(row.copy(unit = it)) }
                    Field("Ingredient", row.item, Modifier.weight(1f)) { update(row.copy(item = it)) }
                    RemoveButton { form = form.copy(ingredients = form.ingredients.removed(index)) }
                }
            }
            item { AddButton("Add ingredient") { form = form.copy(ingredients = form.ingredients + IngredientRow()) } }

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
}

@Composable
private fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) = OutlinedTextField(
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
