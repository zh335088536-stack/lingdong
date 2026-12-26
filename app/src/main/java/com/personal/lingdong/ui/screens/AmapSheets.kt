package com.personal.lingdong.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.CircleOptions
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions
import com.personal.lingdong.BuildConfig
import com.personal.lingdong.data.model.FenceData
import com.personal.lingdong.data.model.TravelSummary
import com.personal.lingdong.data.model.TravelTrackPoint
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 高德 3D 地图：车辆实时定位页（直传台铃 GCJ-02 坐标，无需转 WGS-84）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmapVehicleLocationSheet(
    lat: Double?,
    lng: Double?,
    isOnline: Boolean,
    isGps: Boolean,
    gpsReportTime: String?,
    resolvedAddress: String?,
    carName: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasValid = lat != null && lng != null && lat in 3.0..54.0 && lng in 73.0..136.0
    val hasKey = remember(context) { hasAmapApiKey(context) }
    val formattedDetailTime = remember(gpsReportTime) { formatDetailReportTime(gpsReportTime) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.bgSurface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("车辆位置", style = LingDongType.ScreenTitle, color = colors.textPrimary)
                    Text(
                        text = "${if (isOnline) "在线" else "离线"} · ${if (isGps) "GPS" else "基站"} · $formattedDetailTime",
                        style = LingDongType.CaptionTabular,
                        color = colors.textSecondary
                    )
                }
                IconButton(onClick = onRefresh, enabled = !isRefreshing) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accentElectric)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新位置", tint = colors.accentElectric)
                    }
                }
            }

            if (!hasKey) {
                Text(
                    text = "提示：尚未配置 AMAP_API_KEY，高德底图瓦片可能无法加载，但仍可一键唤起外部导航。",
                    style = LingDongType.Caption,
                    color = colors.warning
                )
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                if (hasValid) {
                    val lifecycleOwner = LocalLifecycleOwner.current
                    val mapView = remember {
                        MapView(context).apply { onCreate(Bundle()) }
                    }
                    DisposableEffect(lifecycleOwner, mapView) {
                        var destroyed = false
                        val observer = LifecycleEventObserver { _, event ->
                            if (destroyed) return@LifecycleEventObserver
                            when (event) {
                                Lifecycle.Event.ON_RESUME -> runCatching { mapView.onResume() }
                                Lifecycle.Event.ON_PAUSE -> runCatching { mapView.onPause() }
                                else -> Unit
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            destroyed = true
                            lifecycleOwner.lifecycle.removeObserver(observer)
                            runCatching {
                                mapView.onPause()
                                mapView.onDestroy()
                            }
                        }
                    }
                    val (gcjLat, gcjLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(lat, lng)
                    val target = LatLng(gcjLat, gcjLng)
                    var lastRenderedKey by remember { mutableStateOf<String?>(null) }
                    val renderKey = "${gcjLat}_${gcjLng}_${resolvedAddress.orEmpty()}"
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(22.dp)),
                        factory = { mapView },
                        update = { view ->
                            if (lastRenderedKey != renderKey) {
                                lastRenderedKey = renderKey
                                val aMap = view.map
                                aMap.clear()
                                aMap.addMarker(
                                    MarkerOptions()
                                        .position(target)
                                        .title(carName)
                                        .snippet(resolvedAddress ?: "车辆当前位置")
                                )
                                aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(target, 16.5f))
                            }
                        }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无有效 GPS 坐标", style = LingDongType.Body, color = colors.textTertiary)
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = resolvedAddress?.takeIf { it.isNotBlank() }
                            ?: if (hasValid) "已定位到车辆位置，点击下方按钮启动导航" else "等待车辆上报位置",
                        style = LingDongType.Body,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Button(
                        onClick = {
                            if (hasValid) {
                                launchExternalAmapNavigation(context, lat, lng, carName)
                            }
                        },
                        enabled = hasValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentElectric,
                            contentColor = colors.bgCanvas
                        )
                    ) {
                        Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("调起高德 / 系统导航", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/**
 * 高德 3D 地图：行程轨迹回放页（完整 Polyline + 起终点 Marker + 播放/暂停动画联动时间与速度）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmapTripTrackSheet(
    trip: TravelSummary,
    isLoading: Boolean,
    points: List<TravelTrackPoint>,
    error: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentArgb = colors.accentElectric.toArgb()

    val gcjPoints = remember(points) {
        points.map {
            val (gLat, gLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(it.lat, it.lng)
            LatLng(gLat, gLng)
        }
    }
    var isPlaying by remember { mutableStateOf(false) }
    var playbackIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPlaying, gcjPoints.size) {
        if (!isPlaying || gcjPoints.size < 2) return@LaunchedEffect
        val stepDelayMs = (4000L / gcjPoints.size.coerceAtLeast(1)).coerceIn(60L, 450L)
        while (isPlaying && playbackIndex < gcjPoints.lastIndex) {
            delay(stepDelayMs)
            playbackIndex++
        }
        if (playbackIndex >= gcjPoints.lastIndex) {
            isPlaying = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.bgSurface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("行程轨迹回放 · ${trip.dateGroup}", style = LingDongType.ScreenTitle, color = colors.textPrimary)
                    val curPt = points.getOrNull(playbackIndex)
                    Text(
                        text = if (curPt != null) {
                            "${curPt.time} · 轨迹点 ${playbackIndex + 1}/${points.size}"
                        } else {
                            "${trip.timeRangeText} · 轨迹点 ${points.size} 个"
                        },
                        style = LingDongType.CaptionTabular,
                        color = colors.textSecondary
                    )
                }

                if (gcjPoints.size >= 2) {
                    IconButton(
                        onClick = {
                            if (!isPlaying && playbackIndex >= gcjPoints.lastIndex) {
                                playbackIndex = 0
                            }
                            isPlaying = !isPlaying
                        }
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停回放" else "播放轨迹",
                            tint = colors.accentElectric
                        )
                    }
                } else if (!error.isNullOrBlank()) {
                    OutlinedButton(onClick = onRetry, border = BorderStroke(1.dp, colors.borderSubtle)) {
                        Text("重试", color = colors.accentElectric)
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(330.dp),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        isLoading -> CircularProgressIndicator(color = colors.accentElectric)
                        !error.isNullOrBlank() -> Text(text = error, style = LingDongType.Body, color = colors.danger, modifier = Modifier.padding(16.dp))
                        gcjPoints.isEmpty() -> Text("暂无轨迹点", style = LingDongType.Body, color = colors.textTertiary)
                        else -> {
                            val lifecycleOwner = LocalLifecycleOwner.current
                            val mapView = remember { MapView(context).apply { onCreate(Bundle()) } }
                            var playbackMarker by remember(trip.deviceTravelId, gcjPoints) { mutableStateOf<Marker?>(null) }
                            var routeDrawn by remember(trip.deviceTravelId, gcjPoints) { mutableStateOf(false) }

                            DisposableEffect(lifecycleOwner, mapView) {
                                var destroyed = false
                                val observer = LifecycleEventObserver { _, event ->
                                    if (destroyed) return@LifecycleEventObserver
                                    when (event) {
                                        Lifecycle.Event.ON_RESUME -> runCatching { mapView.onResume() }
                                        Lifecycle.Event.ON_PAUSE -> runCatching { mapView.onPause() }
                                        else -> Unit
                                    }
                                }
                                lifecycleOwner.lifecycle.addObserver(observer)
                                onDispose {
                                    destroyed = true
                                    lifecycleOwner.lifecycle.removeObserver(observer)
                                    runCatching {
                                        mapView.onPause()
                                        mapView.onDestroy()
                                    }
                                }
                            }

                            AndroidView(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(22.dp)),
                                factory = { mapView },
                                update = { view ->
                                    val aMap = view.map
                                    if (!routeDrawn) {
                                        aMap.clear()
                                        if (gcjPoints.size >= 2) {
                                            aMap.addPolyline(
                                                PolylineOptions()
                                                    .addAll(gcjPoints)
                                                    .width(12f)
                                                    .color(accentArgb)
                                            )
                                        }
                                        gcjPoints.firstOrNull()?.let { start ->
                                            aMap.addMarker(MarkerOptions().position(start).title("起点"))
                                        }
                                        gcjPoints.lastOrNull()?.let { end ->
                                            aMap.addMarker(MarkerOptions().position(end).title("终点"))
                                        }
                                        playbackMarker = gcjPoints.firstOrNull()?.let { first ->
                                            aMap.addMarker(MarkerOptions().position(first).title("回放位置"))
                                        }
                                        if (gcjPoints.size >= 2) {
                                            val builder = LatLngBounds.Builder()
                                            gcjPoints.forEach { builder.include(it) }
                                            runCatching {
                                                aMap.moveCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 80))
                                            }
                                        } else {
                                            gcjPoints.firstOrNull()?.let {
                                                aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(it, 16f))
                                            }
                                        }
                                        routeDrawn = true
                                    }

                                    gcjPoints.getOrNull(playbackIndex)?.let { cur ->
                                        playbackMarker?.position = cur
                                    }
                                }
                            )
                        }
                    }
                }
            }

            if (gcjPoints.size >= 2) {
                Slider(
                    value = playbackIndex.toFloat(),
                    onValueChange = {
                        isPlaying = false
                        playbackIndex = it.toInt().coerceIn(0, gcjPoints.lastIndex)
                    },
                    valueRange = 0f..gcjPoints.lastIndex.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentElectric,
                        activeTrackColor = colors.accentElectric,
                        inactiveTrackColor = colors.bgSurfaceElevated
                    )
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        AmapMetric("里程", String.format(Locale.CHINA, "%.1f km", trip.mileageKm))
                        AmapMetric("时长", trip.durationText)
                        AmapMetric("均速", String.format(Locale.CHINA, "%.1f", trip.averageSpeedKmh))
                        AmapMetric("极速", trip.maxSpeedKmh?.let { "$it km/h" } ?: "--")
                        AmapMetric("耗电", trip.consumeAllowance?.let { "-$it%" } ?: "--")
                    }

                    if (!trip.startAddress.isNullOrBlank() || !trip.endAddress.isNullOrBlank()) {
                        Text(
                            text = "${trip.startAddress ?: "起点"} → ${trip.endAddress ?: "终点"}",
                            style = LingDongType.Caption,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/**
 * 高德 3D 地图：电子围栏可视化编辑页（Circle + 可拖动/点击选中心点 + 100m-2000m 半径滑块）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmapFenceSheet(
    fence: FenceData?,
    fallbackLat: Double?,
    fallbackLng: Double?,
    isLoading: Boolean,
    isSaving: Boolean,
    feedback: String?,
    onRefresh: () -> Unit,
    onSave: (enabled: Boolean, lat: Double, lng: Double, radius: Int, timeFr: String, timeTo: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentArgb = colors.accentElectric.toArgb()
    val fillArgb = colors.accentElectric.copy(alpha = 0.16f).toArgb()

    val minRadius = (fence?.fenceRadiusMin ?: 100).coerceAtLeast(100)
    val maxRadius = (fence?.fenceRadiusMax ?: 1000).coerceIn(minRadius + 100, 5000)

    fun isValidCoord(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat in 3.0..54.0 && lng in 73.0..136.0

    val hasVehicleCoord = isValidCoord(fallbackLat, fallbackLng)
    val initialWgsLat = when {
        isValidCoord(fence?.lat, fence?.lng) -> fence!!.lat
        hasVehicleCoord -> fallbackLat!!
        else -> 39.9042
    }
    val initialWgsLng = when {
        isValidCoord(fence?.lat, fence?.lng) -> fence!!.lng
        hasVehicleCoord -> fallbackLng!!
        else -> 116.4074
    }
    val initialGcj = remember(initialWgsLat, initialWgsLng) {
        com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(initialWgsLat, initialWgsLng)
    }

    var enabled by remember { mutableStateOf(fence?.fenceSwitch ?: false) }
    var centerLat by remember { mutableDoubleStateOf(initialGcj.first) }
    var centerLng by remember { mutableDoubleStateOf(initialGcj.second) }
    var radius by remember { mutableFloatStateOf((fence?.fenceRadius ?: minRadius).coerceIn(minRadius, maxRadius).toFloat()) }
    var timeFr by remember { mutableStateOf(fence?.fenceTimeFr ?: "00:00") }
    var timeTo by remember { mutableStateOf(fence?.fenceTimeTo ?: "23:59") }

    // 仅在 fence 对象变更时同步服务端配置，避免 45s 后台轮询 fallbackLat 变化冲掉用户正在编辑的内容
    LaunchedEffect(fence) {
        if (fence != null) {
            val effLat = when {
                isValidCoord(fence.lat, fence.lng) -> fence.lat
                isValidCoord(fallbackLat, fallbackLng) -> fallbackLat!!
                else -> null
            }
            val effLng = when {
                isValidCoord(fence.lat, fence.lng) -> fence.lng
                isValidCoord(fallbackLat, fallbackLng) -> fallbackLng!!
                else -> null
            }
            if (effLat != null && effLng != null) {
                val (gLat, gLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(effLat, effLng)
                centerLat = gLat
                centerLng = gLng
            }
            enabled = fence.fenceSwitch
            radius = fence.fenceRadius.coerceIn(minRadius, maxRadius).toFloat()
            timeFr = fence.fenceTimeFr
            timeTo = fence.fenceTimeTo
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.bgSurface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("电子围栏", style = LingDongType.ScreenTitle, color = colors.textPrimary)
                    Text("点击或拖动地图标记可调整围栏中心点", style = LingDongType.Caption, color = colors.textSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (hasVehicleCoord) {
                        TextButton(
                            onClick = {
                                val (gLat, gLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(fallbackLat!!, fallbackLng!!)
                                centerLat = gLat
                                centerLng = gLng
                            }
                        ) {
                            Text("车辆位置", color = colors.accentElectric)
                        }
                    }
                    TextButton(onClick = onRefresh, enabled = !isLoading) {
                        Text(if (isLoading) "同步中..." else "刷新", color = colors.accentElectric)
                    }
                }
            }

            // 高德地图 Circle + 可拖动中心 Marker
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                shape = RoundedCornerShape(20.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                val lifecycleOwner = LocalLifecycleOwner.current
                val mapView = remember { MapView(context).apply { onCreate(Bundle()) } }
                DisposableEffect(lifecycleOwner, mapView) {
                    var destroyed = false
                    val observer = LifecycleEventObserver { _, event ->
                        if (destroyed) return@LifecycleEventObserver
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> runCatching { mapView.onResume() }
                            Lifecycle.Event.ON_PAUSE -> runCatching { mapView.onPause() }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        destroyed = true
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        runCatching {
                            mapView.onPause()
                            mapView.onDestroy()
                        }
                    }
                }
                val center = LatLng(centerLat, centerLng)
                val targetZoom = when {
                    radius <= 200f -> 16.0f
                    radius <= 500f -> 15.0f
                    radius <= 1000f -> 14.3f
                    else -> 13.4f
                }
                var lastFenceRenderKey by remember { mutableStateOf<String?>(null) }
                val fenceRenderKey = "${centerLat}_${centerLng}_${radius.toInt()}"
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp)),
                    factory = {
                        mapView.apply {
                            map.setOnMapClickListener { clicked ->
                                centerLat = clicked.latitude
                                centerLng = clicked.longitude
                            }
                            map.setOnMarkerDragListener(object : AMap.OnMarkerDragListener {
                                override fun onMarkerDragStart(marker: Marker?) = Unit
                                override fun onMarkerDrag(marker: Marker?) = Unit
                                override fun onMarkerDragEnd(marker: Marker?) {
                                    marker?.position?.let {
                                        centerLat = it.latitude
                                        centerLng = it.longitude
                                    }
                                }
                            })
                        }
                    },
                    update = { view ->
                        if (lastFenceRenderKey != fenceRenderKey) {
                            lastFenceRenderKey = fenceRenderKey
                            val aMap = view.map
                            aMap.clear()
                            aMap.addMarker(
                                MarkerOptions()
                                    .position(center)
                                    .title("围栏中心")
                                    .draggable(true)
                            )
                            aMap.addCircle(
                                CircleOptions()
                                    .center(center)
                                    .radius(radius.toDouble())
                                    .strokeColor(accentArgb)
                                    .strokeWidth(4f)
                                    .fillColor(fillArgb)
                            )
                            aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(center, targetZoom))
                        }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("启用电子围栏", style = LingDongType.CardTitle, color = colors.textPrimary)
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("围栏半径（${minRadius}m - ${maxRadius}m）", style = LingDongType.Caption, color = colors.textSecondary)
                    Text("${radius.toInt()} m", style = LingDongType.CaptionTabular, color = colors.accentElectric)
                }
                Slider(
                    value = radius.coerceIn(minRadius.toFloat(), maxRadius.toFloat()),
                    onValueChange = { radius = ((it / 50f).toInt() * 50f).coerceIn(minRadius.toFloat(), maxRadius.toFloat()) },
                    valueRange = minRadius.toFloat()..maxRadius.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentElectric,
                        activeTrackColor = colors.accentElectric,
                        inactiveTrackColor = colors.bgSurfaceElevated
                    )
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = timeFr,
                    onValueChange = { timeFr = it.take(5) },
                    modifier = Modifier.weight(1f),
                    label = { Text("开始时间") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentElectric,
                        unfocusedBorderColor = colors.borderSubtle,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )
                OutlinedTextField(
                    value = timeTo,
                    onValueChange = { timeTo = it.take(5) },
                    modifier = Modifier.weight(1f),
                    label = { Text("结束时间") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentElectric,
                        unfocusedBorderColor = colors.borderSubtle,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )
            }

            Button(
                onClick = {
                    val (wgsLat, wgsLng) = com.personal.lingdong.data.CoordTransform.gcj02ToWgs84(centerLat, centerLng)
                    onSave(enabled, wgsLat, wgsLng, radius.toInt(), timeFr, timeTo)
                },
                enabled = !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accentElectric, contentColor = colors.bgCanvas)
            ) {
                Text(if (isSaving) "正在同步..." else "保存围栏配置", fontWeight = FontWeight.SemiBold)
            }

            if (!feedback.isNullOrBlank()) {
                Text(text = feedback, style = LingDongType.Caption, color = colors.info)
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AmapMetric(label: String, value: String) {
    val colors = LocalLingDongColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = LingDongType.Caption, color = colors.textTertiary, maxLines = 1)
        Text(text = value, style = LingDongType.BodyTabular, color = colors.textPrimary, maxLines = 1)
    }
}

/**
 * 首页 6:4 非对称 Bento 左侧内置高德地图缩略预览卡：
 * - 使用 TextureMapView 避免嵌套滚动黑框与裁切异常；
 * - 绑定 LocalLifecycleOwner 自动处理 onResume / onPause / onDestroy，防内存泄漏；
 * - 禁用手势避免与首页上下滑动冲突，底部悬浮半透明磨砂条展示最后定位时间与「导航」按钮。
 */
@Composable
fun AmapMiniPreviewCard(
    lat: Double?,
    lng: Double?,
    gpsReportTime: String?,
    resolvedAddress: String?,
    carName: String,
    isDarkTheme: Boolean,
    onOpenFullMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasValid = lat != null && lng != null && lat in 3.0..54.0 && lng in 73.0..136.0

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onOpenFullMap),
        shape = RoundedCornerShape(22.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (hasValid) {
                val textureMapView = remember {
                    TextureMapView(context).apply { onCreate(Bundle()) }
                }

                DisposableEffect(lifecycleOwner, textureMapView) {
                    var destroyed = false
                    val observer = LifecycleEventObserver { _, event ->
                        if (destroyed) return@LifecycleEventObserver
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> runCatching { textureMapView.onResume() }
                            Lifecycle.Event.ON_PAUSE -> runCatching { textureMapView.onPause() }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        destroyed = true
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        runCatching {
                            textureMapView.onPause()
                            textureMapView.onDestroy()
                        }
                    }
                }

                var lastMiniKey by remember { mutableStateOf<String?>(null) }
                val miniKey = "${lat}_${lng}_${isDarkTheme}_${carName}"
                AndroidView(
                    factory = { textureMapView },
                    modifier = Modifier.fillMaxSize(),
                    update = { mv ->
                        if (lastMiniKey != miniKey) {
                            lastMiniKey = miniKey
                            val aMap = mv.map
                            aMap.mapType = if (isDarkTheme) AMap.MAP_TYPE_NIGHT else AMap.MAP_TYPE_NORMAL
                            aMap.uiSettings.apply {
                                setAllGesturesEnabled(false)
                                isZoomControlsEnabled = false
                                isScaleControlsEnabled = false
                                isCompassEnabled = false
                                isMyLocationButtonEnabled = false
                            }
                            val (gcjLat, gcjLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(lat, lng)
                            val pos = LatLng(gcjLat, gcjLng)
                            aMap.clear()
                            aMap.addMarker(
                                MarkerOptions()
                                    .position(pos)
                                    .title(carName)
                            )
                            aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(pos, 15.5f))
                        }
                    }
                )

                // 透明点击拦截层：彻底避免缩略地图截获外层页面滚动手势
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onOpenFullMap)
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.bgSurfaceElevated)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = colors.accentElectric,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("等待车辆定位", style = LingDongType.Caption, color = colors.textSecondary)
                }
            }

            // 顶部精简角标
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                shape = RoundedCornerShape(999.dp),
                color = colors.bgSurface.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = colors.accentElectric,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = resolvedAddress?.takeIf { it.isNotBlank() }?.take(10) ?: "实时定位",
                        style = LingDongType.Caption,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 底部半透明磨砂条（最后定位时间 + 一键导航按钮）
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(8.dp),
                shape = RoundedCornerShape(14.dp),
                color = colors.bgSurface.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatShortReportTime(gpsReportTime),
                            style = LingDongType.CaptionTabular,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (hasValid) "点击看大图/围栏" else "暂无坐标",
                            style = LingDongType.Caption,
                            color = colors.textTertiary,
                            maxLines = 1
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = hasValid) {
                                if (lat != null && lng != null) {
                                    launchExternalAmapNavigation(context, lat, lng, carName)
                                }
                            },
                        shape = RoundedCornerShape(999.dp),
                        color = if (hasValid) colors.accentElectric else colors.bgSurfaceElevated
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = "导航",
                                tint = if (hasValid) colors.bgCanvas else colors.textTertiary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "导航",
                                style = LingDongType.Caption,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasValid) colors.bgCanvas else colors.textTertiary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hasAmapApiKey(context: android.content.Context): Boolean {
    val inAppKey = (context.applicationContext as? com.personal.lingdong.LingDongApp)
        ?.credentialStore?.amapSdkKey?.trim().orEmpty()
    if (inAppKey.isNotBlank()) return true
    if (BuildConfig.AMAP_API_KEY.isNotBlank()) return true
    return runCatching {
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_META_DATA
        )
        val metaKey = appInfo.metaData?.getString("com.amap.api.v2.apikey")?.trim().orEmpty()
        metaKey.isNotBlank() && !metaKey.startsWith("\${")
    }.getOrDefault(false)
}

