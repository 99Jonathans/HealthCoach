package com.example.healthcoach.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Thrown when a backup file is encrypted and no password was supplied by the user or stored on the phone. */
class BackupPasswordRequired : Exception()

/** Thrown when the entered backup password does not decrypt the file (the UI asks for the password again). */
class BackupWrongPassword : Exception()

/**
 * Optional password encryption for backups: PBKDF2-HMAC-SHA256 (120k iterations) + AES-256-GCM.
 * The result is a small JSON envelope:
 * {"app":"HealthCoachVault","v":1,"kdf":"pbkdf2-sha256","iter":120000,"salt":"...","iv":"...","data":"..."}
 */
object BackupCrypto {
    const val ITERATIONS = 120_000
    private const val APP = "HealthCoachVault"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** True when [text] is an encrypted envelope produced by [encrypt]. */
    fun isEncrypted(text: String): Boolean = runCatching {
        val o = Json.parseToJsonElement(text.trim()).jsonObject
        o["app"]?.jsonPrimitive?.contentOrNull == APP && o["data"]?.jsonPrimitive?.contentOrNull != null &&
            o["salt"]?.jsonPrimitive?.contentOrNull != null && o["iv"]?.jsonPrimitive?.contentOrNull != null
    }.getOrDefault(false)

    fun encrypt(plain: String, password: String, iterations: Int = ITERATIONS): String {
        require(password.isNotBlank()) { "Empty backup password" }
        val rnd = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rnd.nextBytes(it) }
        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return buildJsonObject {
            put("app", APP)
            put("v", 1)
            put("kdf", "pbkdf2-sha256")
            put("iter", iterations)
            put("salt", enc(salt))
            put("iv", enc(iv))
            put("data", enc(encrypted))
        }.toString()
    }

    /** Decrypts an envelope. Throws IllegalArgumentException (message [WRONG_PASSWORD]) on a wrong password. */
    fun decrypt(envelopeText: String, password: String): String {
        val o: JsonObject = runCatching { Json.parseToJsonElement(envelopeText.trim()).jsonObject }.getOrNull()
            ?: throw IllegalArgumentException(WRONG_PASSWORD)
        if (!isEncrypted(envelopeText)) throw IllegalArgumentException(WRONG_PASSWORD)
        val iterations = (o["iter"]?.jsonPrimitive?.intOrNull ?: ITERATIONS).coerceIn(1_000, 2_000_000)
        return try {
            val salt = dec(o["salt"]?.jsonPrimitive?.contentOrNull ?: "")
            val iv = dec(o["iv"]?.jsonPrimitive?.contentOrNull ?: "")
            val data = dec(o["data"]?.jsonPrimitive?.contentOrNull ?: "")
            val key = deriveKey(password, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: Exception) {
            throw IllegalArgumentException(WRONG_PASSWORD)
        }
    }

    const val WRONG_PASSWORD = "wrong_password"

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun enc(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun dec(s: String): ByteArray = Base64.getDecoder().decode(s)
}
