package com.personal.lingdong.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.lingdong.data.ble.EcuBleCodec
import com.personal.lingdong.data.ble.EcuState
import com.personal.lingdong.data.model.CachedVehicleProfile
import com.personal.lingdong.data.model.CarSysSettings
import com.personal.lingdong.data.model.FirmVersion
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors

/**
 * ECU 设置与 OTA 云端状态子页（仅查询云端 ECU 参数、固件版本与 OTA 状态，不下载也不自行刷写固件）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EcuOtaSheet(
    ecuSettings: CarSysSettings,
    firmVersion: FirmVersion?,
    bleEcuState: EcuState? = null,
    isEcuBusy: Boolean = false,
    ecuFeedback: String? = null,
    onReadBleEcu: () -> Unit = {},
    onWriteBleEcu: (EcuState) -> Unit = {},
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accentGlow,
        selectedLabelColor = colors.accentElectric
    )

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
            Text("ECU 驾驶参数与固件", style = LingDongType.ScreenTitle, color = colors.textPrimary)

            // 蓝牙直调 ECU（0000fcc0 -> fcc1 / fbb1）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.accentElectric.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("蓝牙直调 ECU（0000fcc0）", style = LingDongType.CardTitle, color = colors.textPrimary)
                            Text(
                                text = bleEcuState?.let { "已连接通道 ${it.channel.name}，修改后立即写入车机" }
                                    ?: "靠近车辆后点击读取，离线可调缓启动/巡航/防滑等",
                                style = LingDongType.Caption,
                                color = colors.textSecondary
                            )
                        }
                        Button(
                            onClick = onReadBleEcu,
                            enabled = !isEcuBusy,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentElectric,
                                contentColor = colors.bgCanvas
                            )
                        ) {
                            Text(if (isEcuBusy) "处理中..." else if (bleEcuState == null) "蓝牙读取" else "重新读取")
                        }
                    }

                    if (!ecuFeedback.isNullOrBlank()) {
                        Text(
                            text = ecuFeedback,
                            style = LingDongType.Caption,
                            color = colors.accentElectric
                        )
                    }

                    if (bleEcuState == null) {
                        HorizontalDivider(color = colors.borderSubtle)
                        Text(
                            text = "可调项预览（连上蓝牙读取后按本车硬件能力自动解锁对应开关）",
                            style = LingDongType.Caption,
                            color = colors.textTertiary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "TCS 防滑", "缓启动", "运动起步", "定速巡航",
                                "推车助力", "倒车模式", "坡道驻车", "防溜坡",
                                "低电保护", "能量回收", "陡坡缓降"
                            ).forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.bgSurface,
                                    border = BorderStroke(1.dp, colors.borderSubtle)
                                ) {
                                    Text(
                                        text = tag,
                                        style = LingDongType.Caption,
                                        color = colors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        HorizontalDivider(color = colors.borderSubtle)

                        // 单开关项（仅展示该车 ECU 能力位支持的项）
                        val supportedToggles = EcuBleCodec.TOGGLE_SPECS.filter { spec ->
                            EcuBleCodec.supports(bleEcuState.channel, spec.type) &&
                                bleEcuState.abilities.supports(spec.type) == true
                        }
                        if (supportedToggles.isEmpty()) {
                            Text(
                                text = "当前 ECU 未上报可调单开关能力位",
                                style = LingDongType.Caption,
                                color = colors.textTertiary
                            )
                        } else {
                            supportedToggles.forEach { spec ->
                                val checked = bleEcuState.flag(spec.type) == true
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(spec.title, style = LingDongType.Body, color = colors.textPrimary)
                                        Text(spec.subtitle, style = LingDongType.Caption, color = colors.textTertiary)
                                    }
                                    androidx.compose.material3.Switch(
                                        checked = checked,
                                        enabled = !isEcuBusy,
                                        onCheckedChange = { next ->
                                            val updated = EcuBleCodec.setFlag(bleEcuState, spec.type, next)
                                            onWriteBleEcu(updated)
                                        }
                                    )
                                }
                            }
                        }

                        // 多档位项：能量回收（ER）
                        if (bleEcuState.abilities.er == true) {
                            val currentEr = bleEcuState.bits(EcuBleCodec.TYPE_ER)
                            Text("能量回收强度", style = LingDongType.Caption, color = colors.textSecondary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("00" to "关闭", "01" to "低", "10" to "中", "11" to "高").forEach { (bits, label) ->
                                    FilterChip(
                                        selected = currentEr == bits,
                                        enabled = !isEcuBusy,
                                        onClick = { onWriteBleEcu(EcuBleCodec.setBits(bleEcuState, EcuBleCodec.TYPE_ER, bits)) },
                                        label = { Text(label) },
                                        colors = chipColors
                                    )
                                }
                            }
                        }

                        // 多档位项：陡坡缓降（HDC）
                        if (bleEcuState.abilities.hdc == true) {
                            val currentHdc = bleEcuState.bits(EcuBleCodec.TYPE_HDC)
                            Text("陡坡缓降等级", style = LingDongType.Caption, color = colors.textSecondary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("00" to "关闭", "01" to "弱", "10" to "中", "11" to "强").forEach { (bits, label) ->
                                    FilterChip(
                                        selected = currentHdc == bits,
                                        enabled = !isEcuBusy,
                                        onClick = { onWriteBleEcu(EcuBleCodec.setBits(bleEcuState, EcuBleCodec.TYPE_HDC, bits)) },
                                        label = { Text(label) },
                                        colors = chipColors
                                    )
                                }
                            }
                        }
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
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("固件与云端 OTA 状态", style = LingDongType.CardTitle, color = colors.textPrimary)
                    InfoPairRow("4G 中控固件", firmVersion?.centralVersion ?: "该车型未上报")
                    InfoPairRow("GPS 蓝牙固件", firmVersion?.bleVersion ?: "该车型未上报")
                    InfoPairRow("智能中控蓝牙 / 电控", firmVersion?.motorCtrlVersion ?: "该车型未上报")
                    InfoPairRow(
                        "云端 OTA 状态",
                        when {
                            firmVersion == null -> "暂未获取"
                            firmVersion.hasUpdate -> "发现新版本 ${firmVersion.latestVersion ?: ""}"
                            else -> "已是最新版本"
                        }
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.bgSurfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("云端系统参数（只读）", style = LingDongType.CardTitle, color = colors.textPrimary)
                    InfoPairRow("静音模式", if (ecuSettings.muteMode) "开启" else "关闭")
                    InfoPairRow("自动落锁", if (ecuSettings.autoLock) "开启" else "关闭")
                    InfoPairRow("震动灵敏度", "档位 ${ecuSettings.vibrationSensitivity}")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

/**
 * 桌面快捷方式管理页：可选择任意缓存车辆、执行通道（BLE 近场 / 云控）与动作生成桌面快捷方式。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShortcutManagerSheet(
    cachedVehicles: List<CachedVehicleProfile>,
    fallbackCarId: String,
    fallbackCarName: String,
    onPinShortcut: (carId: String, carName: String, command: VehicleCommand, channel: ShortcutChannel) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accentGlow,
        selectedLabelColor = colors.accentElectric
    )

    val vehicleList = if (cachedVehicles.isNotEmpty()) {
        cachedVehicles
    } else {
        listOf(CachedVehicleProfile(carId = fallbackCarId.ifBlank { "default" }, carName = fallbackCarName))
    }

    val nameCounts = vehicleList.groupingBy { it.carName.ifBlank { "台铃电动车" } }.eachCount()

    var selectedCarId by remember { mutableStateOf(vehicleList.first().carId) }
    val selectedCar = vehicleList.firstOrNull { it.carId == selectedCarId } ?: vehicleList.first()
    var selectedChannel by remember(selectedCar.carId) {
        mutableStateOf(ShortcutChannel.BLE)
    }
    var selectedCommand by remember { mutableStateOf(VehicleCommand.START) }
    var customLabel by remember(selectedCar.carId, selectedCommand) {
        mutableStateOf(
            com.personal.lingdong.data.ShortcutHelper.buildDefaultLabel(
                command = selectedCommand,
                carSuffix = selectedCar.shortSuffix,
                carName = selectedCar.carName
            )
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
            Text("桌面快捷方式", style = LingDongType.ScreenTitle, color = colors.textPrimary)
            Text(
                text = "点击桌面图标将在后台静默控车，不弹进应用；每台车与动作自动生成专属配色图标和角标。",
                style = LingDongType.Caption,
                color = colors.textSecondary
            )

            Text("1. 选择车辆", style = LingDongType.CardTitle, color = colors.textPrimary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                vehicleList.forEach { car ->
                    val isDup = (nameCounts[car.carName.ifBlank { "台铃电动车" }] ?: 0) > 1
                    val title = car.disambiguatedLabel(duplicateName = isDup || vehicleList.size > 1)
                    val capTag = if (car.supportsCloudMqtt) "蓝牙+云端" else "仅蓝牙"
                    FilterChip(
                        selected = selectedCar.carId == car.carId,
                        onClick = {
                            selectedCarId = car.carId
                            if (!car.supportsCloudMqtt && selectedChannel == ShortcutChannel.CLOUD) {
                                selectedChannel = ShortcutChannel.BLE
                            }
                        },
                        label = { Text("$title ($capTag)") },
                        colors = chipColors
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            Text("2. 执行通道", style = LingDongType.CardTitle, color = colors.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShortcutChannel.entries.forEach { ch ->
                    val enabled = ch != ShortcutChannel.CLOUD || selectedCar.supportsCloudMqtt
                    FilterChip(
                        selected = selectedChannel == ch,
                        enabled = enabled,
                        onClick = { selectedChannel = ch },
                        label = { Text(ch.label) },
                        colors = chipColors
                    )
                }
            }
            if (!selectedCar.supportsCloudMqtt) {
                Text(
                    text = "当前选中车辆未下发云端参数，已自动锁定为「蓝牙近场」。",
                    style = LingDongType.Caption,
                    color = colors.warning
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            Text("3. 控车动作", style = LingDongType.CardTitle, color = colors.textPrimary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VehicleCommand.entries.forEach { cmd ->
                    FilterChip(
                        selected = selectedCommand == cmd,
                        onClick = { selectedCommand = cmd },
                        label = { Text(cmd.label) },
                        colors = chipColors
                    )
                }
            }

            HorizontalDivider(color = colors.borderSubtle)

            Text("4. 桌面显示名称（最多 8 字，防截断）", style = LingDongType.CardTitle, color = colors.textPrimary)
            androidx.compose.material3.OutlinedTextField(
                value = customLabel,
                onValueChange = { customLabel = it.take(10) },
                singleLine = true,
                placeholder = { Text("例如：启动·${selectedCar.shortSuffix.ifBlank { "1号车" }}") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = {
                    val labelPayload = customLabel.trim().takeIf { it.isNotBlank() }
                        ?.let { "${com.personal.lingdong.ui.MainViewModel.CUSTOM_SHORTCUT_LABEL_PREFIX}$it" }
                        ?: selectedCar.carName
                    onPinShortcut(selectedCar.carId, labelPayload, selectedCommand, selectedChannel)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentElectric,
                    contentColor = colors.bgCanvas
                )
            ) {
                Text("添加到桌面", fontWeight = FontWeight.SemiBold)
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun InfoPairRow(label: String, value: String) {
    val colors = LocalLingDongColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = LingDongType.Caption, color = colors.textSecondary)
        Text(text = value, style = LingDongType.BodyTabular, color = colors.textPrimary)
    }
}
