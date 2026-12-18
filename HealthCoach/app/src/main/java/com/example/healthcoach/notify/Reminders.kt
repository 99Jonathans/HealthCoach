package com.example.healthcoach.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.waterGoalMl
import com.example.healthcoach.ui.MainActivity
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Positive int setting (minutes / hours), [def] if unset. */
fun Tokens.intOr(key: String, def: Int): Int = long(key).takeIf { it > 0 }?.toInt() ?: def

/**
 * Reminders via chained one-time WorkManager jobs (each run schedules the next one).
 * Keys in Tokens: rem_meals, rem_water (0/1); rem_m1, rem_m2, rem_ws, rem_we (minutes after midnight); rem_wi (hours).
 */
object Reminders {
    private const val CH = "reminders"
    const val WATER_GOAL = 3000

    fun reschedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        listOf("rem_m1", "rem_m2", "rem_water").forEach { wm.cancelUniqueWork(it) }
        val t = Tokens(ctx)
        if (t.long("rem_meals") == 1L) {
            schedule(ctx, "rem_m1", "meal", delayTo(t.intOr("rem_m1", 720)))
            schedule(ctx, "rem_m2", "meal", delayTo(t.intOr("rem_m2", 1080)))
        }
        if (t.long("rem_water") == 1L) schedule(ctx, "rem_water", "water", nextWaterDelay(t))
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

    fun show(ctx: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, ctx.getString(R.string.notify_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).putExtra("tab", 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        nm.notify(
            id,
            NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_tile_water)
                .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build()
        )
    }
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
        }
        return Result.success()
    }
}
