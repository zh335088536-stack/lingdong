package com.personal.lingdong.ui.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ElectricMoped
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.personal.lingdong.R
import com.personal.lingdong.data.model.BleSettings
import com.personal.lingdong.data.model.MockSchemas
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.data.model.TravelSummary
import com.personal.lingdong.data.model.UserCar
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.mqtt.MqttChannelState
import com.personal.lingdong.data.mqtt.MqttConnectionState
import com.personal.lingdong.ui.DashboardUiState
import com.personal.lingdong.ui.theme.LingDongTheme
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import java.util.Locale

/**
 * 「铃动（LingDong）」原创轻机能智能座舱风首页：
 * 1. 精简顶部栏（自动裁剪冗余后缀 + 多车切换 + 刷新）
 * 2. 能量 HUD + 无边框去白底大车融合区（10 格分段能量块 + 双通道状态指示胶囊）
 * 3. 主次分明的控车面板（上排 2 张状态主控大卡 + 下排 3 枚副控胶囊）
 * 4. 6:4 非对称 Bento 信息区（左侧高德缩略地图 + 右侧最近骑行 & 电池工况双叠卡）
 * 5. 底部三等分核心指标条（总里程 | 循环次数 | 4G 流量）
 */
@Composable
fun DashboardScreen(
    state: DashboardUiState,
    mqttState: MqttChannelState,
    bleSettings: BleSettings,
    latestTrip: TravelSummary?,
    isDarkTheme: Boolean,
    onRefresh: () -> Unit,
    onSelectCar: (UserCar) -> Unit,
    onRenameCar: (carId: String, alias: String?) -> Unit = { _, _ -> },
    onSwipeCar: (Int) -> Unit = {},
    onExecuteCommand: (tileKey: String, command: VehicleCommand) -> Unit,
    onPinShortcut: (carId: String, carName: String, command: VehicleCommand, channel: ShortcutChannel) -> Unit = { _, _, _, _ -> },
    onReconnectMqtt: () -> Unit = {},
    onOpenTrips: () -> Unit = {},
    onOpenBleSettings: () -> Unit = {},
    onOpenBatterySettings: () -> Unit = {},
    onOpenVehicleSettings: () -> Unit = {}
) {
    val colors = LocalLingDongColors.current
    val status = state.carStatus
    val battery = state.batteryInfo
    val sim = state.simDetail

    val calSoc = state.calibrationSummary.calibratedSoc
    val calRange = state.calibrationSummary.calibratedRangeKm
    val useCalibrated = state.batterySpec.preferCalibratedDisplay && calSoc != null

    val displaySocRaw = if (useCalibrated) calSoc else status?.soc
    val displayRangeRaw = if (useCalibrated && calRange != null) calRange else status?.estimateRange

    val socValue = (displaySocRaw ?: 0).coerceIn(0, 100)
    val animatedSoc by animateFloatAsState(
        targetValue = socValue.toFloat(),
        animationSpec = tween(durationMillis = 600),
        label = "soc_anim"
    )
    val animatedRange by animateFloatAsState(
        targetValue = (displayRangeRaw ?: 0.0).toFloat(),
        animationSpec = tween(durationMillis = 600),
        label = "range_anim"
    )

    var carMenuExpanded by remember { mutableStateOf(false) }
    var showLocationMap by remember { mutableStateOf(false) }
    var pendingPinCommand by remember { mutableStateOf<VehicleCommand?>(null) }

    val activeCarIdForTitle = state.activeCar?.carId ?: status?.carId.orEmpty()
    val rawTitle = state.customCarAliases[activeCarIdForTitle]?.takeIf { it.isNotBlank() }
        ?: state.activeCar?.displayName
        ?: status?.carName?.takeIf { it.isNotBlank() }
        ?: "我的台铃"
    val cleanTitle = remember(rawTitle) { trimRedundantVehicleSuffix(rawTitle) }

    // 完整高德地图定位页弹窗
    if (showLocationMap) {
        AmapVehicleLocationSheet(
            lat = status?.lat,
            lng = status?.lng,
            isOnline = status?.online == true,
            isGps = status?.isGps == true,
            gpsReportTime = status?.updateTime,
            resolvedAddress = state.resolvedAddress,
            carName = cleanTitle,
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            onDismiss = { showLocationMap = false }
        )
    }

    // 长按控车按钮固定桌面快捷方式弹窗（对齐通道限制：无云端参数时置灰云控按钮）
    pendingPinCommand?.let { cmd ->
        val carId = state.activeCar?.carId ?: status?.carId.orEmpty()
        val supportsCloud = status?.supportsCloudMqtt == true
        AlertDialog(
            onDismissRequest = { pendingPinCommand = null },
            containerColor = colors.bgSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("固定到桌面快捷方式") },
            text = {
                Text(
                    if (supportsCloud) {
                        "将「$cleanTitle · ${cmd.label}」固定到系统桌面（点击静默执行，不弹进应用），选择默认执行通道："
                    } else {
                        "将「$cleanTitle · ${cmd.label}」固定到系统桌面（当前车辆不支持云端通道，仅可使用蓝牙近场）："
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = supportsCloud,
                    onClick = {
                        pendingPinCommand = null
                        onPinShortcut(carId, cleanTitle, cmd, ShortcutChannel.CLOUD)
                    }
                ) {
                    Text(
                        "云控快捷方式",
                        color = if (supportsCloud) colors.accentElectric else colors.textTertiary
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingPinCommand = null
                        onPinShortcut(carId, cleanTitle, cmd, ShortcutChannel.BLE)
                    }
                ) {
                    Text(
                        "蓝牙近场",
                        color = if (supportsCloud) colors.textSecondary else colors.accentElectric
                    )
                }
            }
        )
    }

    if (carMenuExpanded) {
        GarageCarSwitcherSheet(
            cars = state.cars,
            activeCarId = state.activeCar?.carId ?: status?.carId,
            activeOfficialPhotoUrl = state.officialCarPhotoUrl,
            isDarkTheme = isDarkTheme,
            customAliases = state.customCarAliases,
            fallbackTitle = cleanTitle,
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            onSelectCar = { car ->
                carMenuExpanded = false
                onSelectCar(car)
            },
            onRenameCar = onRenameCar,
            onDismiss = { carMenuExpanded = false }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 136.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ==================== 1. 顶部精简座舱标题栏 ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { carMenuExpanded = true }
                        .padding(vertical = 2.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = cleanTitle,
                        style = LingDongType.ScreenTitle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "切换车辆",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Row(
                    modifier = Modifier.wrapContentWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BreathingOnlinePill(online = status?.online == true)

                    if (state.cars.size > 1) {
                        Surface(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { carMenuExpanded = true },
                            shape = CircleShape,
                            color = colors.bgSurface,
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.SwapHoriz,
                                    contentDescription = "多车切换",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !state.isRefreshing, onClick = onRefresh),
                        shape = CircleShape,
                        color = colors.bgSurface,
                        border = BorderStroke(1.dp, colors.borderSubtle)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (state.isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentElectric
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "刷新车况",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !state.errorBanner.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.danger.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.3f))
                ) {
                    Text(
                        text = state.errorBanner.orEmpty(),
                        style = LingDongType.Caption,
                        color = colors.danger,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }

            // ==================== 2. 能量 HUD + 大车融合 Hero 区 ====================
            var dragAccumulator by remember { mutableStateOf(0f) }
            val glowAlpha = if (isDarkTheme) 0.14f else 0.05f
            val heroCardBg = if (isDarkTheme) colors.bgSurface else Color.White
            val isArmed = status?.defenceStatus == true
            val isAccOn = status?.acc == true
            val combinedStatusLabel = when {
                status == null -> "状态待同步"
                status.charging == true -> "充电中"
                else -> "${if (isArmed) "已设防" else "已解锁"} · ${if (isAccOn) "已启动" else "已断电"}"
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(state.cars.size) {
                        if (state.cars.size > 1) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (dragAccumulator > 90f) onSwipeCar(-1)
                                    else if (dragAccumulator < -90f) onSwipeCar(1)
                                    dragAccumulator = 0f
                                },
                                onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount }
                            )
                        }
                    },
                shape = RoundedCornerShape(28.dp),
                color = heroCardBg,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    colors.accentElectric.copy(alpha = glowAlpha),
                                    Color.Transparent
                                ),
                                center = Offset(620f, 180f),
                                radius = 560f
                            )
                        )
                        .padding(horizontal = 18.dp, vertical = 18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // 上半：左侧能量 HUD + 右侧无边框去白底大车
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(0.54f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // 精简状态标签
                                Text(
                                    text = combinedStatusLabel,
                                    style = LingDongType.Caption,
                                    color = if (isAccOn) Color(0xFF22C55E) else colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                // 大号续航数字
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (displayRangeRaw != null) {
                                            String.format(Locale.CHINA, "%.0f", animatedRange)
                                        } else {
                                            "--"
                                        },
                                        style = LingDongType.HeroNumber.copy(fontSize = 48.sp, lineHeight = 50.sp),
                                        color = colors.textPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "km",
                                        style = LingDongType.CardTitle,
                                        color = colors.textSecondary,
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                }

                                // 10 格分段式能量块进度条
                                SegmentedEnergyBar(
                                    progress = (animatedSoc / 100f).coerceIn(0f, 1f),
                                    isLowBattery = socValue <= 20 && displaySocRaw != null,
                                    segments = 10,
                                    modifier = Modifier.fillMaxWidth(0.94f)
                                )

                                // 电量百分比 + 校准/官方对照（精简文案防止窄列截断）
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (displaySocRaw != null) "${animatedSoc.toInt()}%" else "--%",
                                        style = LingDongType.BodyTabular.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (socValue <= 20 && displaySocRaw != null) colors.warning else colors.accentElectric,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = when {
                                            useCalibrated && status?.soc != null -> "校准 · 官方 ${status.soc}%"
                                            useCalibrated -> "校准电量"
                                            calSoc != null -> "校准 ${calSoc}%"
                                            else -> "剩余电量"
                                        },
                                        style = LingDongType.CaptionTabular,
                                        color = colors.textTertiary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            // 右侧：无边框去白底大车自然悬浮
                            VehicleHeroCutout(
                                officialUrl = state.officialCarPhotoUrl,
                                localPhoto = state.localVehiclePhoto,
                                isDarkTheme = isDarkTheme,
                                modifier = Modifier
                                    .weight(0.46f)
                                    .height(142.dp)
                            )
                        }

                        // 下半：双通道状态指示胶囊（● 蓝牙 | ● 云端）
                        val liveBle by com.personal.lingdong.service.BleAutoControlService.liveProximity.collectAsStateWithLifecycle()
                        val isBleConnectedOrNear = bleSettings.enabled && (liveBle.isGattConnected || liveBle.isNearVehicle)
                        DualChannelStatusPill(
                            bleConnected = isBleConnectedOrNear,
                            bleLabel = when {
                                bleSettings.enabled && liveBle.isGattConnected && liveBle.isQgjAuthenticated ->
                                    liveBle.lastRssiDbm?.let { "蓝牙 已连 (${it}dBm)" } ?: "蓝牙 已连"
                                bleSettings.enabled && liveBle.isGattConnected ->
                                    liveBle.lastRssiDbm?.let { "蓝牙 已连 (${it}dBm)" } ?: "蓝牙 已连"
                                bleSettings.enabled && liveBle.isNearVehicle ->
                                    liveBle.lastRssiDbm?.let { "蓝牙 已近 (${it}dBm)" } ?: "蓝牙 已近"
                                bleSettings.enabled && liveBle.isMonitoring -> "蓝牙 未在附近"
                                bleSettings.enabled && !bleSettings.pairedDeviceMac.isNullOrBlank() -> "蓝牙 待机中"
                                bleSettings.enabled -> "蓝牙 待识别"
                                else -> "蓝牙 未开启"
                            },
                            mqttState = mqttState,
                            onClickBle = onOpenBleSettings,
                            onClickCloud = onReconnectMqtt
                        )
                    }
                }
            }

            // ==================== 3. 主次分明控车面板 ====================
            val hasStatus = status != null
            val anyLoading = state.loadingTileKey != null
            val startActiveGreen = colors.success

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 上排：2 张宽幅「状态主控大卡」
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val defenceLoading = state.loadingTileKey == "lock" || state.loadingTileKey == "unlock"
                    val nextDefenceCmd = if (isArmed) VehicleCommand.UNLOCK else VehicleCommand.LOCK
                    val nextDefenceKey = if (isArmed) "unlock" else "lock"
                    StateMasterControlCard(
                        title = if (isArmed) "已设防" else "已撤防",
                        subtitle = when {
                            !hasStatus -> "点击设防 / 解锁"
                            isArmed -> "安防开启 · 点击解锁"
                            else -> "车辆解锁 · 点击设防"
                        },
                        icon = if (isArmed) Icons.Default.Shield else Icons.Default.LockOpen,
                        isActive = hasStatus && isArmed,
                        activeColor = colors.accentElectric,
                        ledColor = when {
                            !hasStatus -> colors.textTertiary
                            isArmed -> colors.accentElectric
                            else -> colors.textSecondary
                        },
                        isLoading = defenceLoading,
                        enabled = !anyLoading,
                        onClick = { onExecuteCommand(nextDefenceKey, nextDefenceCmd) },
                        onLongClick = { pendingPinCommand = nextDefenceCmd },
                        modifier = Modifier.weight(1f)
                    )

                    val powerLoading = state.loadingTileKey == "start" || state.loadingTileKey == "stop"
                    val nextPowerCmd = if (isAccOn) VehicleCommand.STOP else VehicleCommand.START
                    val nextPowerKey = if (isAccOn) "stop" else "start"
                    StateMasterControlCard(
                        title = if (isAccOn) "已启动" else "已关闭",
                        subtitle = when {
                            !hasStatus -> "点击启动 / 关闭"
                            isAccOn -> "通电中 · 点击关闭"
                            else -> "驻车中 · 点击启动"
                        },
                        icon = if (isAccOn) Icons.Default.PlayArrow else Icons.Default.PowerSettingsNew,
                        isActive = hasStatus && isAccOn,
                        activeColor = startActiveGreen,
                        ledColor = when {
                            !hasStatus -> colors.textTertiary
                            isAccOn -> startActiveGreen
                            else -> colors.textTertiary
                        },
                        isLoading = powerLoading,
                        enabled = !anyLoading,
                        onClick = { onExecuteCommand(nextPowerKey, nextPowerCmd) },
                        onLongClick = { pendingPinCommand = nextPowerCmd },
                        modifier = Modifier.weight(1f)
                    )
                }

                // 下排：3 枚轻量「副控胶囊按钮」
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val searchDone = state.recentlyCompletedTileKey == "search"
                    SecondaryControlCapsule(
                        label = if (searchDone) "已寻车" else "寻车",
                        icon = Icons.Default.NotificationsActive,
                        highlighted = searchDone,
                        isLoading = state.loadingTileKey == "search",
                        enabled = !anyLoading,
                        onClick = { onExecuteCommand("search", VehicleCommand.SEARCH) },
                        onLongClick = { pendingPinCommand = VehicleCommand.SEARCH },
                        modifier = Modifier.weight(1f)
                    )
                    val seatDone = state.recentlyCompletedTileKey == "openCushion"
                    SecondaryControlCapsule(
                        label = if (seatDone) "已开锁" else "坐桶锁",
                        icon = Icons.Default.Lock,
                        highlighted = seatDone,
                        isLoading = state.loadingTileKey == "openCushion",
                        enabled = !anyLoading,
                        onClick = { onExecuteCommand("openCushion", VehicleCommand.OPEN_CUSHION) },
                        onLongClick = { pendingPinCommand = VehicleCommand.OPEN_CUSHION },
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryControlCapsule(
                        label = "车辆设置",
                        icon = Icons.Default.Settings,
                        highlighted = false,
                        isLoading = false,
                        enabled = true,
                        onClick = onOpenVehicleSettings,
                        onLongClick = {},
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // ==================== 4. 6:4 非对称 Bento 信息区 ====================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(186.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 左侧 60%：内置高德缩略地图卡
                AmapMiniPreviewCard(
                    lat = status?.lat,
                    lng = status?.lng,
                    gpsReportTime = status?.updateTime,
                    resolvedAddress = state.resolvedAddress,
                    carName = cleanTitle,
                    isDarkTheme = isDarkTheme,
                    onOpenFullMap = { showLocationMap = true },
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                )

                // 右侧 40%：上下双叠小卡（最近骑行 + 电池工况）
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 上卡：最近骑行
                    val latestTripDate = latestTrip?.startTime?.takeIf { it.isNotBlank() }?.let { raw ->
                        if (raw.length >= 10) raw.substring(5, 10) else raw
                    }
                    BentoCompactCard(
                        title = "最近骑行",
                        icon = Icons.Default.Route,
                        primaryValue = latestTrip?.let {
                            String.format(Locale.CHINA, "%.1f km", it.mileageKm)
                        } ?: "暂无行程",
                        footnote = latestTripDate ?: "查看全部记录",
                        onClick = onOpenTrips,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )

                    // 下卡：电池工况
                    val voltageText = status?.voltage?.let { String.format(Locale.CHINA, "%.1fV", it) } ?: "--V"
                    val scoreText = battery?.healthScore?.let { "健康 ${it}分" } ?: "健康 暂无"
                    BentoCompactCard(
                        title = "电池工况",
                        icon = Icons.Default.BatteryChargingFull,
                        primaryValue = voltageText,
                        footnote = "$scoreText · ${state.batterySpec.nominalVoltage}V ${state.batterySpec.capacityAh}Ah",
                        onClick = onOpenBatterySettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }

            // ==================== 5. 底部精简三等分指标条 ====================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurface,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                val totalKmText = state.displayTotalMileageKm?.let {
                    String.format(Locale.CHINA, "%.1f", it)
                } ?: "--"
                val loopText = battery?.cycleCount?.let { "$it" } ?: "暂无"
                val usedMb = sim?.usedMb
                val totalMb = sim?.totalMb
                val flowText = if (usedMb != null && totalMb != null) {
                    val u = String.format(Locale.CHINA, "%.1f", usedMb)
                    val t = if (totalMb % 1.0 == 0.0) {
                        String.format(Locale.CHINA, "%.0f", totalMb)
                    } else {
                        String.format(Locale.CHINA, "%.1f", totalMb)
                    }
                    "$u / $t"
                } else {
                    "--"
                }
                val expiryHint = sim?.expireDate?.takeIf { it.isNotBlank() }?.let { "到期 ${it.take(7)}" } ?: "MB"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FooterMetricCell(
                        label = if (state.manualTotalMileageKm != null) "总里程(校准)" else "总里程",
                        value = totalKmText,
                        sub = "km",
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(colors.borderSubtle)
                    )
                    FooterMetricCell(
                        label = "循环次数",
                        value = loopText,
                        sub = if (battery?.cycleCount != null) "次" else "未上报",
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(colors.borderSubtle)
                    )
                    FooterMetricCell(
                        label = "4G 流量(MB)",
                        value = flowText,
                        sub = expiryHint,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 顶部轻量化胶囊 Toast 回执
        AnimatedVisibility(
            visible = !state.toastMessage.isNullOrBlank(),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.48f)),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = state.toastMessage.orEmpty(),
                    style = LingDongType.Caption,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

private val VEHICLE_BRACKET_REGEX = Regex("[（(][^）)]*[）)]")
private val VEHICLE_MODEL_CODE_REGEX = Regex("[-_\\s]*[A-Z]{2,}[0-9]{2,}.*$")
private val VEHICLE_EDITION_REGEX = Regex("\\s*(尊享版|高配版|顶配版|标准版|青春版|纪念版|长续航版|智享版|旗舰版|4G版|智能版).*$")

/**
 * 自动裁剪车辆名称中的冗余后缀（如括号版本说明、EBBL24E 等长串型号编码），保持顶部栏简洁干练。
 */
private fun trimRedundantVehicleSuffix(raw: String): String {
    val cleaned = raw.trim()
        .replace(VEHICLE_BRACKET_REGEX, "")
        .replace(VEHICLE_MODEL_CODE_REGEX, "")
        .replace(VEHICLE_EDITION_REGEX, "")
        .trim()
    return cleaned.ifBlank { raw.trim() }
}

/**
 * 10 格分段式能量块进度条：严格跟随全局强调色，低电量自动切警告色。
 */
@Composable
private fun SegmentedEnergyBar(
    progress: Float,
    isLowBattery: Boolean,
    segments: Int = 10,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    val filledCount = (progress * segments).toInt().coerceIn(0, segments)
    val activeColor = if (isLowBattery) colors.warning else colors.accentElectric

    Row(
        modifier = modifier.height(9.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until segments) {
            val isFilled = i < filledCount
            val segColor by animateColorAsState(
                targetValue = when {
                    isFilled && i == filledCount - 1 -> activeColor
                    isFilled -> activeColor.copy(alpha = 0.85f)
                    else -> colors.bgSurfaceElevated
                },
                label = "seg_$i"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(segColor)
            )
        }
    }
}

/**
 * Hero 区域官方车型图展示：
 * - 100% 保留原始车漆（如奶黄/米白）与 TAILG 标识，绝不做激进抠图损伤车身细节；
 * - 浅色模式：Hero 卡片本身为纯白 #FFFFFF，原图白底自然无缝融入；
 * - 深色模式：将原图置入圆角干净的微亮展示槽，高对比度且无锯齿白边。
 */
@Composable
private fun VehicleHeroCutout(
    officialUrl: String?,
    localPhoto: android.graphics.Bitmap?,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    val content: @Composable () -> Unit = {
        when {
            !officialUrl.isNullOrBlank() -> {
                SubcomposeAsyncImage(
                    model = officialUrl,
                    contentDescription = "官方车型图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (isDarkTheme) 8.dp else 2.dp),
                    loading = { VehicleHeroFallback(localPhoto = localPhoto) },
                    error = { VehicleHeroFallback(localPhoto = localPhoto) }
                )
            }
            else -> VehicleHeroFallback(localPhoto = localPhoto)
        }
    }

    if (isDarkTheme && !officialUrl.isNullOrBlank()) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFFF6F7F9),
            border = BorderStroke(1.dp, colors.borderSubtle)
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                content()
            }
        }
    } else {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun VehicleHeroFallback(localPhoto: android.graphics.Bitmap?) {
    if (localPhoto != null) {
        val imageBitmap = remember(localPhoto) { localPhoto.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = "自定义爱车照片",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
        )
    } else {
        Image(
            painter = painterResource(id = R.drawable.ic_vehicle_silhouette),
            contentDescription = "默认电动车剪影",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp)
        )
    }
}

