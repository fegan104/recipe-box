package com.frankegan.recipe_box.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import com.frankegan.recipe_box.data.PasskeyCancelled
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.User
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.add
import recipe_box.app.shared.generated.resources.search

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxesScreen(api: RecipeBoxApi, user: User, onOpen: (RecipeBox) -> Unit, onSearch: () -> Unit, onSignOut: () -> Unit) {
    val boxes = rememberLoadable(Unit) { api.boxes() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var creating by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    val passkeys = rememberPasskeys()
    var deletingAccount by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recipe boxes") },
                actions = {
                    IconButton(onClick = onSearch) { Icon(Res.drawable.search, "Search all boxes") }
                    OverflowMenu(
                        MenuItem("Join a box") { joining = true },
                        MenuItem("Invite someone to Recipe Box") { inviting = true },
                        MenuItem("Add a passkey") {
                            scope.attempt(snackbar) {
                                try {
                                    api.addPasskey(passkeys)
                                    snackbar.showSnackbar("Passkey added. You can sign in with it next time.")
                                } catch (_: PasskeyCancelled) {
                                }
                            }
                        },
                        MenuItem("Sign out ${user.displayName}") { onSignOut() },
                        MenuItem("Delete my account") { deletingAccount = true })
                },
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
            // Boxes sit on the counter like recipe tins, each in its own color.
            LazyVerticalGrid(
                modifier = Modifier.readableWidth(max = 1100.dp),
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(list, key = { it.id }) { box ->
                    RecipeTin(box, shared = box.ownerId != user.id, onClick = { onOpen(box) })
                }
            }
        }
    }

    if (inviting) InviteDialog(api, box = null, onDismiss = { inviting = false })
    if (deletingAccount) {
        ConfirmDialog(
            title = "Delete your account?",
            message = "This deletes your account, your passkeys, and any boxes only you use, with their recipes. " +
                "Boxes you share stay for the others; if you own one, it passes to whoever joined first. " +
                "It can't be undone.",
            confirm = "Delete account",
            onConfirm = {
                deletingAccount = false
                scope.attempt(snackbar) {
                    api.deleteAccount()
                    // Signing out afterwards just clears this device, since the session is already gone.
                    onSignOut()
                }
            },
            onDismiss = { deletingAccount = false },
        )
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

/** A box drawn as a recipe tin: a lid, the box's color with a terrazzo speckle, and its name. */
@Composable
private fun RecipeTin(box: RecipeBox, shared: Boolean, onClick: () -> Unit) {
    val accent = accentFor(box.id)
    // Ink in both modes: crisp on the light counter, a soft seam on the dark one.
    val edge = Kitchen.Ink
    Column(Modifier.aspectRatio(0.95f).clickable(onClick = onClick)) {
        // The lid: a little taller than a band and wider than the tin, so it sits on top.
        Row(
            Modifier.fillMaxWidth().height(34.dp).background(accent).border(1.5.dp, edge).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            if (shared) {
                Text(
                    "SHARED",
                    style = MaterialTheme.typography.labelSmall,
                    color = Kitchen.Counter,
                    modifier = Modifier.background(Kitchen.Ink).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        // The tin, tucked under the lid's overhang.
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 7.dp)
                .offset(y = (-1.5).dp)
                .background(accent)
                .border(1.5.dp, edge),
        ) {
            Terrazzo(Modifier.matchParentSize(), seed = box.id.hashCode(), base = accent)
            // The name on a paper label stuck to the tin, so it reads cleanly over the speckle.
            Text(
                box.name,
                style = MaterialTheme.typography.titleSmall,
                color = Kitchen.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(10.dp)
                    .fillMaxWidth()
                    .background(Kitchen.Label)
                    .border(1.5.dp, Kitchen.Ink)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}
