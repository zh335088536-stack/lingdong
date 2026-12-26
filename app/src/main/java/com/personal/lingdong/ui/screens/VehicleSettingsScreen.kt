package com.personal.lingdong.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import com.personal.lingdong.data.ble.BleScanUiState
import com.personal.lingdong.data.ble.BleScannedDevice
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.BleSettings
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.ui.ProfileUiState
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors

/**
 * 独立「车辆设置」子页面（从「车况」进入，顶部带返回箭头，不显示底部导航栏）：
 * 集中承载所有与车辆本体相关的配置：
 * - 电池参数与校准（48V 48Ah 等预设、电池类型 OCV 曲线、满电锚点、首页校准开关）
 * - 电子围栏
 * - ECU 与固件升级
 * - 蓝牙近场（78 帧 / 85 帧 / QGJ）
 * - 桌面快捷方式
 * - 充电与控车记录
 */
@Composable
fun VehicleSettingsScreen(
    state: ProfileUiState,
    bleScanState: BleScanUiState,
    initialSection: String? = null,
    onConsumeInitialSection: () -> Unit = {},
    onBack: () -> Unit,
    onSaveBatterySpec: (BatterySpecConfig) -> Unit,
    onMarkFullChargeAnchor: () -> Unit,
    onAlignDashboardSoc: (Int) -> Unit = {},
    onSaveManualMileage: (Double?) -> Unit,
    onClearCalibrationSamples: () -> Unit,
    onRefreshFence: () -> Unit,
    onSaveFence: (enabled: Boolean, lat: Double, lng: Double, radius: Int, timeFr: String, timeTo: String) -> Unit,
    onPinShortcut: (carId: String, carName: String, command: VehicleCommand, channel: ShortcutChannel) -> Unit,
    onUpdateBleSettings: (BleSettings) -> Unit,
    onStartBleScan: () -> Unit,
    onStopBleScan: () -> Unit,
    onPairBleDevice: (BleScannedDevice) -> Unit,
    onReadBleEcu: () -> Unit = {},
    onWriteBleEcu: (com.personal.lingdong.data.ble.EcuState) -> Unit = {}
) {
    val colors = LocalLingDongColors.current
    var showBatterySheet by remember { mutableStateOf(false) }
    var showFenceSheet by remember { mutableStateOf(false) }
    var showEcuOtaSheet by remember { mutableStateOf(false) }
    var showBleSheet by remember { mutableStateOf(false) }
    var showShortcutSheet by remember { mutableStateOf(false) }
    var showRecordsSheet by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    LaunchedEffect(initialSection) {
        when (initialSection) {
            "battery" -> {
                showBatterySheet = true
                onConsumeInitialSection()
            }
            "ble" -> {
                showBleSheet = true
                onConsumeInitialSection()
            }
            "ecu" -> {
                showEcuOtaSheet = true
                onConsumeInitialSection()
            }
        }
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
            onAlignDashboardSoc = onAlignDashboardSoc,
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

    if (showEcuOtaSheet) {
        EcuOtaSheet(
            firmVersion = state.firmVersion,
            ecuSettings = state.ecuSettings,
            bleEcuState = state.bleEcuState,
            isEcuBusy = state.isEcuBusy,
            ecuFeedback = state.ecuFeedback,
            onReadBleEcu = onReadBleEcu,
            onWriteBleEcu = onWriteBleEcu,
            onDismiss = { showEcuOtaSheet = false }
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

    if (showShortcutSheet) {
        ShortcutManagerSheet(
            cachedVehicles = state.cachedVehicles,
            fallbackCarId = state.bikeInfo?.carId.orEmpty(),
            fallbackCarName = state.bikeInfo?.carName?.ifBlank { "我的台铃电动车" } ?: "我的台铃电动车",
            onPinShortcut = onPinShortcut,
            onDismiss = { showShortcutSheet = false }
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
            // 顶部子页返回栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回车况",
                        tint = colors.textPrimary
                    )
                }
                Text("车辆设置", style = LingDongType.ScreenTitle, color = colors.textPrimary)
            }

            // 6 项车辆核心配置
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = colors.bgSurface,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ProfileNavRow(
                        title = "电池参数与校准",
                        trailing = "${state.batterySpec.nominalVoltage}V ${state.batterySpec.capacityAh}Ah",
                        onClick = { showBatterySheet = true }
                    )
                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 18.dp))
                    ProfileNavRow(
                        title = "电子围栏",
                        trailing = state.fenceData?.let {
                            if (it.fenceSwitch) "已开启 · ${it.fenceRadius}m" else "未开启"
                        } ?: "未配置",
                        onClick = { showFenceSheet = true }
                    )
                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 18.dp))
                    ProfileNavRow(
                        title = "ECU 与固件升级",
                        trailing = state.firmVersion?.centralVersion ?: "查看状态",
                        onClick = { showEcuOtaSheet = true }
                    )
                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 18.dp))
                    ProfileNavRow(
                        title = "蓝牙近场",
                        trailing = state.bleSettings.pairedDeviceName ?: state.bleSettings.protocolDisplayLabel,
                        onClick = { showBleSheet = true }
                    )
                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 18.dp))
                    ProfileNavRow(
                        title = "桌面快捷方式",
                        trailing = "一键固定",
                        onClick = { showShortcutSheet = true }
                    )
                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 18.dp))
                    ProfileNavRow(
                        title = "充电与控车记录",
                        trailing = "${state.chargingEvents.size + state.controlLogs.size} 条",
                        onClick = { showRecordsSheet = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // 顶部轻量化 Toast 回执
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
