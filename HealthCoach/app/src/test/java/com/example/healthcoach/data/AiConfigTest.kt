package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AiConfigTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun defaultsComeFromBuildConfig() {
        val a = AiConfig.read(ctx)
        assertEquals(BuildConfig.AI_API_KEY, a.apiKey)
        assertEquals(BuildConfig.AI_BASE_URL, a.baseUrl)
        assertEquals(BuildConfig.AI_MODEL, a.model)
        assertFalse(a.isCustom)
    }

    @Test
    fun saveAndReadCustomSettings() {
        AiConfig.save(ctx, "  sk-test-123  ", "https://api.example.com/v1", "test-model")
        val a = AiConfig.read(ctx)
        assertEquals("sk-test-123", a.apiKey)
        assertEquals("https://api.example.com/v1", a.baseUrl)
        assertEquals("test-model", a.model)
        assertTrue(a.hasKey)
        assertTrue(a.isCustom)
        assertEquals("sk-test-123", Tokens(ctx).str("ai_key"))
    }

    @Test
    fun blankValuesFallBackToBuildDefaultsAndResetClearsAll() {
        AiConfig.save(ctx, "sk-test-123", "https://api.example.com/v1", "test-model")
        AiConfig.save(ctx, "  ", "", "  ")
        val after = AiConfig.read(ctx)
        assertEquals(BuildConfig.AI_API_KEY, after.apiKey)
        assertEquals(BuildConfig.AI_BASE_URL, after.baseUrl)
        assertEquals(BuildConfig.AI_MODEL, after.model)

        AiConfig.save(ctx, "sk-test-123", "https://api.example.com/v1", "test-model")
        AiConfig.reset(ctx)
        val reset = AiConfig.read(ctx)
        assertEquals(BuildConfig.AI_API_KEY, reset.apiKey)
        assertEquals(BuildConfig.AI_BASE_URL, reset.baseUrl)
        assertEquals(BuildConfig.AI_MODEL, reset.model)
        assertFalse(reset.isCustom)
    }

    @Test
    fun aiKeyIsNeverWrittenToBackup() = runBlocking {
        AiConfig.save(ctx, "sk-super-secret-key", "https://api.example.com/v1", "test-model")
        val file = File(ctx.cacheDir, "backup-no-ai.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        val text = file.readText()
        assertFalse(text.contains("sk-super-secret-key"))
        assertFalse(text.contains("ai_key"))
        assertFalse(text.contains("api.example.com/v1"))
    }
}
