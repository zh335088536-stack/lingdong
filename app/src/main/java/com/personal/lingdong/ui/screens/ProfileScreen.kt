package com.personal.lingdong.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.launch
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
import androidx.compose.material.icons.automirrored.filled.Logout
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
    onPickVehiclePhoto: (Uri) -> Unit,
    onResetVehiclePhoto: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectAccentPreset: (AccentPreset) -> Unit,
    onSaveRegeoConfig: (RegeoProvider, String) -> Unit,
    onSaveAmapSdkKey: (String) -> Unit = {},
    onReadBleEcu: () -> Unit = {},
    onWriteBleEcu: (com.personal.lingdong.data.ble.EcuState) -> Unit = {},
    onConnectMqtt: () -> Unit,
    onDisconnectMqtt: () -> Unit,
    onToggleVerboseLogging: (Boolean) -> Unit,
    onConfirmLogout: () -> Unit
) {
    val colors = LocalLingDongColors.current
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showPhotoDialog by remember { mutableStateOf(false) }
    var showEcuOtaSheet by remember { mutableStateOf(false) }
    var showRegeoDialog by remember { mutableStateOf(false) }
    var showAmapKeyDialog by remember { mutableStateOf(false) }
    var showDiagLogSheet by remember { mutableStateOf(false) }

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
            bleEcuState = state.bleEcuState,
            isEcuBusy = state.isEcuBusy,
            ecuFeedback = state.ecuFeedback,
            onReadBleEcu = onReadBleEcu,
            onWriteBleEcu = onWriteBleEcu,
            onDismiss = { showEcuOtaSheet = false }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("我的", style = LingDongType.ScreenTitle, color = colors.textPrimary)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.bgSurface,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { showLogoutDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "退出登录",
                            tint = colors.danger,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "退出",
                            style = LingDongType.Caption,
                            fontWeight = FontWeight.Medium,
                            color = colors.danger
                        )
                    }
                }
            }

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

                    // 应用内一键检查 GitHub Releases 最新正式版
                    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
                    val updateContext = androidx.compose.ui.platform.LocalContext.current
                    var checkingUpdate by remember { mutableStateOf(false) }
                    var latestRelease by remember { mutableStateOf<com.personal.lingdong.data.network.AppReleaseInfo?>(null) }
                    var updateCheckNote by remember { mutableStateOf<String?>(null) }

                    if (latestRelease != null) {
                        val rel = latestRelease!!
                        AlertDialog(
                            onDismissRequest = { latestRelease = null },
                            containerColor = colors.bgSurface,
                            titleContentColor = colors.textPrimary,
                            textContentColor = colors.textSecondary,
                            title = {
                                Text(if (rel.hasUpdate) "发现新版本 ${rel.tagName}" else "当前已是最新版本")
                            },
                            text = {
                                Column(
                                    modifier = Modifier.verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "当前版本：v${com.personal.lingdong.BuildConfig.VERSION_NAME} · 最新版本：${rel.tagName}",
                                        style = LingDongType.Caption,
                                        color = colors.accentElectric
                                    )
                                    if (rel.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = rel.releaseNotes.take(600),
                                            style = LingDongType.Caption,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val targetUrl = rel.apkDownloadUrl ?: rel.htmlUrl
                                        runCatching {
                                            updateContext.startActivity(
                                                android.content.Intent(
                                                    android.content.Intent.ACTION_VIEW,
                                                    Uri.parse(targetUrl)
                                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                        latestRelease = null
                                    }
                                ) {
                                    Text(
                                        if (rel.hasUpdate) "下载新版 APK" else "查看 Release",
                                        color = colors.accentElectric
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { latestRelease = null }) {
                                    Text("关闭", color = colors.textSecondary)
                                }
                            }
                        )
                    }

                    ProfileNavRow(
                        title = "检查更新（v${com.personal.lingdong.BuildConfig.VERSION_NAME}）",
                        trailing = when {
                            checkingUpdate -> "检查中..."
                            !updateCheckNote.isNullOrBlank() -> updateCheckNote!!
                            else -> "GitHub Releases"
                        },
                        onClick = {
                            if (!checkingUpdate) {
                                checkingUpdate = true
                                updateCheckNote = null
                                updateScope.launch {
                                    val res = com.personal.lingdong.data.network.AppUpdateChecker.checkLatestRelease()
                                    checkingUpdate = false
                                    res.onSuccess { info ->
                                        latestRelease = info
                                        updateCheckNote = if (info.hasUpdate) "有新版 ${info.tagName}" else "已是最新"
                                    }.onFailure { err ->
                                        updateCheckNote = err.message ?: "检查失败"
                                    }
                                }
                            }
                        }
                    )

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

            Spacer(modifier = Modifier.height(12.dp))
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
    onAlignDashboardSoc: (Int) -> Unit = {},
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

    var nominalV by remember(spec.nominalVoltage) { mutableIntStateOf(spec.nominalVoltage) }
    var autoInferV by remember(spec.autoInferredVoltage) { mutableStateOf(spec.autoInferredVoltage) }
    var chemistry by remember(spec.chemistry) { mutableStateOf(spec.chemistry) }
    var cellSeries by remember(spec.cellSeriesCount) { mutableStateOf(spec.cellSeriesCount) }
    var dashboardSocInput by remember { mutableStateOf("") }
    var preferCalibrated by remember(spec.preferCalibratedDisplay) { mutableStateOf(spec.preferCalibratedDisplay) }
    var capacityInput by remember(spec.capacityAh) { mutableStateOf(spec.capacityAh.toString()) }
    var fullAnchorInput by remember(spec.fullChargeAnchorV) {
        mutableStateOf(spec.fullChargeAnchorV?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
    }
    var fullRangeInput by remember(spec.estimatedFullRangeKm) {
        mutableStateOf(spec.estimatedFullRangeKm?.let { String.format(Locale.US, "%.0f", it) }.orEmpty())
    }
    var mileageInput by remember(currentManualKm, apiMileageKm) {
        mutableStateOf((currentManualKm ?: apiMileageKm)?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
    }

    var samplesExpanded by remember { mutableStateOf(false) }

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

            // 卡片 1：校准状态总览 + 一键满电锚点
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

                    // 校准电量细进度条
                    val socFrac = (calibrationSummary.calibratedSoc ?: 0).coerceIn(0, 100) / 100f
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.bgSurface)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(socFrac)
                                .height(6.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(
                                    when {
                                        socFrac <= 0.2f -> colors.warning
                                        else -> colors.accentElectric
                                    }
                                )
                        )
                    }

                    if (spec.fullChargeAnchorV != null || spec.fullChargeAnchorMileageKm != null) {
                        val anchorVText = spec.fullChargeAnchorV?.let { String.format(Locale.CHINA, "%.1fV", it) } ?: "--"
                        val anchorKmText = spec.fullChargeAnchorMileageKm?.let { String.format(Locale.CHINA, "%.1f km", it) } ?: "--"
                        Text(
                            text = "已记录锚点（${spec.anchorSocPercent}%）：$anchorVText · 基准里程 $anchorKmText",
                            style = LingDongType.CaptionTabular,
                            color = colors.textTertiary
                        )
                    }

                    // 通用：按仪表真实电量一键对齐（磷酸铁锂/三元锂/铅酸均适用）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = dashboardSocInput,
                            onValueChange = { dashboardSocInput = it.filter { c -> c.isDigit() }.take(3) },
                            modifier = Modifier.weight(1f),
                            label = { Text("输入仪表真实电量 %（如 88）", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accentElectric,
                                unfocusedBorderColor = colors.borderSubtle,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary
                            )
                        )
                        OutlinedButton(
                            onClick = {
                                val parsed = dashboardSocInput.toIntOrNull()
                                if (parsed != null && parsed in 1..100) {
                                    onAlignDashboardSoc(parsed)
                                    dashboardSocInput = ""
                                }
                            },
                            enabled = (dashboardSocInput.toIntOrNull() ?: 0) in 1..100,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.6f))
                        ) {
                            Text("对齐仪表", style = LingDongType.Caption, color = colors.accentElectric)
                        }
                    }
                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))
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

            // 卡片 2：电池规格配置（无 4+1 换行，左右输入框严格等高）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("电池规格配置", style = LingDongType.CardTitle, color = colors.textPrimary)

                    // 电池化学类型：单行 3 等宽
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("电池类型（决定电压-电量曲线）", style = LingDongType.Caption, color = colors.textSecondary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            com.personal.lingdong.data.model.BatteryChemistry.entries.forEach { chem ->
                                CompactOptionPill(
                                    label = chem.label,
                                    selected = chemistry == chem,
                                    onClick = {
                                        chemistry = chem
                                        cellSeries = com.personal.lingdong.data.BatteryCalibrationEngine.defaultSeriesFor(chem, nominalV)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // 锂电池串数选择（区分 15S/16S 磷酸铁锂 与 13S/14S 三元锂）
                        val seriesOpts = com.personal.lingdong.data.BatteryCalibrationEngine.seriesOptionsFor(chemistry, nominalV)
                        if (seriesOpts.isNotEmpty()) {
                            val activeSeries = cellSeries?.takeIf { s -> seriesOpts.any { it.first == s } }
                                ?: com.personal.lingdong.data.BatteryCalibrationEngine.defaultSeriesFor(chemistry, nominalV)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (chemistry == com.personal.lingdong.data.model.BatteryChemistry.LFP_LITHIUM) {
                                    "磷酸铁锂串数（满充 ~54.5V 选 15串，~58.4V 选 16串）"
                                } else {
                                    "三元锂串数（按满充电压选择）"
                                },
                                style = LingDongType.Caption,
                                color = colors.textSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                seriesOpts.forEach { (sCount, sLabel) ->
                                    CompactOptionPill(
                                        label = sLabel,
                                        selected = activeSeries == sCount,
                                        onClick = { cellSeries = sCount },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 标称电压：单行 5 等宽（消灭 4+1 孤儿按钮）
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("标称电压（36V ~ 96V）", style = LingDongType.Caption, color = colors.textSecondary)
                            Text("${nominalV}V", style = LingDongType.BodyTabular, color = colors.accentElectric)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(48, 60, 72, 84, 96).forEach { v ->
                                CompactOptionPill(
                                    label = "${v}V",
                                    selected = !autoInferV && nominalV == v,
                                    onClick = {
                                        nominalV = v
                                        autoInferV = false
                                    },
                                    modifier = Modifier.weight(1f)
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
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 电池容量：单行 5 等宽 + 自定义输入
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("电池容量（Ah）", style = LingDongType.Caption, color = colors.textSecondary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(20, 30, 32, 45, 48).forEach { ah ->
                                CompactOptionPill(
                                    label = "${ah}Ah",
                                    selected = capacityInput.toIntOrNull() == ah,
                                    onClick = { capacityInput = ah.toString() },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = capacityInput,
                            onValueChange = { capacityInput = it.filter { c -> c.isDigit() }.take(3) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("自定义容量（Ah）", maxLines = 1) },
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
                                label = { Text("满电电压(V)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                                label = { Text("满电续航(km)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                                    cellSeriesCount = cellSeries,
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
                }
            }

            // 卡片 3：总里程校准（独立卡片解耦）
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
                            shape = RoundedCornerShape(12.dp),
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
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentElectric.copy(alpha = 0.14f),
                                contentColor = colors.accentElectric
                            )
                        ) {
                            Text("保存校准", fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // 卡片 4：采样记录（默认折叠，展开按三列对齐）
            if (voltageMileageSamples.isNotEmpty() || calibrationSummary.sampleCount > 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.bgSurfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { samplesExpanded = !samplesExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "采样记录（${voltageMileageSamples.size} 条）",
                                style = LingDongType.CardTitle,
                                color = colors.textPrimary
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = if (samplesExpanded) "收起 ▴" else "展开 ▾",
                                    style = LingDongType.Caption,
                                    color = colors.accentElectric
                                )
                                Text(
                                    text = "清空",
                                    style = LingDongType.Caption,
                                    color = colors.danger,
                                    modifier = Modifier.clickable(onClick = onClearSamples)
                                )
                            }
                        }
                        if (samplesExpanded) {
                            HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))
                            voltageMileageSamples.take(8).forEach { s ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = s.timestampText,
                                        style = LingDongType.CaptionTabular,
                                        color = colors.textTertiary
                                    )
                                    Text(
                                        text = String.format(Locale.CHINA, "%.1fV", s.voltage),
                                        style = LingDongType.CaptionTabular,
                                        color = colors.textSecondary
                                    )
                                    Text(
                                        text = String.format(Locale.CHINA, "%.1f km", s.totalMileageKm),
                                        style = LingDongType.CaptionTabular,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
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
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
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
        com.personal.lingdong.data.KeepAliveHelper.requestIgnoreBatteryOptimizations(context)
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

    fun checkBatteryIgnored(): Boolean =
        com.personal.lingdong.data.KeepAliveHelper.isIgnoringBatteryOptimizations(context)

    fun checkCompanionAssociated(): Boolean =
        com.personal.lingdong.data.KeepAliveHelper.isCompanionDeviceAssociated(context, settings.pairedDeviceMac)

    var blePermGranted by remember { mutableStateOf(checkBlePermGranted()) }
    var btEnabled by remember { mutableStateOf(checkBtEnabled()) }
    var notifGranted by remember { mutableStateOf(checkNotificationGranted()) }
    var batteryIgnored by remember { mutableStateOf(checkBatteryIgnored()) }
    var companionAssociated by remember(settings.pairedDeviceMac) { mutableStateOf(checkCompanionAssociated()) }
    var companionBusy by remember { mutableStateOf(false) }
    var companionHint by remember(settings.pairedDeviceMac) { mutableStateOf<String?>(null) }

    fun refreshPermissionStates() {
        blePermGranted = checkBlePermGranted()
        btEnabled = checkBtEnabled()
        notifGranted = checkNotificationGranted()
        batteryIgnored = checkBatteryIgnored()
        companionAssociated = checkCompanionAssociated()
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

    val companionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) {
        companionBusy = false
        refreshPermissionStates()
        companionHint = if (companionAssociated) "已绑定系统蓝牙伴侣设备" else "已取消或未完成系统伴侣绑定"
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
        if (allGranted) {
            action?.invoke()
        } else if (granted.isNotEmpty()) {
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

    var showAdvancedBle by remember {
        mutableStateOf(
            settings.manualProtocolOverride != null || scanState.isScanning || scanState.devices.isNotEmpty()
        )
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

            // ==================== 卡片 1：控车通道 + 蓝牙状态 + 权限状态 ====================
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
                        text = "控车通道（按当前车辆独立保存）",
                        style = LingDongType.CardTitle,
                        color = colors.textPrimary
                    )
                    // 单行 3 等宽分段选项卡（不换行）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        com.personal.lingdong.data.model.ControlChannelMode.entries.forEach { mode ->
                            val isMqttOnly = mode == com.personal.lingdong.data.model.ControlChannelMode.MQTT_ONLY
                            val enabled = !isMqttOnly || carSupportsCloudMqtt
                            val shortLabel = when (mode) {
                                com.personal.lingdong.data.model.ControlChannelMode.AUTO_BLE_FIRST -> "自动蓝牙"
                                com.personal.lingdong.data.model.ControlChannelMode.BLE_ONLY -> "纯蓝牙"
                                com.personal.lingdong.data.model.ControlChannelMode.MQTT_ONLY -> "仅云端"
                            }
                            CompactOptionPill(
                                label = shortLabel,
                                selected = settings.controlChannelMode == mode,
                                enabled = enabled,
                                onClick = {
                                    onUpdateSettings(settings.copy(controlChannelMode = mode))
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        text = if (!carSupportsCloudMqtt) {
                            "当前车辆未下发云端通道参数，不支持「仅云端」及云端回退。"
                        } else {
                            settings.controlChannelMode.desc
                        },
                        style = LingDongType.Caption,
                        color = if (!carSupportsCloudMqtt) colors.warning else colors.textSecondary
                    )

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 当前车辆蓝牙识别与协议摘要
                    val hasMac = !settings.pairedDeviceMac.isNullOrBlank()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = when {
                                    hasMac && settings.bleMacAutoSynced -> "车辆蓝牙已自动识别"
                                    hasMac -> "已手动绑定车辆蓝牙"
                                    else -> "尚未识别车辆蓝牙（刷新车况同步）"
                                },
                                style = LingDongType.Caption,
                                fontWeight = FontWeight.Medium,
                                color = if (hasMac) colors.textPrimary else colors.textSecondary
                            )
                            if (hasMac) {
                                Text(
                                    text = "${settings.pairedDeviceName ?: "台铃车辆"} · ${com.personal.lingdong.data.model.maskBleMac(settings.pairedDeviceMac)}",
                                    style = LingDongType.CaptionTabular,
                                    color = colors.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.accentElectric.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = settings.effectiveProtocol.label,
                                style = LingDongType.Caption,
                                color = colors.accentElectric,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 实时权限与后台保活状态
                    val allReady = blePermGranted && btEnabled && notifGranted && batteryIgnored
                    if (allReady) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                                text = "系统设置 ›",
                                style = LingDongType.Caption,
                                color = colors.textSecondary,
                                modifier = Modifier.clickable { openAppDetailsSettings() }
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "权限就绪检查（缺失项优先直接弹授权窗，系统限制项直达设置页）",
                                style = LingDongType.Caption,
                                color = colors.warning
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
                            // 3. 后台电池保活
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
                                        Text("一键豁免", style = LingDongType.Caption, color = colors.warning)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 系统蓝牙伴侣设备绑定（Android 原生防杀豁免）+ 开机自启恢复说明
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "系统蓝牙伴侣绑定",
                                style = LingDongType.Body,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = when {
                                    companionAssociated -> "已注册系统伴侣设备 · 后台唤醒防杀已增强"
                                    !hasMac -> "识别车辆蓝牙后可绑定，提升息屏后台存活率"
                                    else -> "靠近车辆时点右侧绑定，获取系统级后台豁免"
                                },
                                style = LingDongType.Caption,
                                color = if (companionAssociated) colors.accentElectric else colors.textTertiary
                            )
                        }
                        if (companionAssociated) {
                            Text("已绑定", style = LingDongType.Caption, color = colors.accentElectric)
                        } else if (hasMac) {
                            OutlinedButton(
                                enabled = !companionBusy,
                                onClick = {
                                    requestPermissionsAndRun(includeNotification = false) {
                                        companionBusy = true
                                        companionHint = "正在搜索附近车机并拉起系统伴侣绑定..."
                                        com.personal.lingdong.data.KeepAliveHelper.requestCompanionAssociation(
                                            context = context,
                                            mac = settings.pairedDeviceMac,
                                            mainExecutor = androidx.core.content.ContextCompat.getMainExecutor(context),
                                            onIntentSenderReady = { sender ->
                                                runCatching {
                                                    companionLauncher.launch(
                                                        androidx.activity.result.IntentSenderRequest.Builder(sender).build()
                                                    )
                                                }.onFailure {
                                                    companionBusy = false
                                                    companionHint = "拉起系统绑定弹窗失败"
                                                }
                                            },
                                            onAssociated = {
                                                companionBusy = false
                                                refreshPermissionStates()
                                                companionHint = "已绑定系统蓝牙伴侣设备"
                                            },
                                            onFailure = { msg ->
                                                companionBusy = false
                                                companionHint = msg
                                            }
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = if (companionBusy) "搜索中" else "系统绑定",
                                    style = LingDongType.Caption,
                                    color = colors.accentElectric
                                )
                            }
                        }
                    }
                    companionHint?.let { hint ->
                        Text(text = hint, style = LingDongType.Caption, color = colors.textSecondary)
                    }
                    Text(
                        text = "已支持开机/升级后自动恢复守护；OriginOS 等国产系统建议同时开启「自启动」并锁定多任务卡片。",
                        style = LingDongType.Caption,
                        color = colors.textTertiary
                    )
                }
            }

            // ==================== 卡片 2：无感控车核心开关 ====================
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

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 靠近自动解锁（撤防）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("靠近自动解锁（撤防）", style = LingDongType.Body, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                            Text("信号达标且当前“已设防”时自动撤防", style = LingDongType.Caption, color = colors.textSecondary)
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

                    // 解锁后自动启动（上电）
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("解锁后自动启动（上电）", style = LingDongType.Body, fontWeight = FontWeight.Medium, color = colors.textPrimary)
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
                        if (settings.autoStartAfterUnlock && settings.autoUnlock) {
                            Text(
                                text = "注意：请在驻车安全环境开启，防止隔墙或闪断重连误上电。",
                                style = LingDongType.Caption,
                                color = colors.warning
                            )
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 离开 / 断连处理：整齐 2x2 网格
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "离开 / 断连处理（走远 ${settings.leaveDelaySeconds} 秒后触发）",
                            style = LingDongType.Caption,
                            color = colors.textSecondary
                        )
                        val leaveRows = com.personal.lingdong.data.model.BleLeaveAction.entries.chunked(2)
                        leaveRows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { action ->
                                    CompactOptionPill(
                                        label = action.label,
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
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        if (settings.controlChannelMode == com.personal.lingdong.data.model.ControlChannelMode.BLE_ONLY &&
                            (settings.leaveAction == com.personal.lingdong.data.model.BleLeaveAction.CLOUD_STOP_AND_LOCK ||
                                settings.leaveAction == com.personal.lingdong.data.model.BleLeaveAction.CLOUD_LOCK)
                        ) {
                            Text(
                                text = "当前为「纯蓝牙」模式，离开后不会触发云端关机/设防，仅发离开提醒。",
                                style = LingDongType.Caption,
                                color = colors.warning
                            )
                        } else if (settings.leaveAction == com.personal.lingdong.data.model.BleLeaveAction.CLOUD_STOP_AND_LOCK) {
                            Text(
                                text = "安全校验：触发前确认车辆静止（位移 ≤ 12m）且未返回，骑行中不会误断电。",
                                style = LingDongType.Caption,
                                color = colors.textTertiary
                            )
                        }
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                    // 靠近自动开座桶
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("靠近自动开座桶", style = LingDongType.Body, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                        Switch(
                            checked = settings.nearSeatOpen,
                            enabled = settings.enabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(nearSeatOpen = it)) },
                            colors = SwitchDefaults.colors(checkedThumbColor = colors.bgCanvas, checkedTrackColor = colors.accentElectric)
                        )
                    }
                }
            }

            // ==================== 卡片 3：高级参数与设备调试（默认折叠） ====================
            val rssiBrief = com.personal.lingdong.data.model.BleRssiThreshold.entries
                .firstOrNull { it.dbm == settings.rssiThresholdDbm }
                ?.let { "${it.dbm}dBm" } ?: "${settings.rssiThresholdDbm}dBm"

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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvancedBle = !showAdvancedBle },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("高级参数与设备调试", style = LingDongType.CardTitle, color = colors.textPrimary)
                            Text(
                                text = "阈值 $rssiBrief · 冷却 ${settings.cooldownSeconds}s · ${settings.protocolDisplayLabel}",
                                style = LingDongType.CaptionTabular,
                                color = colors.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (showAdvancedBle) "收起 ▴" else "展开 ▾",
                            style = LingDongType.Caption,
                            color = colors.accentElectric
                        )
                    }

                    if (showAdvancedBle) {
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                        // 触发距离：单行 3 等宽
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("触发距离（约估距离 / 信号阈值）", style = LingDongType.Caption, color = colors.textSecondary)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                com.personal.lingdong.data.model.BleRssiThreshold.entries.forEach { level ->
                                    val compactText = when (level) {
                                        com.personal.lingdong.data.model.BleRssiThreshold.NEAR -> "1-2m\n-55dBm"
                                        com.personal.lingdong.data.model.BleRssiThreshold.MEDIUM -> "3-5m\n-68dBm"
                                        com.personal.lingdong.data.model.BleRssiThreshold.FAR -> "6-10m\n-75dBm"
                                    }
                                    CompactOptionPill(
                                        label = compactText,
                                        selected = settings.rssiThresholdDbm == level.dbm,
                                        maxLines = 2,
                                        onClick = { onUpdateSettings(settings.copy(rssiThresholdDbm = level.dbm)) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Text(
                                text = "实际距离会受口袋遮挡、金属车身与墙体影响",
                                style = LingDongType.Caption,
                                color = colors.textTertiary
                            )
                        }

                        // 断连冷却去重：单行 3 等宽
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("断连冷却去重（真正断开满冷却期才允许再次触发）", style = LingDongType.Caption, color = colors.textSecondary)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(30, 60, 120).forEach { sec ->
                                    CompactOptionPill(
                                        label = "${sec} 秒",
                                        selected = settings.cooldownSeconds == sec,
                                        onClick = { onUpdateSettings(settings.copy(cooldownSeconds = sec)) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.7f))

                        // 协议覆盖
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("蓝牙控车协议覆盖（默认 GATT 自动识别）", style = LingDongType.Caption, color = colors.textSecondary)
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

                        // 官方 App 占用提示
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.warning.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "提示：若台铃官方 App 在后台连接车辆，BLE 会被占用导致扫不到，请先关闭官方 App 再试。",
                                style = LingDongType.Caption,
                                color = colors.warning,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }

                        // 手动扫描（备用）
                        OutlinedButton(
                            onClick = {
                                if (scanState.isScanning) {
                                    onStopScan()
                                } else {
                                    requestPermissionsAndRun(includeNotification = false) { onStartScan() }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = if (scanState.isScanning) "停止扫描" else "手动扫描 / 更换蓝牙设备（备用）",
                                color = colors.accentElectric
                            )
                        }

                        if (scanState.isScanning || scanState.devices.isNotEmpty() || scanState.statusText != "未扫描") {
                            Text(text = scanState.statusText, style = LingDongType.Caption, color = colors.textTertiary)
                        }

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
                                        color = colors.bgSurface,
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
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun CompactOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = 1
) {
    val colors = LocalLingDongColors.current
    val bgColor = when {
        !enabled -> colors.bgSurface.copy(alpha = 0.5f)
        selected -> colors.accentElectric.copy(alpha = 0.14f)
        else -> colors.bgSurface
    }
    val borderColor = when {
        !enabled -> colors.borderSubtle.copy(alpha = 0.4f)
        selected -> colors.accentElectric.copy(alpha = 0.65f)
        else -> colors.borderSubtle
    }
    val textColor = when {
        !enabled -> colors.textTertiary
        selected -> colors.accentElectric
        else -> colors.textSecondary
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.2.dp else 1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = LingDongType.Caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = textColor,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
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
            onPickVehiclePhoto = {},
            onResetVehiclePhoto = {},
            onSelectThemeMode = {},
            onSelectAccentPreset = {},
            onSaveRegeoConfig = { _, _ -> },
            onConnectMqtt = {},
            onDisconnectMqtt = {},
            onToggleVerboseLogging = {},
            onConfirmLogout = {}
        )
    }
}
