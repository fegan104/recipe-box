package com.frankegan.recipe_box.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.Store
import com.frankegan.recipe_box.model.Aisle
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.ShoppingItem
import kotlinx.coroutines.launch
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.drag_handle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * A box's shopping list, shared by everyone in the box. Tap an item to check it off,
 * hold it to edit, drag the handle to reorder. It works offline: changes are saved on the
 * device straight away and reach everyone else when there's a connection.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShoppingScreen(store: Store, box: RecipeBox, onBack: () -> Unit) {
    val saved by store.shopping(box.id).collectAsState(initial = null)
    // While an item is being dragged, the order on screen; saved when the drag ends.
    var dragged by remember { mutableStateOf<List<ShoppingItem>?>(null) }
    // Grouped by aisle in store order, keeping the list's own order within each aisle.
    val items = (dragged ?: saved)?.sortedBy { it.aisle.ordinal }
    var newItem by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<ShoppingItem?>(null) }
    var clearingAll by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    ShowSyncErrors(store, snackbar)
    // Once the saved order catches up with the drag, show it again.
    LaunchedEffect(saved) { if (saved?.map { it.id } == dragged?.map { it.id }) dragged = null }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val current = items ?: return@rememberReorderableLazyListState
        val fromIndex = current.indexOfFirst { it.id == from.key }
        val toIndex = current.indexOfFirst { it.id == to.key }
        if (fromIndex < 0 || toIndex < 0) return@rememberReorderableLazyListState
        val moving = current[fromIndex]
        val target = current[toIndex]
        dragged = if (moving.aisle == target.aisle) {
            current.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        } else {
            // Into another aisle: it joins at the edge it came in from (the top going down, the bottom going up).
            val rest = current.toMutableList().apply { removeAt(fromIndex) }
            val at = rest.indexOf(target) + if (fromIndex < toIndex) 0 else 1
            rest.apply { add(at, moving.copy(aisle = target.aisle)) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Shopping list")
                        Text(box.name.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    OverflowMenu(
                        MenuItem("Clear checked items") { scope.launch { store.clearShopping(box.id, onlyChecked = true) } },
                        MenuItem("Clear whole list", destructive = true) { clearingAll = true },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize().padding(padding))
            else -> LazyColumn(
                Modifier.padding(padding).readableWidth(),
                state = listState,
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(key = "add") {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        KitchenTextField(
                            newItem, { newItem = it },
                            Modifier.fillMaxWidth(),
                            placeholder = { Text("Add an item, like 2 lemons") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                val text = newItem.trim()
                                if (text.isNotEmpty()) {
                                    newItem = ""
                                    scope.launch { store.addToShopping(box.id, listOf(text)) }
                                }
                            }),
                        )
                    }
                }
                if (list.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("NOTHING ON THE LIST", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "Add items above, or add a recipe's ingredients from its ⋮ menu.",
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                // Headings only once there's more than one aisle, so a list that isn't sorted yet looks as it always did.
                val aisles = list.groupBy { it.aisle }
                for ((aisle, aisleItems) in aisles) {
                    if (aisles.size > 1) {
                        item(key = "aisle-${aisle.name}") { AisleHeading(aisle) }
                    }
                    items(aisleItems, key = { it.id }) { item ->
                        ReorderableItem(reorder, key = item.id) { dragging ->
                            Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            role = Role.Checkbox,
                                            onClick = { scope.launch { store.checkShoppingItem(item.id, !item.checked) } },
                                            onLongClick = { editing = item },
                                            onLongClickLabel = "Edit",
                                        )
                                        .semantics { stateDescription = if (item.checked) "Checked" else "Not checked" }
                                        .padding(start = 16.dp)
                                        .alpha(if (item.checked && !dragging) 0.45f else 1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    CheckSquare(item.checked)
                                    Text(
                                        item.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        textDecoration = if (item.checked) TextDecoration.LineThrough else null,
                                        modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                                    )
                                    IconButton(
                                        onClick = {},
                                        modifier = Modifier.draggableHandle(
                                            onDragStopped = {
                                                val now = dragged ?: return@draggableHandle
                                                val order = now.map { it.id }
                                                val aisle = now.firstOrNull { it.id == item.id }?.aisle
                                                // Compare with the saved list: the item on screen already shows where it was dropped.
                                                val before = saved?.firstOrNull { it.id == item.id }?.aisle
                                                scope.launch {
                                                    if (aisle != null && aisle != before) store.moveShoppingItem(box.id, item.id, aisle, order)
                                                    else store.reorderShopping(box.id, order)
                                                }
                                            },
                                        ),
                                    ) { Icon(Res.drawable.drag_handle, "Reorder") }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { item ->
        EditItemDialog(
            item = item,
            onSave = { text, aisle ->
                editing = null
                val order = items?.map { it.id }.orEmpty()
                scope.launch {
                    if (text != item.text) store.renameShoppingItem(item.id, text)
                    if (aisle != item.aisle) store.moveShoppingItem(box.id, item.id, aisle, order)
                }
            },
            onRemove = {
                editing = null
                scope.launch { store.deleteShoppingItem(item.id) }
            },
            onDismiss = { editing = null },
        )
    }
    if (clearingAll) {
        ConfirmDialog(
            title = "Clear the whole list?",
            message = "This removes every item for everyone in ${box.name}.",
            confirm = "Clear list",
            onConfirm = {
                clearingAll = false
                scope.launch { store.clearShopping(box.id, onlyChecked = false) }
            },
            onDismiss = { clearingAll = false },
        )
    }
}

/** The name of an aisle above its items, in the typewriter face like the rest of the kitchen labels. */
@Composable
private fun AisleHeading(aisle: Aisle) {
    Text(
        aisle.label.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

/** A square checkbox in ink, ticked when [checked]. */
@Composable
private fun CheckSquare(checked: Boolean) {
    Box(
        Modifier
            .size(22.dp)
            .border(1.5.dp, MaterialTheme.colorScheme.onBackground)
            .background(if (checked) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Text("✓", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.background)
    }
}

/** Rename an item, move it to another aisle (any aisle, even one with nothing in it yet), or remove it. */
@Composable
private fun EditItemDialog(item: ShoppingItem, onSave: (String, Aisle) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(item.id) { mutableStateOf(item.text) }
    var aisle by rememberSaveable(item.id) { mutableStateOf(item.aisle) }
    var choosing by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit item") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KitchenTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true)
                Box {
                    androidx.compose.material3.TextButton(onClick = { choosing = true }) {
                        Text("Aisle: ${aisle.label}")
                    }
                    androidx.compose.material3.DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        Aisle.entries.forEach { option ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = { aisle = option; choosing = false },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onSave(text.trim(), aisle) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
    )
}
