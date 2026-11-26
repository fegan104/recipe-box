package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.RecipeBox
import kotlinx.coroutines.launch

/**
 * Makes an invite code and offers to share it, like handing over a recipe card.
 * With a [box], the code also adds people to it; without one, it only creates an account.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteDialog(api: RecipeBoxApi, box: RecipeBox?, onDismiss: () -> Unit) {
    val invite = rememberLoadable(box?.id) { if (box != null) api.createInvite(box.id) else api.createAppInvite() }
    val share = rememberShare()
    val code = invite.value?.code
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("INVITE TO ${(box?.name ?: "Recipe Box").uppercase()}", style = MaterialTheme.typography.labelLarge)
            // The code on a little card with a checkerboard edge.
            Column(Modifier.fillMaxWidth().border(1.5.dp, MaterialTheme.colorScheme.outline)) {
                Checkerboard(square = 5.dp)
                Text(
                    code ?: invite.error ?: "Making a code…",
                    style = if (code != null) MaterialTheme.typography.displaySmall.copy(fontFamily = typewriter()) else MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 12.dp),
                )
            }
            Text(
                if (box != null) {
                    "Anyone with this code can join for the next week. New people enter it when they create an account; people who already have one use “Join a box”."
                } else {
                    "Anyone with this code can create an account for the next week. They'll start with an empty box of their own and won't see any of yours."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Done") }
                Spacer(Modifier.weight(1f))
                if (code != null && share != null) {
                    Button(
                        onClick = {
                            share(
                                if (box != null) "Join my recipe box “${box.name}” in Recipe Box with invite code $code"
                                else "Join me on Recipe Box! Create an account with invite code $code",
                            )
                        },
                        shape = MaterialTheme.shapes.small,
                    ) { Text("Share code") }
                }
            }
        }
    }
}

/** Who's in [box]. The owner can remove people; everyone else can leave. */
@Composable
fun MembersDialog(api: RecipeBoxApi, box: RecipeBox, myId: String, onLeft: () -> Unit, onDismiss: () -> Unit) {
    val members = rememberLoadable(box.id) { api.members(box.id) }
    val scope = rememberCoroutineScope()
    val isOwner = box.ownerId == myId

    fun remove(userId: String) = scope.launch {
        try {
            api.removeMember(box.id, userId)
            if (userId == myId) onLeft() else members.reload()
        } catch (_: ApiException) {
            members.reload()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("People in ${box.name}") },
        text = {
            Column {
                val list = members.value ?: return@Column Text(members.error ?: "Loading…")
                list.forEach { member ->
                    ListItem(
                        headlineContent = { Text(member.displayName) },
                        supportingContent = { Text(if (member.id == box.ownerId) "Owner" else "@${member.username}") },
                        trailingContent = if (isOwner && member.id != myId) ({
                            TextButton(onClick = { remove(member.id) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        }) else null,
                    )
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = if (!isOwner) ({ TextButton(onClick = { remove(myId) }) { Text("Leave box", color = MaterialTheme.colorScheme.error) } }) else null,
    )
}
