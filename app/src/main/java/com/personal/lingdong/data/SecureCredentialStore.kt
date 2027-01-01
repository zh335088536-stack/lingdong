package com.personal.lingdong.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.personal.lingdong.data.model.AccentPreset
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.BleSettings
import com.personal.lingdong.data.model.CarStatus
import com.personal.lingdong.data.model.ChargingEvent
import com.personal.lingdong.data.model.ControlLogEntry
import com.personal.lingdong.data.model.RegeoProvider
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.data.model.UserCar
import com.personal.lingdong.data.model.VoltageMileageSample
import com.personal.lingdong.data.model.VoltageSocSample
import com.personal.lingdong.data.model.WidgetSnapshot
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * 所有凭据、车辆元数据、外观偏好、电池参数、控车日志与调试开关均通过 Android Keystore
 * 保护的 EncryptedSharedPreferences 加密存储，严禁使用明文 SharedPreferences。
 */
class SecureCredentialStore(context: Context) {

    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val listMutationLock = Any()

    private val prefs: SharedPreferences by lazy {
        createEncryptedPrefsWithRecovery()
    }

    private fun createEncryptedPrefsWithRecovery(): SharedPreferences {
        fun buildVault(): SharedPreferences {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appContext,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        return try {
            buildVault()
        } catch (firstErr: Exception) {
            if (!isVaultCorruptionError(firstErr)) throw firstErr
            // 仅在 Keystore / Tink 密钥集或密文确实损坏时才清理重建（绝不因瞬态异常误删有效数据，也绝不降级明文）
            runCatching {
                appContext.deleteSharedPreferences(PREFS_FILE_NAME)
                val prefsFile = File(appContext.dataDir, "shared_prefs/$PREFS_FILE_NAME.xml")
                if (prefsFile.exists()) prefsFile.delete()
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (ks.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                    ks.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                }
            }
            buildVault()
        }
    }

    private fun isVaultCorruptionError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            val name = cur.javaClass.name
            if (name.endsWith("AEADBadTagException") ||
                name.endsWith("BadPaddingException") ||
                name.endsWith("InvalidKeyException") ||
                name.endsWith("KeyPermanentlyInvalidatedException") ||
                name.endsWith("InvalidProtocolBufferException")
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    /**
     * 每安装实例唯一的 256-bit 随机令牌，用于保护桌面快捷方式与小组件触发 ShortcutExecActivity，
     * 防止手机上其他无权限第三方 App 伪造 Intent 静默控车。
     */
    fun getOrCreateShortcutExecToken(): String {
        val existing = prefs.getString(KEY_SHORTCUT_EXEC_TOKEN, null)?.takeIf { it.length >= 32 }
        if (existing != null) return existing
        synchronized(listMutationLock) {
            val again = prefs.getString(KEY_SHORTCUT_EXEC_TOKEN, null)?.takeIf { it.length >= 32 }
            if (again != null) return again
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            val created = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            prefs.edit().putString(KEY_SHORTCUT_EXEC_TOKEN, created).apply()
            return created
        }
    }

    fun verifyShortcutExecToken(candidate: String?): Boolean {
        val expected = prefs.getString(KEY_SHORTCUT_EXEC_TOKEN, null)?.takeIf { it.length >= 32 }
            ?: return false
        val actual = candidate?.takeIf { it.length >= 32 } ?: return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
    }

    var authorizationToken: String?
        get() = prefs.getString(KEY_AUTHORIZATION, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_AUTHORIZATION, value)

    var uid: String?
        get() = prefs.getString(KEY_UID, null)
        set(value) = putOrRemove(KEY_UID, value)

    var maskedPhone: String?
        get() = prefs.getString(KEY_MASKED_PHONE, null)
        set(value) = putOrRemove(KEY_MASKED_PHONE, value)

    var nickname: String?
        get() = prefs.getString(KEY_NICKNAME, null)
        set(value) = putOrRemove(KEY_NICKNAME, value)

    var carId: String?
        get() = prefs.getString(KEY_CAR_ID, null)
        set(value) = putOrRemove(KEY_CAR_ID, value)

    var carName: String?
        get() = prefs.getString(KEY_CAR_NAME, null)
        set(value) = putOrRemove(KEY_CAR_NAME, value)

    var frame: String?
        get() = prefs.getString(KEY_FRAME, null)
        set(value) = putOrRemove(KEY_FRAME, value)

    var imei: String?
        get() = prefs.getString(KEY_IMEI, null)
        set(value) = putOrRemove(KEY_IMEI, value)

    var imeiGps: String?
        get() = prefs.getString(KEY_IMEI_GPS, null)
        set(value) = putOrRemove(KEY_IMEI_GPS, value)

    var iccid: String?
        get() = prefs.getString(KEY_ICCID, null)
        set(value) = putOrRemove(KEY_ICCID, value)

    var modelType: Int?
        get() = prefs.getInt(KEY_MODEL_TYPE, -1).takeIf { it >= 0 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value < 0) remove(KEY_MODEL_TYPE)
                else putInt(KEY_MODEL_TYPE, value)
            }.apply()
        }

    var mqHost: String?
        get() = prefs.getString(KEY_MQ_HOST, null)
        set(value) = putOrRemove(KEY_MQ_HOST, value)

