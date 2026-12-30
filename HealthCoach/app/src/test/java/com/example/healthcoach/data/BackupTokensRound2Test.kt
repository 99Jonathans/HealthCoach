package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Round 2: backups carry the new settings, never device secrets, and keep device keys on replace-restore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BackupTokensRound2Test {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        AutoBackup.folder(ctx).listFiles()?.forEach { it.delete() }
    }

    @Test
    fun newSettingsRoundTripAndDeviceSecretsStayOutOfTheBackup() = runBlocking {
        val t = Tokens(ctx)
        t.put("routine_order", "3,1")
        t.put("routine_schedule", "3:1,4;1:2")
        t.put("sleep_times", "23:00|07:00")
        t.put("plate_bar_kg", "20")
        t.put("plate_plates_kg", "25,20,15")
        t.put("hc_backfill_types", "steps,sleep")
        t.put("exercise_notes", "[{\"e\":\"squat\",\"n\":\"depth\"}]")
        t.put("routine_supersets", "{\"3\":[[\"Squat\",\"Rdl\"]]}")
        t.put("hc_body_types", "weight,fat")
        t.put("hc_source_synced", "steps")
        t.put("hc_exported_body", "1700000000000")
        t.put("update_history", "[]")
        t.put("app_lock_delay", 60_000L)
        t.put("hc_auto_export_workouts", 1L)
        t.put("hc_export_body", 1L)
        t.put("liftoff_auto", 0L)
        // Device-local secrets/settings that must never be written to a backup file.
        t.put("ai_key", "sk-secret-value")
        t.put("backup_pw", "pw-secret")
        t.put("auto_backup_key", "device-key-secret")
        t.put("app_lock", 1L)
        t.put("hc_export", 1L)

        val file = File(ctx.cacheDir, "tokens-round2.json").apply { delete() }
        Backup.exportJson(ctx, Uri.fromFile(file))
        val text = file.readText()
        val settings = Json.parseToJsonElement(text).jsonObject["settings"]!!.jsonObject
        fun s(k: String) = settings[k]?.jsonPrimitive?.contentOrNull
        fun l(k: String) = settings[k]?.jsonPrimitive?.longOrNull
        assertEquals("3,1", s("routine_order"))
        assertEquals("3:1,4;1:2", s("routine_schedule"))
        assertEquals("23:00|07:00", s("sleep_times"))
        assertEquals("20", s("plate_bar_kg"))
        assertEquals("25,20,15", s("plate_plates_kg"))
        assertEquals("[{\"e\":\"squat\",\"n\":\"depth\"}]", s("exercise_notes"))
        assertEquals("{\"3\":[[\"Squat\",\"Rdl\"]]}", s("routine_supersets"))
        assertEquals(0L, l("liftoff_auto"))
        assertFalse(text.contains("sk-secret-value"))
        assertFalse(text.contains("pw-secret"))
        assertFalse(text.contains("device-key-secret"))
        for (absent in listOf(
            "ai_key", "backup_pw", "auto_backup_key", "app_lock", "hc_export", "hc_backfill_types",
            "hc_body_types", "hc_source_synced", "hc_exported_body", "update_history",
            "app_lock_delay", "hc_auto_export_workouts", "hc_export_body"
        )) {
            assertFalse("device key $absent leaked", settings.containsKey(absent))
        }

        // Change the settings, then replace-restore: backup values win, device-only keys survive.
        t.put("routine_order", "")
        t.put("routine_schedule", "")
        t.put("sleep_times", "")
        t.put("plate_bar_kg", "15")
        t.put("plate_plates_kg", "")
        t.put("liftoff_auto", 1L)
        // Device-local values change on this phone; a replace-restore must keep them, not the backup's.
        t.put("app_lock_delay", 120_000L)
        t.put("hc_auto_export_workouts", 0L)
        t.put("hc_export_body", 0L)
        t.put("hc_backfill_types", "steps")
        t.put("exercise_notes", "")
        t.put("routine_supersets", "")
        t.put("hc_body_types", "weight")
        t.put("hc_source_synced", "sleep")
        t.put("hc_exported_body", "42")
        t.put("update_history", "[{\"versionName\":\"1.5\"}]")
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true)

        val r = Tokens(ctx)
        assertEquals("3,1", r.str("routine_order"))
        assertEquals("3:1,4;1:2", r.str("routine_schedule"))
        assertEquals("23:00|07:00", r.str("sleep_times"))
        assertEquals("20", r.str("plate_bar_kg"))
        assertEquals("25,20,15", r.str("plate_plates_kg"))
        assertEquals(0L, r.long("liftoff_auto"))
        assertEquals(120_000L, r.long("app_lock_delay"))
        assertEquals(0L, r.long("hc_auto_export_workouts"))
        assertEquals(0L, r.long("hc_export_body"))
        assertEquals("steps", r.str("hc_backfill_types"))
        assertEquals("[{\"e\":\"squat\",\"n\":\"depth\"}]", r.str("exercise_notes"))
        assertEquals("{\"3\":[[\"Squat\",\"Rdl\"]]}", r.str("routine_supersets"))
        assertEquals("weight", r.str("hc_body_types"))
        assertEquals("sleep", r.str("hc_source_synced"))
        assertEquals("42", r.str("hc_exported_body"))
        assertEquals("[{\"versionName\":\"1.5\"}]", r.str("update_history"))
        assertEquals("sk-secret-value", r.str("ai_key"))
        assertEquals("pw-secret", r.str("backup_pw"))
        assertEquals("device-key-secret", r.str("auto_backup_key"))
        assertEquals(1L, r.long("app_lock"))
        assertEquals(1L, r.long("hc_export"))
    }
}
