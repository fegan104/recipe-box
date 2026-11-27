@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.PasskeyCancelled
import com.frankegan.recipe_box.data.Passkeys
import kotlinx.coroutines.await
import kotlin.js.Promise

// The browser turns the server's JSON into a prompt and the answer back into JSON
// (parse…FromJSON and toJSON). Results come back as "ok:<json>" or "error:<name>",
// which is simpler than passing JavaScript errors into Kotlin.

private fun browserCreate(options: String): Promise<JsString> = js(
    """navigator.credentials
        .create({ publicKey: PublicKeyCredential.parseCreationOptionsFromJSON(JSON.parse(options)) })
        .then(c => 'ok:' + JSON.stringify(c.toJSON()), e => 'error:' + e.name)"""
)

private fun browserGet(options: String): Promise<JsString> = js(
    """navigator.credentials
        .get({ publicKey: PublicKeyCredential.parseRequestOptionsFromJSON(JSON.parse(options)) })
        .then(c => 'ok:' + JSON.stringify(c.toJSON()), e => 'error:' + e.name)"""
)

private fun browserHasPasskeys(): Boolean = js(
    "typeof PublicKeyCredential !== 'undefined' && typeof PublicKeyCredential.parseCreationOptionsFromJSON === 'function'"
)

private object BrowserPasskeys : Passkeys {
    override suspend fun create(optionsJson: String) = answer { browserCreate(optionsJson) }
    override suspend fun get(optionsJson: String) = answer { browserGet(optionsJson) }

    private suspend fun answer(prompt: () -> Promise<JsString>): String {
        if (!browserHasPasskeys()) throw ApiException("This browser can't use passkeys. Try updating it.")
        val result = prompt().await<JsString>().toString()
        return when {
            result.startsWith("ok:") -> result.removePrefix("ok:")
            // Closing the prompt, or letting it time out.
            result == "error:NotAllowedError" || result == "error:AbortError" -> throw PasskeyCancelled()
            result == "error:InvalidStateError" -> throw ApiException("This device already has a passkey for this account.")
            else -> throw ApiException("The passkey didn't work (${result.removePrefix("error:")}).")
        }
    }
}

@Composable
actual fun rememberPasskeys(): Passkeys = BrowserPasskeys
