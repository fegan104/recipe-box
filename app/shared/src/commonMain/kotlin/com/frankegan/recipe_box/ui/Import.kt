package com.frankegan.recipe_box.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.RecipeBox
import kotlinx.coroutines.launch

/** Runs one import at a time and remembers the last error. */
class Importer(private val api: RecipeBoxApi) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    suspend fun run(boxId: String, input: String, onImported: (ImportResult) -> Unit) {
        busy = true
        error = null
        try {
            onImported(api.importRecipe(boxId, input))
        } catch (e: ApiException) {
            error = e.message
        } finally {
            busy = false
        }
    }
}

@Composable
private fun ImportProgress() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    CircularProgressIndicator(Modifier.size(24.dp))
    Text("Reading the recipe…")
}

/** "New recipe": type one in, or import from a link or pasted text. */
@Composable
fun NewRecipeDialog(api: RecipeBoxApi, boxId: String, onTypeIt: () -> Unit, onImported: (ImportResult) -> Unit, onDismiss: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val importer = remember { Importer(api) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!importer.busy) onDismiss() },
        title = { Text("New recipe") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (importer.busy) {
                    ImportProgress()
                } else {
                    Text("Paste a link to a recipe, or the recipe itself, and it'll be filled in for you to check.")
                    OutlinedTextField(
                        input, { input = it },
                        Modifier.fillMaxWidth().heightIn(min = 120.dp),
                        label = { Text("Link or recipe text") },
                    )
                    importer.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { scope.launch { importer.run(boxId, input, onImported) } },
                enabled = input.isNotBlank() && !importer.busy,
            ) { Text("Import") }
        },
        dismissButton = { TextButton(onClick = onTypeIt, enabled = !importer.busy) { Text("Type it in") } },
    )
}

/** Something shared into the app from elsewhere: pick the box to import it into. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSharedScreen(api: RecipeBoxApi, text: String, onImported: (String, ImportResult) -> Unit, onBack: () -> Unit) {
    val boxes = rememberLoadable(Unit) { api.boxes() }
    val importer = remember { Importer(api) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Import into…") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        LoadedContent(boxes, Modifier.padding(padding)) { list ->
            LazyColumn(contentPadding = padding) {
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                        if (importer.busy) ImportProgress()
                        importer.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
                items(list, key = { it.id }) { box: RecipeBox ->
                    ListItem(
                        headlineContent = { Text(box.name) },
                        modifier = Modifier.clickable(enabled = !importer.busy) {
                            scope.launch { importer.run(box.id, text) { onImported(box.id, it) } }
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
