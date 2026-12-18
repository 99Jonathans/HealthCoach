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
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Fast
import com.example.healthcoach.ui.MainActivity
import java.util.concurrent.TimeUnit

/** Schedules one notification for the moment the active intermittent fast reaches its goal. */
object FastReminder {
    private const val CHANNEL = "fast_goal"
    private const val NOTIF_ID = 87
    private const val WORK = "fast_goal"

    fun schedule(ctx: Context, fast: Fast) {
        if (fast.endTs != null) return
        val delay = fast.startTs + fast.goalMin * 60_000L - System.currentTimeMillis()
        if (delay <= 0L) return
        val req = OneTimeWorkRequestBuilder<FastGoalWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    internal fun show(ctx: Context, goalMin: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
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
            .setContentText(ctx.getString(R.string.notify_fast_text, goalMin / 60))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(NOTIF_ID, notification)
    }
}

class FastGoalWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val active = AppDb.get(c).dao().activeFastNow() ?: return Result.success()
        FastReminder.show(c, active.goalMin)
        return Result.success()
    }
}
