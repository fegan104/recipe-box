package com.frankegan.recipe_box.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import com.frankegan.recipe_box.data.Store
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.amountText
import com.frankegan.recipe_box.model.displayText
import com.frankegan.recipe_box.model.scaledBy
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add
import recipe_box.app.shared.generated.resources.edit
import recipe_box.app.shared.generated.resources.remove

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeScreen(store: Store, recipeId: String, notice: String?, onEdit: (Recipe) -> Unit, onBack: () -> Unit) {
    val recipe by store.recipe(recipeId).collectAsState(initial = null)
    val snackbar = remember { SnackbarHostState() }
    ShowSyncErrors(store, snackbar)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var copying by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var noticeShown by rememberSaveable { mutableStateOf(false) }
    /** The servings being viewed (and printed); null means as written. */
    var servings by rememberSaveable(recipeId) { mutableStateOf<Int?>(null) }
    val print = rememberPrint()
    // Once the big title scrolls away, show it in the top bar so you never lose your place.
    val titleScrolledAway by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    LaunchedEffect(notice) {
        if (notice != null && !noticeShown) {
            noticeShown = true
            snackbar.showSnackbar(notice)
        }
    }
    KeepScreenOn()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(titleScrolledAway, enter = fadeIn(), exit = fadeOut()) {
                        Text(recipe?.content?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    recipe?.let { loaded ->
                        IconButton(onClick = { onEdit(loaded) }) { Icon(Res.drawable.edit, "Edit") }
                        val items = listOfNotNull(
                            MenuItem("Add to shopping list") {
                                // Adds the ingredients at the yield being viewed, so a doubled recipe adds doubled amounts.
                                val factor = (servings ?: loaded.content.servings).toDouble() / loaded.content.servings
                                scope.launch {
                                    val texts = loaded.content.ingredients.map { it.scaledBy(factor).displayText() }
                                    store.addToShopping(loaded.boxId, texts, loaded.id)
                                    snackbar.showSnackbar("Added ${texts.size} items to the shopping list")
                                }
                            },
                            print?.let { MenuItem("Print or save as PDF") { it(loaded.content.title, printPage(loaded.content, servings ?: loaded.content.servings)) } },
                            MenuItem("Copy to another box") { copying = true },
                            MenuItem("Delete recipe", destructive = true) { deleting = true },
                        )
                        OverflowMenu(*items.toTypedArray())
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Loaded(recipe, Modifier.padding(padding)) {
            RecipeDetails(it, servings ?: it.content.servings, { servings = it }, list, Modifier.padding(padding))
        }
    }

    val loaded = recipe ?: return
    if (copying) {
        CopyDialog(
            store = store,
            fromBoxId = loaded.boxId,
            onCopy = { box ->
                copying = false
                scope.launch {
                    store.copyRecipe(loaded, box.id)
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
                scope.launch {
                    store.deleteRecipe(loaded.id)
                    onBack()
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

/**
 * Laid out for cooking: the servings bar stays pinned, ingredients read like a
 * typed card with dotted leaders to their amounts, and tapping an ingredient or
 * step checks it off so you can keep your place.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecipeDetails(
    recipe: Recipe,
    servings: Int,
    onServings: (Int) -> Unit,
    list: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier,
) {
    val content = recipe.content
    val factor = servings.toDouble() / content.servings
    var checkedIngredients by rememberSaveable(recipe.id) { mutableStateOf(setOf<Int>()) }
    var doneSteps by rememberSaveable(recipe.id) { mutableStateOf(setOf<Int>()) }
    val uriHandler = LocalUriHandler.current
    val edge = 20.dp

    val inset = readableInset()
    LazyColumn(modifier.fillMaxWidth(), state = list, contentPadding = PaddingValues(start = inset, end = inset, bottom = 32.dp)) {
        item {
            Column(Modifier.padding(horizontal = edge).padding(top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(content.title, style = MaterialTheme.typography.displaySmall)
                content.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                val times = listOfNotNull(
                    content.prepMinutes?.let { "PREP ${formatMinutes(it).uppercase()}" },
                    content.cookMinutes?.let { "COOK ${formatMinutes(it).uppercase()}" },
                )
                if (times.isNotEmpty()) Text(times.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium)
            }
        }
        stickyHeader {
            ServingsBar(servings, content.servings, onServings)
        }

        item { SectionLabel("Ingredients", Modifier.padding(horizontal = edge)) }
        itemsIndexed(content.ingredients) { index, ingredient ->
            val checked = index in checkedIngredients
            IngredientRow(
                ingredient.scaledBy(factor),
                checked = checked,
                onToggle = { checkedIngredients = if (checked) checkedIngredients - index else checkedIngredients + index },
                modifier = Modifier.padding(horizontal = edge),
            )
        }

        item { SectionLabel("Steps", Modifier.padding(horizontal = edge).padding(top = 24.dp)) }
        itemsIndexed(content.steps) { index, step ->
            val done = index in doneSteps
            StepRow(
                number = index + 1,
                text = step,
                done = done,
                onToggle = { doneSteps = if (done) doneSteps - index else doneSteps + index },
                modifier = Modifier.padding(horizontal = edge),
            )
        }

        content.sourceUrl?.let { url ->
            item {
                Text(
                    "From ${url.substringAfter("://").substringBefore("/")} ↗",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = edge).padding(top = 28.dp).clickable { uriHandler.openUri(url) },
                )
            }
        }
    }
}

/** "YIELD  − 4 +" on a checkerboard edge, pinned while you scroll. */
@Composable
private fun ServingsBar(servings: Int, asWritten: Int, onServings: (Int) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
        Checkerboard(square = 5.dp)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("YIELD", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            // Reset sits left of the stepper so the − and + buttons never move under your thumb.
            if (servings != asWritten) TextButton(onClick = { onServings(asWritten) }) { Text("RESET") }
            Row(
                Modifier
                    .border(1.5.dp, MaterialTheme.colorScheme.outline)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val onChip = MaterialTheme.colorScheme.onPrimaryContainer
                IconButton(onClick = { onServings(servings - 1) }, enabled = servings > 1) {
                    androidx.compose.material3.Icon(
                        org.jetbrains.compose.resources.painterResource(Res.drawable.remove), "Smaller batch",
                        tint = onChip.copy(alpha = if (servings > 1) 1f else 0.3f),
                    )
                }
                Text(
                    "$servings",
                    style = MaterialTheme.typography.titleLarge,
                    color = onChip,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 32.dp),
                )
                IconButton(onClick = { onServings(servings + 1) }) {
                    androidx.compose.material3.Icon(org.jetbrains.compose.resources.painterResource(Res.drawable.add), "Bigger batch", tint = onChip)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, modifier = modifier.padding(top = 16.dp, bottom = 4.dp))

/** "flour ··········· 1 ½ cups". Tap to check it off. */
@Composable
private fun IngredientRow(ingredient: Ingredient, checked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val amount = listOfNotNull(ingredient.amountText(), ingredient.unit).joinToString(" ")
    val dim = if (checked) 0.4f else 1f
    val strike = if (checked) TextDecoration.LineThrough else null
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { stateDescription = if (checked) "Checked" else "Not checked" }
            .then(modifier)
            .padding(vertical = 8.dp)
            .alpha(dim),
    ) {
        IngredientLine(ingredient.item, amount, textDecoration = strike)
    }
}

/** A numbered step with a colored marker. Tap to mark it done. */
@Composable
private fun StepRow(number: Int, text: String, done: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val accent = Kitchen.accents[(number - 1) % Kitchen.accents.size]
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { stateDescription = if (done) "Done" else "Not done" }
            .then(modifier)
            .padding(vertical = 10.dp)
            .alpha(if (done) 0.4f else 1f),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(30.dp).background(accent, CircleShape).border(1.5.dp, Kitchen.Ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (done) "✓" else "$number", style = MaterialTheme.typography.labelLarge, color = Kitchen.onAccent(accent))
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Picks one of the user's other boxes to copy into. */
@Composable
private fun CopyDialog(store: Store, fromBoxId: String, onCopy: (RecipeBox) -> Unit, onDismiss: () -> Unit) {
    val boxes by store.boxes().collectAsState(initial = null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Copy to…") },
        text = {
            Column {
                val list = boxes?.filter { it.id != fromBoxId }
                when {
                    list == null -> Text("Loading…")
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
