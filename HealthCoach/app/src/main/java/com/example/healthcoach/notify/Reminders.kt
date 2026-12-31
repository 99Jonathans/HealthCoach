package com.example.healthcoach.notify

import android.Manifest
import android.app.AlarmManager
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
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Suggestion
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.buildFoodOptions
import com.example.healthcoach.data.suggestFoods
import com.example.healthcoach.data.waterGoalMl
import com.example.healthcoach.readTargets
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Positive int setting (minutes / hours), [def] if unset. */
fun Tokens.intOr(key: String, def: Int): Int = long(key).takeIf { it > 0 }?.toInt() ?: def

/**
 * Reminders via exact AlarmManager alarms (setExactAndAllowWhileIdle; inexact fallback when the user has not
 * granted "Alarms & reminders"). Every alarm fires [ReminderAlarmReceiver], which calls [Reminders.fire] to show
 * the notification and schedule the next occurrence. Legacy WorkManager jobs are cancelled on [reschedule].
 * Keys in Tokens: rem_meals, rem_water, rem_evening, rem_planned, rem_workout, rem_sleep (0/1);
 * rem_m1, rem_m2, rem_ws, rem_we, rem_et, rem_pt, rem_wt, rem_st (minutes after midnight); rem_wi (hours);
 * rem_wd (weekday bit mask, Monday = bit 0).
 */
object Reminders {
    private const val CH = "reminders"
    const val ACTION_LOG_SNACK = "com.example.healthcoach.LOG_SNACK"
    const val ACTION_WATER_250 = "com.example.healthcoach.REMINDER_WATER_250"
    const val WATER_ACTION_ML = 250
    const val ACTION_SNOOZE_EVENING = "com.example.healthcoach.SNOOZE_EVENING"
    const val ACTION_SNOOZE = "com.example.healthcoach.REMINDER_SNOOZE"
    const val ACTION_SKIP_TODAY = "com.example.healthcoach.REMINDER_SKIP_TODAY"
    const val ACTION_ALARM = "com.example.healthcoach.REMINDER_ALARM"
    const val EXTRA_KIND = "kind"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_SNOOZE = "snooze"
    const val EVENING_ID = 78
    const val SNOOZE_MS = 10 * 60_000L
    const val EVENING_SNOOZE_MS = 30 * 60_000L
    val SLOTS = listOf("rem_m1", "rem_m2", "rem_water", "rem_evening", "rem_planned", "rem_workout", "rem_sleep")
    private val SLOT_KINDS = mapOf(
        "rem_m1" to "meal", "rem_m2" to "meal", "rem_water" to "water",
        "rem_evening" to "evening", "rem_planned" to "planned", "rem_workout" to "workout",
        "rem_sleep" to "sleep"
    )

    /** True when the user has switched this reminder slot on. */
    fun isEnabled(t: Tokens, slot: String): Boolean = when (slot) {
        "rem_m1", "rem_m2" -> t.long("rem_meals") == 1L
        "rem_water" -> t.long("rem_water") == 1L
        "rem_evening" -> t.long("rem_evening") == 1L
        "rem_planned" -> t.long("rem_planned") == 1L
        "rem_workout" -> t.long("rem_workout") == 1L
        "rem_sleep" -> t.long("rem_sleep") == 1L
        else -> false
    }

    /** Minutes after midnight of the regular time of [slot]. */
    private fun slotMinutes(t: Tokens, slot: String): Int = when (SLOT_KINDS[slot]) {
        "water" -> t.intOr("rem_ws", 540)
        "evening" -> t.intOr("rem_et", 1230)
        "planned" -> t.intOr("rem_pt", 1020)
        "workout" -> t.intOr("rem_wt", 1020)
        "sleep" -> t.intOr("rem_st", 1350)
        else -> t.intOr(slot, if (slot == "rem_m1") 720 else 1080)
    }.coerceIn(0, 1439)

    /** True when the user has skipped [slot] for today (stored device-local as yyyy-MM-dd). */
    fun isSkippedToday(t: Tokens, slot: String, now: ZonedDateTime = ZonedDateTime.now()): Boolean =
        t.str(skipKey(slot)) == now.toLocalDate().toString()

