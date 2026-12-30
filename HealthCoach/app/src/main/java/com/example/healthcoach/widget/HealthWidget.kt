package com.example.healthcoach.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.*
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.FoodShortcuts
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.fastGoalText
import com.example.healthcoach.data.forTrainingDay
import com.example.healthcoach.data.habitFoods
import com.example.healthcoach.data.sleepGoalMinutes
import com.example.healthcoach.data.suggestedMeal
import com.example.healthcoach.data.waterGoalMl
import com.example.healthcoach.notify.Reminders
import com.example.healthcoach.readTargets
import com.example.healthcoach.tile.WaterTileService
import com.example.healthcoach.ui.AppColors
import com.example.healthcoach.ui.MainActivity
import com.example.healthcoach.ui.designFor
import com.example.healthcoach.ui.highContrast
import com.example.healthcoach.ui.hm
import com.example.healthcoach.ui.latestFreshSleep
import com.example.healthcoach.ui.normalizeAccentId
import com.example.healthcoach.ui.normalizeDesignId
import com.example.healthcoach.ui.normalizeThemeMode
import com.example.healthcoach.ui.oledBlack
import com.example.healthcoach.ui.readiness
import com.example.healthcoach.ui.textScaleFor
import com.example.healthcoach.ui.themeIsBlack
import com.example.healthcoach.ui.themeIsDark
import com.example.healthcoach.ui.widgetPalette
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

private class Snap(
    val kcal: Int, val kcalT: Int, val protein: Int, val proteinT: Int, val water: Int, val waterGoal: Int,
    val plannedKcal: Int = 0
)

/** Widget palette: follows accent color, design (corner radius), theme mode, text size and contrast. */
private class WidgetLook(val pal: AppColors, val radius: Dp, val fontScale: Float)

class HealthWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = AppDb.get(context).dao()
        val t = Tokens(context)
        val todayDate = LocalDate.now()
        val today = todayDate.toString()
        val food = dao.foodOnList(today)
        val eaten = food.filter { !it.planned }
        // One workout query serves both the protein target and the readiness line below.
        val allWorkouts = runCatching { dao.allWorkoutsList() }.getOrDefault(emptyList())
        // Same protein rule as the app: a logged workout today raises the protein target.
        val trainingToday = allWorkouts.any { it.date == today }
        val proteinTarget = t.readTargets().forTrainingDay(trainingToday).protein
        // The widget text resources use %d; Snap keeps whole numbers (the app itself tracks one decimal).
        val s = Snap(
            eaten.sumOf { it.kcal }.roundToInt(), t.long("t_kcal").toInt(), eaten.sumOf { it.protein }.roundToInt(), proteinTarget,
            dao.waterTotalNow(today), waterGoalMl(context), food.filter { it.planned }.sumOf { it.kcal }.roundToInt()
        )
        // Appearance: same palette/design/mode as the app (material-you "system" accent via system colors).
        val mode = normalizeThemeMode(t.str("theme_mode"))
        val design = designFor(normalizeDesignId(t.str("theme_design")))
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val now = LocalTime.now()
        var pal = widgetPalette(context, normalizeAccentId(t.str("theme_color")), themeIsDark(mode, systemDark, now.hour * 60 + now.minute))
        if (themeIsBlack(mode)) pal = pal.oledBlack()
        if (t.str("text_contrast") == "high") pal = pal.highContrast()
        val look = WidgetLook(pal, design.radii.l.dp, textScaleFor(t.str("text_scale") ?: "normal"))
        val over = s.kcalT > 0 && s.kcal > s.kcalT
        val ring = ringBitmap(if (s.kcalT > 0) s.kcal.toFloat() / s.kcalT else 0f, if (over) pal.warn.toArgb() else pal.pink.toArgb())
        val kcalLine = context.getString(R.string.widget_kcal, s.kcal)
        val targetLine = if (s.kcalT > 0)
            context.getString(if (over) R.string.widget_of_over else R.string.widget_of_left, s.kcalT, abs(s.kcalT - s.kcal))
        else context.getString(R.string.widget_no_target)
        val proteinLine = if (s.proteinT > 0)
            context.getString(R.string.widget_protein_target, s.protein, s.proteinT)
        else context.getString(R.string.widget_protein, s.protein)
        val logFoodLabel = context.getString(R.string.shortcut_log_food)
        val addWaterLabel = context.getString(R.string.widget_add_water)
        val from = todayDate.minusDays(29).toString()
        // A saved personal shortcut replaces the usual-food row, so one tap logs the exact saved portion.
        // The 30-day food history is only read when no shortcut exists.
        val shortcut = runCatching { FoodShortcuts.load(t).firstOrNull() }.getOrNull()
        val usualLine = if (shortcut == null) {
            val usual = habitFoods(dao.foodSince(from), suggestedMeal(), from, 1, com.example.healthcoach.data.DietProfileStore.load(t)).firstOrNull()
            usual?.let {
                context.getString(R.string.widget_usual_label, it.text + if (it.grams > 0) " (${it.grams} g)" else "")
            }
        } else null
        val usualBtn = context.getString(R.string.widget_usual_btn)
        val quickLine = shortcut?.let { context.getString(R.string.x_shortcut_widget_label, it.phrase) } ?: usualLine
        val quickBtn = if (shortcut != null) context.getString(R.string.x_shortcut_widget_btn) else usualBtn
        val plannedLine = if (s.plannedKcal > 0) context.getString(R.string.widget_planned, s.plannedKcal) else null
        val waterLine = context.getString(R.string.widget_water_line, s.water, s.waterGoal)
        val waterRing = ringBitmap(if (s.waterGoal > 0) s.water.toFloat() / s.waterGoal else 0f, pal.blue.toArgb(), 120)
        // Readiness only when a fresh night exists, otherwise the next enabled reminder time.
        val readinessLine = runCatching {
            val day = todayDate
            // Both readiness and latestFreshSleep accept any list order (dao.dailySince() is ascending).
            val daily = dao.dailySince(day.minusDays(14).toString())
            val workouts = allWorkouts.filter { it.date >= day.minusDays(1).toString() }
            // Same freshness rule as the Health tab: an old night must never show today's readiness.
            val sleep = latestFreshSleep(daily, day)
            if (sleep != null) {
                readiness(context, daily, workouts, sleepGoalMinutes(context).toLong())?.let {
                    context.getString(R.string.h2_widget_ready, it.score)
                }
            } else null
        }.getOrNull()
        val statusLine = readinessLine ?: nextReminderLabel(context)
        val fastingLine = runCatching {
            dao.activeFastNow()?.let { f ->
                val elapsed = ((System.currentTimeMillis() - f.startTs) / 60_000L).coerceAtLeast(0L)
                context.getString(R.string.h2_widget_fasting, hm(elapsed), fastGoalText(f.goalMin))
            }
        }.getOrNull()
        provideContent {
            WidgetContent(
                s, ring, kcalLine, targetLine, plannedLine, proteinLine, logFoodLabel, addWaterLabel,
                quickLine, quickBtn, waterLine, photoIntent = openFoodIntent(context), shortcutMode = shortcut != null,
                waterRing = waterRing, statusLine = statusLine, fastingLine = fastingLine, look = look
            )
        }
    }

    companion object {
        /** Hourly refresh; the widget is also refreshed whenever food, water, workouts or appearance change. */
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "widget_update", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<WidgetUpdateWorker>(1, TimeUnit.HOURS)
                    .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build()
            )
            scheduleMidnight(ctx)
        }

        /** Extra one-off refresh shortly after local midnight so the widget never shows yesterday's values. */
        fun scheduleMidnight(ctx: Context) {
            runCatching {
                val zone = ZoneId.systemDefault()
                val now = ZonedDateTime.now(zone)
                val next = now.toLocalDate().plusDays(1).atStartOfDay(zone).plusMinutes(1)
                val delayMs = Duration.between(now, next).toMillis().coerceAtLeast(1_000L)
                WorkManager.getInstance(ctx).enqueueUniqueWork(
                    "widget_midnight", ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<WidgetMidnightWorker>().setInitialDelay(delayMs, TimeUnit.MILLISECONDS).build()
                )
            }
        }
    }
}

