package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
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

/** Makes an invite code for [box] and offers to share it. */
@Composable
fun InviteDialog(api: RecipeBoxApi, box: RecipeBox, onDismiss: () -> Unit) {
    val invite = rememberLoadable(box.id) { api.createInvite(box.id) }
    val share = rememberShare()
    val code = invite.value?.code
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite people to ${box.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    code != null -> {
                        Text(code, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace)
                        Text("Anyone with this code can join for the next week. New people enter it when they create an account; people who already have one use “Join a box”.")
                    }
                    else -> Text(invite.error ?: "Making a code…")
                }
            }
        },
        confirmButton = {
            if (code != null && share != null) {
                TextButton(onClick = {
                    share("Join my recipe box “${box.name}” in Recipe Box with invite code $code")
                }) { Text("Share") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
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
                            TextButton(onClick = { remove(member.id) }) { Text("Remove") }
                        }) else null,
                    )
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = if (!isOwner) ({ TextButton(onClick = { remove(myId) }) { Text("Leave box") } }) else null,
    )
}
