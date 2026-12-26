package com.personal.lingdong.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lingdong.data.model.MockSchemas
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.data.model.TravelSummary
import com.personal.lingdong.data.model.formatDurationSeconds
import com.personal.lingdong.ui.TripsUiState
import com.personal.lingdong.ui.theme.LingDongTheme
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

@Composable
fun TripsScreen(
    state: TripsUiState,
    activeCarId: String? = null,
    onLoadTrips: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onTripClick: (TravelSummary) -> Unit,
    onDismissDetail: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val colors = LocalLingDongColors.current
    var hideShortTrips by remember { mutableStateOf(false) }
    var selectedDateFilter by remember(state.selectedMonth) { mutableStateOf<String?>(null) }

    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    LaunchedEffect(activeCarId) {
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

    // 每日聚合数据（按日期升序，供顶部趋势柱状图使用）
    val dailyStats = remember(state.trips) {
        state.trips
            .groupBy { it.dateGroup }
            .filterKeys { it.length == 10 }
            .entries
            .sortedBy { it.key }
            .map { (date, list) ->
                DailyMileageStat(
                    date = date,
                    dayLabel = date.substring(8, 10).trimStart('0').ifEmpty { "0" },
                    totalKm = list.sumOf { it.mileageKm },
                    count = list.size
                )
            }
            .takeLast(14)
    }

    val nonShortCount = remember(state.trips) { state.trips.count { it.mileageKm >= 0.5 } }
    val filteredTrips = remember(state.trips, hideShortTrips, selectedDateFilter) {
        state.trips.filter { trip ->
            (!hideShortTrips || trip.mileageKm >= 0.5) &&
                (selectedDateFilter == null || trip.dateGroup == selectedDateFilter)
        }
    }
    val grouped = remember(filteredTrips) { filteredTrips.groupBy { it.dateGroup } }

    val longestKm = remember(state.trips) { state.trips.maxOfOrNull { it.mileageKm } ?: 0.0 }
    val avgSpeedMonth = remember(state.trips) {
        val valid = state.trips.filter { it.mileageKm >= 0.3 && it.averageSpeedKmh > 0.0 }
        if (valid.isEmpty()) 0.0 else valid.map { it.averageSpeedKmh }.average()
    }
    val activeDays = remember(state.trips) { state.trips.map { it.dateGroup }.distinct().count { it != "--" } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部标题与月份切换栏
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

        // 月度看板卡（核心 3 指标 + 副指标 + 每日里程柱状趋势图）
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = colors.bgSurface,
            border = BorderStroke(1.dp, colors.borderSubtle)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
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

                if (state.trips.isNotEmpty()) {
                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.65f))

                    // 副洞察指标条
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiniInsightChip(label = "骑行 $activeDays 天")
                        MiniInsightChip(label = String.format(Locale.CHINA, "最远 %.1f km", longestKm))
                        if (avgSpeedMonth > 0.0) {
                            MiniInsightChip(label = String.format(Locale.CHINA, "月均 %.1f km/h", avgSpeedMonth))
                        }
                    }

                    // 每日里程柱状趋势图（点击柱条可快速筛选当日）
                    if (dailyStats.size >= 2) {
                        val selectedStat = dailyStats.firstOrNull { it.date == selectedDateFilter }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (selectedStat != null) {
                                        "${selectedStat.date.substring(5)} · 共 ${String.format(Locale.CHINA, "%.1f", selectedStat.totalKm)} km（${selectedStat.count} 次）"
                                    } else {
                                        "近期每日里程（点击柱条按日筛选）"
                                    },
                                    style = LingDongType.CaptionTabular,
                                    color = if (selectedStat != null) colors.accentElectric else colors.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DailyMileageBarChart(
                                stats = dailyStats,
                                selectedDate = selectedDateFilter,
                                onToggleDate = { date ->
                                    selectedDateFilter = if (selectedDateFilter == date) null else date
                                }
                            )
                        }
                    }
                }
            }
        }

        // 快捷筛选胶囊条
        if (!state.isLoading && state.trips.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TripFilterPill(
                    label = "全部 (${state.trips.size})",
                    selected = !hideShortTrips && selectedDateFilter == null,
                    onClick = {
                        hideShortTrips = false
                        selectedDateFilter = null
                    }
                )
                TripFilterPill(
                    label = "隐藏挪车 <0.5km ($nonShortCount)",
                    selected = hideShortTrips,
                    onClick = { hideShortTrips = !hideShortTrips }
                )
                if (selectedDateFilter != null) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .clickable { selectedDateFilter = null },
                        shape = RoundedCornerShape(99.dp),
                        color = colors.accentElectric.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = selectedDateFilter!!.substring(5),
                                style = LingDongType.CaptionTabular,
                                color = colors.accentElectric,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "清除日期筛选",
                                tint = colors.accentElectric,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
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
            filteredTrips.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "当前筛选条件下暂无行程",
                            style = LingDongType.Body,
                            color = colors.textTertiary
                        )
                        OutlinedButton(
                            onClick = {
                                hideShortTrips = false
                                selectedDateFilter = null
                            },
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Text("查看全部行程", color = colors.accentElectric)
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    grouped.forEach { (date, dayTrips) ->
                        val dayKm = dayTrips.sumOf { it.mileageKm }
                        item(key = "header_$date") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatChineseDateWithWeekday(date),
                                    style = LingDongType.CaptionTabular,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textSecondary
                                )
                                Text(
                                    text = String.format(Locale.CHINA, "%d 次 · 共 %.1f km", dayTrips.size, dayKm),
                                    style = LingDongType.CaptionTabular,
                                    color = colors.textTertiary
                                )
                            }
                        }
                        itemsIndexed(
                            items = dayTrips,
                            key = { index, trip ->
                                trip.deviceTravelId.takeIf { it.isNotBlank() }?.let { "${it}_$index" }
                                    ?: "${date}_${trip.startTime}_${trip.endTime}_$index"
                            }
                        ) { _, trip ->
                            TripRowCard(trip = trip, onClick = { onTripClick(trip) })
                        }
                    }
                    item { Spacer(modifier = Modifier.height(10.dp)) }
                }
            }
        }
    }
}