    /** Delay to the next regular occurrence of [slot] (water follows the fixed interval grid). */
    internal fun nextDelay(t: Tokens, slot: String, now: ZonedDateTime = ZonedDateTime.now()): Long {
        // A permanent skip survives every reschedule (app start, boot, switch toggle) until tomorrow.
        if (isSkippedToday(t, slot, now)) return tomorrowDelay(slotMinutes(t, slot), now)
        return when (SLOT_KINDS[slot]) {
            "water" -> nextWaterDelay(t, now)
            else -> delayTo(slotMinutes(t, slot), now)
        }
    }

    /**
     * True when the regular alarm of [slot] is registered with AlarmManager right now AND the stored
     * next fire time is not overdue. A pending intent alone can survive a fired alarm, so the stored
     * time detects a broken reminder chain.
     */
    fun isArmed(ctx: Context, slot: String): Boolean {
        val kind = SLOT_KINDS[slot] ?: return false
        val pi = PendingIntent.getBroadcast(
            ctx, regularCode(slot), alarmIntent(ctx, kind, slot, false),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return false
        val nextAt = Tokens(ctx).long(nextKey(slot))
        if (nextAt <= 0L) return false
        return nextAt >= System.currentTimeMillis() - OVERDUE_GRACE_MS
    }

    /**
     * Self-healing: re-arms every enabled slot whose alarm is missing (for example after the process died
     * between an alarm and the next schedule). Never touches disabled slots or pending snoozes.
     * Returns the number of re-armed slots.
     */
    fun ensureArmed(ctx: Context): Int {
        val t = Tokens(ctx)
        var fixed = 0
        for (slot in SLOTS) {
            val kind = SLOT_KINDS[slot] ?: continue
            if (!isEnabled(t, slot) || isArmed(ctx, slot)) continue
            schedule(ctx, slot, kind, nextDelay(t, slot))
            fixed++
        }
        return fixed
    }

    /** True when Android allows exact alarms (always true before Android 12). */
    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || (ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: false)

    private fun regularCode(slot: String) = 1000 + Math.floorMod(slot.hashCode(), 40000)
    private fun snoozeCode(slot: String) = regularCode(slot) + 40000
    /** Device-local deadline of a pending snooze (not exported in backups). */
    private fun snoozeKey(slot: String) = "rem_snooze_until_$slot"
    /** Device-local date (yyyy-MM-dd) on which [slot] was skipped with "skip today". */
    private fun skipKey(slot: String) = "rem_skip_$slot"
    /** Device-local epoch ms of the next regular fire time of [slot]. */
    private fun nextKey(slot: String) = "rem_next_$slot"
    private const val OVERDUE_GRACE_MS = 5 * 60_000L

    private fun alarmIntent(ctx: Context, kind: String, slot: String, snooze: Boolean): Intent =
        Intent(ctx, ReminderAlarmReceiver::class.java).setAction(ACTION_ALARM)
            .putExtra(EXTRA_KIND, kind).putExtra(EXTRA_SLOT, slot).putExtra(EXTRA_SNOOZE, snooze)

    private fun setAlarm(ctx: Context, code: Int, atMs: Long, intent: Intent) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at = maxOf(atMs, System.currentTimeMillis() + 100)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun cancelAlarm(ctx: Context, code: Int, intent: Intent) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, code, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        am.cancel(pi)
        pi.cancel()
    }

