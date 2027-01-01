package com.personal.lingdong.data.model

import kotlinx.serialization.Serializable

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class AuthExpired(val message: String) : ApiResult<Nothing>()
    data class Error(val message: String, val code: String? = null) : ApiResult<Nothing>()
}

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class AccentPreset(
    val key: String,
    val label: String,
    val darkHex: Long,
    val lightHex: Long
) {
    OBSIDIAN_SILVER("obsidian_silver", "曜黑银", 0xFFD0D7E2, 0xFF374151),
    FOREST_GREEN("forest_green", "森绿", 0xFF2ED3A6, 0xFF0D9D78),
    LAKE_BLUE("lake_blue", "湖蓝", 0xFF38BDF8, 0xFF0284C7),
    CYAN_JADE("cyan_jade", "青碧", 0xFF22D3EE, 0xFF0891B2),
    STAR_INDIGO("star_indigo", "星靛", 0xFF818CF8, 0xFF4F46E5),
    WARM_ORANGE("warm_orange", "暖橙", 0xFFFB923C, 0xFFEA580C);

    companion object {
        fun fromKey(key: String?): AccentPreset = entries.firstOrNull { it.key == key } ?: FOREST_GREEN
    }
}

enum class RegeoProvider(val key: String, val label: String) {
    AMAP("amap", "高德地图"),
    TENCENT("tencent", "腾讯位置服务");

    companion object {
        fun fromKey(key: String?): RegeoProvider = entries.firstOrNull { it.key == key } ?: AMAP
    }
}

data class SliderVerifyResult(
    val passed: Boolean,
    val captchaPassToken: String,
    val captchaMsg: String = ""
)

data class LoginResult(
    val authorization: String,
    val uid: String?,
    val phone: String?,
    val nickname: String?
)

data class UserProfile(
    val uid: String,
    val nickname: String,
    val avatar: String,
    val phone: String
)

data class UserCar(
    val carId: String,
    val carName: String,
    val modelType: Int?,
    val frame: String,
    val imei: String,
    val online: Boolean,
    val carPhoto: String? = null,
    val shareCarFlag: Boolean = false
) {
    val displayName: String
        get() = carName.ifBlank { "我的台铃电动车" }

    val isSupportedNewPlatform: Boolean
        get() = modelType == null || (modelType != 1 && modelType != 2)
}

data class CarStatus(
    val carId: String,
    val carName: String,
    val frame: String,
    val modelType: Int?,
    val imei: String,
    val imeiGps: String?,
    val mqHost: String?,
    val mqPort: Int?,
    val mqUsername: String?,
    val mqPassword: String?,
    val online: Boolean,
    val acc: Boolean,
    val defenceStatus: Boolean,
    val charging: Boolean,
    val soc: Int?,
    val voltage: Double?,
    val estimateRange: Double?,
    val maxMileage: Double? = null,
    val totalMileage: Double?,
    val lat: Double?,
    val lng: Double?,
    val speed: Double? = null,
    val isGps: Boolean = true,
    val updateTime: String?,
    val carPhoto: String? = null,
    val bleMac: String? = null,
    val isThinkRideBLE: Boolean? = null,
    val linkCode: String? = null,
    val hasPasswordInfo: Boolean = false,
    val blePasswordMain: String? = null,
    val blePasswordChild: String? = null,
    val blePasswordChildren: List<String> = emptyList(),
    val carUserId: String? = null,
    val shareCarFlag: Boolean = false
) {
    /** 当前车辆是否具备完整的云端 MQTT 通道参数（不含 mqHost/mqPort/mqUsername 时严禁回退或建连云端） */
    val supportsCloudMqtt: Boolean
        get() = !mqHost.isNullOrBlank() && (mqPort ?: 0) > 0 && !mqUsername.isNullOrBlank()
}

data class BatteryInfo(
    val healthScore: Int?,
    val cycleCount: Int?,
    val temperature: Double?,
    val voltage: Double?,
    val batteryType: String?
)

data class BikeInfo(
    val carId: String,
    val carName: String,
    val modelName: String,
    val color: String,
    val frame: String,
    val carPhoto: String? = null
)