/** Glance has no Canvas, so the calorie ring is drawn into a bitmap. */
private fun ringBitmap(progress: Float, color: Int, size: Int = 240): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val stroke = size * 0.13f
    val rect = RectF(stroke / 2, stroke / 2, size - stroke / 2, size - stroke / 2)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    p.color = (color and 0x00FFFFFF) or 0x2E000000
    c.drawArc(rect, 0f, 360f, false, p)
    p.color = color
    c.drawArc(rect, -90f, 360f * progress.coerceIn(0f, 1f), false, p)
    return bmp
}

@Composable
private fun WidgetContent(
    s: Snap, ring: Bitmap, kcalLine: String, targetLine: String, plannedLine: String?, proteinLine: String, logFoodLabel: String,
    addWaterLabel: String, usualLine: String?, usualBtn: String, waterLine: String, photoIntent: Intent, shortcutMode: Boolean = false,
    waterRing: Bitmap? = null, statusLine: String? = null, fastingLine: String? = null, look: WidgetLook
) {
    val pal = look.pal
    val fs = { base: Float -> (base * look.fontScale).sp }
    val text = ColorProvider(pal.text)
    val muted = ColorProvider(pal.muted)
    Column(GlanceModifier.fillMaxSize().background(ColorProvider(pal.surf)).padding(14.dp).cornerRadius(look.radius)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(ring), null, GlanceModifier.size(72.dp))
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(kcalLine, style = TextStyle(color = text, fontSize = fs(20f), fontWeight = FontWeight.Bold))
                Text(
                    targetLine,
                    style = TextStyle(color = muted, fontSize = fs(11f))
                )
                if (plannedLine != null) {
                    Text(
                        plannedLine,
                        style = TextStyle(color = ColorProvider(pal.orange), fontSize = fs(10f))
                    )
                }
                if (statusLine != null) {
                    Text(statusLine, style = TextStyle(color = muted, fontSize = fs(10f)), maxLines = 1)
                }
                if (fastingLine != null) {
                    Text(fastingLine, style = TextStyle(color = ColorProvider(pal.purple), fontSize = fs(10f)), maxLines = 1)
                }
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    proteinLine,
                    style = TextStyle(color = text, fontSize = fs(12f))
                )
                LinearProgressIndicator(
                    progress = if (s.proteinT > 0) (s.protein.toFloat() / s.proteinT).coerceIn(0f, 1f) else 0f,
                    modifier = GlanceModifier.fillMaxWidth().height(6.dp),
                    color = ColorProvider(pal.blue), backgroundColor = ColorProvider(pal.blue.copy(alpha = 0.2f))
                )
                if (usualLine != null) {
                    Spacer(GlanceModifier.height(5.dp))
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(usualLine, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = muted, fontSize = fs(11f)), maxLines = 1)
                        val quickAction = if (shortcutMode) actionRunCallback<LogShortcutAction>() else actionRunCallback<LogUsualAction>()
                        Box(
                            GlanceModifier.background(ColorProvider(pal.surf2)).cornerRadius(12.dp)
                                .padding(horizontal = 10.dp, vertical = 6.dp).clickable(quickAction)
                        ) { Text(usualBtn, style = TextStyle(color = text, fontSize = fs(11f), fontWeight = FontWeight.Bold)) }
                    }
                }
            }
        }
        Spacer(GlanceModifier.height(10.dp))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (waterRing != null) {
                Image(ImageProvider(waterRing), null, GlanceModifier.size(22.dp))
                Spacer(GlanceModifier.width(6.dp))
            }
            Text(
                waterLine, modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = text, fontSize = fs(13f))
            )
            Box(
                GlanceModifier.background(ColorProvider(pal.blue)).cornerRadius(14.dp)
                    .padding(horizontal = 10.dp, vertical = 7.dp).clickable(actionStartActivity(photoIntent))
            ) {
                Text(logFoodLabel, style = TextStyle(color = ColorProvider(pal.onAccent), fontSize = fs(12f), fontWeight = FontWeight.Bold))
            }
            Spacer(GlanceModifier.width(6.dp))
            Box(
                GlanceModifier.background(ColorProvider(pal.green)).cornerRadius(14.dp)
                    .padding(horizontal = 12.dp, vertical = 7.dp).clickable(actionRunCallback<AddWaterAction>())
            ) {
                Text(addWaterLabel, style = TextStyle(color = ColorProvider(pal.onAccent), fontSize = fs(13f), fontWeight = FontWeight.Bold))
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        LinearProgressIndicator(
            progress = if (s.waterGoal > 0) (s.water.toFloat() / s.waterGoal).coerceIn(0f, 1f) else 0f,
            modifier = GlanceModifier.fillMaxWidth().height(5.dp),
            color = ColorProvider(pal.blue), backgroundColor = ColorProvider(pal.blue.copy(alpha = 0.2f))
        )
    }
}

class AddWaterAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.addWater(context, 250) // also refreshes the widget and exports to Health Connect
        WaterTileService.requestUpdate(context)
    }
}

/** One-tap logging of the usual food for the current time of day (most frequent eaten food in the last 30 days). */
class LogUsualAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val dao = AppDb.get(context).dao()
        val today = LocalDate.now()
        val meal = suggestedMeal()
        val from = today.minusDays(29).toString()
        val usual = habitFoods(dao.foodSince(from), meal, from, 1, com.example.healthcoach.data.DietProfileStore.load(Tokens(context))).firstOrNull() ?: return
        Repo.addFood(context, usual.copy(id = 0, date = today.toString(), meal = meal, hcId = null, planned = false, dishId = 0))
    }
}

/** One-tap logging of the first saved personal food shortcut (exact saved portion and meal, today). */
class LogShortcutAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val s = FoodShortcuts.load(Tokens(context)).firstOrNull() ?: return
        Repo.addFood(
            context,
            Food(
                date = LocalDate.now().toString(), text = s.name, kcal = s.kcal, protein = s.protein, carbs = s.carbs,
                fat = s.fat, meal = s.meal, fiber = s.fiber, sugar = s.sugar, sodium = s.sodium, grams = s.grams, planned = false
            )
        )
    }
}

/** Intent for the widget "Log food" button: opens the Nutrition tab so the user can pick a food. */
private fun openFoodIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(Intent.ACTION_VIEW)
    .putExtra("tab", 1)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** Formatted time of the next enabled reminder, or null when no reminder is on. */
private fun nextReminderLabel(context: Context): String? {
    val t = Tokens(context)
    var best: Long? = null
    for (slot in Reminders.SLOTS) {
        if (!Reminders.isEnabled(t, slot)) continue
        val d = runCatching { Reminders.nextDelay(t, slot) }.getOrNull() ?: continue
        if (best == null || d < best) best = d
    }
    val delay = best ?: return null
    val at = LocalDateTime.now().plusNanos(delay * 1_000_000L)
    return context.getString(R.string.h2_widget_next, String.format(Locale.getDefault(), "%02d:%02d", at.hour, at.minute))
}

class HealthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HealthWidget()
}

class WidgetUpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        HealthWidget().updateAll(applicationContext)
        return Result.success()
    }
}

/** Refreshes the widget right after midnight and schedules the next midnight refresh. */
class WidgetMidnightWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        HealthWidget().updateAll(applicationContext)
        HealthWidget.scheduleMidnight(applicationContext)
        return Result.success()
    }
}
