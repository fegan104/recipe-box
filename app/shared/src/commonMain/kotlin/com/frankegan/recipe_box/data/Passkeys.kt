package com.frankegan.recipe_box.data

/**
 * The device's passkey prompts: Credential Manager on Android, `navigator.credentials` on
 * the web. Both take the server's WebAuthn options JSON and return the device's answer as
 * JSON, passed through untouched. They throw [PasskeyCancelled] if the person backs out,
 * or [ApiException] with a message to show.
 */
interface Passkeys {
    /** Makes a new passkey. */
    suspend fun create(optionsJson: String): String

    /** Signs in with a passkey already saved on the device (or a nearby phone). */
    suspend fun get(optionsJson: String): String
}

/** The person closed the passkey prompt; nothing to report. */
class PasskeyCancelled : Exception("Cancelled")