    /** Cancels all alarms (regular + snoozed) and legacy WorkManager jobs, then schedules from Tokens. */
    fun reschedule(ctx: Context) {
        runCatching { WorkManager.getInstance(ctx).let { wm -> SLOTS.forEach { wm.cancelUniqueWork(it) } } }
        val t = Tokens(ctx)
        SLOTS.forEach { slot ->
            val kind = SLOT_KINDS[slot] ?: return@forEach
            cancelAlarm(ctx, regularCode(slot), alarmIntent(ctx, kind, slot, false))
            cancelAlarm(ctx, snoozeCode(slot), alarmIntent(ctx, kind, slot, true))
        }
        var any = false
        val now = System.currentTimeMillis()
        SLOTS.forEach { slot ->
            val kind = SLOT_KINDS[slot] ?: return@forEach
            if (!isEnabled(t, slot)) {
                if (t.long(snoozeKey(slot)) != 0L) t.remove(snoozeKey(slot))
                t.remove(nextKey(slot))
                t.remove(skipKey(slot))
                return@forEach
            }
            any = true
            // Old skip markers are cleared on a new day; a skip for today stays active.
            val skipped = t.str(skipKey(slot))
            if (skipped != null && skipped != LocalDate.now().toString()) t.remove(skipKey(slot))
            schedule(ctx, slot, kind, nextDelay(t, slot))
            // Restore a pending snooze after reboot/app restart instead of silently dropping it.
            val until = t.long(snoozeKey(slot))
            if (until > now) {
                setAlarm(ctx, snoozeCode(slot), until, alarmIntent(ctx, kind, slot, true))
            } else if (until > 0L) {
                t.remove(snoozeKey(slot))
            }
        }
        ReminderHealth.sync(ctx, any)
    }

    /** Schedules the next regular occurrence of [slot] after [delayMs]. */
    fun schedule(ctx: Context, slot: String, kind: String, delayMs: Long) {
        cancelAlarm(ctx, regularCode(slot), alarmIntent(ctx, kind, slot, false))
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(100L)
        setAlarm(ctx, regularCode(slot), at, alarmIntent(ctx, kind, slot, false))
        Tokens(ctx).put(nextKey(slot), at)
    }

    /** Schedules a one-off snooze notification [delayMs] from now without touching the regular occurrence. */
    fun snooze(ctx: Context, slot: String, kind: String, delayMs: Long) {
        cancelAlarm(ctx, snoozeCode(slot), alarmIntent(ctx, kind, slot, true))
        val at = System.currentTimeMillis() + delayMs
        Tokens(ctx).put(snoozeKey(slot), at)
        setAlarm(ctx, snoozeCode(slot), at, alarmIntent(ctx, kind, slot, true))
    }

    /** Removes the snoozed alarm of [slot] (e.g. when the user logs the snack). */
    fun cancelSnooze(ctx: Context, slot: String, kind: String) {
        cancelAlarm(ctx, snoozeCode(slot), alarmIntent(ctx, kind, slot, true))
        Tokens(ctx).remove(snoozeKey(slot))
    }

    /** Pushes the regular alarm of [slot] to tomorrow (same time, water: window start) and drops a pending snooze. */
    fun skipToday(ctx: Context, slot: String, kind: String, t: Tokens = Tokens(ctx)) {
        cancelAlarm(ctx, snoozeCode(slot), alarmIntent(ctx, kind, slot, true))
        t.remove(snoozeKey(slot))
        // Remember the skip so a reschedule (app start, boot, settings change) never brings today back.
        t.put(skipKey(slot), LocalDate.now().toString())
        val minutes = slotMinutes(t, slot)
        schedule(ctx, slot, kind, tomorrowDelay(minutes))
    }

    /** Milliseconds until [minutes] after midnight tomorrow (local time), relative to [now]. */
    fun tomorrowDelay(minutes: Int, now: ZonedDateTime = ZonedDateTime.now()): Long {
        val at = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusMinutes(minutes.toLong())
        return Duration.between(now, at).toMillis().coerceAtLeast(1_000L)
    }

    /** Milliseconds until the next occurrence of [minutes] after midnight (tomorrow if it is within a minute or past). */
    fun delayTo(minutes: Int, now: ZonedDateTime = ZonedDateTime.now()): Long {
        var at = now.toLocalDate().atStartOfDay(now.zone).plusMinutes(minutes.toLong())
        if (!at.isAfter(now)) at = at.plusDays(1)
        return Duration.between(now, at).toMillis()
    }

    /** True if [minute] of day is inside the water window; windows after midnight (start > end) are supported. */
    fun inWaterWindow(minute: Int, start: Int, end: Int): Boolean =
        if (start <= end) minute in start..end else minute >= start || minute <= end

