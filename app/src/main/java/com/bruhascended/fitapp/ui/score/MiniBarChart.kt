package com.bruhascended.fitapp.ui.score

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bruhascended.db.score.entities.DailyScore
import java.text.SimpleDateFormat
import java.util.*

/**
 * A simple bar chart showing [scores] as vertical bars colored by score tier.
 * Designed to fit inside a fixed-height container (e.g. 80 dp in the history screen,
 * 120 dp in the dashboard card).
 */
@Composable
fun MiniBarChart(
    scores: List<DailyScore>,
    modifier: Modifier = Modifier,
    showDayLabels: Boolean = false,
) {
    if (scores.isEmpty()) return

    val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        scores.forEach { score ->
            val fraction = if (score.totalScore > 0) score.totalScore / 100f else 0.04f
            val color = scoreColor(score.totalScore)
            val dayLabel = remember(score.dateMillis) {
                dayFmt.format(Date(score.dateMillis)).take(1)
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction)
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                        .background(color),
                )
                if (showDayLabels) {
                    Text(
                        text = dayLabel,
                        fontSize = 9.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * A compact 7-day bar chart for the dashboard card.
 * Fills the available space and shows single-letter day labels.
 */
@Composable
fun WeeklyScoreBarChart(
    scores: List<DailyScore>,
    modifier: Modifier = Modifier,
) {
    MiniBarChart(scores = scores, modifier = modifier, showDayLabels = true)
}
