package com.example.healthcoach.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.ReviewActionType
import com.example.healthcoach.data.WeeklyReview
import java.util.Locale

@StringRes
private fun actionLabel(type: ReviewActionType): Int = when (type) {
    ReviewActionType.ADJUST_TARGETS -> R.string.review_action_targets
    ReviewActionType.PLAN_MEALS -> R.string.review_action_plan
    ReviewActionType.TRAIN -> R.string.review_action_train
    ReviewActionType.SLEEP -> R.string.review_action_sleep
    ReviewActionType.PROTEIN -> R.string.review_action_protein
    ReviewActionType.HYDRATE -> R.string.review_action_hydrate
}

/**
 * Offline weekly review card: short serif headline, six key metrics of the last 7 days and up to three
 * one-tap follow-up actions. Rendered on the Today tab between the recap and the AI reports.
 */
@Composable
fun WeeklyReviewCard(
    review: WeeklyReview, onAction: (ReviewActionType) -> Unit, modifier: Modifier = Modifier,
    suggestedFocus: List<String> = emptyList(), onAdoptFocus: (() -> Unit)? = null
) {
    AppCard(title = stringResource(R.string.review_title), accent = Gold, modifier = modifier) {
        if (!review.hasData) {
            Text(
                stringResource(R.string.review_empty_title),
                style = MaterialTheme.typography.titleLarge, color = TextPrimary
            )
            Text(stringResource(R.string.review_empty_text), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Box(Modifier.fillMaxWidth().padding(top = 2.dp).height(1.dp).background(AccentRule))
            return@AppCard
        }

        val strong = review.loggedDays >= 6 &&
            (!review.proteinTargetSet || review.proteinHitDays >= 5) &&
            (review.workoutGoal <= 0 || review.workoutCount >= review.workoutGoal)
        val good = review.loggedDays >= 5 && (!review.proteinTargetSet || review.proteinHitDays >= 4)
        val headline = stringResource(
            when {
                strong -> R.string.review_headline_strong
                good -> R.string.review_headline_good
                review.loggedDays >= 2 -> R.string.review_headline_partial
                else -> R.string.review_headline_start
            }
        )
        Text(headline, style = MaterialTheme.typography.titleLarge, color = TextPrimary)

        Box(Modifier.fillMaxWidth().height(1.dp).background(AccentRule))

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReviewMetric(
                    stringResource(R.string.review_metric_logged),
                    stringResource(R.string.review_value_days, review.loggedDays, review.days),
                    Green, Modifier.weight(1f)
                )
                ReviewMetric(
                    stringResource(R.string.review_metric_kcal),
                    review.avgKcal?.let { "%,d".format(it) } ?: "—",
                    Pink, Modifier.weight(1f)
                )
                ReviewMetric(
                    if (review.avgProtein != null) stringResource(R.string.ft_review_metric_protein_avg, review.avgProtein)
                    else stringResource(R.string.review_metric_protein),
                    if (review.proteinTargetSet) stringResource(R.string.review_value_protein, review.proteinHitDays, review.days) else "—",
                    Purple, Modifier.weight(1f)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReviewMetric(
                    stringResource(R.string.review_metric_workouts),
                    if (review.workoutGoal > 0) stringResource(R.string.review_value_workout, review.workoutCount, review.workoutGoal)
                    else review.workoutCount.toString(),
                    Blue, Modifier.weight(1f)
                )
                ReviewMetric(
                    stringResource(R.string.review_metric_sleep),
                    review.avgSleepMin?.let { hm(it) } ?: "—",
                    Orange, Modifier.weight(1f)
                )
                ReviewMetric(
                    stringResource(R.string.review_metric_weight),
                    review.weightChangeKg?.let { v ->
                        val sign = if (v > 0) "+" else ""
                        stringResource(R.string.review_value_weight, sign + String.format(Locale.getDefault(), "%.1f", v))
                    } ?: "—",
                    Gold, Modifier.weight(1f)
                )
            }
        }

        // Auto-suggested weekly focus from the last seven days (shown while no focus is set for this week).
        if (suggestedFocus.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.t2_focus_suggested), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                suggestedFocus.forEach { label -> Text("• $label", fontSize = 13.sp) }
                if (onAdoptFocus != null) {
                    OutlinedButton(
                        onClick = onAdoptFocus,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Radius.s)
                    ) { Text(stringResource(R.string.t2_focus_adopt), fontWeight = FontWeight.Medium) }
                }
            }
        }

        if (review.actions.isEmpty()) {
            Text(stringResource(R.string.review_on_track), color = Muted, fontSize = 13.sp)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                review.actions.forEach { action ->
                    OutlinedButton(
                        onClick = { onAction(action) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Radius.s)
                    ) {
                        Text(stringResource(actionLabel(action)), fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewMetric(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(10.dp).background(accent, RoundedCornerShape(2.dp)))
            Box(Modifier.width(6.dp))
            Text(label.uppercase(Locale.ROOT), color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1, fontSize = 9.5.sp)
        }
        Text(value, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
    }
}