data class VehicleAbility(
    val supportRemoteControl: Boolean = true,
    val supportSeatLock: Boolean = true,
    val supportFence: Boolean = true,
    val supportMute: Boolean = true,
    val supportTrack: Boolean = true
)

data class CarSysSettings(
    val muteMode: Boolean = false,
    val autoLock: Boolean = true,
    val vibrationSensitivity: Int = 2
)

data class FirmVersion(
    val centralVersion: String = "--",
    val bleVersion: String? = null,
    val motorCtrlVersion: String? = null,
    val latestVersion: String? = null,
    val hasUpdate: Boolean = false
) {
    val currentVersion: String get() = centralVersion
}

data class RidingDetail(
    val totalMileage: Double?,
    val weekMileage: Double?
)

data class MonthLatestRecord(
    val month: String,
    val totalMileageKm: Double,
    val tripCount: Int,
    val totalTimeSeconds: Long
)

data class TravelPageResult(
    val totalMileageKm: Double?,
    val totalTimeSeconds: Long?,
    val trips: List<TravelSummary>
)

data class TravelSummary(
    val deviceTravelId: String,
    val startTime: String,
    val endTime: String,
    val mileageKm: Double,
    val durationSeconds: Long,
    val averageSpeedKmh: Double,
    val maxSpeedKmh: Int? = null,
    val startAllowance: Int? = null,
    val endAllowance: Int? = null,
    val consumeAllowance: Int? = null,
    val startAddress: String? = null,
    val endAddress: String? = null
) {
    val dateGroup: String
        get() = startTime.take(10).ifBlank { "--" }

    val timeRangeText: String
        get() {
            val start = if (startTime.length >= 16) startTime.substring(11, 16) else startTime
            val end = if (endTime.length >= 16) endTime.substring(11, 16) else endTime
            return "$start - $end"
        }

    val durationText: String
        get() = formatDurationSeconds(durationSeconds)
}

data class TravelTrackPoint(
    val lat: Double,
    val lng: Double,
    val time: String
)

data class SimDetail(
    val iccid: String?,
    val usedMb: Double?,
    val totalMb: Double?,
    val expireDate: String?
)

data class FenceData(
    val carId: String,
    val imei: String,
    val lat: Double,
    val lng: Double,
    val fenceRadius: Int,
    val fenceRadiusMin: Int,
    val fenceRadiusMax: Int,
    val fenceSwitch: Boolean,
    val fenceTimeFr: String,
    val fenceTimeTo: String
)

@Serializable
data class WidgetSnapshot(
    val vehicleName: String = "我的台铃电动车",
    val soc: Int? = null,
    val estimateRange: Double? = null,
    val online: Boolean = false,
    val defenceStatus: Boolean = false,
    val updatedAtText: String = "--",
    val isLoggedIn: Boolean = false,
    val accentHex: String = "#2ED3A6"
)

enum class VehicleCommand(
    val label: String,
    val commandKey: String
) {
    SEARCH("寻车", "search"),
    LOCK("设防", "lock"),
    UNLOCK("解锁", "unlock"),
    START("启动", "start"),
    STOP("关闭", "stop"),
    OPEN_CUSHION("开座桶", "openCushion")
}

@Serializable
data class ChargingEvent(
    val startTime: String,
    val endTime: String,
    val startSoc: Int? = null,
    val endSoc: Int? = null,
    val startVoltage: Double? = null,
    val endVoltage: Double? = null,
    val note: String = ""
)

@Serializable
data class VoltageSocSample(
    val voltage: Double,
    val soc: Int,
    val timestampMs: Long
)

@Serializable
data class VoltageMileageSample(
    val timestampText: String,
    val voltage: Double,
    val totalMileageKm: Double
)

@Serializable
data class ControlLogEntry(
    val timestamp: String,
    val commandLabel: String,
    val commandKey: String,
    val success: Boolean,
    val feedback: String
)

enum class BatteryChemistry(val key: String, val label: String) {
    LEAD_ACID("lead_acid", "铅酸 / 石墨烯"),
    NCM_LITHIUM("ncm", "三元锂"),
    LFP_LITHIUM("lfp", "磷酸铁锂");

    companion object {
        fun fromKey(key: String?): BatteryChemistry = entries.firstOrNull { it.key == key } ?: LEAD_ACID
    }
}