    var mqPort: Int?
        get() = prefs.getInt(KEY_MQ_PORT, -1).takeIf { it > 0 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value <= 0) remove(KEY_MQ_PORT)
                else putInt(KEY_MQ_PORT, value)
            }.apply()
        }

    var mqUsername: String?
        get() = prefs.getString(KEY_MQ_USER, null)
        set(value) = putOrRemove(KEY_MQ_USER, value)

    var mqPassword: String?
        get() = prefs.getString(KEY_MQ_PASS, null)
        set(value) = putOrRemove(KEY_MQ_PASS, value)

    var carPhotoUrl: String?
        get() = prefs.getString(KEY_CAR_PHOTO_URL, null)?.takeIf { it.startsWith("https://", ignoreCase = true) }
        set(value) = putOrRemove(KEY_CAR_PHOTO_URL, value)

    var ridingKey: String?
        get() = prefs.getString(KEY_RIDING_KEY, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_RIDING_KEY, value)

    var manualTotalMileageKm: Double?
        get() = prefs.getString(KEY_MANUAL_MILEAGE, null)?.toDoubleOrNull()?.takeIf { it in 1.0..1_000_000.0 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value !in 1.0..1_000_000.0) remove(KEY_MANUAL_MILEAGE)
                else putString(KEY_MANUAL_MILEAGE, value.toString())
            }.apply()
        }

    // 主题与强调色持久化（默认跟随系统 + 森绿）
    var themeMode: ThemeMode
        get() = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, null))
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.key).apply()

    var accentPreset: AccentPreset
        get() = AccentPreset.fromKey(prefs.getString(KEY_ACCENT_PRESET, null))
        set(value) = prefs.edit().putString(KEY_ACCENT_PRESET, value.key).apply()

    // 逆地理编码 API Key（可选，用于高德/腾讯反查文字地址）
    var regeoProvider: RegeoProvider
        get() = RegeoProvider.fromKey(prefs.getString(KEY_REGEO_PROVIDER, null))
        set(value) = prefs.edit().putString(KEY_REGEO_PROVIDER, value.key).apply()

    var regeoApiKey: String?
        get() = prefs.getString(KEY_REGEO_API_KEY, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_REGEO_API_KEY, value)

    // App 内自定义高德 Android 地图 SDK Key（加密存储，无需重新编译 APK）
    var amapSdkKey: String?
        get() = prefs.getString(KEY_AMAP_SDK_KEY, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_AMAP_SDK_KEY, value)

    // 电池规格参数（标称电压 36..96V，容量 Ah，电池类型，满电电压/里程锚点，首页优先显示校准开关）
    fun loadBatterySpec(): BatterySpecConfig {
        val hasManualV = prefs.contains(KEY_BAT_NOMINAL_V)
        val nominalV = prefs.getInt(KEY_BAT_NOMINAL_V, 48).coerceIn(36, 96)
        val capacityAh = prefs.getInt(KEY_BAT_CAPACITY_AH, 48).coerceIn(1, 300)
        val fullAnchor = prefs.getString(KEY_BAT_FULL_ANCHOR, null)?.toDoubleOrNull()
        val chemistry = com.personal.lingdong.data.model.BatteryChemistry.fromKey(
            prefs.getString(KEY_BAT_CHEMISTRY, null)
        )
        val seriesCount = if (chemistry == com.personal.lingdong.data.model.BatteryChemistry.LEAD_ACID) {
            null
        } else {
            prefs.getInt(KEY_BAT_SERIES_COUNT, -1).takeIf { it in 3..40 }
        }
        val anchorKm = prefs.getString(KEY_BAT_FULL_ANCHOR_KM, null)?.toDoubleOrNull()
        val anchorSoc = prefs.getInt(KEY_BAT_ANCHOR_SOC, 100).coerceIn(1, 100)
        val fullRangeKm = prefs.getString(KEY_BAT_EST_FULL_RANGE, null)?.toDoubleOrNull()
        val preferCalibrated = prefs.getBoolean(KEY_BAT_PREFER_CALIBRATED, false)
        return BatterySpecConfig(
            nominalVoltage = nominalV,
            capacityAh = capacityAh,
            fullChargeAnchorV = fullAnchor,
            autoInferredVoltage = !hasManualV,
            chemistry = chemistry,
            cellSeriesCount = seriesCount,
            fullChargeAnchorMileageKm = anchorKm,
            anchorSocPercent = anchorSoc,
            estimatedFullRangeKm = fullRangeKm,
            preferCalibratedDisplay = preferCalibrated
        )
    }

    fun saveBatterySpec(spec: BatterySpecConfig) {
        prefs.edit().apply {
            if (spec.autoInferredVoltage) remove(KEY_BAT_NOMINAL_V)
            else putInt(KEY_BAT_NOMINAL_V, spec.nominalVoltage.coerceIn(36, 96))
            putInt(KEY_BAT_CAPACITY_AH, spec.capacityAh.coerceIn(1, 300))
            if (spec.fullChargeAnchorV == null) remove(KEY_BAT_FULL_ANCHOR)
            else putString(KEY_BAT_FULL_ANCHOR, spec.fullChargeAnchorV.toString())
            putString(KEY_BAT_CHEMISTRY, spec.chemistry.key)
            if (spec.chemistry == com.personal.lingdong.data.model.BatteryChemistry.LEAD_ACID || spec.cellSeriesCount == null) {
                remove(KEY_BAT_SERIES_COUNT)
            } else {
                putInt(KEY_BAT_SERIES_COUNT, spec.cellSeriesCount.coerceIn(3, 40))
            }
            if (spec.fullChargeAnchorMileageKm == null) remove(KEY_BAT_FULL_ANCHOR_KM)
            else putString(KEY_BAT_FULL_ANCHOR_KM, spec.fullChargeAnchorMileageKm.toString())
            putInt(KEY_BAT_ANCHOR_SOC, spec.anchorSocPercent.coerceIn(1, 100))
            if (spec.estimatedFullRangeKm == null) remove(KEY_BAT_EST_FULL_RANGE)
            else putString(KEY_BAT_EST_FULL_RANGE, spec.estimatedFullRangeKm.toString())
            putBoolean(KEY_BAT_PREFER_CALIBRATED, spec.preferCalibratedDisplay)
        }.apply()
    }

    // BLE 近场控车配置（按当前 carId 自动读取独立缓存的协议识别/手动覆盖结果）
    fun loadBleSettings(): BleSettings {
        val autoUnlock = prefs.getBoolean(KEY_BLE_AUTO_UNLOCK, false)
        val currentCarId = carId
        val cachedForCar = currentCarId?.takeIf { it.isNotBlank() }?.let { cid ->
            loadCachedVehicles().firstOrNull { it.carId == cid }
        }
        val detectedKey = cachedForCar?.detectedBleProtocolKey
            ?: prefs.getString(KEY_BLE_DETECTED_PROTOCOL, null)
        val detectedFromGatt = cachedForCar?.detectedFromGatt
            ?: prefs.getBoolean(KEY_BLE_DETECTED_FROM_GATT, false)
        val manualKey = cachedForCar?.manualBleProtocolKey
            ?: prefs.getString(KEY_BLE_MANUAL_PROTOCOL, null)
        val detectedProto = detectedKey?.takeIf { it.isNotBlank() }?.let {
            com.personal.lingdong.data.model.BleProtocolType.entries.firstOrNull { p -> p.key == it }
        }
        val manualProto = manualKey?.takeIf { it.isNotBlank() }?.let {
            com.personal.lingdong.data.model.BleProtocolType.entries.firstOrNull { p -> p.key == it }
        }
        val legacyProto = com.personal.lingdong.data.model.BleProtocolType.fromKey(prefs.getString(KEY_BLE_PROTOCOL, null))
        return BleSettings(
            enabled = prefs.getBoolean(KEY_BLE_ENABLED, false),
            autoUnlock = autoUnlock,
            autoStartAfterUnlock = autoUnlock && prefs.getBoolean(KEY_BLE_AUTO_START, false),
            leaveAction = com.personal.lingdong.data.model.BleLeaveAction.fromKey(prefs.getString(KEY_BLE_LEAVE_ACTION, null)),
            leaveDelaySeconds = prefs.getInt(KEY_BLE_LEAVE_DELAY_SEC, 15).coerceIn(5, 120),
            rssiThresholdDbm = prefs.getInt(KEY_BLE_RSSI_THRESHOLD, -68)
                .let { if (it == -60) -55 else it }
                .coerceIn(-85, -45),
            cooldownSeconds = prefs.getInt(KEY_BLE_COOLDOWN_SEC, 30).coerceIn(10, 300),
            nearSeatOpen = prefs.getBoolean(KEY_BLE_NEAR_SEAT, false),
            protocol = manualProto ?: detectedProto ?: legacyProto,
            detectedProtocol = detectedProto,
            detectedFromGatt = detectedFromGatt,
            manualProtocolOverride = manualProto,
            pairedDeviceName = prefs.getString(KEY_BLE_NAME, null),
            pairedDeviceMac = prefs.getString(KEY_BLE_MAC, null),
            bleMacAutoSynced = prefs.getBoolean(KEY_BLE_AUTO_SYNCED, false),
            controlChannelMode = loadControlChannelModeForCar(currentCarId)
        )
    }

    fun saveBleSettings(settings: BleSettings) {
        val safeAutoStart = settings.autoUnlock && settings.autoStartAfterUnlock
        val effective = settings.effectiveProtocol
        prefs.edit().apply {
            putBoolean(KEY_BLE_ENABLED, settings.enabled)
            putBoolean(KEY_BLE_AUTO_UNLOCK, settings.autoUnlock)
            putBoolean(KEY_BLE_AUTO_START, safeAutoStart)
            putString(KEY_BLE_LEAVE_ACTION, settings.leaveAction.key)
            putInt(KEY_BLE_LEAVE_DELAY_SEC, settings.leaveDelaySeconds.coerceIn(5, 120))
            putInt(KEY_BLE_RSSI_THRESHOLD, settings.rssiThresholdDbm.coerceIn(-85, -45))
            putInt(KEY_BLE_COOLDOWN_SEC, settings.cooldownSeconds.coerceIn(10, 300))
            putBoolean(KEY_BLE_NEAR_SEAT, settings.nearSeatOpen)
            putString(KEY_BLE_PROTOCOL, effective.key)
            if (settings.detectedProtocol == null) remove(KEY_BLE_DETECTED_PROTOCOL)
            else putString(KEY_BLE_DETECTED_PROTOCOL, settings.detectedProtocol.key)
            putBoolean(KEY_BLE_DETECTED_FROM_GATT, settings.detectedFromGatt)
            if (settings.manualProtocolOverride == null) remove(KEY_BLE_MANUAL_PROTOCOL)
            else putString(KEY_BLE_MANUAL_PROTOCOL, settings.manualProtocolOverride.key)
            putBoolean(KEY_BLE_AUTO_SYNCED, settings.bleMacAutoSynced)
            if (settings.pairedDeviceName.isNullOrBlank()) remove(KEY_BLE_NAME)
            else putString(KEY_BLE_NAME, settings.pairedDeviceName)
            if (settings.pairedDeviceMac.isNullOrBlank()) remove(KEY_BLE_MAC)
            else putString(KEY_BLE_MAC, settings.pairedDeviceMac)
        }.apply()

        saveControlChannelModeForCar(carId, settings.controlChannelMode)

        val cid = carId?.takeIf { it.isNotBlank() } ?: return
        updateCachedVehicleProtocol(
            carId = cid,
            detectedProtocol = settings.detectedProtocol,
            detectedFromGatt = settings.detectedFromGatt,
            manualProtocolOverride = settings.manualProtocolOverride,
            updateManual = true
        )
    }

    fun loadControlChannelModeForCar(targetCarId: String? = carId): com.personal.lingdong.data.model.ControlChannelMode {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() }
        val raw = if (cid != null) {
            prefs.getString("${KEY_CONTROL_CHANNEL_MODE_PREFIX}$cid", null)
                ?: loadCachedVehicles().firstOrNull { it.carId == cid }?.controlChannelModeKey
        } else {
            null
        }
        return com.personal.lingdong.data.model.ControlChannelMode.fromKey(raw)
    }

    fun saveControlChannelModeForCar(
        targetCarId: String?,
        mode: com.personal.lingdong.data.model.ControlChannelMode
    ) {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() } ?: return
        prefs.edit().putString("${KEY_CONTROL_CHANNEL_MODE_PREFIX}$cid", mode.key).apply()
        synchronized(listMutationLock) {
            val list = loadCachedVehicles().toMutableList()
            val idx = list.indexOfFirst { it.carId == cid }
            if (idx >= 0) {
                list[idx] = list[idx].copy(controlChannelModeKey = mode.key)
                prefs.edit().putString(KEY_CACHED_VEHICLES, json.encodeToString(list)).apply()
            }
        }
    }

    fun saveCustomCarAlias(targetCarId: String?, alias: String?) {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val clean = alias?.trim()?.take(12)?.takeIf { it.isNotBlank() }
        val key = "${KEY_CUSTOM_CAR_ALIAS_PREFIX}$cid"
        prefs.edit().apply {
            if (clean == null) remove(key) else putString(key, clean)
        }.apply()

        synchronized(listMutationLock) {
            val list = loadCachedVehicles().toMutableList()
            val idx = list.indexOfFirst { it.carId == cid }
            if (idx >= 0) {
                list[idx] = list[idx].copy(customAlias = clean)
                prefs.edit().putString(KEY_CACHED_VEHICLES, json.encodeToString(list)).apply()
            }
        }
    }

    fun loadCustomCarAlias(targetCarId: String?): String? {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return prefs.getString("${KEY_CUSTOM_CAR_ALIAS_PREFIX}$cid", null)?.takeIf { it.isNotBlank() }
    }

    fun loadAllCustomCarAliases(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(KEY_CUSTOM_CAR_ALIAS_PREFIX) && v is String && v.isNotBlank()) {
                val cid = k.removePrefix(KEY_CUSTOM_CAR_ALIAS_PREFIX)
                if (cid.isNotBlank()) result[cid] = v
            }
        }
        return result
    }

    fun currentCarSupportsCloudMqtt(): Boolean =
        !mqHost.isNullOrBlank() && (mqPort ?: 0) > 0 && !mqUsername.isNullOrBlank()

    /**
     * 按 carId 独立缓存自动探测结果（GATT 实测优先级高于 carStatus 初步推断）。
     */
    fun saveDetectedBleProtocolForCar(
        targetCarId: String?,
        protocol: com.personal.lingdong.data.model.BleProtocolType,
        fromGatt: Boolean
    ) {
        val cid = targetCarId?.takeIf { it.isNotBlank() } ?: carId?.takeIf { it.isNotBlank() }
        val existing = cid?.let { id -> loadCachedVehicles().firstOrNull { it.carId == id } }
        // 若已有 GATT 实测结果，不让后续 carStatus 初步推断覆盖
        if (!fromGatt && existing?.detectedFromGatt == true && !existing.detectedBleProtocolKey.isNullOrBlank()) {
            return
        }
        if (cid == null || cid == carId) {
            prefs.edit()
                .putString(KEY_BLE_DETECTED_PROTOCOL, protocol.key)
                .putBoolean(KEY_BLE_DETECTED_FROM_GATT, fromGatt)
                .putString(KEY_BLE_PROTOCOL, (prefs.getString(KEY_BLE_MANUAL_PROTOCOL, null) ?: protocol.key))
                .apply()
        }
        if (cid != null) {
            updateCachedVehicleProtocol(
                carId = cid,
                detectedProtocol = protocol,
                detectedFromGatt = fromGatt,
                manualProtocolOverride = null,
                updateManual = false
            )
        }
    }

    private fun updateCachedVehicleProtocol(
        carId: String,
        detectedProtocol: com.personal.lingdong.data.model.BleProtocolType?,
        detectedFromGatt: Boolean,
        manualProtocolOverride: com.personal.lingdong.data.model.BleProtocolType?,
        updateManual: Boolean
    ) {
        synchronized(listMutationLock) {
            val list = loadCachedVehicles().toMutableList()
            val idx = list.indexOfFirst { it.carId == carId }
            if (idx >= 0) {
                val prev = list[idx]
                val nextDetected = detectedProtocol?.key ?: prev.detectedBleProtocolKey
                val nextFromGatt = if (detectedProtocol != null) detectedFromGatt else prev.detectedFromGatt
                val nextManual = if (updateManual) manualProtocolOverride?.key else prev.manualBleProtocolKey
                list[idx] = prev.copy(
                    bleProtocolKey = nextManual ?: nextDetected ?: prev.bleProtocolKey,
                    detectedBleProtocolKey = nextDetected,
                    detectedFromGatt = nextFromGatt,
                    manualBleProtocolKey = nextManual
                )
            } else {
                list.add(
                    com.personal.lingdong.data.model.CachedVehicleProfile(
                        carId = carId,
                        carName = carName ?: "我的台铃电动车",
                        bleProtocolKey = (manualProtocolOverride ?: detectedProtocol)?.key
                            ?: com.personal.lingdong.data.model.BleProtocolType.FRAME_78.key,
                        detectedBleProtocolKey = detectedProtocol?.key,
                        detectedFromGatt = detectedFromGatt,
                        manualBleProtocolKey = if (updateManual) manualProtocolOverride?.key else null
                    )
                )
            }
            prefs.edit().putString(KEY_CACHED_VEHICLES, json.encodeToString(list)).apply()
        }
    }

    // 多车隔离档案存储（按 carId 独立保存 BLE 协议、MQTT 凭据与固件版本）
    fun loadCachedVehicles(): List<com.personal.lingdong.data.model.CachedVehicleProfile> {
        val raw = prefs.getString(KEY_CACHED_VEHICLES, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<com.personal.lingdong.data.model.CachedVehicleProfile>>(raw)
        }.getOrDefault(emptyList())
    }

    fun upsertCachedVehicle(profile: com.personal.lingdong.data.model.CachedVehicleProfile) {
        if (profile.carId.isBlank()) return
        synchronized(listMutationLock) {
            val list = loadCachedVehicles().toMutableList()
            val idx = list.indexOfFirst { it.carId == profile.carId }
            if (idx >= 0) {
                val prev = list[idx]
                list[idx] = prev.copy(
                    carName = profile.carName.ifBlank { prev.carName },
                    customAlias = profile.customAlias ?: prev.customAlias ?: loadCustomCarAlias(profile.carId),
                    frame = profile.frame.ifBlank { prev.frame },
                    imei = profile.imei.ifBlank { prev.imei },
                    imeiGps = profile.imeiGps ?: prev.imeiGps,
                    modelType = profile.modelType ?: prev.modelType,
                    carPhotoUrl = profile.carPhotoUrl ?: prev.carPhotoUrl,
                    bleProtocolKey = profile.bleProtocolKey.ifBlank { prev.bleProtocolKey },
                    detectedBleProtocolKey = profile.detectedBleProtocolKey ?: prev.detectedBleProtocolKey,
                    detectedFromGatt = profile.detectedFromGatt || prev.detectedFromGatt,
                    manualBleProtocolKey = profile.manualBleProtocolKey ?: prev.manualBleProtocolKey,
                    controlChannelModeKey = profile.controlChannelModeKey ?: prev.controlChannelModeKey,
                    bleMac = profile.bleMac ?: prev.bleMac,
                    bleName = profile.bleName ?: prev.bleName,
                    blePasswordMain = profile.blePasswordMain ?: prev.blePasswordMain,
                    blePasswordChildren = profile.blePasswordChildren.ifEmpty { prev.blePasswordChildren },
                    bleLinkCode = profile.bleLinkCode ?: prev.bleLinkCode,
                    carUserId = profile.carUserId ?: prev.carUserId,
                    shareCarFlag = profile.shareCarFlag || prev.shareCarFlag,
                    mqHost = profile.mqHost ?: prev.mqHost,
                    mqPort = profile.mqPort ?: prev.mqPort,
                    mqUsername = profile.mqUsername ?: prev.mqUsername,
                    mqPassword = profile.mqPassword ?: prev.mqPassword,
                    centralVersion = profile.centralVersion ?: prev.centralVersion,
                    bleVersion = profile.bleVersion ?: prev.bleVersion,
                    motorCtrlVersion = profile.motorCtrlVersion ?: prev.motorCtrlVersion
                )
            } else {
                list.add(profile)
            }
            prefs.edit().putString(KEY_CACHED_VEHICLES, json.encodeToString(list)).apply()
        }
    }

    fun saveOfflineCarStatus(cache: com.personal.lingdong.data.model.OfflineCarStatusCache) {
        prefs.edit().putString(KEY_OFFLINE_STATUS, json.encodeToString(cache)).apply()
    }

    fun loadOfflineCarStatus(): com.personal.lingdong.data.model.OfflineCarStatusCache? {
        val raw = prefs.getString(KEY_OFFLINE_STATUS, null) ?: return null
        return runCatching {
            json.decodeFromString<com.personal.lingdong.data.model.OfflineCarStatusCache>(raw)
        }.getOrNull()
    }

    fun saveOfflineTripSummary(cache: com.personal.lingdong.data.model.OfflineTripCache) {
        prefs.edit().putString(KEY_OFFLINE_TRIP, json.encodeToString(cache)).apply()
    }

    fun loadOfflineTripSummary(): com.personal.lingdong.data.model.OfflineTripCache? {
        val raw = prefs.getString(KEY_OFFLINE_TRIP, null) ?: return null
        return runCatching {
            json.decodeFromString<com.personal.lingdong.data.model.OfflineTripCache>(raw)
        }.getOrNull()
    }

    var verboseLoggingEnabled: Boolean
        get() = prefs.getBoolean(KEY_VERBOSE_LOG, false)
        set(value) = prefs.edit().putBoolean(KEY_VERBOSE_LOG, value).apply()

    // 遥测采样与充电事件
    var lastSampleVoltage: Double?
        get() = prefs.getString(KEY_LAST_VOLTAGE, null)?.toDoubleOrNull()
        set(value) = putOrRemove(KEY_LAST_VOLTAGE, value?.toString())

    var lastSampleSoc: Int?
        get() = prefs.getInt(KEY_LAST_SOC, -1).takeIf { it in 0..100 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value !in 0..100) remove(KEY_LAST_SOC)
                else putInt(KEY_LAST_SOC, value)
            }.apply()
        }

    var lastSampleCharging: Boolean
        get() = prefs.getBoolean(KEY_LAST_CHARGING, false)
        set(value) = prefs.edit().putBoolean(KEY_LAST_CHARGING, value).apply()

    var activeChargeStartMs: Long?
        get() = prefs.getLong(KEY_ACTIVE_CHARGE_MS, -1L).takeIf { it > 0L }
        set(value) {
            prefs.edit().apply {
                if (value == null || value <= 0L) remove(KEY_ACTIVE_CHARGE_MS)
                else putLong(KEY_ACTIVE_CHARGE_MS, value)
            }.apply()
        }

    var activeChargeStartText: String?
        get() = prefs.getString(KEY_ACTIVE_CHARGE_TEXT, null)
        set(value) = putOrRemove(KEY_ACTIVE_CHARGE_TEXT, value)

    var activeChargeStartSoc: Int?
        get() = prefs.getInt(KEY_ACTIVE_CHARGE_SOC, -1).takeIf { it in 0..100 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value !in 0..100) remove(KEY_ACTIVE_CHARGE_SOC)
                else putInt(KEY_ACTIVE_CHARGE_SOC, value)
            }.apply()
        }

    var activeChargeStartVoltage: Double?
        get() = prefs.getString(KEY_ACTIVE_CHARGE_VOLTAGE, null)?.toDoubleOrNull()
        set(value) = putOrRemove(KEY_ACTIVE_CHARGE_VOLTAGE, value?.toString())

    fun clearActiveChargeSession() {
        prefs.edit()
            .remove(KEY_ACTIVE_CHARGE_MS)
            .remove(KEY_ACTIVE_CHARGE_TEXT)
            .remove(KEY_ACTIVE_CHARGE_SOC)
            .remove(KEY_ACTIVE_CHARGE_VOLTAGE)
            .apply()
    }

    fun saveChargingEvents(events: List<ChargingEvent>) {
        prefs.edit().putString(KEY_CHARGING_EVENTS, json.encodeToString(events)).apply()
    }

    fun loadChargingEvents(): List<ChargingEvent> {
        val raw = prefs.getString(KEY_CHARGING_EVENTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ChargingEvent>>(raw) }.getOrDefault(emptyList())
    }

    fun saveVoltageSocSamples(samples: List<VoltageSocSample>) {
        prefs.edit().putString(KEY_VOLTAGE_SAMPLES, json.encodeToString(samples)).apply()
    }

    fun loadVoltageSocSamples(): List<VoltageSocSample> {
        val raw = prefs.getString(KEY_VOLTAGE_SAMPLES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<VoltageSocSample>>(raw) }.getOrDefault(emptyList())
    }

    fun clearVoltageSocSamples() {
        prefs.edit().remove(KEY_VOLTAGE_SAMPLES).remove(KEY_VOLTAGE_MILEAGE_SAMPLES).apply()
    }

    fun saveVoltageMileageSamples(samples: List<VoltageMileageSample>) {
        prefs.edit().putString(KEY_VOLTAGE_MILEAGE_SAMPLES, json.encodeToString(samples)).apply()
    }

    fun loadVoltageMileageSamples(): List<VoltageMileageSample> {
        val raw = prefs.getString(KEY_VOLTAGE_MILEAGE_SAMPLES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<VoltageMileageSample>>(raw) }.getOrDefault(emptyList())
    }

    fun saveControlLogs(logs: List<ControlLogEntry>) {
        prefs.edit().putString(KEY_CONTROL_LOGS, json.encodeToString(logs.take(50))).apply()
    }

    fun loadControlLogs(): List<ControlLogEntry> {
        val raw = prefs.getString(KEY_CONTROL_LOGS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ControlLogEntry>>(raw) }.getOrDefault(emptyList())
    }

    @SuppressLint("HardwareIds")
    fun getOrCreateMacCode(): String {
        val existing = prefs.getString(KEY_MAC_CODE, null)
        if (!existing.isNullOrBlank()) return existing

        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()

        val generated = if (!androidId.isNullOrBlank()) {
            "2" + UUID.nameUUIDFromBytes(androidId.toByteArray(Charsets.UTF_8))
                .toString()
                .replace("-", "")
        } else {
            "9" + UUID.randomUUID().toString().replace("-", "")
        }

        prefs.edit().putString(KEY_MAC_CODE, generated).apply()
        return generated
    }

    fun isLoggedIn(): Boolean = !authorizationToken.isNullOrBlank()

    fun saveCarInfo(car: UserCar) {
        prefs.edit().apply {
            if (car.carId.isNotBlank()) putString(KEY_CAR_ID, car.carId)
            if (car.carName.isNotBlank()) putString(KEY_CAR_NAME, car.carName)
            if (car.frame.isNotBlank()) putString(KEY_FRAME, car.frame)
            if (car.imei.isNotBlank()) putString(KEY_IMEI, car.imei)
            car.modelType?.let { putInt(KEY_MODEL_TYPE, it) }
        }.apply()
    }

    fun saveCarStatusMetadata(status: CarStatus) {
        prefs.edit().apply {
            if (status.carId.isNotBlank()) putString(KEY_CAR_ID, status.carId)
            if (status.carName.isNotBlank()) putString(KEY_CAR_NAME, status.carName)
            if (status.frame.isNotBlank()) putString(KEY_FRAME, status.frame)
            if (status.imei.isNotBlank()) putString(KEY_IMEI, status.imei)
            if (status.imeiGps.isNullOrBlank()) remove(KEY_IMEI_GPS) else putString(KEY_IMEI_GPS, status.imeiGps.trim())
            status.modelType?.let { putInt(KEY_MODEL_TYPE, it) }
            // 严格覆盖或清理 MQTT 通道参数，防止切换到无云端通道的车辆时串用旧车 broker/账号
            if (status.mqHost.isNullOrBlank()) remove(KEY_MQ_HOST) else putString(KEY_MQ_HOST, status.mqHost.trim())
            if (status.mqPort == null || status.mqPort <= 0) remove(KEY_MQ_PORT) else putInt(KEY_MQ_PORT, status.mqPort)
            if (status.mqUsername.isNullOrBlank()) remove(KEY_MQ_USER) else putString(KEY_MQ_USER, status.mqUsername.trim())
            if (status.mqPassword.isNullOrBlank()) remove(KEY_MQ_PASS) else putString(KEY_MQ_PASS, status.mqPassword.trim())
            // 切换车辆或刷新 carStatus 时覆盖/清理当前车 BLE 凭据，防止多车之间串用旧车密钥
            if (status.blePasswordMain.isNullOrBlank()) remove(KEY_BLE_PASSWORD_MAIN)
            else putString(KEY_BLE_PASSWORD_MAIN, status.blePasswordMain.trim())

            val cleanChildren = status.blePasswordChildren.map { it.trim() }.filter { it.isNotBlank() }
                .ifEmpty { listOfNotNull(status.blePasswordChild?.trim()?.takeIf { it.isNotBlank() }) }
            if (cleanChildren.isEmpty()) {
                remove(KEY_BLE_PASSWORD_CHILD)
                remove(KEY_BLE_PASSWORD_CHILDREN)
            } else {
                putString(KEY_BLE_PASSWORD_CHILD, cleanChildren.first())
                putString(KEY_BLE_PASSWORD_CHILDREN, json.encodeToString(cleanChildren))
            }

            if (status.linkCode.isNullOrBlank()) remove(KEY_BLE_LINK_CODE)
            else putString(KEY_BLE_LINK_CODE, status.linkCode.trim())

            if (status.carUserId.isNullOrBlank()) remove(KEY_CAR_USER_ID)
            else putString(KEY_CAR_USER_ID, status.carUserId.trim())

            putBoolean(KEY_SHARE_CAR_FLAG, status.shareCarFlag)
            val officialMac = com.personal.lingdong.data.model.normalizeBleMac(status.bleMac)
            val wasAutoSynced = prefs.getBoolean(KEY_BLE_AUTO_SYNCED, false)
            if (officialMac != null) {
                val existingMac = prefs.getString(KEY_BLE_MAC, null)
                if (existingMac.isNullOrBlank() || wasAutoSynced) {
                    putString(KEY_BLE_MAC, officialMac)
                    putString(
                        KEY_BLE_NAME,
                        status.carName.ifBlank { "台铃车辆蓝牙" }
                    )
                    putBoolean(KEY_BLE_AUTO_SYNCED, true)
                }
            } else if (wasAutoSynced) {
                // 切到无官方 BLE MAC 的车辆时清除自动同步的旧车 MAC，防止跨车误连
                remove(KEY_BLE_MAC)
                remove(KEY_BLE_NAME)
                putBoolean(KEY_BLE_AUTO_SYNCED, false)
            }
        }.apply()

        // 根据 carStatus 的 modelType / isThinkRideBLE / linkCode / passwordInfo 做连接前初步协议推断并按 carId 缓存
        val preliminary = com.personal.lingdong.data.ble.BleProtocolCodec.inferPreliminaryProtocol(
            modelType = status.modelType,
            isThinkRideBLE = status.isThinkRideBLE,
            linkCode = status.linkCode,
            hasPasswordInfo = status.hasPasswordInfo
        )
        if (preliminary != null) {
            saveDetectedBleProtocolForCar(
                targetCarId = status.carId,
                protocol = preliminary,
                fromGatt = false
            )
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "Preliminary protocol inferred=${preliminary.key} modelType=${status.modelType} isThinkRideBLE=${status.isThinkRideBLE} linkCodePresent=${!status.linkCode.isNullOrBlank()} passwordInfoPresent=${status.hasPasswordInfo}"
            )
        }
    }

    var blePasswordMain: String?
        get() = prefs.getString(KEY_BLE_PASSWORD_MAIN, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_BLE_PASSWORD_MAIN, value)

    var blePasswordChild: String?
        get() = prefs.getString(KEY_BLE_PASSWORD_CHILD, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_BLE_PASSWORD_CHILD, value)

    var blePasswordChildren: List<String>
        get() {
            val raw = prefs.getString(KEY_BLE_PASSWORD_CHILDREN, null)
            val parsed = if (!raw.isNullOrBlank()) {
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
            } else emptyList()
            val clean = parsed.map { it.trim() }.filter { it.isNotBlank() }
            if (clean.isNotEmpty()) return clean
            return listOfNotNull(blePasswordChild)
        }
        set(value) {
            val clean = value.map { it.trim() }.filter { it.isNotBlank() }
            prefs.edit().apply {
                if (clean.isEmpty()) {
                    remove(KEY_BLE_PASSWORD_CHILDREN)
                    remove(KEY_BLE_PASSWORD_CHILD)
                } else {
                    putString(KEY_BLE_PASSWORD_CHILDREN, json.encodeToString(clean))
                    putString(KEY_BLE_PASSWORD_CHILD, clean.first())
                }
            }.apply()
        }

    var bleLinkCode: String?
        get() = prefs.getString(KEY_BLE_LINK_CODE, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_BLE_LINK_CODE, value)

    var carUserId: String?
        get() = prefs.getString(KEY_CAR_USER_ID, null)?.takeIf { it.isNotBlank() }
        set(value) = putOrRemove(KEY_CAR_USER_ID, value)

    var isSharedCar: Boolean
        get() = prefs.getBoolean(KEY_SHARE_CAR_FLAG, false)
        set(value) = prefs.edit().putBoolean(KEY_SHARE_CAR_FLAG, value).apply()

    data class QgjAuthCandidate(
        val strategyKey: String,
        val pwSource: String,
        val password: String,
        val uidSource: String,
        val uid: String,
        val encoding: com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding
    )

    fun saveQgjAuthStrategyForCar(targetCarId: String?, strategyKey: String) {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() } ?: carId?.trim()?.takeIf { it.isNotBlank() } ?: return
        prefs.edit().putString("${KEY_QGJ_AUTH_STRATEGY_PREFIX}$cid", strategyKey).apply()
    }

    fun loadQgjAuthStrategyForCar(targetCarId: String? = carId): String? {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return prefs.getString("${KEY_QGJ_AUTH_STRATEGY_PREFIX}$cid", null)?.takeIf { it.isNotBlank() }
    }

    fun resolveQgjBlePassword(): String? {
        return if (isSharedCar) {
            blePasswordChildren.firstOrNull() ?: blePasswordMain ?: bleLinkCode
        } else {
            blePasswordMain ?: blePasswordChildren.firstOrNull() ?: bleLinkCode
        }
    }

    /**
     * 按 100pangci/TL-key 及合法 QGJ-V2 编码分支生成去重候选列表：
     * - 若当前车已缓存过成功的鉴权策略，置顶优先尝试；
     * - 覆盖 main / children[0..n] / linkCode 与 u32be / u32le / u32le_uidbe / u32be_uid0 / hex4 / ascii4 编码；
     * - 调用方按实际编码后的帧字节去重，避免重复发送相同报文。
     */
    fun findCachedVehicle(targetCarId: String?): com.personal.lingdong.data.model.CachedVehicleProfile? {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return loadCachedVehicles().firstOrNull { it.carId == cid }
    }

    /**
     * 按指定车辆档案生成 QGJ 鉴权候选列表（供桌面快捷方式等跨车静默直控使用）。
     */
    fun resolveQgjAuthCandidatesForCar(
        targetCarId: String?,
        requireUid: Boolean
    ): List<QgjAuthCandidate> {
        val cid = targetCarId?.trim()?.takeIf { it.isNotBlank() }
        if (cid == null || cid == carId) {
            return resolveQgjAuthCandidates(requireUid)
        }
        val profile = findCachedVehicle(cid) ?: return resolveQgjAuthCandidates(requireUid)
        val mainPw = profile.blePasswordMain?.trim()?.takeIf { it.isNotBlank() }
        val children = profile.blePasswordChildren.map { it.trim() }.filter { it.isNotBlank() }
        val linkPw = profile.bleLinkCode?.trim()?.takeIf { it.isNotBlank() }
        val primaryUidPair = uid?.trim()?.takeIf { it.isNotBlank() }?.let { "loginUid" to it }
            ?: profile.carUserId?.trim()?.takeIf { it.isNotBlank() }?.let { "carUserId" to it }
            ?: if (!requireUid) ("none" to "0") else null
        if (primaryUidPair == null) return emptyList()

        val result = mutableListOf<QgjAuthCandidate>()
        fun addCand(
            pwSource: String,
            password: String,
            uidPair: Pair<String, String>,
            encoding: com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding
        ) {
            result.add(QgjAuthCandidate("${pwSource}_${encoding.tag}_${uidPair.first}", pwSource, password, uidPair.first, uidPair.second, encoding))
        }

        val pwOrder = mutableListOf<Pair<String, String>>()
        if (profile.shareCarFlag) {
            children.forEachIndexed { idx, pw -> pwOrder.add("child$idx" to pw) }
            if (mainPw != null) pwOrder.add("main" to mainPw)
        } else {
            if (mainPw != null) pwOrder.add("main" to mainPw)
            children.forEachIndexed { idx, pw -> pwOrder.add("child$idx" to pw) }
        }
        for ((pwSrc, pwVal) in pwOrder) {
            addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_BE)
            addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_LE_UID_LE)
            addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.BCD4_UID_BE)
            if (requireUid) {
                addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_LE_UID_BE)
                addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_ZERO)
            }
        }
        if (linkPw != null) {
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_BE)
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.HEX4_UID_BE)
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.ASCII4_UID_BE)
        }

        val cachedKey = loadQgjAuthStrategyForCar(cid)
        if (cachedKey != null) {
            val idx = result.indexOfFirst { it.strategyKey == cachedKey }
            if (idx > 0) {
                val preferred = result.removeAt(idx)
                result.add(0, preferred)
            }
        }
        return result
    }

    fun resolveQgjAuthCandidates(requireUid: Boolean): List<QgjAuthCandidate> {
        val mainPw = blePasswordMain?.trim()?.takeIf { it.isNotBlank() }
        val children = blePasswordChildren.map { it.trim() }.filter { it.isNotBlank() }
        val linkPw = bleLinkCode?.trim()?.takeIf { it.isNotBlank() }

        val primaryUidPair = uid?.trim()?.takeIf { it.isNotBlank() }?.let { "loginUid" to it }
            ?: carUserId?.trim()?.takeIf { it.isNotBlank() }?.let { "carUserId" to it }
            ?: if (!requireUid) ("none" to "0") else null

        val secondaryUidPair = carUserId?.trim()?.takeIf { it.isNotBlank() }
            ?.takeIf { primaryUidPair == null || it != primaryUidPair.second }
            ?.let { "carUserId" to it }

        if (primaryUidPair == null) return emptyList()

        val result = mutableListOf<QgjAuthCandidate>()
        fun addCand(
            pwSource: String,
            password: String,
            uidPair: Pair<String, String>,
            encoding: com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding
        ) {
            val strategyKey = "${pwSource}_${encoding.tag}_${uidPair.first}"
            result.add(QgjAuthCandidate(strategyKey, pwSource, password, uidPair.first, uidPair.second, encoding))
        }

        val primaryPwOrder = mutableListOf<Pair<String, String>>()
        if (isSharedCar) {
            children.forEachIndexed { idx, pw -> primaryPwOrder.add("child$idx" to pw) }
            if (mainPw != null) primaryPwOrder.add("main" to mainPw)
        } else {
            if (mainPw != null) primaryPwOrder.add("main" to mainPw)
            children.forEachIndexed { idx, pw -> primaryPwOrder.add("child$idx" to pw) }
        }

        // 1. 标准大端 (100pangci/TL-key 官方格式)
        for ((pwSrc, pwVal) in primaryPwOrder) {
            addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_BE)
        }
        // 2. 小端、BCD 与混合端序分支 (pw/uid LE, BCD, pw LE + uid BE, uid=0)
        for ((pwSrc, pwVal) in primaryPwOrder) {
            addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_LE_UID_LE)
            addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.BCD4_UID_BE)
            if (requireUid) {
                addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_LE_UID_BE)
                addCand(pwSrc, pwVal, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_ZERO)
            }
        }
        // 3. linkCode 合法编码分支（十进制 u32be/u32le、8位十六进制 hex4、ASCII 4字节截断）
        if (linkPw != null) {
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_BE)
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_LE_UID_LE)
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.HEX4_UID_BE)
            addCand("linkCode", linkPw, primaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.ASCII4_UID_BE)
        }
        // 4. 若 carUserId 与 loginUid 不同，补充 carUserId 分支
        if (secondaryUidPair != null) {
            for ((pwSrc, pwVal) in primaryPwOrder) {
                addCand(pwSrc, pwVal, secondaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_BE)
                addCand(pwSrc, pwVal, secondaryUidPair, com.personal.lingdong.data.ble.BleProtocolCodec.QgjAuthEncoding.U32_LE_UID_LE)
            }
        }

        // 若本车已缓存过成功的鉴权策略，置顶优先尝试
        val cachedKey = loadQgjAuthStrategyForCar(carId)
        if (cachedKey != null) {
            val idx = result.indexOfFirst { it.strategyKey == cachedKey }
            if (idx > 0) {
                val preferred = result.removeAt(idx)
                result.add(0, preferred)
            }
        }
        return result
    }

    fun saveWidgetSnapshot(snapshot: WidgetSnapshot) {
        prefs.edit().putString(KEY_WIDGET_SNAPSHOT, json.encodeToString(snapshot)).apply()
    }

    fun loadWidgetSnapshot(): WidgetSnapshot {
        val raw = prefs.getString(KEY_WIDGET_SNAPSHOT, null)
            ?: return WidgetSnapshot(isLoggedIn = isLoggedIn())
        return runCatching { json.decodeFromString<WidgetSnapshot>(raw) }
            .getOrDefault(WidgetSnapshot(isLoggedIn = isLoggedIn()))
    }

    fun clearAll() {
        // 保留设备级快捷方式执行令牌，避免用户退出重登录后桌面已有快捷方式永久失效
        val preservedToken = prefs.getString(KEY_SHORTCUT_EXEC_TOKEN, null)?.takeIf { it.length >= 32 }
        prefs.edit().apply {
            clear()
            if (preservedToken != null) putString(KEY_SHORTCUT_EXEC_TOKEN, preservedToken)
        }.apply()
    }

    private fun putOrRemove(key: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove(key)
            else putString(key, value.trim())
        }.apply()
    }

    companion object {
        private const val PREFS_FILE_NAME = "lingdong_secure_vault"
        private const val KEY_AUTHORIZATION = "authorization_token"
        private const val KEY_UID = "user_uid"
        private const val KEY_MASKED_PHONE = "user_masked_phone"
        private const val KEY_NICKNAME = "user_nickname"
        private const val KEY_MAC_CODE = "mac_code"
        private const val KEY_CAR_ID = "vehicle_car_id"
        private const val KEY_CAR_NAME = "vehicle_car_name"
        private const val KEY_FRAME = "vehicle_frame"
        private const val KEY_IMEI = "vehicle_imei"
        private const val KEY_IMEI_GPS = "vehicle_imei_gps"
        private const val KEY_ICCID = "vehicle_iccid"
        private const val KEY_MODEL_TYPE = "vehicle_model_type"
        private const val KEY_MQ_HOST = "mqtt_host"
        private const val KEY_MQ_PORT = "mqtt_port"
        private const val KEY_MQ_USER = "mqtt_username"
        private const val KEY_MQ_PASS = "mqtt_password"
        private const val KEY_CAR_PHOTO_URL = "vehicle_car_photo_url"
        private const val KEY_RIDING_KEY = "riding_key"
        private const val KEY_MANUAL_MILEAGE = "manual_total_mileage_km"
        private const val KEY_THEME_MODE = "ui_theme_mode"
        private const val KEY_ACCENT_PRESET = "ui_accent_preset"
        private const val KEY_REGEO_PROVIDER = "regeo_provider"
        private const val KEY_REGEO_API_KEY = "regeo_api_key"
        private const val KEY_AMAP_SDK_KEY = "amap_android_sdk_key"
        private const val KEY_BAT_NOMINAL_V = "battery_nominal_v"
        private const val KEY_BAT_CAPACITY_AH = "battery_capacity_ah"
        private const val KEY_BAT_FULL_ANCHOR = "battery_full_anchor_v"
        private const val KEY_BAT_CHEMISTRY = "battery_chemistry"
        private const val KEY_BAT_SERIES_COUNT = "battery_series_count"
        private const val KEY_BAT_FULL_ANCHOR_KM = "battery_full_anchor_km"
        private const val KEY_BAT_ANCHOR_SOC = "battery_anchor_soc"
        private const val KEY_BAT_EST_FULL_RANGE = "battery_est_full_range_km"
        private const val KEY_BAT_PREFER_CALIBRATED = "battery_prefer_calibrated"
        private const val KEY_BLE_ENABLED = "ble_enabled"
        private const val KEY_BLE_AUTO_UNLOCK = "ble_auto_unlock"
        private const val KEY_BLE_AUTO_START = "ble_auto_start_after_unlock"
        private const val KEY_BLE_LEAVE_ACTION = "ble_leave_action"
        private const val KEY_BLE_LEAVE_DELAY_SEC = "ble_leave_delay_sec"
        private const val KEY_BLE_RSSI_THRESHOLD = "ble_rssi_threshold_dbm"
        private const val KEY_BLE_COOLDOWN_SEC = "ble_cooldown_sec"
        private const val KEY_BLE_NEAR_SEAT = "ble_near_seat"
        private const val KEY_BLE_NAME = "ble_device_name"
        private const val KEY_BLE_MAC = "ble_device_mac"
        private const val KEY_BLE_AUTO_SYNCED = "ble_mac_auto_synced"
        private const val KEY_BLE_PROTOCOL = "ble_protocol_type"
        private const val KEY_BLE_DETECTED_PROTOCOL = "ble_detected_protocol_type"
        private const val KEY_BLE_DETECTED_FROM_GATT = "ble_detected_from_gatt"
        private const val KEY_BLE_MANUAL_PROTOCOL = "ble_manual_protocol_override"
        private const val KEY_BLE_PASSWORD_MAIN = "ble_password_main"
        private const val KEY_BLE_PASSWORD_CHILD = "ble_password_child"
        private const val KEY_BLE_PASSWORD_CHILDREN = "ble_password_children_json"
        private const val KEY_BLE_LINK_CODE = "ble_link_code"
        private const val KEY_CAR_USER_ID = "vehicle_car_user_id"
        private const val KEY_QGJ_AUTH_STRATEGY_PREFIX = "qgj_auth_strategy_car_"
        private const val KEY_CONTROL_CHANNEL_MODE_PREFIX = "control_channel_mode_car_"
        private const val KEY_CUSTOM_CAR_ALIAS_PREFIX = "custom_car_alias_"
        private const val KEY_SHARE_CAR_FLAG = "vehicle_share_car_flag"
        private const val KEY_CACHED_VEHICLES = "cached_vehicles_json"
        private const val KEY_OFFLINE_STATUS = "offline_car_status_json"
        private const val KEY_OFFLINE_TRIP = "offline_trip_summary_json"
        private const val KEY_VERBOSE_LOG = "diag_verbose_enabled"
        private const val KEY_LAST_VOLTAGE = "last_sample_voltage"
        private const val KEY_LAST_SOC = "last_sample_soc"
        private const val KEY_LAST_CHARGING = "last_sample_charging"
        private const val KEY_ACTIVE_CHARGE_MS = "active_charge_start_ms"
        private const val KEY_ACTIVE_CHARGE_TEXT = "active_charge_start_text"
        private const val KEY_ACTIVE_CHARGE_SOC = "active_charge_start_soc"
        private const val KEY_ACTIVE_CHARGE_VOLTAGE = "active_charge_start_voltage"
        private const val KEY_CHARGING_EVENTS = "charging_events_json"
        private const val KEY_VOLTAGE_SAMPLES = "voltage_soc_samples_json"
        private const val KEY_VOLTAGE_MILEAGE_SAMPLES = "voltage_mileage_samples_json"
        private const val KEY_CONTROL_LOGS = "control_logs_json"
        private const val KEY_WIDGET_SNAPSHOT = "widget_snapshot_json"
        private const val KEY_SHORTCUT_EXEC_TOKEN = "shortcut_exec_secret_token"

        fun maskPhone(phone: String): String {
            val digits = phone.filter { it.isDigit() }
            return if (digits.length == 11) {
                "${digits.take(3)}****${digits.takeLast(4)}"
            } else {
                digits
            }
        }
    }
}