    /**
     * Delay to the next water reminder on a fixed grid (window start + n * interval).
     * Aligning to the grid keeps reminders stable when the app is reopened or rescheduled.
     */
    fun nextWaterDelay(t: Tokens, now: ZonedDateTime = ZonedDateTime.now()): Long {
        val day0 = now.toLocalDate().atStartOfDay(now.zone)
        val start = t.intOr("rem_ws", 540).coerceIn(0, 1439)
        val end = t.intOr("rem_we", 1260).coerceIn(0, 1439)
        val interval = t.intOr("rem_wi", 2).coerceIn(1, 12) * 60
        if (start == end) {
            var at = day0.plusMinutes(start.toLong())
            if (!at.isAfter(now)) at = at.plusDays(1)
            return Duration.between(now, at).toMillis()
        }
        val span = if (end > start) end - start else 24 * 60 - start + end
        val lastK = span / interval
        var next: ZonedDateTime? = null
        for (dayOffset in longArrayOf(-1L, 0L, 1L)) {
            for (k in 0..lastK) {
                val at = day0.plusDays(dayOffset).plusMinutes((start + k * interval).toLong())
                if (at.isAfter(now) && (next == null || at.isBefore(next))) next = at
            }
        }
        val at = next ?: day0.plusDays(1).plusMinutes(start.toLong())
        return Duration.between(now, at).toMillis()
    }

    /** Weekday bit for [dayOfWeek] (Monday = 1 .. Sunday = 7): bit 0 = Monday. */
    fun weekdayBit(dayOfWeek: Int): Int = 1 shl (dayOfWeek - 1)

