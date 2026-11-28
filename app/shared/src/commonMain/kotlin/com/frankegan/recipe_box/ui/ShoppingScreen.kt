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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.ShoppingItem
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.drag_handle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * A box's shopping list, shared by everyone in the box. Tap an item to check it off,
 * hold it to edit, drag the handle to reorder. While the screen is open it listens
 * for changes, so everyone sees updates straight away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShoppingScreen(api: RecipeBoxApi, box: RecipeBox, onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<ShoppingItem>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var newItem by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<ShoppingItem?>(null) }
    var clearingAll by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Requests run one at a time, in order, so a slow reply can never overwrite a newer one.
    val inOrder = remember { Mutex() }
    // Changes still on their way to the server. A reply that arrives while any are waiting
    // shows the list from before them, so it's skipped: otherwise quick taps flicker back and forth.
    var waiting by remember { mutableIntStateOf(0) }

    suspend fun refresh() = inOrder.withLock {
        if (waiting > 0) return@withLock
        try {
            val latest = api.shopping(box.id)
            if (waiting == 0) items = latest // you may have tapped something while this was loading
            loadError = null
        } catch (e: ApiException) {
            if (items == null) loadError = e.message
        }
    }

    /** Shows [optimistic] right away, then whatever the server says the list now is. */
    fun change(optimistic: List<ShoppingItem>? = null, request: suspend () -> List<ShoppingItem>) {
        optimistic?.let { items = it }
        waiting++
        scope.launch {
            inOrder.withLock {
                try {
                    val latest = request()
                    if (waiting == 1) items = latest
                } catch (e: ApiException) {
                    scope.launch { snackbar.showSnackbar(e.message) }
                    val latest = runCatching { api.shopping(box.id) }.getOrNull()
                    if (latest != null && waiting == 1) items = latest
                } finally {
                    waiting--
                }
            }
        }
    }

    // Live updates while the screen is visible: fetch the list whenever anyone changes it.
    // Stops when the app goes to the background, so an idle phone doesn't keep the server awake.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(box.id) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            api.shoppingChanges(box.id).collect { refresh() }
        }
    }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val current = items ?: return@rememberReorderableLazyListState
        val fromIndex = current.indexOfFirst { it.id == from.key }
        val toIndex = current.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            items = current.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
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
                        MenuItem("Clear checked items") { change { api.clearShopping(box.id, onlyChecked = true) } },
                        MenuItem("Clear whole list", destructive = true) { clearingAll = true },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = items
        when {
            list == null && loadError != null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(loadError.orEmpty(), style = MaterialTheme.typography.bodyLarge)
            }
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
                                    change { api.addToShopping(box.id, listOf(text)) }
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
                items(list, key = { it.id }) { item ->
                    ReorderableItem(reorder, key = item.id) { dragging ->
                        Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        role = Role.Checkbox,
                                        onClick = {
                                            val toggled = item.copy(checked = !item.checked)
                                            change(items?.map { if (it.id == item.id) toggled else it }) {
                                                api.updateShoppingItem(item.id, checked = toggled.checked)
                                            }
                                        },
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
                                            val order = items?.map { it.id } ?: return@draggableHandle
                                            change { api.reorderShopping(box.id, order) }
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

    editing?.let { item ->
        EditItemDialog(
            item = item,
            onSave = { text ->
                editing = null
                change { api.updateShoppingItem(item.id, text = text) }
            },
            onRemove = {
                editing = null
                change(items?.filterNot { it.id == item.id }) { api.deleteShoppingItem(item.id) }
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
                change(emptyList()) { api.clearShopping(box.id, onlyChecked = false) }
            },
            onDismiss = { clearingAll = false },
        )
    }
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

/** Rename or remove one item. */
@Composable
private fun EditItemDialog(item: ShoppingItem, onSave: (String) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(item.id) { mutableStateOf(item.text) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit item") },
        text = { KitchenTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onSave(text.trim()) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
    )
}
