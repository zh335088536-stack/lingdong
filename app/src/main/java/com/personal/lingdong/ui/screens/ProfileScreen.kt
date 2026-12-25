package com.personal.lingdong.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.personal.lingdong.data.ble.BleScanUiState
import com.personal.lingdong.data.ble.BleScannedDevice
import com.personal.lingdong.data.model.AccentPreset
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.BleProtocolType
import com.personal.lingdong.data.model.BleSettings
import com.personal.lingdong.data.model.ChargingEvent
import com.personal.lingdong.data.model.ControlLogEntry
import com.personal.lingdong.data.model.FenceData
import com.personal.lingdong.data.model.FirmVersion
import com.personal.lingdong.data.model.MockSchemas
import com.personal.lingdong.data.model.RegeoProvider
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.mqtt.MqttChannelState
import com.personal.lingdong.data.mqtt.MqttConnectionState
import com.personal.lingdong.ui.ProfileUiState
import com.personal.lingdong.ui.theme.LingDongTheme
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: ProfileUiState,
    mqttState: MqttChannelState,
    bleScanState: BleScanUiState,
    onPickVehiclePhoto: (Uri) -> Unit,
    onResetVehiclePhoto: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectAccentPreset: (AccentPreset) -> Unit,
    onSaveBatterySpec: (BatterySpecConfig) -> Unit,
    onMarkFullChargeAnchor: () -> Unit = {},
    onSaveManualMileage: (Double?) -> Unit,
    onClearCalibrationSamples: () -> Unit,
    onSaveRegeoConfig: (RegeoProvider, String) -> Unit,
    onSaveAmapSdkKey: (String) -> Unit = {},
    onRefreshFence: () -> Unit,
    onSaveFence: (enabled: Boolean, lat: Double, lng: Double, radius: Int, timeFr: String, timeTo: String) -> Unit,
    onPinShortcut: (carId: String, carName: String, command: VehicleCommand, channel: ShortcutChannel) -> Unit,
    onUpdateBleSettings: (BleSettings) -> Unit,
    onStartBleScan: () -> Unit,
    onStopBleScan: () -> Unit,
    onPairBleDevice: (BleScannedDevice) -> Unit,
    onConnectMqtt: () -> Unit,
    onDisconnectMqtt: () -> Unit,
    onToggleVerboseLogging: (Boolean) -> Unit,
    onConfirmLogout: () -> Unit,
    pendingSection: String? = null,
    onConsumePendingSection: () -> Unit = {}
) {
    val colors = LocalLingDongColors.current
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showPhotoDialog by remember { mutableStateOf(false) }
    var showEcuOtaSheet by remember { mutableStateOf(false) }
    var showShortcutSheet by remember { mutableStateOf(false) }
    var showBatterySheet by remember { mutableStateOf(false) }
    var showFenceSheet by remember { mutableStateOf(false) }
    var showRecordsSheet by remember { mutableStateOf(false) }
    var showBleSheet by remember { mutableStateOf(false) }
    var showRegeoDialog by remember { mutableStateOf(false) }
    var showAmapKeyDialog by remember { mutableStateOf(false) }
    var showDiagLogSheet by remember { mutableStateOf(false) }

    LaunchedEffect(pendingSection) {
        when (pendingSection) {
            "battery" -> {
                showBatterySheet = true
                onConsumePendingSection()
            }
            "ble" -> {
                showBleSheet = true
                onConsumePendingSection()
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVehiclePhoto(uri)
    }

    if (showPhotoDialog) {
        AlertDialog(
            onDismissRequest = { showPhotoDialog = false },
            containerColor = colors.bgSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("爱车图片") },
            text = { Text("可从系统相册挑选爱车照片，或恢复官方/默认车型图。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPhotoDialog = false
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                ) {
                    Text("从相册选择", color = colors.accentElectric)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.hasLocalVehiclePhoto) {
                        TextButton(
                            onClick = {
                                showPhotoDialog = false
                                onResetVehiclePhoto()
                            }
                        ) {
                            Text("恢复默认", color = colors.danger)
                        }
                    }
                    TextButton(onClick = { showPhotoDialog = false }) {
                        Text("取消", color = colors.textSecondary)
                    }
                }
            }
        )
    }

    if (showEcuOtaSheet) {
        EcuOtaSheet(
            ecuSettings = state.ecuSettings,
            firmVersion = state.firmVersion,
            onDismiss = { showEcuOtaSheet = false }
        )
    }

    if (showShortcutSheet) {
        ShortcutManagerSheet(
            cachedVehicles = state.cachedVehicles,
            fallbackCarId = state.bikeInfo?.carId.orEmpty(),
            fallbackCarName = state.bikeInfo?.carName?.ifBlank { "我的台铃电动车" } ?: "我的台铃电动车",
            onPinShortcut = onPinShortcut,
            onDismiss = { showShortcutSheet = false }
        )
    }

    if (showBatterySheet) {
        BatteryConfigSheet(
            spec = state.batterySpec,
            currentManualKm = state.manualTotalMileageKm,
            apiMileageKm = state.ridingDetailMileageKm,
            calibrationSummary = state.calibrationSummary,
            voltageMileageSamples = state.voltageMileageSamples,
            onSaveSpec = onSaveBatterySpec,
            onMarkFullChargeAnchor = onMarkFullChargeAnchor,
            onSaveManualMileage = onSaveManualMileage,
            onClearSamples = onClearCalibrationSamples,
            onDismiss = { showBatterySheet = false }
        )
    }

    if (showFenceSheet) {
        AmapFenceSheet(
            fence = state.fenceData,
            fallbackLat = state.currentLat,
            fallbackLng = state.currentLng,
            isLoading = state.isLoadingFence,
            isSaving = state.isSavingFence,
            feedback = state.fenceFeedback,
            onRefresh = onRefreshFence,
            onSave = onSaveFence,
            onDismiss = { showFenceSheet = false }
        )
    }

    if (showRecordsSheet) {
        RecordsHistorySheet(
            chargingEvents = state.chargingEvents,
            isActiveCharging = state.isActiveChargingSession,
            controlLogs = state.controlLogs,
            onDismiss = { showRecordsSheet = false }
        )
    }

    if (showBleSheet) {
        BleSettingsSheet(
            settings = state.bleSettings,
            carSupportsCloudMqtt = state.currentCarSupportsCloudMqtt,
            scanState = bleScanState,
            onUpdateSettings = onUpdateBleSettings,
            onStartScan = onStartBleScan,
            onStopScan = onStopBleScan,
            onPairDevice = onPairBleDevice,
            onDismiss = {
                onStopBleScan()
                showBleSheet = false
            }
        )
    }

    if (showRegeoDialog) {
        RegeoConfigDialog(
            initialProvider = state.regeoProvider,
            initialKey = state.regeoApiKey,
            onSave = { provider, key ->
                showRegeoDialog = false
                onSaveRegeoConfig(provider, key)
            },
            onDismiss = { showRegeoDialog = false }
        )
    }

    if (showAmapKeyDialog) {
        AmapKeyConfigDialog(
            initialKey = state.amapSdkKey,
            onSave = { key ->
                showAmapKeyDialog = false
                onSaveAmapSdkKey(key)
            },
            onDismiss = { showAmapKeyDialog = false }
        )
    }

    if (showDiagLogSheet) {
        DiagnosticLogSheet(
            verboseEnabled = state.verboseLogging,
            onToggleVerbose = onToggleVerboseLogging,
            onDismiss = { showDiagLogSheet = false }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            containerColor = colors.bgSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("确认退出登录？") },
            text = { Text("退出后将清空本地所有加密凭据与缓存并返回登录页。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        onConfirmLogout()
                    }
                ) {
                    Text("退出登录", color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            }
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
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("我的", style = LingDongType.ScreenTitle, color = colors.textPrimary)

            // ==================== 分组 1：爱车档案卡片 ====================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurface,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.userProfile?.nickname ?: "铃动车主",
                                style = LingDongType.CardTitle,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.userProfile?.phone?.takeIf { it.isNotBlank() } ?: "已登录",
                                style = LingDongType.CaptionTabular,
                                color = colors.textSecondary
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val rawFrame = state.bikeInfo?.frame?.takeIf { it.isNotBlank() }
                                ?: state.fallbackFrame
                            val maskedFrame = formatMaskedFrame(rawFrame)
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.bgSurfaceElevated,
                                border = BorderStroke(1.dp, colors.borderSubtle)
                            ) {
                                Text(
                                    text = maskedFrame,
                                    style = LingDongType.CaptionTabular,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }

                            IconButton(
                                onClick = { showPhotoDialog = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoCamera,
                                    contentDescription = "更换车辆图片",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle)

                    // 三行左标签、右数值紧凑列表（完整展示车型、配色与中控固件，绝不截断）
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileCompactInfoRow(
                            label = "车型",
                            value = state.bikeInfo?.modelName?.ifBlank { state.bikeInfo.carName } ?: "暂无"
                        )
                        ProfileCompactInfoRow(
                            label = "配色",
                            value = state.bikeInfo?.color?.ifBlank { "暂无" } ?: "暂无"
                        )
                        ProfileCompactInfoRow(
                            label = "中控固件",
                            value = state.firmVersion?.centralVersion ?: "暂无",
                            onClick = { showEcuOtaSheet = true }
                        )
                    }
                }
            }

            // ==================== 分组 2：外观与主题 ====================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurface,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("外观与主题", style = LingDongType.CardTitle, color = colors.textPrimary)

                    // 自定义分段开关：选中态严格跟随全局强调色，绝无默认淡紫色
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.bgSurfaceElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = state.themeMode == mode
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectThemeMode(mode) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) colors.accentElectric else Color.Transparent
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = mode.label,
                                            style = LingDongType.Caption,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) colors.bgCanvas else colors.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6 个全局强调色圆点
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AccentPreset.entries.forEach { preset ->
                            val isSelected = state.accentPreset == preset
                            val dotColor = Color(preset.darkHex)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectAccentPreset(preset) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) colors.textPrimary else colors.borderSubtle,
                                            shape = CircleShape
                                        )
                                        .padding(3.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = preset.label,
                                    style = LingDongType.Caption,
                                    color = if (isSelected) colors.textPrimary else colors.textTertiary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // ==================== 分组 4：连接与诊断 ====================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurface,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val (statusLabel, statusColor) = when (mqttState.state) {
                            MqttConnectionState.CONNECTED -> "已连接" to colors.accentElectric
                            MqttConnectionState.CONNECTING -> "连接中..." to colors.warning
                            MqttConnectionState.ERROR -> mqttState.statusNote to colors.danger
                            MqttConnectionState.HTTP_FALLBACK -> "未连接" to colors.textSecondary
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("实时通道（MQTT）", style = LingDongType.CardTitle, color = colors.textPrimary)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                                Text(
                                    text = statusLabel,
                                    style = LingDongType.Caption,
                                    color = statusColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (mqttState.state == MqttConnectionState.CONNECTED) onDisconnectMqtt()
                                else onConnectMqtt()
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Text(
                                text = if (mqttState.state == MqttConnectionState.CONNECTED) "断开" else "连接",
                                color = colors.accentElectric
                            )
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 18.dp))

                    var expandAdvanced by remember { mutableStateOf(false) }
                    ProfileNavRow(
                        title = "高级设置与诊断",
                        trailing = if (expandAdvanced) "收起" else "展开",
                        onClick = { expandAdvanced = !expandAdvanced }
                    )

                    AnimatedVisibility(visible = expandAdvanced) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                color = colors.borderSubtle,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                            ProfileNavRow(
                                title = "调试日志",
                                trailing = "查看 / 导出",
                                onClick = { showDiagLogSheet = true }
                            )
                            HorizontalDivider(
                                color = colors.borderSubtle,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                            ProfileNavRow(
                                title = "高德地图 Key",
                                trailing = if (state.amapSdkKey.isNotBlank()) "已配置（App 内）" else "点击填写",
                                onClick = { showAmapKeyDialog = true }
                            )
                            HorizontalDivider(
                                color = colors.borderSubtle,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                            ProfileNavRow(
                                title = "备用地址解析 Key",
                                trailing = if (state.regeoApiKey.isBlank()) "高德 SDK 默认" else state.regeoProvider.label,
                                onClick = { showRegeoDialog = true }
                            )
                            HorizontalDivider(
                                color = colors.borderSubtle,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                            Text(
                                text = "本地凭据使用 Android Keystore 加密存储，禁止云备份与明文流量，HTTP/MQTT 仅启用系统默认 TLS 校验。",
                                style = LingDongType.Caption,
                                color = colors.textTertiary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            }

            // 最底部克制的红色文字按钮「退出登录」
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                TextButton(onClick = { showLogoutDialog = true }) {
                    Text(
                        text = "退出登录",
                        style = LingDongType.CardTitle,
                        color = colors.danger
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }

        // 顶部轻量化 Toast（用于反馈 MQTT 连接失败原因等）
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
                border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.45f)),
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

private fun formatMaskedFrame(raw: String): String {
    val clean = raw.trim()
    return when {
        clean.length >= 10 -> "${clean.take(4)}****${clean.takeLast(4)}"
        clean.length >= 4 -> "****${clean.takeLast(4)}"
        else -> "车架 ----"
    }
}

@Composable
private fun ProfileCompactInfoRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null
) {
    val colors = LocalLingDongColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = LingDongType.Caption, color = colors.textTertiary)
        Text(text = value, style = LingDongType.BodyTabular, color = colors.textPrimary)
    }
}

