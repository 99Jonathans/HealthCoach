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
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Fast
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.fastGoalText
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Schedules one exact alarm for the moment the active intermittent fast reaches its goal. */
object FastReminder {
    private const val CHANNEL = "fast_goal"
    private const val NOTIF_ID = 87
    private const val REQ = 8701
    const val ACTION_FAST_GOAL = "com.example.healthcoach.FAST_GOAL"
    /** Device-local marker of the fast goal that was already announced (startTs:goalMin). */
    private const val KEY_SHOWN = "fast_goal_shown"

    private fun alarmIntent(ctx: Context): Intent =
        Intent(ctx, FastGoalReceiver::class.java).setAction(ACTION_FAST_GOAL)

    private fun marker(fast: Fast) = "${fast.startTs}:${fast.goalMin}"

    fun schedule(ctx: Context, fast: Fast) {
        if (fast.endTs != null) return
        val at = fast.startTs + fast.goalMin * 60_000L
        val now = System.currentTimeMillis()
        val t = Tokens(ctx)
        if (at <= now) {
            // The goal passed while the phone was off or the app was closed: show it now, once per fast.
            if (t.str(KEY_SHOWN) != marker(fast)) {
                show(ctx, fast.goalMin)
                t.put(KEY_SHOWN, marker(fast))
            }
            return
        }
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, REQ, alarmIntent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, REQ, alarmIntent(ctx), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am?.cancel(pi)
            pi.cancel()
        }
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        Tokens(ctx).remove(KEY_SHOWN)
    }

    /** Marks the goal notification as shown for [fast] (called by the alarm receiver). */
    internal fun markShown(ctx: Context, fast: Fast) {
        Tokens(ctx).put(KEY_SHOWN, marker(fast))
    }

    internal fun show(ctx: Context, goalMin: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, ctx.getString(R.string.notify_fast_channel), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            ctx, 3,
            Intent(ctx, MainActivity::class.java).putExtra("tab", 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(ctx.getString(R.string.notify_fast_title))
            .setContentText(ctx.getString(R.string.notify_fast_text, fastGoalText(goalMin)))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(NOTIF_ID, notification)
    }
}

/** Fired by the exact alarm when the active fast reaches its goal. */
class FastGoalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val active = AppDb.get(c).dao().activeFastNow() ?: return@launch
                if (active.endTs == null) {
                    FastReminder.show(c, active.goalMin)
                    FastReminder.markShown(c, active)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
