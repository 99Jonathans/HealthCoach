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
import com.example.healthcoach.R
import com.example.healthcoach.ui.MainActivity

/**
 * Reminds the user when AI food items were queued in the background and wait for confirmation.
 * The notification disappears as soon as the confirmation card is shown or handled.
 */
object PendingFoodNotify {
    const val CHANNEL = "pending_food"
    const val ID = 95

    /** Test seams: notification delivery and permission check. */
    internal var deliver: (Context, Int) -> Unit = { c, n -> show(c, n) }
    internal var permissionCheck: (Context) -> Boolean = { canNotify(it) }
    internal fun resetHooks() {
        deliver = { c, n -> show(c, n) }
        permissionCheck = { canNotify(it) }
    }

    fun notify(ctx: Context, count: Int) {
        if (count <= 0 || !permissionCheck(ctx)) return
        deliver(ctx, count)
    }

    fun cancel(ctx: Context) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    }

    private fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun show(ctx: Context, count: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.notify_channel_pending_food), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            ctx, 320,
            Intent(ctx, MainActivity::class.java).putExtra("tab", 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = ctx.resources.getQuantityString(R.plurals.notify_pending_food_text, count, count)
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_water)
            .setContentTitle(ctx.getString(R.string.notify_pending_food_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
        nm.notify(ID, b.build())
    }
}