    // One PendingIntent per tab: FLAG_UPDATE_CURRENT would overwrite the tab extra if all notifications shared one.
    private fun openIntent(ctx: Context, tab: Int, requestCode: Int = 200 + tab): PendingIntent =
        PendingIntent.getActivity(
            ctx, requestCode, Intent(ctx, MainActivity::class.java).putExtra("tab", tab)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun actionIntent(ctx: Context, action: String, requestCode: Int, kind: String = "", slot: String = ""): PendingIntent {
        val i = Intent(ctx, ReminderActionReceiver::class.java).setAction(action)
        if (kind.isNotEmpty()) i.putExtra(EXTRA_KIND, kind)
        if (slot.isNotEmpty()) i.putExtra(EXTRA_SLOT, slot)
        return PendingIntent.getBroadcast(ctx, requestCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun actionCode(action: String, slot: String) = Math.floorMod((action + slot).hashCode(), 50000) + 300

    /** Notification id per reminder type (also used to dismiss it from the action receiver). */
    fun notificationId(kind: String, slot: String): Int = when (kind) {
        "water" -> 77
        "evening" -> EVENING_ID
        "planned" -> 79
        "workout" -> 80
        "sleep" -> 81
        else -> slot.hashCode()
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH, ctx.getString(R.string.notify_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }

    /** True when the reminder channel still exists and was not blocked by the user. */
    private fun channelAllowed(ctx: Context): Boolean {
        ensureChannel(ctx)
        val ch = ctx.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CH) ?: return true
        return ch.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Posts a small local test notification; false when notifications or the channel are blocked. */
    fun sendTest(ctx: Context): Boolean {
        val c = ctx.applicationContext
        return show(c, 83, c.getString(R.string.r2h_reminder_test_title), c.getString(R.string.r2h_reminder_test_text), 0)
    }

    /** Next scheduled time of [slot] for previews in the UI, or null when the slot is disabled. */
    fun nextFireAt(t: Tokens, slot: String, now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        if (!isEnabled(t, slot)) return null
        val delay = runCatching { nextDelay(t, slot, now) }.getOrNull() ?: return null
        return now.plusNanos(delay * 1_000_000L)
    }

    /** Posts a reminder notification. Returns true only when it was actually delivered. */
    fun show(ctx: Context, id: Int, title: String, text: String, tab: Int = 1, kind: String = "", slot: String = "", waterMl: Int = 0): Boolean {
        if (!canNotify(ctx) || !channelAllowed(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        val b = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(title).setContentText(text).setContentIntent(openIntent(ctx, tab)).setAutoCancel(true)
        if (waterMl in 1..2000 && kind.isNotEmpty() && slot.isNotEmpty()) {
            b.addAction(
                0, ctx.getString(R.string.notify_log_water, waterMl),
                actionIntent(ctx, ACTION_WATER_250, actionCode(ACTION_WATER_250, slot), kind, slot)
            )
        }
        if (kind.isNotEmpty() && slot.isNotEmpty()) {
            b.addAction(0, ctx.getString(R.string.notify_snooze_10), actionIntent(ctx, ACTION_SNOOZE, actionCode(ACTION_SNOOZE, slot), kind, slot))
            b.addAction(0, ctx.getString(R.string.notify_skip_today), actionIntent(ctx, ACTION_SKIP_TODAY, actionCode(ACTION_SKIP_TODAY, slot), kind, slot))
        }
        return runCatching { nm.notify(id, b.build()); true }.getOrDefault(false)
    }

    /** Evening check notification with real actions: log the suggested snack in one tap, snooze 30 minutes, or skip today. */
    fun showEvening(ctx: Context, title: String, text: String, ideaLabel: String?): Boolean {
        if (!canNotify(ctx) || !channelAllowed(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        val b = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(title).setContentText(text).setContentIntent(openIntent(ctx, 1)).setAutoCancel(true)
            .addAction(0, ctx.getString(R.string.notify_evening_snooze), actionIntent(ctx, ACTION_SNOOZE_EVENING, 102))
            .addAction(
                0, ctx.getString(R.string.notify_skip_today),
                actionIntent(ctx, ACTION_SKIP_TODAY, actionCode(ACTION_SKIP_TODAY, "rem_evening"), "evening", "rem_evening")
            )
        if (ideaLabel != null) {
            val label = ctx.getString(R.string.notify_evening_log, ideaLabel)
            b.addAction(0, label, actionIntent(ctx, ACTION_LOG_SNACK, 101))
        }
        return runCatching { nm.notify(EVENING_ID, b.build()); true }.getOrDefault(false)
    }

    /**
     * Shows one reminder and (for regular alarms) schedules the next occurrence.
     * [snooze] alarms only repeat the notification; the regular next occurrence is already scheduled.
     */
    suspend fun fire(ctx: Context, kind: String, slot: String, snooze: Boolean = false) {
        val c = ctx.applicationContext
        val t = Tokens(c)
        val k = SLOT_KINDS[slot] ?: return
        if (!isEnabled(t, slot)) return
        if (snooze) t.remove(snoozeKey(slot))
        // A skipped day stays silent, but the reminder chain is still continued for tomorrow.
        if (!snooze && isSkippedToday(t, slot)) {
            runCatching { schedule(c, slot, k, nextDelay(t, slot)) }
            return
        }
        // Self-healing: arm the next regular occurrence BEFORE the notification work. An error while reading
        // data or showing the notification can then never stop the reminder chain until the app is opened.
        // Pause, quiet hours and the daily cap only suppress the notification, never the alarm chain.
        if (!snooze) runCatching { schedule(c, slot, k, nextDelay(t, slot)) }
        val now = ZonedDateTime.now()
        if (!ReminderControls.allow(t, k, now)) return
        runCatching {
            var shown = false
            when (k) {
                "meal" -> {
                    shown = show(c, notificationId(k, slot), c.getString(R.string.notify_meal_title), c.getString(R.string.notify_meal_text), 1, k, slot)
                }
                "water" -> {
                    val clock = LocalTime.now()
                    val m = clock.hour * 60 + clock.minute
                    val inWindow = inWaterWindow(m, t.intOr("rem_ws", 540).coerceIn(0, 1439), t.intOr("rem_we", 1260).coerceIn(0, 1439))
                    val ml = AppDb.get(c).dao().waterTotalNow(LocalDate.now().toString())
                    val goal = waterGoalMl(c)
                    if (inWindow && ml < goal) {
                        shown = show(
                            c, 77, c.getString(R.string.notify_water_title), c.getString(R.string.notify_water_text, ml, goal),
                            1, k, slot, waterMl = WATER_ACTION_ML
                        )
                    }
                }
                "evening" -> {
                    val today = LocalDate.now()
                    val dao = AppDb.get(c).dao()
                    val history = dao.foodSince(today.minusDays(29).toString())
                    val todayFood = history.filter { it.date == today.toString() && !it.planned }
                    val kcal = todayFood.sumOf { it.kcal }
                    val protein = todayFood.sumOf { it.protein }
                    val targets = t.readTargets()
                    val targetKcal = targets.kcal.takeIf { it > 0 }
                    val targetP = targets.protein
                    val idea = if (targetKcal != null && targetKcal - kcal > 0) eveningSuggestion(c) else null
                    val ideaLabel = idea?.let { if (it.grams > 0) "${it.name} (${it.grams} g)" else it.name }
                    val text = if (targetKcal != null) {
                        val remKcal = targetKcal - kcal
                        val remProtein = (targetP - protein).coerceAtLeast(0.0)
                        if (remKcal > 0) {
                            // The notification strings use whole numbers (%d); round only for the shown text.
                            if (idea != null) c.getString(R.string.notify_evening_text, remKcal.roundToInt(), remProtein.roundToInt(), ideaLabel.orEmpty())
                            else c.getString(R.string.notify_evening_no_idea, remKcal.roundToInt(), remProtein.roundToInt())
                        } else c.getString(R.string.notify_evening_over, (-remKcal).roundToInt())
                    } else c.getString(R.string.notify_evening_no_target, kcal.roundToInt(), protein.roundToInt())
                    shown = showEvening(c, c.getString(R.string.notify_evening_title), text, ideaLabel)
                }
                "planned" -> {
                    val today = LocalDate.now().toString()
                    val planned = AppDb.get(c).dao().foodOnList(today).filter { it.planned }
                    if (planned.isNotEmpty()) {
                        shown = show(
                            c, 79, c.getString(R.string.notify_planned_title),
                            c.getString(R.string.notify_planned_text, "%,d".format(planned.sumOf { it.kcal }.roundToInt()), planned.size), 1, k, slot
                        )
                    }
                }
                "workout" -> {
                    val mask = if (!t.has("rem_wd")) 0x1F else t.long("rem_wd").toInt()
                    val today = LocalDate.now()
                    val bit = weekdayBit(today.dayOfWeek.value)
                    // No training nudge when a workout is already logged for today.
                    val doneToday = runCatching {
                        AppDb.get(c).dao().workoutsSince(today.toString()).any { it.date == today.toString() }
                    }.getOrDefault(false)
                    if (mask and bit != 0 && !doneToday) {
                        shown = show(c, 80, c.getString(R.string.notify_workout_title), c.getString(R.string.notify_workout_text), 2, k, slot)
                    }
                }
                "sleep" -> {
                    // Bedtime nudge with the usual snooze/skip actions; opens the Health tab.
                    shown = show(c, 81, c.getString(R.string.notify_sleep_title), c.getString(R.string.notify_sleep_text), 3, k, slot)
                }
            }
            if (shown) ReminderControls.record(t, now)
        }
    }
}

/** Fired by the exact alarm for every reminder slot. */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Reminders.ACTION_ALARM) return
        val c = context.applicationContext
        val kind = intent.getStringExtra(Reminders.EXTRA_KIND)?.takeIf { it.isNotEmpty() } ?: return
        val slot = intent.getStringExtra(Reminders.EXTRA_SLOT)?.takeIf { it.isNotEmpty() } ?: return
        val snooze = intent.getBooleanExtra(Reminders.EXTRA_SNOOZE, false)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Reminders.fire(c, kind, slot, snooze)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never crash the app from an alarm receiver; Reminders.ensureArmed repairs the chain later.
            } finally {
                pending.finish()
            }
        }
    }
}

/** Periodic watchdog that re-arms missing reminder alarms even when the app was not opened for days. */
object ReminderHealth {
    const val WORK = "reminder_health"

    fun sync(ctx: Context, anyEnabled: Boolean) {
        runCatching {
            val wm = WorkManager.getInstance(ctx)
            if (!anyEnabled) {
                wm.cancelUniqueWork(WORK)
                return
            }
            val req = PeriodicWorkRequestBuilder<ReminderHealthWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

class ReminderHealthWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        Reminders.ensureArmed(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }
}

/** Restores alarms after reboot, app update or a time/time zone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only react to the system broadcasts from the manifest filter; ignore anything else.
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED
            )
        ) return
        val c = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Reminders.reschedule(c)
                ProactiveNotify.schedule(c)
                AppDb.get(c).dao().activeFastNow()?.let { FastReminder.schedule(c, it) }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

/** Reminder actions that run without opening the app: one-tap snack logging, snooze and skip today. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val nm = c.getSystemService(NotificationManager::class.java)
                val kind = intent.getStringExtra(Reminders.EXTRA_KIND).orEmpty()
                val slot = intent.getStringExtra(Reminders.EXTRA_SLOT).orEmpty()
                when (intent.action) {
                    Reminders.ACTION_WATER_250 -> {
                        nm?.cancel(Reminders.notificationId("water", "rem_water"))
                        Repo.addWater(c, Reminders.WATER_ACTION_ML, LocalDate.now().toString())
                        com.example.healthcoach.tile.WaterTileService.requestUpdate(c)
                    }
                    Reminders.ACTION_LOG_SNACK -> {
                        nm?.cancel(Reminders.EVENING_ID)
                        Reminders.cancelSnooze(c, "rem_evening", "evening")
                        val s = eveningSuggestion(c) ?: return@launch
                        Repo.addFood(
                            c,
                            Food(
                                date = LocalDate.now().toString(), text = s.name, kcal = s.kcal.toDouble(), protein = s.protein.toDouble(),
                                carbs = s.carbs.toDouble(), fat = s.fat.toDouble(), meal = "snack", fiber = s.fiber.toDouble(), sugar = s.sugar.toDouble(),
                                sodium = s.sodium.toDouble(), grams = s.grams, planned = false
                            )
                        )
                    }
                    Reminders.ACTION_SNOOZE_EVENING -> {
                        nm?.cancel(Reminders.EVENING_ID)
                        Reminders.snooze(c, "rem_evening", "evening", Reminders.EVENING_SNOOZE_MS)
                    }
                    Reminders.ACTION_SNOOZE -> if (kind.isNotEmpty() && slot.isNotEmpty()) {
                        nm?.cancel(Reminders.notificationId(kind, slot))
                        Reminders.snooze(c, slot, kind, Reminders.SNOOZE_MS)
                    }
                    Reminders.ACTION_SKIP_TODAY -> if (kind.isNotEmpty() && slot.isNotEmpty()) {
                        nm?.cancel(Reminders.notificationId(kind, slot))
                        Reminders.skipToday(c, slot, kind)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A notification action must never crash the app (e.g. database temporarily unavailable).
            } finally {
                pending.finish()
            }
        }
    }
}

/** Best snack for what is still open today (same logic as the evening check), or null when nothing fits. */
internal suspend fun eveningSuggestion(c: Context): Suggestion? {
    val t = Tokens(c)
    val today = LocalDate.now()
    val dao = AppDb.get(c).dao()
    val history = dao.foodSince(today.minusDays(29).toString())
    val todayFood = history.filter { it.date == today.toString() && !it.planned }
    val tg = t.readTargets()
    val targetKcal = tg.kcal.takeIf { it > 0 } ?: return null
    val targetP = tg.protein.takeIf { it > 0 } ?: 30
    val remKcal = targetKcal - todayFood.sumOf { it.kcal }
    if (remKcal <= 0) return null
    val options = buildFoodOptions(
        dao.customFoodsNow(), todayFood.sortedByDescending { it.id }, history, com.example.healthcoach.data.DietProfileStore.load(t)
    )
    return suggestFoods(
        options, remKcal, (targetP - todayFood.sumOf { it.protein }).coerceAtLeast(0.0),
        (tg.fiber - todayFood.sumOf { it.fiber }).coerceAtLeast(0.0), snackMode = true, max = 1
    ).firstOrNull()
}

/** Thin fallback for old chained WorkManager jobs (no longer scheduled; exact alarms are used instead). */
class ReminderWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val kind = inputData.getString("kind") ?: return Result.success()
        val slot = inputData.getString("slot") ?: return Result.success()
        Reminders.fire(applicationContext, kind, slot, false)
        return Result.success()
    }
}
