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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.RecipeBoxApi
import com.frankegan.recipe_box.data.PasskeyCancelled
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import com.frankegan.recipe_box.model.SessionResponse
import kotlinx.coroutines.launch

/** The sign-in screen's steps. */
private enum class Step { Start, Code, NewAccount, Password }

/**
 * Sign in with a passkey, or type a code: an invite leads on to making an account (and
 * its passkey); the review code signs straight in. Password sign-in stays for accounts
 * that don't have a passkey yet.
 */
@Composable
fun SignInScreen(api: RecipeBoxApi, onSignedIn: (SessionResponse) -> Unit) {
    var step by rememberSaveable { mutableStateOf(Step.Start) }
    var code by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val passkeys = rememberPasskeys()

    fun go(to: Step) {
        step = to
        error = null
    }

    fun attempt(action: suspend () -> Unit) = scope.launch {
        busy = true
        error = null
        try {
            action()
        } catch (_: PasskeyCancelled) {
            // They closed the prompt; leave things as they were.
        } catch (e: ApiException) {
            error = e.message
        }
        busy = false
    }

    val canCreate = !busy && displayName.isNotBlank() && username.isNotBlank()
    fun createAccount() = attempt {
        onSignedIn(api.signUpWithPasskey(passkeys, PasskeySignUpRequest(code.trim(), username, displayName)))
    }
    fun checkCode() = attempt {
        val session = api.checkCode(code.trim()).session
        if (session != null) onSignedIn(session) else go(Step.NewAccount)
    }
    val canSignIn = !busy && username.isNotBlank() && password.isNotEmpty()
    fun signInWithPassword() = attempt { onSignedIn(api.login(username.trim(), password)) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Checkerboard(Modifier.padding(top = 24.dp))
            Text("Recipe Box", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(vertical = 24.dp))
            val field = Modifier.widthIn(max = 480.dp).fillMaxWidth()
            @Composable
            fun MainButton(text: String, enabled: Boolean, onClick: () -> Unit) =
                Button(onClick = onClick, enabled = enabled, modifier = field, shape = MaterialTheme.shapes.small) { Text(text) }

            when (step) {
                Step.Start -> {
                    MainButton("Sign in with a passkey", enabled = !busy) { attempt { onSignedIn(api.signInWithPasskey(passkeys)) } }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { go(Step.Code) }) { Text("I have an invite code") }
                    TextButton(onClick = { go(Step.Password) }) { Text("Sign in with a password") }
                }
                Step.Code -> {
                    KitchenTextField(
                        code, { code = it }, field,
                        label = { Text("Invite code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (!busy && code.isNotBlank()) checkCode() }),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    MainButton("Continue", enabled = !busy && code.isNotBlank()) { checkCode() }
                    TextButton(onClick = { go(Step.Start) }) { Text("Back") }
                }
                Step.NewAccount -> {
                    KitchenTextField(displayName, { displayName = it }, field, label = { Text("Your name") }, singleLine = true)
                    KitchenTextField(
                        username, { username = it }, field,
                        label = { Text("Username") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (canCreate) createAccount() }),
                    )
                    Text(
                        "Instead of a password, you'll make a passkey. Your phone or browser keeps it, " +
                            "and you sign in with your fingerprint, face or screen lock.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = field,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    MainButton("Make a passkey", enabled = canCreate) { createAccount() }
                    TextButton(onClick = { go(Step.Code) }) { Text("Back") }
                }
                Step.Password -> {
                    KitchenTextField(username, { username = it }, field, label = { Text("Username") }, singleLine = true)
                    KitchenTextField(
                        password, { password = it }, field,
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                        // Enter (or the keyboard's Go key) signs in.
                        keyboardActions = KeyboardActions(onGo = { if (canSignIn) signInWithPassword() }),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    MainButton("Sign in", enabled = canSignIn) { signInWithPassword() }
                    TextButton(onClick = { go(Step.Start) }) { Text("Back") }
                }
            }
        }
    }
}