private fun parseGpsReportDate(raw: String?): java.util.Date? {
    val clean = raw?.trim().orEmpty()
    if (clean.isBlank()) return null

    // 兼容 ISO-8601（如 2026-12-24T01:16:11.000+08:00 / 2026-12-24T01:16:11Z）及普通空格时间
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd'T'HH:mm:ss.SSS",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm"
    )
    for (pattern in patterns) {
        val parsed = runCatching {
            java.text.SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = true
            }.parse(clean)
        }.getOrNull()
        if (parsed != null) return parsed
    }

    // 兜底：若存在 +08:00 末尾冒号或小数秒，直接提取 yyyy-MM-dd HH:mm:ss
    val normalized = clean
        .replace('T', ' ')
        .substringBefore('.')
        .substringBefore('+')
        .substringBefore('Z')
        .trim()
    return runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(normalized)
    }.getOrNull()
}

private fun isSameDay(date: java.util.Date): Boolean {
    val now = java.util.Calendar.getInstance()
    val target = java.util.Calendar.getInstance().apply { time = date }
    return now.get(java.util.Calendar.YEAR) == target.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == target.get(java.util.Calendar.DAY_OF_YEAR)
}

/**
 * 首页地图卡片磨砂条时间格式：
 * - 当天显示 "01:16 更新"
 * - 跨天显示 "12月24日 01:16"
 */
