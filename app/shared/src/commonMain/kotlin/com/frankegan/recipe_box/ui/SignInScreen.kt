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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.model.RegisterRequest
import com.frankegan.recipe_box.model.SessionResponse
import kotlinx.coroutines.launch

/** Sign in, or create an account with an invite. */
@Composable
fun SignInScreen(api: RecipeBoxApi, onSignedIn: (SessionResponse) -> Unit) {
    var joining by rememberSaveable { mutableStateOf(false) }
    var invite by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() = scope.launch {
        busy = true
        error = null
        try {
            onSignedIn(
                if (joining) api.register(RegisterRequest(invite.trim(), username, displayName, password))
                else api.login(username.trim(), password)
            )
        } catch (e: ApiException) {
            error = e.message
        }
        busy = false
    }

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
                KitchenTextField(invite, { invite = it }, field, label = { Text("Invite code") }, singleLine = true)
                KitchenTextField(displayName, { displayName = it }, field, label = { Text("Your name") }, singleLine = true)
            }
            KitchenTextField(username, { username = it }, field, label = { Text("Username") }, singleLine = true)
            KitchenTextField(
                password, { password = it }, field,
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                // Enter (or the keyboard's Go key) signs in.
                keyboardActions = KeyboardActions(onGo = { if (!busy && username.isNotBlank() && password.isNotEmpty()) submit() }),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { submit() },
                enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                modifier = field,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(if (joining) "Create account" else "Sign in")
            }
            TextButton(onClick = { joining = !joining; error = null }) {
                Text(if (joining) "I already have an account" else "I have an invite")
            }
        }
    }
}