data class BatterySpecConfig(
    val nominalVoltage: Int = 48,
    val capacityAh: Int = 48,
    val fullChargeAnchorV: Double? = null,
    val autoInferredVoltage: Boolean = true,
    val chemistry: BatteryChemistry = BatteryChemistry.LEAD_ACID,
    val cellSeriesCount: Int? = null,
    val fullChargeAnchorMileageKm: Double? = null,
    val anchorSocPercent: Int = 100,
    val estimatedFullRangeKm: Double? = null,
    val preferCalibratedDisplay: Boolean = false
) {
    val ratedWh: Int get() = nominalVoltage * capacityAh
}

enum class BleProtocolType(val key: String, val label: String) {
    FRAME_78("frame_78", "78 帧协议"),
    FRAME_85("frame_85", "85 帧协议"),
    QGJ("qgj", "QGJ 协议");

    companion object {
        fun fromKey(key: String?): BleProtocolType = entries.firstOrNull { it.key == key } ?: FRAME_78
    }
}

enum class ControlChannelMode(val key: String, val label: String, val desc: String) {
    AUTO_BLE_FIRST("auto_ble_first", "自动（蓝牙优先）", "优先蓝牙直连，失败时仅在车辆支持云端时回退 MQTT"),
    BLE_ONLY("ble_only", "纯蓝牙（BLE）", "仅走蓝牙直连与自动控车，不连接、不回退云端 MQTT"),
    MQTT_ONLY("mqtt_only", "纯云端（MQTT）", "仅走云端 MQTT 通道，需要车辆具备有效云端参数");

    companion object {
        fun fromKey(key: String?): ControlChannelMode =
            entries.firstOrNull { it.key == key } ?: AUTO_BLE_FIRST
    }
}

enum class ShortcutChannel(val key: String, val label: String) {
    CLOUD("cloud", "云控通道"),
    BLE("ble", "蓝牙近场");

    companion object {
        fun fromKey(key: String?): ShortcutChannel = entries.firstOrNull { it.key == key } ?: CLOUD
    }
}

@Serializable
data class CachedVehicleProfile(
    val carId: String,
    val carName: String = "我的台铃电动车",
    val customAlias: String? = null,
    val frame: String = "",
    val imei: String = "",
    val imeiGps: String? = null,
    val modelType: Int? = null,
    val carPhotoUrl: String? = null,
    val bleProtocolKey: String = BleProtocolType.FRAME_78.key,
    val detectedBleProtocolKey: String? = null,
    val detectedFromGatt: Boolean = false,
    val manualBleProtocolKey: String? = null,
    val controlChannelModeKey: String? = null,
    val bleMac: String? = null,
    val bleName: String? = null,
    val blePasswordMain: String? = null,
    val blePasswordChildren: List<String> = emptyList(),
    val bleLinkCode: String? = null,
    val carUserId: String? = null,
    val shareCarFlag: Boolean = false,
    val mqHost: String? = null,
    val mqPort: Int? = null,
    val mqUsername: String? = null,
    val mqPassword: String? = null,
    val centralVersion: String? = null,
    val bleVersion: String? = null,
    val motorCtrlVersion: String? = null
) {
    val supportsCloudMqtt: Boolean
        get() = !mqHost.isNullOrBlank() && (mqPort ?: 0) > 0 && !mqUsername.isNullOrBlank()

    /** 用于区分同名车辆的短标识（优先车架号后4位，其次 MAC 后4位，最后 carId 后4位） */
    val shortSuffix: String
        get() = frame.filter { it.isLetterOrDigit() }.takeLast(4).uppercase()
            .ifBlank { bleMac.orEmpty().filter { it.isLetterOrDigit() }.takeLast(4).uppercase() }
            .ifBlank { carId.takeLast(4) }

    /** 桌面图标右下角 2 字符小角标（有自定义备注优先取备注首字，否则取车架号后 2 位） */
    val iconBadge: String
        get() = customAlias?.trim()?.takeIf { it.isNotBlank() }?.take(2)
            ?: shortSuffix.takeLast(2).ifBlank { carId.takeLast(2) }

    /** 供列表/快捷方式选择展示的清晰区分名称 */
    fun disambiguatedLabel(duplicateName: Boolean): String {
        val alias = customAlias?.trim()?.takeIf { it.isNotBlank() }
        if (alias != null) return alias
        val base = carName.ifBlank { "台铃电动车" }
        val suffix = shortSuffix
        return if (duplicateName && suffix.isNotBlank()) "$base · $suffix" else base
    }
}

