package com.example.healthcoach.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Encrypted key-value store for OAuth tokens and small settings. */
class Tokens(ctx: Context) {
    private val sp = EncryptedSharedPreferences.create(
        ctx, "secure_prefs",
        MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    fun str(k: String): String? = sp.getString(k, null)
    fun long(k: String): Long = sp.getLong(k, 0L)
    fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun put(k: String, v: Long) = sp.edit().putLong(k, v).apply()
}