private fun formatShortReportTime(raw: String?): String {
    val clean = raw?.trim().orEmpty()
    if (clean.isBlank()) return "位置待更新"
    val parsed = parseGpsReportDate(clean) ?: return clean.replace('T', ' ').substringBefore('.').take(16)
    return if (isSameDay(parsed)) {
        val hm = java.text.SimpleDateFormat("HH:mm", Locale.CHINA).format(parsed)
        "$hm 更新"
    } else {
        java.text.SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(parsed)
    }
}

/**
 * 定位详情弹窗时间格式：
 * - 当天显示 "今天 01:16"
 * - 跨天显示 "2026-12-24 01:16"
 */
private fun formatDetailReportTime(raw: String?): String {
    val clean = raw?.trim().orEmpty()
    if (clean.isBlank()) return "--"
    val parsed = parseGpsReportDate(clean) ?: return clean.replace('T', ' ').substringBefore('.').take(16)
    return if (isSameDay(parsed)) {
        val hm = java.text.SimpleDateFormat("HH:mm", Locale.CHINA).format(parsed)
        "今天 $hm"
    } else {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(parsed)
    }
}

private fun launchExternalAmapNavigation(context: android.content.Context, lat: Double, lng: Double, label: String) {
    val (gcjLat, gcjLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(lat, lng)
    val amapUri = Uri.parse(
        "androidamap://viewMap?sourceApplication=LingDong&poiname=${Uri.encode(label)}&lat=$gcjLat&lon=$gcjLng&dev=0"
    )
    val amapIntent = Intent(Intent.ACTION_VIEW, amapUri).apply {
        setPackage("com.autonavi.minimap")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    // 系统 geo: 协议按标准期望 WGS-84 坐标（百度等地图会自动纠偏）
    val fallbackIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")
    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    runCatching {
        if (amapIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(amapIntent)
        } else {
            context.startActivity(fallbackIntent)
        }
    }
}
