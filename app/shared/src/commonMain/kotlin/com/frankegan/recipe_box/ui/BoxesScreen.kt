package com.frankegan.recipe_box.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.User
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxesScreen(api: RecipeBoxApi, user: User, onOpen: (RecipeBox) -> Unit, onSignOut: () -> Unit) {
    val boxes = rememberLoadable(Unit) { api.boxes() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var creating by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recipe boxes") },
                actions = { OverflowMenu("Join a box" to { joining = true }, "Sign out ${user.displayName}" to onSignOut) },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                modifier = Modifier.flatOutline(),
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                onClick = { creating = true },
                icon = { Icon(Res.drawable.add, null) },
                text = { Text("New box") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LoadedContent(boxes, Modifier.padding(padding)) { list ->
            LazyColumn(contentPadding = padding) {
                items(list, key = { it.id }) { box ->
                    ListItem(
                        headlineContent = { Text(box.name) },
                        supportingContent = if (box.ownerId != user.id) ({ Text("Shared with you") }) else null,
                        modifier = Modifier.clickable { onOpen(box) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (joining) {
        TextDialog(
            title = "Join a box",
            label = "Invite code",
            initial = "",
            confirm = "Join",
            onConfirm = { code ->
                joining = false
                scope.attempt(snackbar) { onOpen(api.join(code)) }
            },
            onDismiss = { joining = false },
        )
    }
    if (creating) {
        TextDialog(
            title = "New recipe box",
            initial = "",
            confirm = "Create",
            onConfirm = { name ->
                creating = false
                scope.attempt(snackbar) { onOpen(api.createBox(name)) }
            },
            onDismiss = { creating = false },
        )
    }
}
