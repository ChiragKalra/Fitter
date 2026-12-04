package com.bruhascended.fitapp.ui.score

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import java.text.SimpleDateFormat
import java.util.*

class ScoreFragment : Fragment() {

    private val viewModel: ScoreViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setContent {
            FitAppTheme {
                ScoreScreen(viewModel = viewModel, onLogScore = { dateMillis ->
                    val intent = Intent(requireContext(), LogScoreActivity::class.java).apply {
                        putExtra(LogScoreActivity.EXTRA_DATE_MILLIS, dateMillis)
                    }
                    startActivity(intent)
                })
            }
        }
    }
}

@Composable
internal fun ScoreScreen(
    viewModel: ScoreViewModel,
    onLogScore: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
    showHistory: Boolean = true,
) {
    val todayEntry by viewModel.todayEntry.collectAsState(null)
    val last30Days by viewModel.last30DaysFlow.collectAsState(emptyList())
    val bottomPadding = if (showHistory) {
        dimensionResource(R.dimen.main_bottom_nav_height) + 96.dp
    } else {
        32.dp
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 12.dp,
            end = 16.dp,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = "Daily Score",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colors.onBackground,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }

        // Today card
        item {
            TodayScoreCard(
                entry = todayEntry,
                onTap = { onLogScore(DailyScore.dayStartMillis(System.currentTimeMillis())) },
            )
        }

        // 30-day trend chart
        if (last30Days.isNotEmpty()) {
            item {
                TrendChartCard(scores = last30Days)
            }
        }

        if (showHistory) {
            item {
                Text(
                    text = "History",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colors.onBackground.copy(alpha = 0.7f),
                )
            }
        }

        if (showHistory && last30Days.isNotEmpty()) {
            items(last30Days.reversed(), key = { it.id }) { score ->
                ScoreHistoryCard(
                    score = score,
                    onTap = { onLogScore(score.dateMillis) },
                )
            }
        } else if (last30Days.isEmpty()) {
            item { EmptyState(onLogScore = { onLogScore(DailyScore.dayStartMillis(System.currentTimeMillis())) }) }
        }
    }
}

@Composable
private fun TodayScoreCard(entry: DailyScore?, onTap: () -> Unit) {
    val total = entry?.totalScore ?: 0
    val color = if (entry != null) scoreColor(total) else MaterialTheme.colors.onSurface.copy(alpha = 0.3f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap),
        shape = RoundedCornerShape(16.dp),
        elevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Score circle
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (entry != null) "$total" else "—",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = color,
                    )
                    if (entry != null) {
                        Text(text = "/100", fontSize = 11.sp, color = color.copy(alpha = 0.7f))
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Today",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colors.onSurface,
                )
                if (entry != null) {
                    Spacer(Modifier.height(6.dp))
                    CategoryDotsRow(entry)
                } else {
                    Text(
                        text = "Tap to log your score",
                        fontSize = 13.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryDotsRow(score: DailyScore) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ScoreCategory.entries.forEach { cat ->
            val value = score.categoryValue(cat)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    painter = painterResource(cat.iconRes),
                    contentDescription = cat.displayName,
                    tint = cat.color,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "${value * 5}",
                    fontSize = 12.sp,
                    color = cat.color,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun TrendChartCard(scores: List<DailyScore>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = 2.dp,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Last 30 days",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(bottom = 12.dp),
            )
            MiniBarChart(scores = scores, modifier = Modifier.fillMaxWidth().height(80.dp))
        }
    }
}

@Composable
private fun ScoreHistoryCard(score: DailyScore, onTap: () -> Unit) {
    val total = score.totalScore
    val color = scoreColor(total)
    val dateLabel = remember(score.dateMillis) {
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(score.dateMillis))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap),
        shape = RoundedCornerShape(14.dp),
        elevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Score badge
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$total",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = dateLabel,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colors.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                CategoryDotsRow(score)
                if (!score.note.isNullOrBlank()) {
                    Text(
                        text = score.note.orEmpty(),
                        fontSize = 12.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                        maxLines = 1,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onLogScore: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lucide_chart_column),
            contentDescription = null,
            tint = MaterialTheme.colors.onBackground.copy(alpha = 0.62f),
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = "No scores yet",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colors.onBackground,
        )
        Text(
            text = "Rate your Fitness, Diet, Productivity,\nPassion & Wellness each day.",
            fontSize = 14.sp,
            color = MaterialTheme.colors.onBackground.copy(alpha = 0.55f),
            lineHeight = 20.sp,
        )
        Button(
            onClick = onLogScore,
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("Log today's score")
        }
    }
}