@Composable
internal fun ProfileNavRow(
    title: String,
    trailing: String,
    onClick: () -> Unit
) {
    val colors = LocalLingDongColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, style = LingDongType.CardTitle, color = colors.textPrimary)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = trailing,
                style = LingDongType.CaptionTabular,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordsHistorySheet(
    chargingEvents: List<ChargingEvent>,
    isActiveCharging: Boolean,
    controlLogs: List<ControlLogEntry>,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("充电与控车记录", style = LingDongType.ScreenTitle, color = colors.textPrimary)

            Text(
                text = if (isActiveCharging) "充电记录（当前识别到充电中）" else "充电记录",
                style = LingDongType.CardTitle,
                color = colors.textPrimary
            )
            if (chargingEvents.isEmpty()) {
                Text("暂无充电记录", style = LingDongType.Caption, color = colors.textTertiary)
            } else {
                chargingEvents.take(8).forEach { ev ->
                    Text(
                        text = "${ev.startTime} → ${ev.endTime} · ${ev.startSoc ?: "--"}%→${ev.endSoc ?: "--"}%",
                        style = LingDongType.CaptionTabular,
                        color = colors.textSecondary
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            Text("控车日志", style = LingDongType.CardTitle, color = colors.textPrimary)
            if (controlLogs.isEmpty()) {
                Text("暂无控车日志", style = LingDongType.Caption, color = colors.textTertiary)
            } else {
                controlLogs.take(15).forEach { log ->
                    Text(
                        text = "[${log.timestamp}] ${log.commandLabel}：${log.feedback}",
                        style = LingDongType.CaptionTabular,
                        color = if (log.success) colors.accentElectric else colors.danger
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BatteryConfigSheet(
    spec: BatterySpecConfig,
    currentManualKm: Double?,
    apiMileageKm: Double?,
    calibrationSummary: com.personal.lingdong.data.model.VoltageCalibrationSummary,
    voltageMileageSamples: List<com.personal.lingdong.data.model.VoltageMileageSample>,
    onSaveSpec: (BatterySpecConfig) -> Unit,
    onMarkFullChargeAnchor: () -> Unit,
    onSaveManualMileage: (Double?) -> Unit,
    onClearSamples: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accentGlow,
        selectedLabelColor = colors.accentElectric
    )

    var nominalV by remember { mutableIntStateOf(spec.nominalVoltage) }
    var autoInferV by remember { mutableStateOf(spec.autoInferredVoltage) }
    var chemistry by remember { mutableStateOf(spec.chemistry) }
    var preferCalibrated by remember { mutableStateOf(spec.preferCalibratedDisplay) }
    var capacityInput by remember { mutableStateOf(spec.capacityAh.toString()) }
    var fullAnchorInput by remember {
        mutableStateOf(spec.fullChargeAnchorV?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
    }
    var fullRangeInput by remember {
        mutableStateOf(spec.estimatedFullRangeKm?.let { String.format(Locale.US, "%.0f", it) }.orEmpty())
    }
    var mileageInput by remember {
        mutableStateOf((currentManualKm ?: apiMileageKm)?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("电池参数与智能校准", style = LingDongType.ScreenTitle, color = colors.textPrimary)

            // 校准状态摘要 + 一键满电锚点
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = calibrationSummary.calibratedSoc?.let { "当前校准电量：$it%" } ?: "等待电压校准",
                                style = LingDongType.CardTitle,
                                color = colors.accentElectric
                            )
                            Text(
                                text = calibrationSummary.note,
                                style = LingDongType.Caption,
                                color = colors.textSecondary
                            )
                        }
                        OutlinedButton(
                            onClick = onMarkFullChargeAnchor,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.6f))
                        ) {
                            Text("设为满电100%", style = LingDongType.Caption, color = colors.accentElectric)
                        }
                    }
                    if (spec.fullChargeAnchorV != null || spec.fullChargeAnchorMileageKm != null) {
                        val anchorVText = spec.fullChargeAnchorV?.let { String.format(Locale.CHINA, "%.1fV", it) } ?: "--"
                        val anchorKmText = spec.fullChargeAnchorMileageKm?.let { String.format(Locale.CHINA, "%.1f km", it) } ?: "--"
                        Text(
                            text = "已记录满电锚点：$anchorVText · 起始总里程 $anchorKmText",
                            style = LingDongType.CaptionTabular,
                            color = colors.textTertiary
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("首页优先显示校准电量与续航", style = LingDongType.Caption, color = colors.textPrimary)
                        Switch(
                            checked = preferCalibrated,
                            onCheckedChange = { preferCalibrated = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                        )
                    }
                }
            }

            // 电池化学类型（匹配不同非线性 OCV 曲线）
            Text("电池类型（决定电压-电量曲线）", style = LingDongType.CardTitle, color = colors.textPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.personal.lingdong.data.model.BatteryChemistry.entries.forEach { chem ->
                    FilterChip(
                        selected = chemistry == chem,
                        onClick = { chemistry = chem },
                        label = { Text(chem.label) },
                        colors = chipColors
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("标称电压（36V ~ 96V）", style = LingDongType.CardTitle, color = colors.textPrimary)
                Text("${nominalV}V", style = LingDongType.BodyTabular, color = colors.accentElectric)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(48, 60, 72, 84, 96).forEach { v ->
                    FilterChip(
                        selected = !autoInferV && nominalV == v,
                        onClick = {
                            nominalV = v
                            autoInferV = false
                        },
                        label = { Text("${v}V") },
                        colors = chipColors
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("按车况电压智能推断标称电压", style = LingDongType.Caption, color = colors.textSecondary)
                Switch(
                    checked = autoInferV,
                    onCheckedChange = { autoInferV = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            Text("电池容量（Ah）", style = LingDongType.CardTitle, color = colors.textPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(20, 30, 32, 45, 48).forEach { ah ->
                    FilterChip(
                        selected = capacityInput.toIntOrNull() == ah,
                        onClick = { capacityInput = ah.toString() },
                        label = { Text("${ah}Ah") },
                        colors = chipColors
                    )
                }
            }
            OutlinedTextField(
                value = capacityInput,
                onValueChange = { capacityInput = it.filter { c -> c.isDigit() }.take(3) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("自定义容量（Ah）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accentElectric,
                    unfocusedBorderColor = colors.borderSubtle,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = fullAnchorInput,
                    onValueChange = { fullAnchorInput = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("满电电压（V）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentElectric,
                        unfocusedBorderColor = colors.borderSubtle,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )
                OutlinedTextField(
                    value = fullRangeInput,
                    onValueChange = { fullRangeInput = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                    modifier = Modifier.weight(1f),
                    label = { Text("满电实测续航(km)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                    val cap = capacityInput.toIntOrNull()?.coerceIn(1, 300) ?: 48
                    val anchor = fullAnchorInput.trim().toDoubleOrNull()
                    val fullRange = fullRangeInput.trim().toDoubleOrNull()?.takeIf { it in 15.0..400.0 }
                    onSaveSpec(
                        spec.copy(
                            nominalVoltage = nominalV.coerceIn(36, 96),
                            capacityAh = cap,
                            fullChargeAnchorV = anchor,
                            autoInferredVoltage = autoInferV,
                            chemistry = chemistry,
                            estimatedFullRangeKm = fullRange,
                            preferCalibratedDisplay = preferCalibrated
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accentElectric, contentColor = colors.bgCanvas)
            ) {
                Text("保存电池参数与校准设置", fontWeight = FontWeight.SemiBold)
            }

            HorizontalDivider(color = colors.borderSubtle)

            Text("手动校准总里程", style = LingDongType.CardTitle, color = colors.textPrimary)
            OutlinedTextField(
                value = mileageInput,
                onValueChange = { mileageInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("总里程（km）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accentElectric,
                    unfocusedBorderColor = colors.borderSubtle,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onSaveManualMileage(null) },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, colors.borderSubtle)
                ) {
                    Text("恢复自动", color = colors.textSecondary)
                }
                Button(
                    onClick = {
                        mileageInput.trim().toDoubleOrNull()?.takeIf { it in 1.0..1_000_000.0 }?.let {
                            onSaveManualMileage(it)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.bgSurfaceElevated, contentColor = colors.accentElectric)
                ) {
                    Text("保存校准")
                }
            }

            if (voltageMileageSamples.isNotEmpty() || calibrationSummary.sampleCount > 0) {
                HorizontalDivider(color = colors.borderSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("采样记录（${voltageMileageSamples.size} 条）", style = LingDongType.Caption, color = colors.textSecondary)
                    TextButton(onClick = onClearSamples) {
                        Text("清空", color = colors.danger)
                    }
                }
                voltageMileageSamples.take(5).forEach { s ->
                    Text(
                        text = String.format(Locale.CHINA, "%s · %.1fV · %.1f km", s.timestampText, s.voltage, s.totalMileageKm),
                        style = LingDongType.CaptionTabular,
                        color = colors.textTertiary
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BleSettingsSheet(
    settings: BleSettings,
    carSupportsCloudMqtt: Boolean,
    scanState: BleScanUiState,
    onUpdateSettings: (BleSettings) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onPairDevice: (BleScannedDevice) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accentGlow,
        selectedLabelColor = colors.accentElectric
    )

    fun findActivity(ctx: android.content.Context): android.app.Activity? {
        var c = ctx
        while (c is android.content.ContextWrapper) {
            if (c is android.app.Activity) return c
            c = c.baseContext
        }
        return null
    }

    fun openAppDetailsSettings() {
        val intent = android.content.Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { context.startActivity(intent) }
    }

    fun openNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
        }
        runCatching { context.startActivity(intent) }.onFailure { openAppDetailsSettings() }
    }

    fun openBatteryOptimizationSettings() {
        val intent = android.content.Intent(
            android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
        ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { context.startActivity(intent) }.onFailure { openAppDetailsSettings() }
    }

    fun checkBlePermGranted(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun checkBtEnabled(): Boolean {
        val bm = context.getSystemService(android.content.Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
        return bm?.adapter?.isEnabled == true
    }

    fun checkNotificationGranted(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else true

    fun checkBatteryIgnored(): Boolean {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        return pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    var blePermGranted by remember { mutableStateOf(checkBlePermGranted()) }
    var btEnabled by remember { mutableStateOf(checkBtEnabled()) }
    var notifGranted by remember { mutableStateOf(checkNotificationGranted()) }
    var batteryIgnored by remember { mutableStateOf(checkBatteryIgnored()) }

    fun refreshPermissionStates() {
        blePermGranted = checkBlePermGranted()
        btEnabled = checkBtEnabled()
        notifGranted = checkNotificationGranted()
        batteryIgnored = checkBatteryIgnored()
    }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                refreshPermissionStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingAutoAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingFallbackTarget by remember { mutableStateOf<String?>(null) }

    val btEnableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshPermissionStates()
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val action = pendingAutoAction
        val fallback = pendingFallbackTarget
        pendingAutoAction = null
        pendingFallbackTarget = null
        refreshPermissionStates()

        val allGranted = granted.isNotEmpty() && granted.values.all { it }
        if (allGranted || granted.isEmpty()) {
            action?.invoke()
        } else {
            val activity = findActivity(context)
            val deniedPerms = granted.filterValues { !it }.keys
            val permanentlyDenied = activity != null && deniedPerms.any { perm ->
                !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
            }
            if (permanentlyDenied) {
                when (fallback) {
                    "notification" -> openNotificationSettings()
                    else -> openAppDetailsSettings()
                }
            }
        }
    }

    fun requestPermissionsAndRun(includeNotification: Boolean, action: () -> Unit) {
        val missing = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    add(Manifest.permission.BLUETOOTH_SCAN)
                }
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    add(Manifest.permission.BLUETOOTH_CONNECT)
                }
            } else {
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                }
            }
            if (includeNotification && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingAutoAction = action
            pendingFallbackTarget = if (missing.size == 1 && missing.first() == Manifest.permission.POST_NOTIFICATIONS) "notification" else "app"
            blePermissionLauncher.launch(missing.toTypedArray())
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("蓝牙近场与无感控车", style = LingDongType.ScreenTitle, color = colors.textPrimary)

            // 控车通道模式（按每辆车独立保存）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "控车通道模式（按当前车辆独立保存）",
                        style = LingDongType.CardTitle,
                        color = colors.textPrimary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.personal.lingdong.data.model.ControlChannelMode.entries.forEach { mode ->
                            val isMqttOnly = mode == com.personal.lingdong.data.model.ControlChannelMode.MQTT_ONLY
                            val enabled = !isMqttOnly || carSupportsCloudMqtt
                            FilterChip(
                                selected = settings.controlChannelMode == mode,
                                enabled = enabled,
                                onClick = {
                                    onUpdateSettings(settings.copy(controlChannelMode = mode))
                                },
                                label = { Text(mode.label) },
                                colors = chipColors
                            )
                        }
                    }
                    Text(
                        text = if (!carSupportsCloudMqtt) {
                            "当前车辆未下发云端通道参数，不支持「纯云端（MQTT）」及云端回退。"
                        } else {
                            settings.controlChannelMode.desc
                        },
                        style = LingDongType.Caption,
                        color = if (!carSupportsCloudMqtt) colors.warning else colors.textSecondary
                    )
                }
            }

            // 实时权限与后台保活状态卡（可直弹的系统权限直接弹窗，不能弹窗的精准跳设置页）
            val allReady = blePermGranted && btEnabled && notifGranted && batteryIgnored
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, if (allReady) colors.accentElectric.copy(alpha = 0.35f) else colors.borderSubtle)
            ) {
                if (allReady) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "✓ 无感后台权限已全部就绪",
                            style = LingDongType.Caption,
                            color = colors.accentElectric,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "系统设置",
                            style = LingDongType.Caption,
                            color = colors.textSecondary,
                            modifier = Modifier.clickable { openAppDetailsSettings() }
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "权限就绪检查（点击缺失项优先直接弹授权窗，系统限制项自动跳转对应设置页）",
                            style = LingDongType.Caption,
                            color = colors.textSecondary
                        )
                        // 1. 蓝牙扫描权限 & 蓝牙开关
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when {
                                    !blePermGranted -> "蓝牙 / 扫描权限"
                                    !btEnabled -> "手机蓝牙未开启"
                                    else -> "蓝牙与扫描权限"
                                },
                                style = LingDongType.Body,
                                color = colors.textPrimary
                            )
                            if (blePermGranted && btEnabled) {
                                Text("已就绪", style = LingDongType.Caption, color = colors.accentElectric)
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        if (!blePermGranted) {
                                            requestPermissionsAndRun(includeNotification = false) {
                                                refreshPermissionStates()
                                            }
                                        } else {
                                            runCatching {
                                                btEnableLauncher.launch(
                                                    android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)
                                                )
                                            }.onFailure { openAppDetailsSettings() }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = if (!blePermGranted) "直接授权" else "开启蓝牙",
                                        style = LingDongType.Caption,
                                        color = colors.accentElectric
                                    )
                                }
                            }
                        }
                        // 2. 通知权限
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("通知提醒权限", style = LingDongType.Body, color = colors.textPrimary)
                            if (notifGranted) {
                                Text("已就绪", style = LingDongType.Caption, color = colors.accentElectric)
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            pendingAutoAction = { refreshPermissionStates() }
                                            pendingFallbackTarget = "notification"
                                            blePermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                                        } else {
                                            openNotificationSettings()
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.55f))
                                ) {
                                    Text("直接授权", style = LingDongType.Caption, color = colors.accentElectric)
                                }
                            }
                        }
                        // 3. 后台电池保活（系统禁止弹窗，直达电池优化页）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("后台电池不优化", style = LingDongType.Body, color = colors.textPrimary)
                            if (batteryIgnored) {
                                Text("已放行", style = LingDongType.Caption, color = colors.accentElectric)
                            } else {
                                OutlinedButton(
                                    onClick = { openBatteryOptimizationSettings() },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.7f))
                                ) {
                                    Text("去开启", style = LingDongType.Caption, color = colors.warning)
                                }
                            }
                        }
                    }
                }
            }

            // 总开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("启用蓝牙近场", style = LingDongType.CardTitle, color = colors.textPrimary)
                    Text(
                        text = if (settings.requiresBackgroundGuard) "无感守护已按需运行" else "关闭无感开关时不驻留后台",
                        style = LingDongType.Caption,
                        color = colors.textTertiary
                    )
                }
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            requestPermissionsAndRun(includeNotification = false) {
                                onUpdateSettings(settings.copy(enabled = true))
                            }
                        } else {
                            onUpdateSettings(
                                settings.copy(
                                    enabled = false,
                                    autoUnlock = false,
                                    autoStartAfterUnlock = false,
                                    leaveAction = com.personal.lingdong.data.model.BleLeaveAction.OFF
                                )
                            )
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            // 开关一：靠近自动解锁（撤防）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("靠近自动解锁（撤防）", style = LingDongType.CardTitle, color = colors.textPrimary)
                    Text("信号达标且校验当前“已设防”时自动撤防", style = LingDongType.Caption, color = colors.textSecondary)
                }
                Switch(
                    checked = settings.autoUnlock,
                    enabled = settings.enabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            requestPermissionsAndRun(includeNotification = true) {
                                onUpdateSettings(settings.copy(autoUnlock = true))
                            }
                        } else {
                            onUpdateSettings(settings.copy(autoUnlock = false, autoStartAfterUnlock = false))
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                )
            }

            // 开关二：解锁后自动启动（上电），仅在开关一开启时可用
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("解锁后自动启动（上电）", style = LingDongType.CardTitle, color = colors.textPrimary)
                        Text("仅在校验当前“已断电”时触发上电", style = LingDongType.Caption, color = colors.textSecondary)
                    }
                    Switch(
                        checked = settings.autoStartAfterUnlock && settings.autoUnlock,
                        enabled = settings.enabled && settings.autoUnlock,
                        onCheckedChange = { checked ->
                            onUpdateSettings(settings.copy(autoStartAfterUnlock = checked))
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                    )
                }
                Text(
                    text = "风险提示：请在确认驻车安全时开启，防止隔墙或蓝牙闪断重连导致误上电。",
                    style = LingDongType.Caption,
                    color = colors.warning
                )
            }

            // 开关三：离开 / 断连处理（可选，默认关闭）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("离开 / 断连处理（走远 ${settings.leaveDelaySeconds} 秒后触发）", style = LingDongType.Caption, color = colors.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.personal.lingdong.data.model.BleLeaveAction.entries.forEach { action ->
                        FilterChip(
                            selected = settings.leaveAction == action,
                            enabled = settings.enabled,
                            onClick = {
                                if (action != com.personal.lingdong.data.model.BleLeaveAction.OFF) {
                                    requestPermissionsAndRun(includeNotification = true) {
                                        onUpdateSettings(settings.copy(leaveAction = action))
                                    }
                                } else {
                                    onUpdateSettings(settings.copy(leaveAction = action))
                                }
                            },
                            label = { Text(action.label) },
                            colors = chipColors
                        )
                    }
                }
                if (settings.controlChannelMode == com.personal.lingdong.data.model.ControlChannelMode.BLE_ONLY &&
                    (settings.leaveAction == com.personal.lingdong.data.model.BleLeaveAction.CLOUD_STOP_AND_LOCK ||
                        settings.leaveAction == com.personal.lingdong.data.model.BleLeaveAction.CLOUD_LOCK)
                ) {
                    Text(
                        text = "当前为「纯蓝牙（BLE）」模式，离开后不会触发云端 MQTT 关机/设防，仅发离开提醒。",
                        style = LingDongType.Caption,
                        color = colors.warning
                    )
                } else if (settings.leaveAction == com.personal.lingdong.data.model.BleLeaveAction.CLOUD_STOP_AND_LOCK) {
                    Text(
                        text = "安全机制：离开触发前会连续校验车辆位置静止（位移 ≤ 12m）且未返回，确认驻车后再依次执行关机与设防，骑行中不会误断电。",
                        style = LingDongType.Caption,
                        color = colors.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("靠近自动开座桶", style = LingDongType.CardTitle, color = colors.textPrimary)
                Switch(
                    checked = settings.nearSeatOpen,
                    enabled = settings.enabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(nearSeatOpen = it)) },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            // 防误触：RSSI 触发阈值 + 重连冷却防抖
            Text("触发距离（约估距离 / 信号阈值）", style = LingDongType.Caption, color = colors.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.personal.lingdong.data.model.BleRssiThreshold.entries.forEach { level ->
                    FilterChip(
                        selected = settings.rssiThresholdDbm == level.dbm,
                        onClick = { onUpdateSettings(settings.copy(rssiThresholdDbm = level.dbm)) },
                        label = { Text(level.label) },
                        colors = chipColors
                    )
                }
            }
            Text(
                text = "实际触发距离会受口袋遮挡、金属车身与墙体影响",
                style = LingDongType.Caption,
                color = colors.textTertiary
            )

            Text("断连冷却去重（真正断开满冷却期才允许再次触发）", style = LingDongType.Caption, color = colors.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { sec ->
                    FilterChip(
                        selected = settings.cooldownSeconds == sec,
                        onClick = { onUpdateSettings(settings.copy(cooldownSeconds = sec)) },
                        label = { Text("${sec} 秒") },
                        colors = chipColors
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            // 显眼提示：官方 App 占用 BLE 会导致扫不到/连不上
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.warning.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.4f))
            ) {
                Text(
                    text = "提示：若台铃官方 App 正在后台连接车辆，BLE 会被占用导致扫不到，请先关闭官方 App 再连接。",
                    style = LingDongType.Caption,
                    color = colors.warning,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            // 协议自动探测结果展示（仅在高级设置里保留手动覆盖选项）
            var showAdvancedProtocol by remember { mutableStateOf(settings.manualProtocolOverride != null) }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("蓝牙控车协议（按当前车辆独立缓存）", style = LingDongType.Caption, color = colors.textSecondary)
                            Text(
                                text = settings.protocolDisplayLabel,
                                style = LingDongType.CardTitle,
                                color = if (settings.detectedProtocol != null || settings.manualProtocolOverride != null) {
                                    colors.accentElectric
                                } else {
                                    colors.textSecondary
                                }
                            )
                        }
                        Text(
                            text = if (showAdvancedProtocol) "收起高级" else "高级覆盖",
                            style = LingDongType.Caption,
                            color = colors.accentElectric,
                            modifier = Modifier.clickable { showAdvancedProtocol = !showAdvancedProtocol }
                        )
                    }
                    if (showAdvancedProtocol) {
                        Text(
                            text = "默认在 GATT 连接后按 Service/Characteristic UUID 自动匹配（78 帧 / 85 帧 / QGJ），仅在异常车型时手动覆盖：",
                            style = LingDongType.Caption,
                            color = colors.textTertiary
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.manualProtocolOverride == null,
                                onClick = { onUpdateSettings(settings.copy(manualProtocolOverride = null)) },
                                label = { Text("自动识别") },
                                colors = chipColors
                            )
                            BleProtocolType.entries.forEach { proto ->
                                FilterChip(
                                    selected = settings.manualProtocolOverride == proto,
                                    onClick = { onUpdateSettings(settings.copy(protocol = proto, manualProtocolOverride = proto)) },
                                    label = { Text(proto.label) },
                                    colors = chipColors
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val hasMac = !settings.pairedDeviceMac.isNullOrBlank()
                    Text(
                        text = when {
                            hasMac && settings.bleMacAutoSynced -> "已自动识别车辆蓝牙（来自官方车况）"
                            hasMac -> "已手动绑定车辆蓝牙"
                            else -> "尚未识别车辆蓝牙（刷新车况后自动同步）"
                        },
                        style = LingDongType.CardTitle,
                        color = if (hasMac) colors.accentElectric else colors.textSecondary
                    )
                    if (hasMac) {
                        Text(
                            text = "${settings.pairedDeviceName ?: "台铃车辆"} · ${com.personal.lingdong.data.model.maskBleMac(settings.pairedDeviceMac)}",
                            style = LingDongType.CaptionTabular,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    if (scanState.isScanning) {
                        onStopScan()
                    } else {
                        requestPermissionsAndRun(includeNotification = false) { onStartScan() }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.5f))
            ) {
                Text(
                    text = if (scanState.isScanning) "停止扫描" else "手动扫描 / 更换蓝牙设备（备用）",
                    color = colors.accentElectric
                )
            }

            Text(text = scanState.statusText, style = LingDongType.Caption, color = colors.textTertiary)

            if (scanState.devices.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(scanState.devices) { dev ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPairDevice(dev) },
                            shape = RoundedCornerShape(12.dp),
                            color = colors.bgSurfaceElevated,
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(dev.name, style = LingDongType.Body, color = colors.textPrimary)
                                Text("${dev.rssi} dBm", style = LingDongType.CaptionTabular, color = colors.accentElectric)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun RegeoConfigDialog(
    initialProvider: RegeoProvider,
    initialKey: String,
    onSave: (RegeoProvider, String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accentGlow,
        selectedLabelColor = colors.accentElectric
    )
    var provider by remember { mutableStateOf(initialProvider) }
    var apiKey by remember { mutableStateOf(initialKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text("高级地址解析（可选）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "内置地图无需 Key 即可使用。若希望在首页位置条显示精确街道名称，可填入高德或腾讯 Web API Key。",
                    style = LingDongType.Caption
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RegeoProvider.entries.forEach { p ->
                        FilterChip(
                            selected = provider == p,
                            onClick = { provider = p },
                            label = { Text(p.label) },
                            colors = chipColors
                        )
                    }
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    singleLine = true,
                    label = { Text("API Key（留空即关闭）") },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentElectric,
                        unfocusedBorderColor = colors.borderSubtle,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(provider, apiKey) }) {
                Text("保存", color = colors.accentElectric)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

@Composable
private fun AmapKeyConfigDialog(
    initialKey: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    var apiKey by remember { mutableStateOf(initialKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text("高德地图 Android Key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "在高德开放平台创建「Android 平台」Key（包名 com.personal.lingdong），填入下方即可直接生效，无需重新编译。Key 将以加密方式保存在本地。",
                    style = LingDongType.Caption
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    singleLine = true,
                    label = { Text("AMap Android Key（留空即清除）") },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentElectric,
                        unfocusedBorderColor = colors.borderSubtle,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(apiKey) }) {
                Text("保存并生效", color = colors.accentElectric)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF090B0E)
@Composable
private fun ProfileScreenPreview() {
    LingDongTheme(themeMode = ThemeMode.DARK) {
        ProfileScreen(
            state = ProfileUiState(
                userProfile = MockSchemas.userProfile,
                bikeInfo = MockSchemas.bikeInfo,
                firmVersion = MockSchemas.firmVersion,
                fenceData = MockSchemas.fenceData,
                ridingDetailMileageKm = 1245.6
            ),
            mqttState = MqttChannelState(state = MqttConnectionState.CONNECTED, statusNote = "已连接"),
            bleScanState = BleScanUiState(),
            onPickVehiclePhoto = {},
            onResetVehiclePhoto = {},
            onSelectThemeMode = {},
            onSelectAccentPreset = {},
            onSaveBatterySpec = {},
            onSaveManualMileage = {},
            onClearCalibrationSamples = {},
            onSaveRegeoConfig = { _, _ -> },
            onRefreshFence = {},
            onSaveFence = { _, _, _, _, _, _ -> },
            onPinShortcut = { _, _, _, _ -> },
            onUpdateBleSettings = {},
            onStartBleScan = {},
            onStopBleScan = {},
            onPairBleDevice = {},
            onConnectMqtt = {},
            onDisconnectMqtt = {},
            onToggleVerboseLogging = {},
            onConfirmLogout = {}
        )
    }
}
