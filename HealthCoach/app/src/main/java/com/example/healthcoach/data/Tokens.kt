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
    // Creating EncryptedSharedPreferences opens the Android Keystore; keep one store per app process
    // instead of repeating that on every Tokens(ctx) call (107 call sites).
    private val sp: SharedPreferences = prefsFor(ctx.applicationContext ?: ctx)

    companion object {
        private val cache = java.util.WeakHashMap<Context, SharedPreferences>()

        @Synchronized
        private fun prefsFor(app: Context): SharedPreferences = cache[app] ?: create(app).also { cache[app] = it }

        private fun create(ctx: Context): SharedPreferences = try {
            EncryptedSharedPreferences.create(
                ctx, "secure_prefs",
                MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            ctx.getSharedPreferences("secure_prefs_fallback", Context.MODE_PRIVATE)
        }

        /** Forgets cached stores (tests that swap the app context or clear the preference files). */
        @Synchronized
        fun clearCache() { cache.clear() }
    }

    // SharedPreferences throws ClassCastException when a key holds another type; treat that as "not set".
    fun str(k: String): String? = try { sp.getString(k, null) } catch (e: ClassCastException) { null }
    fun long(k: String): Long = try { sp.getLong(k, 0L) } catch (e: ClassCastException) { 0L }
    /** True if [k] is stored with any type (getString returns null for Long values in EncryptedSharedPreferences). */
    fun has(k: String): Boolean = sp.contains(k)
    fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun put(k: String, v: Long) = sp.edit().putLong(k, v).apply()
    /** Deletes one stored key (used when an undone AI action restores "not set"). */
    fun remove(k: String) { sp.edit().remove(k).apply() }
    /** Removes every stored setting (used by "delete all data"); synchronous so a crash cannot keep old keys. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun clear() { sp.edit().clear().commit() }
}
