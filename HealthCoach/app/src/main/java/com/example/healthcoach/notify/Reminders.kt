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
import androidx.work.*
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Suggestion
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.buildFoodOptions
import com.example.healthcoach.data.suggestFoods
import com.example.healthcoach.data.waterGoalMl
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Positive int setting (minutes / hours), [def] if unset. */
fun Tokens.intOr(key: String, def: Int): Int = long(key).takeIf { it > 0 }?.toInt() ?: def

/**
 * Reminders via chained one-time WorkManager jobs (each run schedules the next one).
 * Keys in Tokens: rem_meals, rem_water, rem_evening, rem_planned, rem_workout (0/1);
 * rem_m1, rem_m2, rem_ws, rem_we, rem_et, rem_pt, rem_wt (minutes after midnight); rem_wi (hours);
 * rem_wd (weekday bit mask, Monday = bit 0).
 */
object Reminders {
    private const val CH = "reminders"
    const val WATER_GOAL = 3000
    const val ACTION_LOG_SNACK = "com.example.healthcoach.LOG_SNACK"
    const val ACTION_SNOOZE_EVENING = "com.example.healthcoach.SNOOZE_EVENING"
    const val EVENING_ID = 78

    fun reschedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        listOf("rem_m1", "rem_m2", "rem_water", "rem_evening", "rem_planned", "rem_workout").forEach { wm.cancelUniqueWork(it) }
        val t = Tokens(ctx)
        if (t.long("rem_meals") == 1L) {
            schedule(ctx, "rem_m1", "meal", delayTo(t.intOr("rem_m1", 720)))
            schedule(ctx, "rem_m2", "meal", delayTo(t.intOr("rem_m2", 1080)))
        }
        if (t.long("rem_water") == 1L) schedule(ctx, "rem_water", "water", nextWaterDelay(t))
        if (t.long("rem_evening") == 1L) schedule(ctx, "rem_evening", "evening", delayTo(t.intOr("rem_et", 1230)))
        if (t.long("rem_planned") == 1L) schedule(ctx, "rem_planned", "planned", delayTo(t.intOr("rem_pt", 1020)))
        if (t.long("rem_workout") == 1L) schedule(ctx, "rem_workout", "workout", delayTo(t.intOr("rem_wt", 1020)))
    }

    fun schedule(ctx: Context, slot: String, kind: String, delayMs: Long) {
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("kind" to kind, "slot" to slot)).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(slot, ExistingWorkPolicy.REPLACE, req)
    }

    /** Milliseconds until the next occurrence of [minutes] after midnight (tomorrow if it is within a minute or past). */
    fun delayTo(minutes: Int): Long {
        val now = ZonedDateTime.now()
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
    fun nextWaterDelay(t: Tokens): Long {
        val now = ZonedDateTime.now()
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

    private fun actionIntent(ctx: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, requestCode, Intent(ctx, ReminderActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    fun show(ctx: Context, id: Int, title: String, text: String, tab: Int = 1) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, ctx.getString(R.string.notify_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(
            id,
            NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_tile_water)
                .setContentTitle(title).setContentText(text).setContentIntent(openIntent(ctx, tab)).setAutoCancel(true).build()
        )
    }

    /** Evening check notification with real actions: log the suggested snack in one tap, or snooze 30 minutes. */
    fun showEvening(ctx: Context, title: String, text: String, ideaLabel: String?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, ctx.getString(R.string.notify_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
        val b = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(title).setContentText(text).setContentIntent(openIntent(ctx, 1)).setAutoCancel(true)
            .addAction(0, ctx.getString(R.string.notify_evening_snooze), actionIntent(ctx, ACTION_SNOOZE_EVENING, 102))
        if (ideaLabel != null) {
            val label = ctx.getString(R.string.notify_evening_log, ideaLabel)
            b.addAction(0, label, actionIntent(ctx, ACTION_LOG_SNACK, 101))
        }
        nm.notify(EVENING_ID, b.build())
    }
}

/** Reminder actions that run without opening the app: one-tap snack logging and snooze. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val nm = c.getSystemService(NotificationManager::class.java)
                when (intent.action) {
                    Reminders.ACTION_LOG_SNACK -> {
                        nm?.cancel(Reminders.EVENING_ID)
                        val s = eveningSuggestion(c) ?: return@launch
                        Repo.addFood(
                            c,
                            Food(
                                date = LocalDate.now().toString(), text = s.name, kcal = s.kcal, protein = s.protein,
                                carbs = s.carbs, fat = s.fat, meal = "snack", fiber = s.fiber, sugar = s.sugar,
                                sodium = s.sodium, grams = s.grams, planned = false
                            )
                        )
                    }
                    Reminders.ACTION_SNOOZE_EVENING -> {
                        nm?.cancel(Reminders.EVENING_ID)
                        Reminders.schedule(c, "rem_evening", "evening", 30 * 60_000L)
                    }
                }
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
    val targetKcal = t.long("t_kcal").toInt().takeIf { it > 0 } ?: return null
    val targetP = t.long("t_protein").toInt().takeIf { it > 0 } ?: 30
    val targetFiber = t.long("t_fiber").toInt().takeIf { it in 1..300 } ?: 30
    val remKcal = targetKcal - todayFood.sumOf { it.kcal }
    if (remKcal <= 0) return null
    val options = buildFoodOptions(dao.customFoodsNow(), todayFood.sortedByDescending { it.id }, history)
    return suggestFoods(
        options, remKcal, (targetP - todayFood.sumOf { it.protein }).coerceAtLeast(0),
        (targetFiber - todayFood.sumOf { it.fiber }).coerceAtLeast(0), snackMode = true, max = 1
    ).firstOrNull()
}

class ReminderWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val t = Tokens(c)
        val slot = inputData.getString("slot") ?: return Result.success()
        when (inputData.getString("kind")) {
            "meal" -> if (t.long("rem_meals") == 1L) {
                Reminders.show(c, slot.hashCode(), c.getString(R.string.notify_meal_title), c.getString(R.string.notify_meal_text))
                Reminders.schedule(c, slot, "meal", Reminders.delayTo(t.intOr(slot, if (slot == "rem_m1") 720 else 1080)))
            }
            "water" -> if (t.long("rem_water") == 1L) {
                val now = LocalTime.now()
                val m = now.hour * 60 + now.minute
                val inWindow = Reminders.inWaterWindow(
                    m, t.intOr("rem_ws", 540).coerceIn(0, 1439), t.intOr("rem_we", 1260).coerceIn(0, 1439)
                )
                val ml = AppDb.get(c).dao().waterTotalNow(LocalDate.now().toString())
                val goal = waterGoalMl(c)
                if (inWindow && ml < goal)
                    Reminders.show(c, 77, c.getString(R.string.notify_water_title), c.getString(R.string.notify_water_text, ml, goal))
                Reminders.schedule(c, "rem_water", "water", Reminders.nextWaterDelay(t))
            }
            "evening" -> if (t.long("rem_evening") == 1L) {
                val today = LocalDate.now()
                val dao = AppDb.get(c).dao()
                val history = dao.foodSince(today.minusDays(29).toString())
                val todayFood = history.filter { it.date == today.toString() && !it.planned }
                val kcal = todayFood.sumOf { it.kcal }
                val protein = todayFood.sumOf { it.protein }
                val targetKcal = t.long("t_kcal").toInt().takeIf { it > 0 }
                val targetP = t.long("t_protein").toInt().takeIf { it > 0 } ?: 0
                val targetFiber = t.long("t_fiber").toInt().takeIf { it in 1..300 } ?: 30
                val idea = if (targetKcal != null && targetKcal - kcal > 0) eveningSuggestion(c) else null
                val ideaLabel = idea?.let { if (it.grams > 0) "${it.name} (${it.grams} g)" else it.name }
                val text = if (targetKcal != null) {
                    val remKcal = targetKcal - kcal
                    val remProtein = (targetP - protein).coerceAtLeast(0)
                    if (remKcal > 0) {
                        if (idea != null) c.getString(R.string.notify_evening_text, remKcal, remProtein, ideaLabel.orEmpty())
                        else c.getString(R.string.notify_evening_no_idea, remKcal, remProtein)
                    } else c.getString(R.string.notify_evening_over, -remKcal)
                } else c.getString(R.string.notify_evening_no_target, kcal, protein)
                Reminders.showEvening(c, c.getString(R.string.notify_evening_title), text, ideaLabel)
                Reminders.schedule(c, slot, "evening", Reminders.delayTo(t.intOr("rem_et", 1230)))
            }
            "planned" -> if (t.long("rem_planned") == 1L) {
                val today = LocalDate.now().toString()
                val planned = AppDb.get(c).dao().foodOnList(today).filter { it.planned }
                if (planned.isNotEmpty()) {
                    Reminders.show(
                        c, 79, c.getString(R.string.notify_planned_title),
                        c.getString(R.string.notify_planned_text, "%,d".format(planned.sumOf { it.kcal }), planned.size), tab = 1
                    )
                }
                Reminders.schedule(c, slot, "planned", Reminders.delayTo(t.intOr("rem_pt", 1020)))
            }
            "workout" -> if (t.long("rem_workout") == 1L) {
                val mask = if (!t.has("rem_wd")) 0x1F else t.long("rem_wd").toInt()
                val bit = Reminders.weekdayBit(LocalDate.now().dayOfWeek.value)
                if (mask and bit != 0) {
                    Reminders.show(
                        c, 80, c.getString(R.string.notify_workout_title),
                        c.getString(R.string.notify_workout_text), tab = 2
                    )
                }
                Reminders.schedule(c, slot, "workout", Reminders.delayTo(t.intOr("rem_wt", 1020)))
            }
        }
        return Result.success()
    }
}