/**
 * 双通道状态指示胶囊：左侧蓝牙（点击跳转蓝牙设置）+ 右侧云端（点击重连 MQTT）。
 */
@Composable
private fun DualChannelStatusPill(
    bleConnected: Boolean,
    bleLabel: String,
    mqttState: MqttChannelState,
    onClickBle: () -> Unit,
    onClickCloud: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val bleDotColor = if (bleConnected) colors.accentElectric else colors.textTertiary
    val (cloudLabel, cloudDotColor) = when (mqttState.state) {
        MqttConnectionState.CONNECTED -> "云端 MQTT 实时" to colors.accentElectric
        MqttConnectionState.CONNECTING -> "云端 连接中" to colors.warning
        MqttConnectionState.ERROR -> "云端 HTTP 轮询" to colors.textSecondary
        MqttConnectionState.HTTP_FALLBACK -> "云端 HTTP 轮询" to colors.textSecondary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(999.dp),
        color = colors.bgSurfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onClickBle)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(bleDotColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.Bluetooth,
                    contentDescription = null,
                    tint = bleDotColor,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = bleLabel,
                    style = LingDongType.Caption,
                    color = if (bleConnected) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(14.dp)
                    .background(colors.borderSubtle)
            )

            Row(
                modifier = Modifier
                    .weight(1.15f)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onClickCloud)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(cloudDotColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (mqttState.state == MqttConnectionState.CONNECTED) {
                        Icons.Default.CloudDone
                    } else {
                        Icons.Default.CloudQueue
                    },
                    contentDescription = null,
                    tint = cloudDotColor,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = cloudLabel,
                    style = LingDongType.Caption,
                    color = if (mqttState.state == MqttConnectionState.CONNECTED) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 宽幅「状态主控大卡」：明确展示当前状态（已设防/已撤防、已启动/已关闭）与独立状态指示灯。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StateMasterControlCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    isActive: Boolean,
    activeColor: Color,
    ledColor: Color,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "master_scale"
    )

    val bgColor by animateColorAsState(
        targetValue = if (isActive) activeColor.copy(alpha = 0.16f) else colors.bgSurface,
        label = "master_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) activeColor.copy(alpha = 0.68f) else colors.borderSubtle,
        label = "master_border"
    )

    Surface(
        modifier = modifier
            .scale(scale)
            .height(88.dp)
            .clip(RoundedCornerShape(22.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !isLoading,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            ),
        shape = RoundedCornerShape(22.dp),
        color = bgColor,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isActive) activeColor.copy(alpha = 0.22f) else colors.bgSurfaceElevated,
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = activeColor
                            )
                        } else {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = if (isActive) activeColor else colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // 独立状态 LED 指示灯
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ledColor)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = LingDongType.CardTitle,
                    color = if (isActive) activeColor else colors.textPrimary,
                    maxLines = 1
                )
                Text(
                    text = subtitle,
                    style = LingDongType.Caption,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 轻量「副控胶囊按钮」：寻车、坐桶锁、车辆设置。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SecondaryControlCapsule(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "sec_scale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (highlighted) colors.accentGlow else colors.bgSurface,
        label = "sec_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (highlighted) colors.accentElectric.copy(alpha = 0.6f) else colors.borderSubtle,
        label = "sec_border"
    )

    Surface(
        modifier = modifier
            .scale(scale)
            .height(44.dp)
            .clip(RoundedCornerShape(999.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !isLoading,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            ),
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.accentElectric
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (highlighted) colors.accentElectric else colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = LingDongType.Caption.copy(fontWeight = FontWeight.Medium),
                color = if (highlighted) colors.accentElectric else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BentoCompactCard(
    title: String,
    icon: ImageVector,
    primaryValue: String,
    footnote: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.SpaceBetween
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
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.accentElectric,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = title,
                        style = LingDongType.Caption,
                        color = colors.textSecondary,
                        maxLines = 1
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(14.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = primaryValue,
                    style = LingDongType.BodyTabular.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = footnote,
                    style = LingDongType.Caption.copy(fontSize = 10.sp),
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FooterMetricCell(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = LingDongType.Caption.copy(fontSize = 11.sp),
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = LingDongType.BodyTabular.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sub,
            style = LingDongType.Caption.copy(fontSize = 10.sp),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BreathingOnlinePill(online: Boolean) {
    val colors = LocalLingDongColors.current
    val pulseAlpha = if (online) {
        val infinite = rememberInfiniteTransition(label = "online_dot_pulse")
        infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_alpha"
        ).value
    } else {
        1.0f
    }
    val dotColor = if (online) colors.accentElectric else colors.textTertiary

    Surface(
        modifier = Modifier.wrapContentWidth(),
        shape = RoundedCornerShape(999.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = if (online) pulseAlpha else 0.65f))
            )
            Text(
                text = if (online) "在线" else "离线",
                style = LingDongType.Caption,
                color = if (online) colors.textPrimary else colors.textSecondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GarageCarSwitcherSheet(
    cars: List<UserCar>,
    activeCarId: String?,
    activeOfficialPhotoUrl: String? = null,
    isDarkTheme: Boolean = false,
    customAliases: Map<String, String>,
    fallbackTitle: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onSelectCar: (UserCar) -> Unit,
    onRenameCar: (carId: String, alias: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingCar by remember { mutableStateOf<UserCar?>(null) }
    var draftAlias by remember { mutableStateOf("") }

    editingCar?.let { target ->
        AlertDialog(
            onDismissRequest = { editingCar = null },
            containerColor = colors.bgSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("自定义车辆备注名") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "仅保存在本机，首页、车库、小组件与桌面快捷方式将统一显示此备注名（留空则恢复默认）。",
                        style = LingDongType.Caption,
                        color = colors.textSecondary
                    )
                    OutlinedTextField(
                        value = draftAlias,
                        onValueChange = { draftAlias = it.take(12) },
                        singleLine = true,
                        placeholder = { Text("例如：通勤车 / 备用车") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameCar(target.carId, draftAlias.trim().ifBlank { null })
                        editingCar = null
                    }
                ) {
                    Text("保存", color = colors.accentElectric)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCar = null }) {
                    Text("取消", color = colors.textSecondary)
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "我的车库",
                        style = LingDongType.ScreenTitle,
                        color = colors.textPrimary
                    )
                    Text(
                        text = if (cars.isNotEmpty()) "共 ${cars.size} 辆 · 点击切换当前车辆" else "当前车辆：$fallbackTitle",
                        style = LingDongType.Caption,
                        color = colors.textSecondary
                    )
                }
                Surface(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isRefreshing, onClick = onRefresh),
                    shape = CircleShape,
                    color = colors.bgSurfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentElectric
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "刷新车库",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (cars.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismiss),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.bgSurfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ElectricMoped,
                            contentDescription = null,
                            tint = colors.accentElectric,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = fallbackTitle,
                            style = LingDongType.CardTitle,
                            color = colors.textPrimary
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    cars.forEach { car ->
                        val isCurrent = car.carId.isNotBlank() && car.carId == activeCarId
                        val roleTag = if (car.shareCarFlag) "分享车" else "自有车"
                        val roleColor = if (car.shareCarFlag) colors.warning else colors.accentElectric
                        val onlineColor = if (car.online) colors.accentElectric else colors.textTertiary

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { onSelectCar(car) },
                            shape = RoundedCornerShape(20.dp),
                            color = if (isCurrent) colors.accentElectric.copy(alpha = 0.08f) else colors.bgSurfaceElevated,
                            border = BorderStroke(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) colors.accentElectric.copy(alpha = 0.65f) else colors.borderSubtle
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // 车辆缩略图（与首页 Hero 保持同一图片源与背景风格：浅色纯白无缝融合、深色柔亮圆角槽）
                                val resolvedPhoto = if (isCurrent && !activeOfficialPhotoUrl.isNullOrBlank()) {
                                    activeOfficialPhotoUrl
                                } else {
                                    car.carPhoto
                                }
                                Surface(
                                    modifier = Modifier.size(width = 70.dp, height = 52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isDarkTheme) Color(0xFFF6F7F9) else Color.White,
                                    border = if (isDarkTheme) BorderStroke(1.dp, colors.borderSubtle) else null
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (!resolvedPhoto.isNullOrBlank()) {
                                            SubcomposeAsyncImage(
                                                model = resolvedPhoto,
                                                contentDescription = car.displayName,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(4.dp),
                                                error = {
                                                    Icon(
                                                        imageVector = Icons.Default.ElectricMoped,
                                                        contentDescription = null,
                                                        tint = colors.textSecondary,
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.ElectricMoped,
                                                contentDescription = null,
                                                tint = if (isCurrent) colors.accentElectric else colors.textSecondary,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }

                                // 车名 + 标签 + 在线态
                                val alias = customAliases[car.carId]?.takeIf { it.isNotBlank() }
                                val frameSuffix = car.frame.filter { it.isLetterOrDigit() }.takeLast(4).uppercase()
                                val displayLabel = alias ?: run {
                                    val base = trimRedundantVehicleSuffix(car.displayName)
                                    if (cars.size > 1 && frameSuffix.isNotBlank()) "$base · $frameSuffix" else base
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = displayLabel,
                                        style = LingDongType.CardTitle,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = roleColor.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = roleTag,
                                                style = LingDongType.Caption,
                                                color = roleColor,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(onlineColor)
                                            )
                                            Text(
                                                text = if (car.online) "在线" else "离线",
                                                style = LingDongType.Caption,
                                                color = if (car.online) colors.textSecondary else colors.textTertiary
                                            )
                                        }
                                    }
                                }

                                // 编辑备注名按钮 + 选中指示
                                IconButton(
                                    onClick = {
                                        draftAlias = customAliases[car.carId].orEmpty()
                                        editingCar = car
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "编辑车辆备注名",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "当前车辆",
                                        tint = colors.accentElectric,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = "切换到此车",
                                        tint = colors.textTertiary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF090B0E)
@Composable
private fun DashboardScreenPreview() {
    LingDongTheme(themeMode = ThemeMode.DARK) {
        DashboardScreen(
            state = DashboardUiState(
                cars = MockSchemas.userCars,
                activeCar = MockSchemas.userCars.first(),
                carStatus = MockSchemas.carStatus,
                batteryInfo = MockSchemas.batteryInfo,
                simDetail = MockSchemas.simDetail,
                ridingDetailMileageKm = 1245.6,
                lastUpdatedText = "18:30:00"
            ),
            mqttState = MqttChannelState(state = MqttConnectionState.CONNECTED),
            bleSettings = BleSettings(enabled = true, pairedDeviceName = "TAILG-BLE"),
            latestTrip = null,
            isDarkTheme = true,
            onRefresh = {},
            onSelectCar = {},
            onExecuteCommand = { _, _ -> }
        )
    }
}
