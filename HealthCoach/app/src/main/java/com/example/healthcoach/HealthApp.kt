package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.UserManager
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WorkoutSetBackfill
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.notify.Reminders
import com.example.healthcoach.sync.SyncManager
import com.example.healthcoach.widget.HealthWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * In-app language switch (English/German) for every Android version.
 * The choice lives in Tokens key 'app_lang' ("system" | "en" | "de", default "system").
 * It is applied by wrapping the base context in the Application and the Activity, so resources,
 * Compose strings and number formatting follow the chosen language right after the activity recreates.
 */
object AppLanguage {
    const val KEY = "app_lang"
    private val CHOICES = setOf("system", "en", "de")

    fun normalized(raw: String?): String = raw?.takeIf { it in CHOICES } ?: "system"

    /** Saved choice; falls back to "system" when nothing is stored or the store is not readable yet. */
    fun current(ctx: Context): String = normalized(
        runCatching { Tokens(ctx.applicationContext ?: ctx).str(KEY) }.getOrNull()
    )

    /** Persists the choice in Tokens so it also travels with encrypted backups. */
    fun save(ctx: Context, choice: String) {
        val v = normalized(choice)
        runCatching { Tokens(ctx.applicationContext ?: ctx).put(KEY, v) }
    }

    /** Locale for a choice, or null for "follow the phone language". */
    fun localeFor(choice: String): Locale? = when (choice) {
        "en" -> Locale.forLanguageTag("en")
        "de" -> Locale.forLanguageTag("de")
        else -> null
    }

    /** Wraps [base] so its resources and formatting use the chosen app language. */
    fun wrap(base: Context): Context {
        val locale = localeFor(current(base))
        if (locale == null) {
            // Back to the phone language (or the Android 13+ per-app language set in the system):
            // undo a default locale that was set earlier in this process.
            val system = runCatching { base.resources.configuration.locales[0] }.getOrNull()
            if (system != null) runCatching { Locale.setDefault(system) }
            return base
        }
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return runCatching { base.createConfigurationContext(config) }.getOrDefault(base)
    }
}

class HealthApp : Application(), WorkConfiguration.Provider {
    /**
     * On-demand WorkManager initialization. Normally androidx.startup initializes WorkManager before
     * Application.onCreate; instrumentation tests create the Application before content providers run,
     * so the schedule calls below would otherwise crash with "WorkManager is not initialized properly".
     */
    override val workManagerConfiguration: WorkConfiguration
        get() = WorkConfiguration.Builder().build()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(runCatching { AppLanguage.wrap(base) }.getOrDefault(base))
    }

    override fun onCreate() {
        super.onCreate()
        // Direct boot: before the first unlock, credential-encrypted storage (and therefore Tokens) is not
        // available. The schedules run again as soon as the UI process starts after unlocking.
        val unlocked = runCatching { getSystemService(UserManager::class.java)?.isUserUnlocked ?: true }.getOrDefault(true)
        if (unlocked) {
            runCatching { SyncManager.schedule(this) }   // 2-hourly Health Connect sync (only while connected)
            runCatching { HealthWidget.schedule(this) }  // hourly widget refresh
            runCatching { Reminders.reschedule(this) }   // re-arm exact reminder alarms (BootReceiver restores them after reboot)
            runCatching { ProactiveNotify.schedule(this) } // hourly local co-pilot suggestions (when autopilot is on)
            // The old periodic LiftOff folder watch is gone: files are imported only on the button in Settings.
            runCatching { WorkManager.getInstance(this).cancelUniqueWork("liftoff_watch") }
            // One-time backfill of structured workout sets from old text descriptions.
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { WorkoutSetBackfill.ensure(this@HealthApp) }
            }
        }
        // A rest timer that survived a process death is restored on app start (not only on the Training tab).
        runCatching { com.example.healthcoach.notify.RestTimer.restore(this) }
    }
}
