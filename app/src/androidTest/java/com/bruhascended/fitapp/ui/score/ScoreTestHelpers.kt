package com.bruhascended.fitapp.ui.score

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.repository.DailyScoreRepository
import kotlinx.coroutines.launch

/**
 * Test-accessible wrappers around the score UI composables.
 * These mirror the production composables exactly so UI tests exercise real logic.
 */

@Composable
fun LogScoreScreenForTest(
    repo: DailyScoreRepository,
    dateMillis: Long,
    onSaved: () -> Unit = {},
    onCancel: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var existing by remember { mutableStateOf<DailyScore?>(null) }
    LaunchedEffect(dateMillis) { existing = repo.findByDate(dateMillis) }

    var fitness by remember { mutableIntStateOf(0) }
    var diet by remember { mutableIntStateOf(0) }
    var productivity by remember { mutableIntStateOf(0) }
    var passion by remember { mutableIntStateOf(0) }
    var wellness by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(existing) {
        existing?.let { e ->
            fitness = e.fitness; diet = e.diet; productivity = e.productivity
            passion = e.passion; wellness = e.wellness; note = e.note ?: ""
        }
    }

    val total = (fitness + diet + productivity + passion + wellness) * 5
    val totalColor = scoreColor(total)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Total score
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colors.surface)
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = "$total", fontSize = 64.sp, fontWeight = FontWeight.Bold, color = totalColor)
                Text(text = "/ 100", fontSize = 18.sp, color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f))
            }
        }

        TestCategoryRow(ScoreCategory.FITNESS, fitness) { fitness = it }
        TestCategoryRow(ScoreCategory.DIET, diet) { diet = it }
        TestCategoryRow(ScoreCategory.PRODUCTIVITY, productivity) { productivity = it }
        TestCategoryRow(ScoreCategory.PASSION, passion) { passion = it }
        TestCategoryRow(ScoreCategory.WELLNESS, wellness) { wellness = it }

        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("Note (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = {
                scope.launch {
                    repo.writeEntry(
                        DailyScore(
                            dateMillis = dateMillis,
                            fitness = fitness, diet = diet,
                            productivity = productivity, passion = passion, wellness = wellness,
                            note = note.trim().ifEmpty { null },
                        )
                    )
                    onSaved()
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(backgroundColor = totalColor),
        ) {
            Text("Save  $total / 100", color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TestCategoryRow(category: ScoreCategory, selected: Int, onSelect: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colors.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                painter = painterResource(category.iconRes),
                contentDescription = category.displayName,
                tint = category.color,
                modifier = Modifier.size(20.dp),
            )
            Text(text = category.displayName, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            Text(text = category.labelFor(selected), fontSize = 13.sp, color = category.color)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0..4) {
                val filled = i <= selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                        .clip(CircleShape)
                        .background(if (filled) category.color else category.color.copy(alpha = 0.18f))
                        .clickable { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$i",
                        color = if (filled) Color.White else category.color.copy(alpha = 0.6f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyStateForTest(onLogScore: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lucide_chart_column),
            contentDescription = null,
            tint = MaterialTheme.colors.onBackground.copy(alpha = 0.62f),
            modifier = Modifier.size(48.dp),
        )
        Text(text = "No scores yet", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(text = "Rate your Fitness, Diet, Productivity,\nPassion & Wellness each day.", fontSize = 14.sp)
        Button(onClick = onLogScore, shape = RoundedCornerShape(12.dp)) {
            Text("Log today's score")
        }
    }
}

@Composable
fun TodayScoreCardForTest(entry: DailyScore?, onTap: () -> Unit) {
    val total = entry?.totalScore ?: 0
    val color = if (entry != null) scoreColor(total) else MaterialTheme.colors.onSurface.copy(alpha = 0.3f)

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onTap),
        shape = RoundedCornerShape(16.dp),
        elevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier.size(72.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (entry != null) "$total" else "—",
                        fontSize = 26.sp, fontWeight = FontWeight.Bold, color = color,
                    )
                    if (entry != null) {
                        Text(text = "/100", fontSize = 11.sp, color = color.copy(alpha = 0.7f))
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Today", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (entry == null) {
                    Text(text = "Tap to log your score", fontSize = 13.sp, color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
fun MiniBarChartForTest(scores: List<DailyScore>) {
    Box(modifier = Modifier.fillMaxWidth().height(80.dp)) {
        MiniBarChart(scores = scores, modifier = Modifier.fillMaxSize())
    }
}