private data class DailyMileageStat(
    val date: String,
    val dayLabel: String,
    val totalKm: Double,
    val count: Int
)

@Composable
private fun DailyMileageBarChart(
    stats: List<DailyMileageStat>,
    selectedDate: String?,
    onToggleDate: (String) -> Unit
) {
    val colors = LocalLingDongColors.current
    val maxKm = (stats.maxOfOrNull { it.totalKm } ?: 1.0).coerceAtLeast(1.0)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        stats.forEach { item ->
            val isSelected = selectedDate == item.date
            val isDimmed = selectedDate != null && !isSelected
            val fraction = (item.totalKm / maxKm).toFloat().coerceIn(0.10f, 1f)
            val barColor = when {
                isSelected -> colors.accentElectric
                isDimmed -> colors.accentElectric.copy(alpha = 0.22f)
                else -> colors.accentElectric.copy(alpha = 0.72f)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onToggleDate(item.date) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .fillMaxHeight(fraction)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(barColor)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = item.dayLabel,
                    fontSize = 10.sp,
                    color = if (isSelected) colors.accentElectric else colors.textTertiary,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MiniInsightChip(label: String) {
    val colors = LocalLingDongColors.current
    Text(
        text = label,
        style = LingDongType.CaptionTabular,
        color = colors.textSecondary,
        maxLines = 1
    )
}

@Composable
private fun TripFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalLingDongColors.current
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(99.dp),
        color = if (selected) colors.accentElectric.copy(alpha = 0.14f) else colors.bgSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) colors.accentElectric.copy(alpha = 0.55f) else colors.borderSubtle
        )
    ) {
        Text(
            text = label,
            style = LingDongType.Caption,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.accentElectric else colors.textSecondary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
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
 * 视觉分层的行程卡片：
 * 左侧里程分级色条 + 时间段/徽章/大号里程 + 清晰指标行 + 电量消耗可视化条/地址
 */
@Composable
private fun TripRowCard(
    trip: TravelSummary,
    onClick: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val isShort = trip.mileageKm < 0.5
    val isLong = trip.mileageKm >= 10.0
    val accentBarColor = when {
        isShort -> colors.textTertiary.copy(alpha = 0.35f)
        isLong -> colors.warning
        else -> colors.accentElectric
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(start = 12.dp, end = 14.dp, top = 13.dp, bottom = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧里程分级细色条
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(99.dp))
                    .background(accentBarColor)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 第 1 行：时间段 + 分级标签 + 右侧大号里程 + 箭头
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = trip.timeRangeText.ifBlank { "--" },
                            style = LingDongType.CardTitle.copy(fontFeatureSettings = "tnum"),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isLong || isShort) {
                            val badgeText = if (isLong) "长途" else "短途"
                            val badgeColor = if (isLong) colors.warning else colors.textTertiary
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeColor.copy(alpha = 0.13f)
                            ) {
                                Text(
                                    text = badgeText,
                                    fontSize = 10.sp,
                                    color = badgeColor,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = String.format(Locale.CHINA, "%.1f", trip.mileageKm),
                                style = LingDongType.StatValue,
                                color = if (isShort) colors.textSecondary else accentBarColor,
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
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "查看轨迹",
                            tint = colors.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // 第 2 行：时长 · 均速 · 极速（紧凑等宽胶囊感排版）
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

                // 第 3 行：电量可视化消耗条 + 简洁文字地址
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // 迷你电量进度条（存在起止电量时绘制）
                                if (trip.startAllowance != null && trip.endAllowance != null) {
                                    val endFrac = (trip.endAllowance.coerceIn(0, 100)) / 100f
                                    Box(
                                        modifier = Modifier
                                            .width(28.dp)
                                            .height(5.dp)
                                            .clip(CircleShape)
                                            .background(colors.bgSurfaceElevated)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(endFrac)
                                                .fillMaxHeight()
                                                .clip(CircleShape)
                                                .background(
                                                    if (trip.endAllowance <= 20) colors.warning else colors.accentElectric.copy(alpha = 0.8f)
                                                )
                                        )
                                    }
                                }
                                Text(
                                    text = energyText,
                                    style = LingDongType.CaptionTabular,
                                    color = colors.textTertiary,
                                    maxLines = 1
                                )
                            }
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
}

private fun formatChineseDateWithWeekday(dateStr: String): String {
    if (dateStr.length != 10) return dateStr
    return runCatching {
        val d = LocalDate.parse(dateStr)
        val weekday = when (d.dayOfWeek) {
            DayOfWeek.MONDAY -> "周一"
            DayOfWeek.TUESDAY -> "周二"
            DayOfWeek.WEDNESDAY -> "周三"
            DayOfWeek.THURSDAY -> "周四"
            DayOfWeek.FRIDAY -> "周五"
            DayOfWeek.SATURDAY -> "周六"
            DayOfWeek.SUNDAY -> "周日"
            else -> ""
        }
        "${d.monthValue}月${d.dayOfMonth}日 · $weekday"
    }.getOrDefault(dateStr)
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
