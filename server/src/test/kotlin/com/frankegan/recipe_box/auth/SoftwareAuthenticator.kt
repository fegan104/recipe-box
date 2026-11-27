package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.config.SignInConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * A pretend phone for tests: makes real passkeys (P-256 keys, "none" attestation) and signs
 * with them, answering the same WebAuthn JSON a browser or Android would. [origin] is where
 * it claims the prompt came from.
 */
class SoftwareAuthenticator(private val origin: String = SignInConfig().publicUrl) {
    private class Passkey(val id: ByteArray, val keys: KeyPair, val userHandle: String, var signCount: Int = 0)

    private val passkeys = mutableListOf<Passkey>()

    /** Answers a registration prompt with a new passkey, as `navigator.credentials.create` would. */
    fun create(optionsJson: String): String {
        val options = Json.parseToJsonElement(optionsJson).jsonObject
        val rpId = options.obj("rp").string("id")
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val passkey = Passkey(randomBytes(16), keys, userHandle = options.obj("user").string("id"))
        passkeys += passkey

        val clientData = clientData("webauthn.create", options.string("challenge"))
        val authData = ByteArrayOutputStream().apply {
            write(sha256(rpId.toByteArray()))
            write(FLAG_UP or FLAG_UV or FLAG_AT)
            write(byteArrayOf(0, 0, 0, 0)) // sign count
            write(ByteArray(16)) // AAGUID: none
            write(byteArrayOf(0, passkey.id.size.toByte()))
            write(passkey.id)
            write(coseKey(keys.public as ECPublicKey))
        }.toByteArray()
        val attestation = Cbor().map(3)
            .text("fmt").text("none")
            .text("attStmt").map(0)
            .text("authData").bytes(authData)
            .toByteArray()

        return credential(passkey.id) {
            put("clientDataJSON", b64(clientData))
            put("attestationObject", b64(attestation))
        }
    }

    /** Answers a sign-in prompt with the first passkey this authenticator has for the site. */
    fun get(optionsJson: String): String {
        val options = Json.parseToJsonElement(optionsJson).jsonObject
        val rpId = options.string("rpId")
        val passkey = passkeys.first()
        passkey.signCount++

        val clientData = clientData("webauthn.get", options.string("challenge"))
        val authData = ByteArrayOutputStream().apply {
            write(sha256(rpId.toByteArray()))
            write(FLAG_UP or FLAG_UV)
            write(BigInteger.valueOf(passkey.signCount.toLong()).toByteArray().let { ByteArray(4 - it.size) + it })
        }.toByteArray()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(passkey.keys.private)
            update(authData + sha256(clientData))
            sign()
        }
        return credential(passkey.id) {
            put("clientDataJSON", b64(clientData))
            put("authenticatorData", b64(authData))
            put("signature", b64(signature))
            put("userHandle", passkey.userHandle)
        }
    }

    private fun clientData(type: String, challenge: String): ByteArray =
        buildJsonObject {
            put("type", type)
            put("challenge", challenge)
            put("origin", origin)
        }.toString().toByteArray()

    private fun credential(id: ByteArray, response: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String =
        buildJsonObject {
            put("type", "public-key")
            put("id", b64(id))
            put("rawId", b64(id))
            putJsonObject("response", response)
            putJsonObject("clientExtensionResults") {}
        }.toString()

    /** An EC2 P-256 public key in COSE form: {1: 2, 3: -7, -1: 1, -2: x, -3: y}. */
    private fun coseKey(key: ECPublicKey): ByteArray =
        Cbor().map(5)
            .int(1).int(2)
            .int(3).int(-7)
            .int(-1).int(1)
            .int(-2).bytes(unsigned32(key.w.affineX))
            .int(-3).bytes(unsigned32(key.w.affineY))
            .toByteArray()

    /** Just enough CBOR for small maps, ints, text and byte strings. */
    private class Cbor {
        private val out = ByteArrayOutputStream()
        private fun head(major: Int, length: Int) {
            when {
                length < 24 -> out.write((major shl 5) or length)
                length < 256 -> { out.write((major shl 5) or 24); out.write(length) }
                else -> { out.write((major shl 5) or 25); out.write(length shr 8); out.write(length and 0xff) }
            }
        }
        fun map(size: Int) = apply { head(5, size) }
        fun int(value: Int) = apply { if (value >= 0) head(0, value) else head(1, -1 - value) }
        fun text(value: String) = apply { value.toByteArray().let { head(3, it.size); out.write(it) } }
        fun bytes(value: ByteArray) = apply { head(2, value.size); out.write(value) }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private companion object {
        const val FLAG_UP = 0x01
        const val FLAG_UV = 0x04
        const val FLAG_AT = 0x40

        fun JsonObject.obj(key: String) = getValue(key).jsonObject
        fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
        fun randomBytes(size: Int) = ByteArray(size).also(java.security.SecureRandom()::nextBytes)
        fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        fun unsigned32(value: BigInteger): ByteArray =
            value.toByteArray().takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }
    }
}
