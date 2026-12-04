package com.bruhascended.fitapp.ui.settings.costing

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Card
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.bruhascended.db.food.entities.GeminiCallRecord
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CostingDashboardFragment : Fragment() {

    private val viewModel: CostingDashboardViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setContent {
            FitAppTheme {
                CostingDashboardScreen(viewModel = viewModel)
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateToolbarTitle()
    }

    override fun onResume() {
        super.onResume()
        updateToolbarTitle()
    }

    private fun updateToolbarTitle() {
        (requireActivity() as? AppCompatActivity)
            ?.supportActionBar
            ?.title = getString(R.string.settings_section_costing_title)
    }
}

@Composable
private fun CostingDashboardScreen(viewModel: CostingDashboardViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    CostingDashboardContent(
        uiState = uiState,
        onFilterSelected = viewModel::selectFilter,
    )
}

@Composable
private fun CostingDashboardContent(
    uiState: CostingDashboardUiState,
    onFilterSelected: (CostingDateFilter) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colors.background),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            CostingFilterRow(
                selectedFilter = uiState.selectedFilter,
                onFilterSelected = onFilterSelected,
            )
        }
        item {
            CostingSummaryGrid(uiState = uiState)
        }
        item {
            RequestBreakdownRow(stats = uiState.selectedStats)
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Requests",
                    color = MaterialTheme.colors.onBackground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = uiState.selectedFilter.rangeLabel,
                    color = MaterialTheme.colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 13.sp,
                )
            }
        }
        if (uiState.filteredRecords.isEmpty()) {
            item {
                EmptyRequestsCard()
            }
        } else {
            items(
                items = uiState.filteredRecords,
                key = { record ->
                    record.id?.toString() ?: "${record.timestamp}-${record.promptType}-${record.model}"
                },
            ) { record ->
                GeminiRequestCard(record = record)
            }
        }
    }
}

@Composable
private fun CostingFilterRow(
    selectedFilter: CostingDateFilter,
    onFilterSelected: (CostingDateFilter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CostingDateFilter.entries.forEach { filter ->
            val selected = filter == selectedFilter
            Button(
                onClick = { onFilterSelected(filter) },
                shape = RoundedCornerShape(8.dp),
                elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = if (selected) MaterialTheme.colors.primary else MaterialTheme.colors.surface,
                    contentColor = if (selected) MaterialTheme.colors.onPrimary else MaterialTheme.colors.onSurface,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.height(40.dp),
            ) {
                Text(text = filter.chipLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CostingSummaryGrid(uiState: CostingDashboardUiState) {
    val selectedStats = uiState.selectedStats
    val allTimeStats = uiState.allTimeStats
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CostMetricCard(
                label = "Gemini spend",
                value = formatUsd(selectedStats.totalCostUsd),
                detail = "${selectedStats.requestCount} requests",
                modifier = Modifier.weight(1f),
            )
            CostMetricCard(
                label = "Gemini all-time",
                value = formatUsd(allTimeStats.totalCostUsd),
                detail = "${allTimeStats.requestCount} total",
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CostMetricCard(
                label = "Gemini avg",
                value = formatUsd(selectedStats.averageCostUsd),
                detail = uiState.selectedFilter.rangeLabel,
                modifier = Modifier.weight(1f),
            )
            CostMetricCard(
                label = "Tokens",
                value = formatCompactNumber(selectedStats.totalTokens),
                detail = "${formatCompactNumber(selectedStats.inputTokens)} in / ${formatCompactNumber(selectedStats.outputTokens)} out",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CostMetricCard(
    label: String,
    value: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.height(104.dp),
        shape = RoundedCornerShape(8.dp),
        elevation = 1.dp,
        backgroundColor = MaterialTheme.colors.surface,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.64f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                color = MaterialTheme.colors.onSurface,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.56f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RequestBreakdownRow(stats: GeminiCostStats) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BreakdownPill(label = "Success", value = stats.successCount.toString(), color = Color(0xFF2E7D32))
        BreakdownPill(label = "Failed", value = stats.failedCount.toString(), color = Color(0xFFC62828))
        BreakdownPill(label = "Fallback", value = stats.fallbackCount.toString(), color = MaterialTheme.colors.primary)
        BreakdownPill(label = "Search used", value = stats.braveSearchUsageCount.toString(), color = Color(0xFF1565C0))
    }
}

@Composable
private fun BreakdownPill(label: String, value: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(text = label, color = MaterialTheme.colors.onSurface, fontSize = 12.sp)
            Text(text = value, color = MaterialTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun GeminiRequestCard(record: GeminiCallRecord) {
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault()) }
    val statusColor = if (record.status.equals("SUCCESS", ignoreCase = true)) {
        Color(0xFF2E7D32)
    } else {
        Color(0xFFC62828)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        elevation = 1.dp,
        backgroundColor = MaterialTheme.colors.surface,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = humanizePromptType(record.promptType),
                        color = MaterialTheme.colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = record.model,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.58f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = formatUsd(record.costInUsd),
                    color = MaterialTheme.colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(status = record.status, color = statusColor)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = dateFormatter.format(Date(record.timestamp)),
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.58f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DetailChip("Input", formatCompactNumber((record.inputTokens ?: 0).toLong()))
                DetailChip("Output", formatCompactNumber((record.outputTokens ?: 0).toLong()))
                if (record.isFallbackTriggered) DetailChip("Fallback", "Yes")
                if (record.isBraveSearchUsed) DetailChip("Search", "Free")
            }
            val error = record.errorMessage?.takeIf { it.isNotBlank() }
            if (error != null) {
                Text(
                    text = error.take(180),
                    color = statusColor,
                    fontSize = 12.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatusPill(status: String, color: Color) {
    Surface(shape = RoundedCornerShape(8.dp), color = color.copy(alpha = 0.12f)) {
        Text(
            text = status.lowercase(Locale.getDefault()).replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
            },
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DetailChip(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colors.onSurface.copy(alpha = 0.07f),
    ) {
        Text(
            text = "$label $value",
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f),
            fontSize = 11.sp,
            modifier = Modifier
                .widthIn(min = 64.dp)
                .padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun EmptyRequestsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        elevation = 1.dp,
        backgroundColor = MaterialTheme.colors.surface,
    ) {
        Text(
            text = "No Gemini requests in this period.",
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.62f),
            fontSize = 14.sp,
            modifier = Modifier.padding(18.dp),
        )
    }
}

private fun formatUsd(amount: Double): String =
    when {
        amount == 0.0 -> "$0.00"
        amount < 0.01 -> String.format(Locale.US, "$%.4f", amount)
        else -> NumberFormat.getCurrencyInstance(Locale.US).format(amount)
    }

private fun formatCompactNumber(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

private fun humanizePromptType(promptType: String): String =
    promptType
        .split('_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.lowercase(Locale.getDefault()).replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
            }
        }
