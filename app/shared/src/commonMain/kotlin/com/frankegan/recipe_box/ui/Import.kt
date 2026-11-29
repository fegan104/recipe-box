package com.frankegan.recipe_box.ui

import com.frankegan.recipe_box.model.RecipeFile
import androidx.compose.runtime.collectAsState
import com.frankegan.recipe_box.data.Store
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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

    suspend fun run(boxId: String, input: String, onImported: (ImportResult) -> Unit) =
        attempt(onImported) { api.importRecipe(boxId, input) }

    /** Photos go in file-name order ("page 2" before "page 10"), so the pages are read in order. */
    suspend fun runFiles(boxId: String, files: List<RecipeFile>, onImported: (ImportResult) -> Unit) =
        attempt(onImported) { api.importFiles(boxId, files.sortedBy { naturalKey(it.name) }) }

    private suspend fun attempt(onImported: (ImportResult) -> Unit, import: suspend () -> ImportResult) {
        busy = true
        error = null
        try {
            onImported(import())
        } catch (e: ApiException) {
            error = e.message
        } finally {
            busy = false
        }
    }
}

/** A name for sorting that puts numbers in numeric order: "page 2" before "page 10". */
private fun naturalKey(name: String): String =
    name.lowercase().replace(Regex("\\d+")) { it.value.padStart(10, '0') }

@Composable
private fun ImportProgress() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    CircularProgressIndicator(Modifier.size(24.dp))
    Text("Reading the recipe…")
}

/** "New recipe": paste a link or the recipe's text to import it, or type one in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewRecipeDialog(api: RecipeBoxApi, boxId: String, onTypeIt: () -> Unit, onImported: (ImportResult) -> Unit, onDismiss: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val importer = remember { Importer(api) }
    val scope = rememberCoroutineScope()
    val pickFiles = rememberRecipeFilePicker { files -> scope.launch { importer.runFiles(boxId, files, onImported) } }
    ModalBottomSheet(
        onDismissRequest = { if (!importer.busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("ADD A RECIPE", style = MaterialTheme.typography.labelLarge)
            Text(
                "Paste a link to a recipe or the whole recipe, or choose photos of its pages or a PDF. " +
                    "It'll be filled in for you to check before saving.",
                style = MaterialTheme.typography.bodyMedium,
            )
            KitchenTextField(
                input, { input = it },
                // Grows with a pasted recipe until the sheet fills the screen, then scrolls inside,
                // always leaving room for the buttons below.
                Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 120.dp),
                placeholder = { Text("https://… or the recipe itself") },
            )
            if (importer.busy) ImportProgress()
            importer.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onTypeIt, enabled = !importer.busy) { Text("Type it in") }
                TextButton(onClick = pickFiles, enabled = !importer.busy) { Text("Photos or PDF") }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { scope.launch { importer.run(boxId, input, onImported) } },
                    enabled = input.isNotBlank() && !importer.busy,
                    shape = MaterialTheme.shapes.small,
                ) { Text("Import") }
            }
        }
    }
}

/** Something shared into the app from elsewhere: pick the box to import it into. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSharedScreen(api: RecipeBoxApi, store: Store, text: String, onImported: (String, ImportResult) -> Unit, onBack: () -> Unit) {
    val boxes by store.boxes().collectAsState(initial = null)
    val importer = remember { Importer(api) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Import into…") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Loaded(boxes, Modifier.padding(padding)) { list ->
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
