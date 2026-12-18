package com.example.healthcoach.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthcoach.R
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.max

/** State of the workout rest timer. Lives in a singleton so it survives tab switches and rotation. */
object RestTimer {
    data class State(val totalSec: Int, val remainingSec: Int, val running: Boolean)

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    /** Emits when a running timer reaches zero (not on Skip / Reset). */
    private val _done = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val done = _done.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var endAtMs = 0L
    private var ticker: Job? = null

    fun start(ctx: Context, sec: Int) {
        val app = ctx.applicationContext
        endAtMs = System.currentTimeMillis() + sec * 1000L
        _state.value = State(totalSec = sec, remainingSec = sec, running = true)
        RestTimerNotifier.show(app, endAtMs, sec)
        launchTicker(app)
    }

    fun pause(ctx: Context) {
        val s = _state.value ?: return
        ticker?.cancel()
        _state.value = s.copy(running = false)
        RestTimerNotifier.cancel(ctx.applicationContext)
    }

    fun resume(ctx: Context) {
        val s = _state.value ?: return
        if (s.remainingSec <= 0) return
        endAtMs = System.currentTimeMillis() + s.remainingSec * 1000L
        _state.value = s.copy(running = true)
        RestTimerNotifier.show(ctx.applicationContext, endAtMs, s.totalSec)
        launchTicker(ctx.applicationContext)
    }

    /** Reset or Skip: stops the timer and removes the notification. */
    fun skip(ctx: Context) {
        ticker?.cancel()
        _state.value = null
        RestTimerNotifier.cancel(ctx.applicationContext)
    }

    fun reset(ctx: Context) = skip(ctx)

    /** Re-posts the notification after the user granted notification permission. */
    fun refreshNotification(ctx: Context) {
        val s = _state.value ?: return
        if (s.running) RestTimerNotifier.show(ctx.applicationContext, endAtMs, s.totalSec)
    }

    private fun launchTicker(app: Context) {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                val s = _state.value ?: return@launch
                val left = ceil((endAtMs - System.currentTimeMillis()) / 1000.0).toInt().coerceAtLeast(0)
                if (left <= 0) {
                    _state.value = null
                    // The end worker replaces the countdown with the "rest finished" notification.
                    _done.tryEmit(Unit)
                    return@launch
                }
                _state.value = s.copy(remainingSec = left)
                delay(200)
            }
        }
    }
}

/** Notification with a live countdown and a Skip action. */
object RestTimerNotifier {
    const val CHANNEL = "rest_timer"
    const val CHANNEL_DONE = "rest_timer_done"
    const val NOTIF_ID = 88
    private const val WORK = "rest_timer_end"
    const val ACTION_SKIP = "com.example.healthcoach.action.REST_TIMER_SKIP"

    fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.notify_rest_channel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun ensureDoneChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_DONE) != null) return
        val channel = NotificationChannel(
            CHANNEL_DONE, ctx.getString(R.string.notify_rest_done_channel), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
        }
        nm.createNotificationChannel(channel)
    }

    /** Replaces the countdown with a high-priority "rest finished" notification that rings and vibrates. */
    fun showDone(ctx: Context) {
        if (!canNotify(ctx)) return
        ensureDoneChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            ctx, 2,
            Intent(ctx, MainActivity::class.java).putExtra("tab", 2)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(ctx.getString(R.string.notify_rest_done_title))
            .setContentText(ctx.getString(R.string.notify_rest_done_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(NOTIF_ID, notification)
    }

    fun show(ctx: Context, endAtMs: Long, totalSec: Int) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java)
                .putExtra("tab", 2)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val skip = PendingIntent.getBroadcast(
            ctx, 1,
            Intent(ctx, RestTimerReceiver::class.java).setAction(ACTION_SKIP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val total = "%d:%02d".format(totalSec / 60, totalSec % 60)
        val notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(ctx.getString(R.string.notify_rest_title))
            .setContentText(ctx.getString(R.string.notify_rest_text, total))
            .setWhen(endAtMs)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, ctx.getString(R.string.notify_rest_skip), skip)
            .build()
        nm.notify(NOTIF_ID, notification)
        scheduleEndCancel(ctx, endAtMs)
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    /** Clears the notification at the end even if the app process was killed in the meantime. */
    private fun scheduleEndCancel(ctx: Context, endAtMs: Long) {
        val delayMs = max(0L, endAtMs - System.currentTimeMillis())
        val req = OneTimeWorkRequestBuilder<RestTimerEndWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }
}

class RestTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == RestTimerNotifier.ACTION_SKIP) RestTimer.skip(context)
    }
}

class RestTimerEndWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        RestTimerNotifier.showDone(applicationContext)
        return Result.success()
    }
}
