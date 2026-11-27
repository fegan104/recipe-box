package com.frankegan.recipe_box.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.frankegan.recipe_box.data.ApiException
import com.frankegan.recipe_box.data.PasskeyCancelled
import com.frankegan.recipe_box.data.Passkeys

@Composable
actual fun rememberPasskeys(): Passkeys {
    // The prompts are shown over an activity, which is what LocalContext is inside setContent.
    val context = LocalContext.current
    return remember(context) { AndroidPasskeys(context) }
}

/** Passkeys through Credential Manager, saved in Google Password Manager (or another provider the person picked). */
private class AndroidPasskeys(private val context: Context) : Passkeys {
    private val manager = CredentialManager.create(context)

    override suspend fun create(optionsJson: String): String = try {
        val response = manager.createCredential(context, CreatePublicKeyCredentialRequest(optionsJson))
        (response as CreatePublicKeyCredentialResponse).registrationResponseJson
    } catch (e: CreateCredentialCancellationException) {
        throw PasskeyCancelled()
    } catch (e: CreateCredentialException) {
        throw ApiException("Couldn't make a passkey: ${e.errorMessage ?: e.type}")
    }

    override suspend fun get(optionsJson: String): String = try {
        val response = manager.getCredential(context, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(optionsJson))))
        (response.credential as PublicKeyCredential).authenticationResponseJson
    } catch (e: GetCredentialCancellationException) {
        throw PasskeyCancelled()
    } catch (e: NoCredentialException) {
        throw ApiException("There's no Recipe Box passkey on this phone yet.")
    } catch (e: GetCredentialException) {
        throw ApiException("Couldn't sign in with a passkey: ${e.errorMessage ?: e.type}")
    }
}
