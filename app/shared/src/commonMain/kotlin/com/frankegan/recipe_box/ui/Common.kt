package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.arrow_back
import recipe_box.app.shared.generated.resources.more_vert

/** Data a screen loads from the server. Call [reload] after changing it. */
class Loadable<T>(private val load: suspend () -> T) {
    var value by mutableStateOf<T?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    suspend fun reload() {
        error = null
        try {
            value = load()
        } catch (e: ApiException) {
            error = e.message
        }
    }
}

/** Loads when the screen appears, and again whenever [key] changes. */
@Composable
fun <T> rememberLoadable(key: Any?, load: suspend () -> T): Loadable<T> {
    val loadable = remember(key) { Loadable(load) }
    LaunchedEffect(loadable) { loadable.reload() }
    return loadable
}

/** Shows a spinner, an error with a retry button, or [content]. */
@Composable
fun <T> LoadedContent(loadable: Loadable<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val value = loadable.value
    val error = loadable.error
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    when {
        value != null -> content(value)
        error != null -> Column(
            modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(error, style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { scope.launch { loadable.reload() } }) { Text("Try again") }
        }
        else -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

/** Runs a server action, showing any error in the snackbar. */
fun CoroutineScope.attempt(snackbar: SnackbarHostState, action: suspend () -> Unit) = launch {
    try {
        action()
    } catch (e: ApiException) {
        snackbar.showSnackbar(e.message)
    }
}

@Composable
fun Icon(resource: DrawableResource, description: String?) =
    Icon(painterResource(resource), contentDescription = description)

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Res.drawable.arrow_back, "Back") }
}

/** One entry in a ⋮ menu. Destructive ones (delete, remove) are shown in red. */
class MenuItem(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** The ⋮ menu in a top bar. */
@Composable
fun OverflowMenu(vararg items: MenuItem) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Res.drawable.more_vert, "More") }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        items.forEach { item ->
            DropdownMenuItem(
                text = { Text(item.label, color = if (item.destructive) MaterialTheme.colorScheme.error else Color.Unspecified) },
                onClick = { open = false; item.onClick() },
            )
        }
    }
}

/** Asks for a single line of text, e.g. a box name. */
@Composable
fun TextDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    label: String? = null,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { KitchenTextField(text, { text = it }, singleLine = true, label = label?.let { { Text(it) } }) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Confirms something that can't be undone; the confirm button is red. */
@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Keeps text-heavy screens a comfortable reading width on big screens, centered. Phones are unaffected. */
fun Modifier.readableWidth(max: androidx.compose.ui.unit.Dp = 720.dp): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)
