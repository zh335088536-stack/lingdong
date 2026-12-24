package com.personal.lingdong.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.personal.lingdong.data.model.MockSchemas
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.data.model.TravelSummary
import com.personal.lingdong.data.model.formatDurationSeconds
import com.personal.lingdong.ui.TripsUiState
import com.personal.lingdong.ui.theme.LingDongTheme
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import java.util.Locale

@Composable
fun TripsScreen(
    state: TripsUiState,
    onLoadTrips: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onTripClick: (TravelSummary) -> Unit,
    onDismissDetail: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val colors = LocalLingDongColors.current

    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    LaunchedEffect(Unit) {
        if (state.trips.isEmpty() && !state.isLoading && state.errorMessage == null) {
            onLoadTrips()
        }
    }

    if (state.selectedTrip != null) {
        AmapTripTrackSheet(
            trip = state.selectedTrip,
            isLoading = state.isDetailLoading,
            points = state.trackPoints,
            error = state.detailError,
            onRetry = { onTripClick(state.selectedTrip) },
            onDismiss = onDismissDetail
        )
    }

    val totalMileageKm = state.pageTotalMileageKm
        ?: state.monthRecord?.totalMileageKm
        ?: state.trips.sumOf { it.mileageKm }
    val tripCount = if (state.trips.isNotEmpty()) state.trips.size else (state.monthRecord?.tripCount ?: 0)
    val totalTimeSec = state.pageTotalTimeSeconds?.takeIf { it > 0L }
        ?: state.monthRecord?.totalTimeSeconds?.takeIf { it > 0L }
        ?: state.trips.sumOf { it.durationSeconds }
    val grouped = state.trips.groupBy { it.dateGroup }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回车况",
                            tint = colors.textPrimary
                        )
                    }
                }
                Text("行程", style = LingDongType.ScreenTitle, color = colors.textPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevMonth, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "上月", tint = colors.textSecondary)
                }
                Text(
                    text = state.selectedMonth,
                    style = LingDongType.BodyTabular,
                    color = colors.textPrimary
                )
                IconButton(onClick = onNextMonth, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "下月", tint = colors.textSecondary)
                }
                IconButton(onClick = onLoadTrips, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = colors.textSecondary)
                }
            }
        }

        // 月度汇总三列卡
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = colors.bgSurface,
            border = BorderStroke(1.dp, colors.borderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStatColumn(
                    label = "总里程",
                    value = String.format(Locale.CHINA, "%.1f", totalMileageKm),
                    unit = "km"
                )
                SummaryStatColumn(
                    label = "骑行次数",
                    value = "$tripCount",
                    unit = "次"
                )
                SummaryStatColumn(
                    label = "总时长",
                    value = formatDurationSeconds(totalTimeSec),
                    unit = ""
                )
            }
        }

        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accentElectric)
                }
            }
            !state.errorMessage.isNullOrBlank() -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.bgSurface,
                    border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = state.errorMessage, style = LingDongType.Body, color = colors.danger)
                        OutlinedButton(
                            onClick = onLoadTrips,
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Text("重新加载", color = colors.accentElectric)
                        }
                    }
                }
            }
            state.trips.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${state.selectedMonth} 暂无骑行记录",
                            style = LingDongType.Body,
                            color = colors.textTertiary
                        )
                        OutlinedButton(
                            onClick = onLoadTrips,
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Text("刷新", color = colors.textSecondary)
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    grouped.forEach { (date, dayTrips) ->
                        item(key = "header_$date") {
                            Text(
                                text = date,
                                style = LingDongType.CaptionTabular,
                                color = colors.textTertiary,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                            )
                        }
                        itemsIndexed(
                            items = dayTrips,
                            key = { index, trip -> "${date}_${index}_${trip.deviceTravelId}" }
                        ) { _, trip ->
                            TripRowCard(trip = trip, onClick = { onTripClick(trip) })
                        }
                    }
                    item { Spacer(modifier = Modifier.height(8.dp)) }
                }
            }
        }
    }
}

