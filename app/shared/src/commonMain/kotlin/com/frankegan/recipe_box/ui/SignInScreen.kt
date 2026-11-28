package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.data.PasskeyCancelled
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import com.frankegan.recipe_box.model.SessionResponse
import kotlinx.coroutines.launch

/** Sign in with a passkey, or join with an invite code by making an account and its passkey. */
@Composable
fun SignInScreen(api: RecipeBoxApi, onSignedIn: (SessionResponse) -> Unit) {
    var joining by rememberSaveable { mutableStateOf(false) }
    var invite by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val passkeys = rememberPasskeys()

    fun attempt(action: suspend () -> SessionResponse) = scope.launch {
        busy = true
        error = null
        try {
            onSignedIn(action())
        } catch (_: PasskeyCancelled) {
            // They closed the prompt; leave things as they were.
        } catch (e: ApiException) {
            error = e.message
        }
        busy = false
    }

    val canJoin = !busy && invite.isNotBlank() && displayName.isNotBlank() && username.isNotBlank()
    fun join() = attempt { api.signUpWithPasskey(passkeys, PasskeySignUpRequest(invite.trim(), username, displayName)) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Checkerboard(Modifier.padding(top = 24.dp))
            Text("Recipe Box", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(vertical = 24.dp))
            val field = Modifier.widthIn(max = 480.dp).fillMaxWidth()

            if (joining) {
                KitchenTextField(
                    invite, { invite = it }, field,
                    label = { Text("Invite code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
                KitchenTextField(displayName, { displayName = it }, field, label = { Text("Your name") }, singleLine = true)
                KitchenTextField(
                    username, { username = it }, field,
                    label = { Text("Username") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (canJoin) join() }),
                )
                Text(
                    "Instead of a password, you'll make a passkey. Your phone or browser keeps it, " +
                        "and you sign in with your fingerprint, face or screen lock.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = field,
                )
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { if (joining) join() else attempt { api.signInWithPasskey(passkeys) } },
                enabled = if (joining) canJoin else !busy,
                modifier = field,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(if (joining) "Make a passkey" else "Sign in with a passkey")
            }
            TextButton(onClick = { joining = !joining; error = null }) {
                Text(if (joining) "I already have an account" else "I have an invite code")
            }
        }
    }
}
