package com.example.healthcoach.notify

import android.content.Context
import com.example.healthcoach.data.Tokens
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pause, quiet hours and daily cap for reminder notifications. Stored in encrypted Tokens:
 * [PAUSE_UNTIL] (epoch ms, 0 = not paused), [QUIET_ENABLED] (0/1, default 0), [QUIET_START] and
 * [QUIET_END] (minutes after midnight, default 22:00-07:00), [DAILY_CAP] (default 8, 0 = off,
 * else 2..20), [SENT_DATE] (yyyy-MM-dd) and [SENT_COUNT].
 *
 * Only reminder kinds (meal, water, evening, planned, workout, sleep) are gated. Other notification kinds
 * (for example rest timer or fasting goal) always pass.
 */
object ReminderControls {
    const val PAUSE_UNTIL = "rem_pause_until"
    const val QUIET_ENABLED = "rem_quiet_enabled"
    const val QUIET_START = "rem_quiet_start"
    const val QUIET_END = "rem_quiet_end"
    const val DAILY_CAP = "rem_daily_cap"
    const val SENT_DATE = "rem_sent_date"
    const val SENT_COUNT = "rem_sent_count"

    const val DEFAULT_QUIET_START = 22 * 60
    const val DEFAULT_QUIET_END = 7 * 60
    const val DEFAULT_DAILY_CAP = 8

    val REMINDER_KINDS = setOf("meal", "water", "evening", "planned", "workout", "sleep")

    fun isReminderKind(kind: String): Boolean = kind in REMINDER_KINDS

    /** True while the pause timestamp is in the future. */
    fun isPaused(t: Tokens, nowMs: Long = System.currentTimeMillis()): Boolean = t.long(PAUSE_UNTIL) > nowMs

    /** Pauses all reminders for [durationMs] from [nowMs] (e.g. 1 hour, 24 hours, 1 week). */
    fun pauseFor(ctx: Context, durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        if (durationMs <= 0) return
        Tokens(ctx).put(PAUSE_UNTIL, nowMs + durationMs)
    }

    /** Pauses all reminders until the start of tomorrow in the phone's local time zone. */
    fun pauseUntilTomorrow(ctx: Context, now: Long = System.currentTimeMillis()) {
        val zone = ZoneId.systemDefault()
        val tomorrowStart = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        Tokens(ctx).put(PAUSE_UNTIL, tomorrowStart)
    }

    /** Ends a pause immediately. */
    fun resumeNow(ctx: Context) {
        Tokens(ctx).put(PAUSE_UNTIL, 0L)
    }

    fun pauseUntil(t: Tokens, untilMs: Long) {
        t.put(PAUSE_UNTIL, untilMs.coerceAtLeast(0L))
    }

    fun quietEnabled(t: Tokens): Boolean = t.long(QUIET_ENABLED) == 1L

    fun setQuietEnabled(t: Tokens, on: Boolean) {
        t.put(QUIET_ENABLED, if (on) 1L else 0L)
    }

    fun setQuietEnabled(ctx: Context, on: Boolean) = setQuietEnabled(Tokens(ctx), on)

    fun quietStart(t: Tokens): Int = if (!t.has(QUIET_START)) DEFAULT_QUIET_START else t.long(QUIET_START).toInt().coerceIn(0, 1439)

    fun quietEnd(t: Tokens): Int = if (!t.has(QUIET_END)) DEFAULT_QUIET_END else t.long(QUIET_END).toInt().coerceIn(0, 1439)

    /** Sets the quiet window. Both values are minutes after midnight (0..1439). */
    fun setQuietWindow(t: Tokens, start: Int, end: Int) {
        t.put(QUIET_START, start.coerceIn(0, 1439).toLong())
        t.put(QUIET_END, end.coerceIn(0, 1439).toLong())
    }

    fun setQuietWindow(ctx: Context, start: Int, end: Int) = setQuietWindow(Tokens(ctx), start, end)

    /** Daily reminder cap: 0 = off, otherwise 2..20. Unset or invalid values fall back to the default. */
    fun dailyCap(t: Tokens): Int {
        if (!t.has(DAILY_CAP)) return DEFAULT_DAILY_CAP
        val v = t.long(DAILY_CAP).toInt()
        return if (v == 0) 0 else v.takeIf { it in 2..20 } ?: DEFAULT_DAILY_CAP
    }

    fun setDailyCap(t: Tokens, cap: Int) {
        val v = if (cap <= 0) 0 else cap.coerceIn(2, 20)
        t.put(DAILY_CAP, v.toLong())
    }

    fun setDailyCap(ctx: Context, cap: Int) = setDailyCap(Tokens(ctx), cap)

    /** True when [minute] of day is inside the quiet window [start] until [end] (end is exclusive). */
    fun inQuietHours(minute: Int, start: Int, end: Int): Boolean {
        val m = Math.floorMod(minute, 1440)
        val s = start.coerceIn(0, 1439)
        val e = end.coerceIn(0, 1439)
        if (s == e) return false
        return if (s < e) m in s until e else m >= s || m < e
    }

    fun inQuietHours(t: Tokens, now: ZonedDateTime): Boolean {
        if (!quietEnabled(t)) return false
        val minute = now.hour * 60 + now.minute
        return inQuietHours(minute, quietStart(t), quietEnd(t))
    }

    /** Number of reminder notifications already attempted today (resets automatically on a new day). */
    fun sentToday(t: Tokens, now: ZonedDateTime = ZonedDateTime.now()): Int {
        val date = now.toLocalDate().toString()
        return if (t.str(SENT_DATE) == date) t.long(SENT_COUNT).toInt().coerceAtLeast(0) else 0
    }

    /**
     * Gate for a notification kind. Non-reminder kinds always pass. Reminder kinds must not be paused,
     * must not fall inside quiet hours, and must stay under the daily cap (when a cap is set).
     */
    fun allow(t: Tokens, kind: String, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        if (!isReminderKind(kind)) return true
        if (isPaused(t, now.toInstant().toEpochMilli())) return false
        if (inQuietHours(t, now)) return false
        val cap = dailyCap(t)
        if (cap > 0 && sentToday(t, now) >= cap) return false
        return true
    }

    /**
     * Gate for proactive co-pilot notifications. They use the same pause, quiet hours and daily cap
     * as the regular reminders, even though they are not a reminder slot.
     */
    fun allowProactive(t: Tokens, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        if (isPaused(t, now.toInstant().toEpochMilli())) return false
        if (inQuietHours(t, now)) return false
        val cap = dailyCap(t)
        if (cap > 0 && sentToday(t, now) >= cap) return false
        return true
    }

    /** Records one attempted reminder notification and resets the counter when the date changed. */
    fun record(t: Tokens, now: ZonedDateTime = ZonedDateTime.now()) {
        val date = now.toLocalDate().toString()
        val next = if (t.str(SENT_DATE) == date) t.long(SENT_COUNT).toInt().coerceAtLeast(0) + 1 else 1
        t.put(SENT_DATE, date)
        t.put(SENT_COUNT, next.toLong())
    }
}