@Composable
private fun SummaryStatColumn(label: String, value: String, unit: String) {
    val colors = LocalLingDongColors.current
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, style = LingDongType.Caption, color = colors.textSecondary, maxLines = 1)
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(text = value, style = LingDongType.StatValue, color = colors.textPrimary, maxLines = 1)
            if (unit.isNotBlank()) {
                Text(
                    text = unit,
                    style = LingDongType.Caption,
                    color = colors.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }
    }
}

/**
 * 严格三行防折行排版：
 * 第1行：左侧时间段，右侧大号等宽里程 km
 * 第2行：时长 · 均速 X.X · 极速 XX km/h（短单位合并，maxLines = 1）
 * 第3行：98% → 61% (-37%) + 右侧简洁文字地址（绝不显示裸经纬度）
 */
@Composable
private fun TripRowCard(
    trip: TravelSummary,
    onClick: () -> Unit
) {
    val colors = LocalLingDongColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 第 1 行：时间段 + 大号里程
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = trip.timeRangeText.ifBlank { "--" },
                    style = LingDongType.CardTitle.copy(fontFeatureSettings = "tnum"),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = String.format(Locale.CHINA, "%.1f", trip.mileageKm),
                        style = LingDongType.StatValue,
                        color = colors.accentElectric,
                        maxLines = 1
                    )
                    Text(
                        text = "km",
                        style = LingDongType.Caption,
                        color = colors.textSecondary,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }

            // 第 2 行：时长 · 均速 · 极速（短单位合并，严格单行不换行）
            val line2 = buildString {
                append(trip.durationText)
                append(String.format(Locale.CHINA, " · 均速 %.1f", trip.averageSpeedKmh))
                if (trip.maxSpeedKmh != null) {
                    append(" · 极速 ${trip.maxSpeedKmh} km/h")
                } else {
                    append(" km/h")
                }
            }
            Text(
                text = line2,
                style = LingDongType.CaptionTabular,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // 第 3 行：电量消耗 + 简洁文字地址（仅当有效文字地址非空时显示）
            val energyText = when {
                trip.startAllowance != null && trip.endAllowance != null -> {
                    val delta = trip.consumeAllowance?.let { " (-$it%)" }.orEmpty()
                    "${trip.startAllowance}% → ${trip.endAllowance}%$delta"
                }
                trip.consumeAllowance != null -> "耗电 -${trip.consumeAllowance}%"
                else -> null
            }
            val cleanAddr = when {
                !trip.startAddress.isNullOrBlank() && !trip.endAddress.isNullOrBlank() ->
                    "${trip.startAddress} → ${trip.endAddress}"
                !trip.endAddress.isNullOrBlank() -> trip.endAddress
                !trip.startAddress.isNullOrBlank() -> trip.startAddress
                else -> null
            }

            if (energyText != null || cleanAddr != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (energyText != null) {
                        Text(
                            text = energyText,
                            style = LingDongType.CaptionTabular,
                            color = colors.textTertiary,
                            maxLines = 1
                        )
                    }
                    if (cleanAddr != null) {
                        Text(
                            text = cleanAddr,
                            style = LingDongType.Caption,
                            color = colors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF090B0E)
@Composable
private fun TripsScreenPreview() {
    LingDongTheme(themeMode = ThemeMode.DARK) {
        TripsScreen(
            state = TripsUiState(
                selectedMonth = "2026-12",
                monthRecord = MockSchemas.monthRecord,
                pageTotalMileageKm = 425.5,
                pageTotalTimeSeconds = 68_030L,
                trips = MockSchemas.trips
            ),
            onLoadTrips = {},
            onPrevMonth = {},
            onNextMonth = {},
            onTripClick = {},
            onDismissDetail = {}
        )
    }
}
