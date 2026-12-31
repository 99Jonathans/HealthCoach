package com.example.healthcoach.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.ProactiveSuggestion
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.autopilotMode
import com.example.healthcoach.data.buildProactiveSuggestions
import com.example.healthcoach.data.sleepGoalMinutes
import com.example.healthcoach.data.waterGoalMl
import com.example.healthcoach.readTargets
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Background proactive co-pilot: an hourly WorkManager job evaluates the same local suggestions as the
 * Today tab and posts one notification per hour for a suggestion that was not shown yet today.
 * Each suggestion type is shown at most once per day; nothing is sent when autopilot is off or the
 * notification permission is missing. No network/API call and no data writes happen here.
 */
object ProactiveNotify {
    const val WORK = "proactive_suggestions"
    const val CHANNEL = "proactive"
    const val KEY = "proactive_notified"
    const val ACTION_LOG_WATER = "com.example.healthcoach.PROACTIVE_LOG_WATER"
    const val EXTRA_ML = "ml"
    private val ORDER = listOf("readiness", "water", "gap", "sleep", "weekly", "stall")

    /** Test seams: notification delivery, permission check, channel check and clock. */
    internal var deliver: (Context, ProactiveSuggestion) -> Unit = { c, s -> show(c, s) }
    internal var permissionCheck: (Context) -> Boolean = { canNotify(it) }
    internal var deliverCheck: (Context) -> Boolean = { canDeliver(it) }
    internal var now: () -> LocalDateTime = { LocalDateTime.now() }
    internal fun resetHooks() {
        deliver = { c, s -> show(c, s) }
        permissionCheck = { canNotify(it) }
        deliverCheck = { canDeliver(it) }
        now = { LocalDateTime.now() }
    }

    fun schedule(ctx: Context) {
        val wm = runCatching { WorkManager.getInstance(ctx) }.getOrNull() ?: return
        if (Tokens(ctx).autopilotMode() <= 0) {
            wm.cancelUniqueWork(WORK)
            return
        }
        // No wakeups while the battery is low; all suggestions are local and can wait.
        val req = PeriodicWorkRequestBuilder<ProactiveWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancel(ctx: Context) {
        runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(WORK) }
    }

    private fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** True when notifications are enabled and the proactive channel is not blocked by the user. */
    private fun canDeliver(ctx: Context): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.areNotificationsEnabled()) return false
        val channel = nm.getNotificationChannel(CHANNEL)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Builds today's local suggestions from Room and the user's settings (pure local heuristics). */
    internal suspend fun buildSuggestions(ctx: Context, at: LocalDateTime): List<ProactiveSuggestion> {
        val t = Tokens(ctx)
        val mode = t.autopilotMode()
        if (mode <= 0) return emptyList()
        val dao = AppDb.get(ctx).dao()
        val today = at.toLocalDate()
        val daily = dao.dailySince(today.minusDays(30).toString())
        // 30 days so the stall check has the same window as the Training tab; readiness uses planned routines.
        val workouts = dao.workoutsSince(today.minusDays(30).toString())
        val setsByWorkout = runCatching { dao.allSets().groupBy { it.workoutId } }.getOrDefault(emptyMap())
        val foodToday = dao.foodOnList(today.toString())
        val waterToday = dao.waterTotalNow(today.toString())
        val targets = t.readTargets()
        // Planned routines come from the weekly plan, not from already completed workouts.
        val plannedToday = runCatching {
            com.example.healthcoach.data.RoutinePlanner.plannedForToday(t, dao.allRoutines(), today).map { it.name }
        }.getOrDefault(emptyList())
        return buildProactiveSuggestions(
            ctx, daily, workouts, foodToday, waterToday, waterGoalMl(ctx), targets,
            at.hour, today, sleepGoalMinutes(ctx).toLong(), mode, plannedToday = plannedToday,
            setsByWorkout = setsByWorkout
        )
    }

    /** Suggestion ids already notified on [day]. Stored as "yyyy-MM-dd|id1,id2". */
    internal fun notifiedIds(tokens: Tokens, day: LocalDate): Set<String> {
        val raw = tokens.str(KEY).orEmpty()
        val prefix = "$day|"
        if (!raw.startsWith(prefix)) return emptySet()
        return raw.removePrefix(prefix).split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun saveNotified(tokens: Tokens, day: LocalDate, ids: Set<String>) {
        tokens.put(KEY, "$day|" + ids.joinToString(","))
    }

    /**
     * Picks the first suggestion of the day that was not notified yet, shows one notification and records it.
     * Returns the shown suggestion, or null when nothing new should be sent.
     */
    internal suspend fun run(ctx: Context, at: LocalDateTime = now()): ProactiveSuggestion? {
        if (!permissionCheck(ctx)) return null
        // Proactive hints share pause, quiet hours and the daily cap with the regular reminders.
        val zoneNow = at.atZone(ZoneId.systemDefault())
        val tokens = Tokens(ctx)
        if (!ReminderControls.allowProactive(tokens, zoneNow)) return null
        // A blocked channel or disabled notifications must never be recorded as "sent".
        if (!deliverCheck(ctx)) return null
        val day = at.toLocalDate()
        val suggestions = buildSuggestions(ctx, at)
        if (suggestions.isEmpty()) return null
        val sent = notifiedIds(tokens, day).toMutableSet()
        val pick = suggestions.firstOrNull { it.id !in sent } ?: return null
        deliver(ctx, pick)
        sent += pick.id
        saveNotified(tokens, day, sent)
        ReminderControls.record(tokens, zoneNow)
        return pick
    }

    internal fun notificationId(id: String): Int = 90 + ORDER.indexOf(id).coerceAtLeast(0)

    private fun show(ctx: Context, s: ProactiveSuggestion) {
        if (!canNotify(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!canDeliver(ctx)) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.notify_channel_proactive), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            ctx, 310,
            Intent(ctx, MainActivity::class.java).putExtra("tab", 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(s.title)
            .setContentText(s.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(s.text))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (s.kind == "water" && s.waterMl > 0) {
            val action = PendingIntent.getBroadcast(
                ctx, 311,
                Intent(ctx, ProactiveActionReceiver::class.java).setAction(ACTION_LOG_WATER).putExtra(EXTRA_ML, s.waterMl),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(0, ctx.getString(R.string.notify_log_water, s.waterMl), action)
        }
        nm.notify(notificationId(s.id), b.build())
    }
}

class ProactiveWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        ProactiveNotify.run(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (runAttemptCount < 2) Result.retry() else Result.success()
    }
}

/** One-tap water logging from a proactive hydration notification. */
class ProactiveActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ProactiveNotify.ACTION_LOG_WATER) return
        val c = context.applicationContext
        val ml = intent.getIntExtra(ProactiveNotify.EXTRA_ML, 0)
        if (ml !in 1..2000) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Repo.addWater(c, ml, LocalDate.now().toString())
                com.example.healthcoach.tile.WaterTileService.requestUpdate(c)
                c.getSystemService(NotificationManager::class.java)?.cancel(ProactiveNotify.notificationId("water"))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best effort: a failed notification action must never crash the app.
            } finally {
                pending.finish()
            }
        }
    }
}