@Serializable
data class OfflineCarStatusCache(
    val carId: String = "",
    val carName: String = "我的台铃电动车",
    val frame: String = "",
    val modelType: Int? = null,
    val imei: String = "",
    val online: Boolean = false,
    val acc: Boolean = false,
    val defenceStatus: Boolean = false,
    val charging: Boolean = false,
    val soc: Int? = null,
    val voltage: Double? = null,
    val estimateRange: Double? = null,
    val totalMileage: Double? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val isGps: Boolean = true,
    val updateTime: String? = null,
    val carPhoto: String? = null
)

@Serializable
data class OfflineTripCache(
    val month: String = "",
    val totalMileageKm: Double = 0.0,
    val tripCount: Int = 0,
    val totalTimeSeconds: Long = 0L
)

enum class BleRssiThreshold(val dbm: Int, val label: String) {
    NEAR(-55, "约 1-2 米 (-55dBm)"),
    MEDIUM(-68, "约 3-5 米 (-68dBm)"),
    FAR(-75, "约 6-10 米 (-75dBm)");

    companion object {
        fun fromDbm(dbm: Int): BleRssiThreshold = entries.firstOrNull { it.dbm == dbm } ?: MEDIUM
    }
}

enum class BleLeaveAction(val key: String, val label: String) {
    CLOUD_STOP_AND_LOCK("cloud_stop_lock", "自动关机并设防"),
    CLOUD_LOCK("cloud_lock", "仅设防（已断电时）"),
    NOTIFY_ONLY("notify", "仅离开提醒"),
    OFF("off", "关闭");

    companion object {
        fun fromKey(key: String?): BleLeaveAction = entries.firstOrNull { it.key == key } ?: OFF
    }
}

data class BleSettings(
    val enabled: Boolean = false,
    val autoUnlock: Boolean = false,
    val autoStartAfterUnlock: Boolean = false,
    val leaveAction: BleLeaveAction = BleLeaveAction.OFF,
    val leaveDelaySeconds: Int = 15,
    val rssiThresholdDbm: Int = -68,
    val cooldownSeconds: Int = 30,
    val nearSeatOpen: Boolean = false,
    val protocol: BleProtocolType = BleProtocolType.FRAME_78,
    val detectedProtocol: BleProtocolType? = null,
    val detectedFromGatt: Boolean = false,
    val manualProtocolOverride: BleProtocolType? = null,
    val pairedDeviceName: String? = null,
    val pairedDeviceMac: String? = null,
    val bleMacAutoSynced: Boolean = false,
    val controlChannelMode: ControlChannelMode = ControlChannelMode.AUTO_BLE_FIRST
) {
    val effectiveProtocol: BleProtocolType
        get() = manualProtocolOverride ?: detectedProtocol ?: protocol

    val protocolDisplayLabel: String
        get() = when {
            manualProtocolOverride != null -> "手动覆盖：${manualProtocolOverride.label}"
            detectedProtocol != null && detectedFromGatt -> "自动识别：${detectedProtocol.label}（GATT）"
            detectedProtocol != null -> "自动识别：${detectedProtocol.label}"
            else -> "自动识别：暂未识别"
        }

    val requiresBackgroundGuard: Boolean
        get() = enabled && (autoUnlock || leaveAction != BleLeaveAction.OFF) && !pairedDeviceMac.isNullOrBlank()
}

fun normalizeBleMac(raw: String?): String? {
    val hex = raw.orEmpty().uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
    if (hex.length != 12) return null
    return hex.chunked(2).joinToString(":")
}

fun maskBleMac(mac: String?): String {
    val norm = normalizeBleMac(mac) ?: return "--"
    val parts = norm.split(":")
    if (parts.size != 6) return "--"
    return "${parts[0]}:${parts[1]}:**:**:${parts[4]}:${parts[5]}"
}

