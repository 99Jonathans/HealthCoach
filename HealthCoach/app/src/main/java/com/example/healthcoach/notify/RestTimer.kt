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
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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

    // Lightweight persistence so a running or paused rest timer survives a process kill.
    private const val PREFS = "rest_timer_state"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun persist(ctx: Context) {
        val s = _state.value
        val p = prefs(ctx)
        if (s == null || s.remainingSec <= 0) p.edit().clear().apply()
        else p.edit().putInt("total", s.totalSec).putInt("remaining", s.remainingSec)
            .putBoolean("running", s.running).putLong("endAt", endAtMs).apply()
    }
    private fun clearPersisted(ctx: Context) { prefs(ctx).edit().clear().apply() }

    /** Restores an active or paused timer after the app process was recreated (no-op when already loaded). */
    fun restore(ctx: Context) {
        if (_state.value != null) return
        val app = ctx.applicationContext
        val p = prefs(app)
        val total = p.getInt("total", 0)
        if (total <= 0) return
        val running = p.getBoolean("running", false)
        if (running) {
            val end = p.getLong("endAt", 0L)
            val left = ceil((end - System.currentTimeMillis()) / 1000.0).toInt()
            if (left <= 0) {
                // The rest ended while the process was dead: never keep a stale countdown notification.
                clearPersisted(app)
                RestTimerNotifier.cancel(app)
                return
            }
            endAtMs = end
            _state.value = State(totalSec = total, remainingSec = left, running = true)
            RestTimerNotifier.show(app, endAtMs, total)
            launchTicker(app)
        } else {
            val rem = p.getInt("remaining", 0)
            if (rem <= 0) { clearPersisted(app); RestTimerNotifier.cancel(app); return }
            _state.value = State(totalSec = total, remainingSec = rem, running = false)
        }
    }

    fun start(ctx: Context, sec: Int) {
        val app = ctx.applicationContext
        endAtMs = System.currentTimeMillis() + sec * 1000L
        _state.value = State(totalSec = sec, remainingSec = sec, running = true)
        persist(app)
        RestTimerNotifier.show(app, endAtMs, sec)
        launchTicker(app)
    }

    fun pause(ctx: Context) {
        val s = _state.value ?: return
        ticker?.cancel()
        _state.value = s.copy(running = false)
        persist(ctx)
        RestTimerNotifier.cancel(ctx.applicationContext)
    }

    fun resume(ctx: Context) {
        val s = _state.value ?: return
        if (s.remainingSec <= 0) return
        endAtMs = System.currentTimeMillis() + s.remainingSec * 1000L
        _state.value = s.copy(running = true)
        persist(ctx)
        RestTimerNotifier.show(ctx.applicationContext, endAtMs, s.totalSec)
        launchTicker(ctx.applicationContext)
    }

    /** Adds or removes seconds while the timer runs or is paused; stops the timer when it reaches zero. */
    fun extend(ctx: Context, deltaSec: Int) {
        val app = ctx.applicationContext
        val s = _state.value ?: return
        val (total, remaining) = com.example.healthcoach.data.adjustedRest(s.totalSec, s.remainingSec, deltaSec)
        if (remaining <= 0) {
            skip(app)
            return
        }
        if (s.running) {
            endAtMs = System.currentTimeMillis() + remaining * 1000L
            _state.value = s.copy(totalSec = total, remainingSec = remaining, running = true)
            persist(app)
            RestTimerNotifier.show(app, endAtMs, total)
            launchTicker(app)
        } else {
            _state.value = s.copy(totalSec = total, remainingSec = remaining, running = false)
            persist(app)
        }
    }

    /** Reset or Skip: stops the timer and removes the notification. */
    fun skip(ctx: Context) {
        ticker?.cancel()
        _state.value = null
        clearPersisted(ctx)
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
                    clearPersisted(app)
                    // End now even when exact alarms are blocked; finish() cancels the alarm so it rings once.
                    RestTimerNotifier.finish(app)
                    _done.tryEmit(Unit)
                    return@launch
                }
                // Update once per second (not 5x) and only when the shown second changed; the end alarm is exact.
                if (s.remainingSec != left) _state.value = s.copy(remainingSec = left)
                delay(1000)
            }
        }
    }
}

/** Notification with a live countdown and a Skip action, plus an exact alarm for the end. */
object RestTimerNotifier {
    const val CHANNEL = "rest_timer"
    const val CHANNEL_DONE = "rest_timer_done"
    const val NOTIF_ID = 88
    const val ACTION_SKIP = "com.example.healthcoach.action.REST_TIMER_SKIP"
    const val ACTION_END = "com.example.healthcoach.action.REST_TIMER_END"
    private const val REQ_END = 4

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

    @Volatile
    private var lastDoneAtMs = 0L

    /**
     * Rest finished: cancels the pending end alarm and posts the "rest finished" notification once.
     * Called by the ticker and by the end alarm, so it must be idempotent (no double ring).
     */
    fun finish(ctx: Context) {
        val app = ctx.applicationContext
        cancelEnd(app)
        val now = SystemClock.elapsedRealtime()
        if (now - lastDoneAtMs < 1500L) return
        lastDoneAtMs = now
        showDone(app)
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
        val total = String.format(java.util.Locale.ROOT, "%d:%02d", totalSec / 60, totalSec % 60)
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
        scheduleEnd(ctx, endAtMs)
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        cancelEnd(ctx)
    }

    private fun endIntent(ctx: Context): Intent =
        Intent(ctx, RestTimerReceiver::class.java).setAction(ACTION_END)

    /** Fires at the end even if the app process was killed in the meantime (exact alarm, inexact fallback). */
    private fun scheduleEnd(ctx: Context, endAtMs: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, REQ_END, endIntent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = max(System.currentTimeMillis() + 50, endAtMs)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun cancelEnd(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, REQ_END, endIntent(ctx), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        am.cancel(pi)
        pi.cancel()
    }
}

class RestTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            RestTimerNotifier.ACTION_SKIP -> RestTimer.skip(context)
            RestTimerNotifier.ACTION_END -> {
                // If the app is still alive the ticker already finished; finish() rings only once.
                RestTimerNotifier.finish(context.applicationContext)
            }
        }
    }
}
