package com.example.healthcoach.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted key-value store for OAuth tokens and small settings.
 * Falls back to private SharedPreferences when the Android Keystore is unavailable
 * (for example in JVM unit tests with Robolectric).
 */
class Tokens(ctx: Context) {
    private val sp: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            ctx, "secure_prefs",
            MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        ctx.getSharedPreferences("secure_prefs_fallback", Context.MODE_PRIVATE)
    }

    fun str(k: String): String? = sp.getString(k, null)
    fun long(k: String): Long = sp.getLong(k, 0L)
    /** True if [k] is stored with any type (getString returns null for Long values in EncryptedSharedPreferences). */
    fun has(k: String): Boolean = sp.contains(k)
    fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun put(k: String, v: Long) = sp.edit().putLong(k, v).apply()
    /** Removes every stored setting (used by "delete all data"). */
    fun clear() { sp.edit().clear().apply() }
}