data class VoltageCalibrationSummary(
    val sampleCount: Int = 0,
    val calibratedSoc: Int? = null,
    val calibratedRangeKm: Double? = null,
    val minVoltage: Double? = null,
    val maxVoltage: Double? = null,
    val note: String = ""
)

fun formatDurationSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val days = totalSeconds / 86_400L
    val hours = (totalSeconds % 86_400L) / 3_600L
    val mins = (totalSeconds % 3_600L) / 60L
    val secs = totalSeconds % 60L
    return when {
        days > 0L -> "${days}d ${hours}h"
        hours > 0L -> "${hours}h ${mins}m"
        mins > 0L -> "${mins}分钟"
        else -> "${secs}秒"
    }
}

/**
 * 与 mock_schemas/ 目录下 JSON 样例对齐的脱敏预览数据，供 Compose @Preview 使用。
 */
object MockSchemas {
    val userProfile = UserProfile(
        uid = "preview_uid",
        nickname = "铃动车主",
        avatar = "",
        phone = "138****0000"
    )

    val userCars = listOf(
        UserCar(
            carId = "preview_car_id",
            carName = "我的台铃电动车",
            modelType = 10,
            frame = "****1234",
            imei = "preview_imei",
            online = true
        )
    )

    val carStatus = CarStatus(
        carId = "preview_car_id",
        carName = "我的台铃电动车",
        frame = "****1234",
        modelType = 10,
        imei = "preview_imei",
        imeiGps = "preview_imei_gps",
        mqHost = "www.tailgdd.com",
        mqPort = 6668,
        mqUsername = null,
        mqPassword = null,
        online = true,
        acc = false,
        defenceStatus = true,
        charging = false,
        soc = 82,
        voltage = 51.8,
        estimateRange = 68.0,
        maxMileage = 85.0,
        totalMileage = 1245.6,
        lat = 30.2741,
        lng = 120.1551,
        isGps = true,
        updateTime = "2026-12-23 18:30:00"
    )

    val batteryInfo = BatteryInfo(
        healthScore = 96,
        cycleCount = 142,
        temperature = 23.5,
        voltage = 51.8,
        batteryType = "48V 48Ah"
    )

    val bikeInfo = BikeInfo(
        carId = "preview_car_id",
        carName = "我的台铃电动车",
        modelName = "示例车型",
        color = "黑曜灰",
        frame = "****1234"
    )

    val firmVersion = FirmVersion(
        centralVersion = "1.2.0",
        bleVersion = "2.1.4",
        motorCtrlVersion = "3.0.1",
        latestVersion = "1.2.0",
        hasUpdate = false
    )

    val simDetail = SimDetail(
        iccid = "preview_iccid",
        usedMb = 148.0,
        totalMb = 500.0,
        expireDate = "2027-12-31"
    )

    val fenceData = FenceData(
        carId = "preview_car_id",
        imei = "preview_imei",
        lat = 30.2741,
        lng = 120.1551,
        fenceRadius = 500,
        fenceRadiusMin = 100,
        fenceRadiusMax = 5000,
        fenceSwitch = true,
        fenceTimeFr = "00:00",
        fenceTimeTo = "23:59"
    )

    val monthRecord = MonthLatestRecord(
        month = "2026-12",
        totalMileageKm = 425.5,
        tripCount = 64,
        totalTimeSeconds = 68_030L
    )

    val trips = listOf(
        TravelSummary(
            deviceTravelId = "trip_sample_001",
            startTime = "2026-12-23 10:00:00",
            endTime = "2026-12-23 10:31:00",
            mileageKm = 15.8,
            durationSeconds = 1860L,
            averageSpeedKmh = 30.5,
            maxSpeedKmh = 46,
            startAllowance = 86,
            endAllowance = 72,
            consumeAllowance = 14,
            startAddress = "文一西路地铁口",
            endAddress = "未来科技城中心"
        ),
        TravelSummary(
            deviceTravelId = "trip_sample_002",
            startTime = "2026-12-22 21:11:00",
            endTime = "2026-12-22 21:40:00",
            mileageKm = 13.1,
            durationSeconds = 1740L,
            averageSpeedKmh = 27.1,
            maxSpeedKmh = 42,
            startAllowance = 72,
            endAllowance = 60,
            consumeAllowance = 12
        )
    )
}
