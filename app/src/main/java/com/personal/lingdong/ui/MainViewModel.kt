package com.personal.lingdong.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.data.AmapRegeoHelper
import com.personal.lingdong.data.BatteryCalibrationEngine
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.ShortcutHelper
import com.personal.lingdong.data.TelemetryAnalyticsEngine
import com.personal.lingdong.data.VehiclePhotoManager
import com.personal.lingdong.data.ble.BleProtocolCodec
import com.personal.lingdong.data.ble.BleProximityManager
import com.personal.lingdong.data.ble.BleScanUiState
import com.personal.lingdong.data.ble.BleScannedDevice
import com.personal.lingdong.data.ble.EcuBleController
import com.personal.lingdong.data.ble.EcuState
import com.personal.lingdong.data.model.AccentPreset
import com.personal.lingdong.data.model.ApiResult
import com.personal.lingdong.data.model.BatteryInfo
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.BikeInfo
import com.personal.lingdong.data.model.BleSettings
import com.personal.lingdong.data.model.CachedVehicleProfile
import com.personal.lingdong.data.model.CarStatus
import com.personal.lingdong.data.model.CarSysSettings
import com.personal.lingdong.data.model.ChargingEvent
import com.personal.lingdong.data.model.ControlChannelMode
import com.personal.lingdong.data.model.ControlLogEntry
import com.personal.lingdong.data.model.FenceData
import com.personal.lingdong.data.model.FirmVersion
import com.personal.lingdong.data.model.MonthLatestRecord
import com.personal.lingdong.data.model.OfflineCarStatusCache
import com.personal.lingdong.data.model.OfflineTripCache
import com.personal.lingdong.data.model.RegeoProvider
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.SimDetail
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.data.model.TravelSummary
import com.personal.lingdong.data.model.TravelTrackPoint
import com.personal.lingdong.data.model.UserCar
import com.personal.lingdong.data.model.UserProfile
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.model.VoltageCalibrationSummary
import com.personal.lingdong.data.model.VoltageMileageSample
import com.personal.lingdong.data.model.WidgetSnapshot
import com.personal.lingdong.data.mqtt.MqttChannelState
import com.personal.lingdong.data.mqtt.MqttConnectionState
import com.personal.lingdong.data.mqtt.TailgMqttManager
import com.personal.lingdong.widget.VehicleWidgetUpdater
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

sealed interface LoginPhase {
    data object Idle : LoginPhase
    data object CaptchaShowing : LoginPhase
    data object VerifyingSlider : LoginPhase
    data object SendingSms : LoginPhase
    data class CodeCountdown(val secondsLeft: Int) : LoginPhase
    data object LoggingIn : LoginPhase
    data object Success : LoginPhase
    data class Error(val message: String) : LoginPhase
}

data class LoginUiState(
    val isLoggedIn: Boolean = false,
    val phoneDigits: String = "",
    val smsCode: String = "",
    val macCode: String = "",
    val phase: LoginPhase = LoginPhase.Idle,
    val countdownSeconds: Int = 0,
    val infoBanner: String? = null,
    val errorBanner: String? = null
)

data class DashboardUiState(
    val isRefreshing: Boolean = false,
    val cars: List<UserCar> = emptyList(),
    val activeCar: UserCar? = null,
    val customCarAliases: Map<String, String> = emptyMap(),
    val carStatus: CarStatus? = null,
    val batteryInfo: BatteryInfo? = null,
    val simDetail: SimDetail? = null,
    val sysSettings: CarSysSettings = CarSysSettings(),
    val ridingDetailMileageKm: Double? = null,
    val manualTotalMileageKm: Double? = null,
    val officialCarPhotoUrl: String? = null,
    val localVehiclePhoto: Bitmap? = null,
    val resolvedAddress: String? = null,
    val batterySpec: BatterySpecConfig = BatterySpecConfig(),
    val calibrationSummary: VoltageCalibrationSummary = VoltageCalibrationSummary(),
    val loadingTileKey: String? = null,
    val recentlyCompletedTileKey: String? = null,
    val toastMessage: String? = null,
    val lastUpdatedText: String = "尚未刷新",
    val errorBanner: String? = null
) {
    val displayTotalMileageKm: Double?
        get() = manualTotalMileageKm ?: ridingDetailMileageKm
}

data class TripsUiState(
    val selectedMonth: String = currentMonthString(),
    val isLoading: Boolean = false,
    val monthRecord: MonthLatestRecord? = null,
    val pageTotalMileageKm: Double? = null,
    val pageTotalTimeSeconds: Long? = null,
    val trips: List<TravelSummary> = emptyList(),
    val errorMessage: String? = null,
    val selectedTrip: TravelSummary? = null,
    val isDetailLoading: Boolean = false,
    val trackPoints: List<TravelTrackPoint> = emptyList(),
    val detailError: String? = null
)

data class ProfileUiState(
    val userProfile: UserProfile? = null,
    val bikeInfo: BikeInfo? = null,
    val firmVersion: FirmVersion? = null,
    val fenceData: FenceData? = null,
    val isLoadingFence: Boolean = false,
    val isSavingFence: Boolean = false,
    val fenceFeedback: String? = null,
    val manualTotalMileageKm: Double? = null,
    val ridingDetailMileageKm: Double? = null,
    val batterySpec: BatterySpecConfig = BatterySpecConfig(),
    val voltageMileageSamples: List<VoltageMileageSample> = emptyList(),
    val chargingEvents: List<ChargingEvent> = emptyList(),
    val isActiveChargingSession: Boolean = false,
    val calibrationSummary: VoltageCalibrationSummary = VoltageCalibrationSummary(),
    val controlLogs: List<ControlLogEntry> = emptyList(),
    val bleSettings: BleSettings = BleSettings(),
    val currentCarSupportsCloudMqtt: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentPreset: AccentPreset = AccentPreset.FOREST_GREEN,
    val regeoProvider: RegeoProvider = RegeoProvider.AMAP,
    val regeoApiKey: String = "",
    val amapSdkKey: String = "",
    val verboseLogging: Boolean = false,
    val hasLocalVehiclePhoto: Boolean = false,
    val fallbackFrame: String = "",
    val toastMessage: String? = null,
    val cachedVehicles: List<CachedVehicleProfile> = emptyList(),
    val ecuSettings: CarSysSettings = CarSysSettings(),
    val bleEcuState: EcuState? = null,
    val isEcuBusy: Boolean = false,
    val ecuFeedback: String? = null,
    val currentLat: Double? = null,
    val currentLng: Double? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LingDongApp
    private val store = app.credentialStore
    private val api = app.apiClient

    @Volatile
    private var pendingCommandForReceipt: VehicleCommand? = null

    private val mqttManager: TailgMqttManager = app.mqttManager
    val mqttState: StateFlow<MqttChannelState> = mqttManager.state

    private val bleManager = BleProximityManager(app)
    val bleScanState: StateFlow<BleScanUiState> = bleManager.scanState

    private val _loginState = MutableStateFlow(
        LoginUiState(
            isLoggedIn = store.isLoggedIn(),
            macCode = store.getOrCreateMacCode()
        )
    )
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val initialOfflineCar = store.loadOfflineCarStatus()?.let { c ->
        CarStatus(
            carId = c.carId,
            carName = c.carName,
            frame = c.frame,
            modelType = c.modelType,
            imei = c.imei,
            imeiGps = null,
            mqHost = store.mqHost,
            mqPort = store.mqPort,
            mqUsername = store.mqUsername,
            mqPassword = store.mqPassword,
            online = c.online,
            acc = c.acc,
            defenceStatus = c.defenceStatus,
            charging = c.charging,
            soc = c.soc,
            voltage = c.voltage,
            estimateRange = c.estimateRange,
            maxMileage = null,
            totalMileage = c.totalMileage,
            lat = c.lat,
            lng = c.lng,
            isGps = c.isGps,
            updateTime = c.updateTime,
            carPhoto = c.carPhoto
        )
    }

    private val _dashboardState = MutableStateFlow(
        DashboardUiState(
            carStatus = initialOfflineCar,
            customCarAliases = store.loadAllCustomCarAliases(),
            manualTotalMileageKm = store.manualTotalMileageKm,
            officialCarPhotoUrl = store.carPhotoUrl ?: initialOfflineCar?.carPhoto,
            localVehiclePhoto = null,
            batterySpec = store.loadBatterySpec(),
            lastUpdatedText = initialOfflineCar?.updateTime?.takeLast(8) ?: "离线缓存"
        )
    )
    val dashboardState: StateFlow<DashboardUiState> = _dashboardState.asStateFlow()

    private val initialOfflineTrip = store.loadOfflineTripSummary()
    private val _tripsState = MutableStateFlow(
        TripsUiState(
            pageTotalMileageKm = initialOfflineTrip?.totalMileageKm,
            pageTotalTimeSeconds = initialOfflineTrip?.totalTimeSeconds,
            monthRecord = initialOfflineTrip?.let {
                MonthLatestRecord(
                    month = it.month.ifBlank { currentMonthString() },
                    totalMileageKm = it.totalMileageKm,
                    tripCount = it.tripCount,
                    totalTimeSeconds = it.totalTimeSeconds
                )
            }
        )
    )
    val tripsState: StateFlow<TripsUiState> = _tripsState.asStateFlow()

    private val _profileState = MutableStateFlow(
        ProfileUiState(
            manualTotalMileageKm = store.manualTotalMileageKm,
            batterySpec = store.loadBatterySpec(),
            voltageMileageSamples = store.loadVoltageMileageSamples(),
            chargingEvents = store.loadChargingEvents(),
            isActiveChargingSession = store.activeChargeStartMs != null,
            calibrationSummary = BatteryCalibrationEngine.evaluate(
                voltage = initialOfflineCar?.voltage ?: store.lastSampleVoltage,
                officialSoc = initialOfflineCar?.soc ?: store.lastSampleSoc,
                isAccOn = initialOfflineCar?.acc == true,
                isCharging = initialOfflineCar?.charging == true,
                currentTotalMileageKm = store.manualTotalMileageKm ?: initialOfflineCar?.totalMileage,
                spec = store.loadBatterySpec(),
                samples = store.loadVoltageSocSamples(),
                lastCalibratedSoc = null
            ),
            controlLogs = store.loadControlLogs(),
            bleSettings = store.loadBleSettings(),
            currentCarSupportsCloudMqtt = store.currentCarSupportsCloudMqtt(),
            themeMode = store.themeMode,
            accentPreset = store.accentPreset,
            regeoProvider = store.regeoProvider,
            regeoApiKey = store.regeoApiKey.orEmpty(),
            amapSdkKey = store.amapSdkKey.orEmpty(),
            verboseLogging = store.verboseLoggingEnabled,
            hasLocalVehiclePhoto = VehiclePhotoManager.getPhotoFile(app).exists(),
            fallbackFrame = store.frame.orEmpty(),
            cachedVehicles = store.loadCachedVehicles(),
            currentLat = initialOfflineCar?.lat,
            currentLng = initialOfflineCar?.lng
        )
    )
    val profileState: StateFlow<ProfileUiState> = _profileState.asStateFlow()

    private val carSwitchGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val vmExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        DiagnosticLogger.log(DiagCategory.ERROR, "MainViewModel unhandled coroutine error: ${e.javaClass.simpleName}")
        _dashboardState.update { it.copy(isRefreshing = false, loadingTileKey = null) }
    }
    private var isAppInForeground = true
    @Volatile
    private var lastFullRefreshCompletedMs = 0L
    @Volatile
    private var lastMetadataRefreshCarId: String? = null
    @Volatile
    private var lastMetadataRefreshMs = 0L
    private var pollingJob: Job? = null
    private var refreshJob: Job? = null
    private var switchCarJob: Job? = null
    private var tripsJob: Job? = null
    private var tripDetailJob: Job? = null
    private var countdownJob: Job? = null
    private var toastJob: Job? = null

    init {
        mqttManager.setListeners(
            onStatusMessage = { topic, payload -> handleMqttStatusPush(topic, payload) },
            onFeedback = { msg -> showToast(msg) }
        )
        // 后台异步加载本地爱车图片，避免阻塞主线程首帧
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO + vmExceptionHandler) {
            val bmp = VehiclePhotoManager.loadSavedBitmap(app)
            if (bmp != null) {
                _dashboardState.update { it.copy(localVehiclePhoto = bmp) }
            }
        }
        if (store.isLoggedIn()) {
            loadInitialAuthenticatedData()
            startAutoPolling()
        }
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) {
            if (store.isLoggedIn()) {
                startAutoPolling()
            }
        } else {
            pollingJob?.cancel()
            pollingJob = null
            bleManager.stopScan()
        }
    }

    // ==================== 登录状态机 ====================

    fun onPhoneChanged(raw: String) {
        _loginState.update { it.copy(phoneDigits = raw.filter { c -> c.isDigit() }.take(11), errorBanner = null) }
    }

    fun onSmsCodeChanged(raw: String) {
        _loginState.update { it.copy(smsCode = raw.filter { c -> c.isDigit() }.take(6), errorBanner = null) }
    }

    fun requestCaptcha() {
        if (_loginState.value.phoneDigits.length != 11) {
            setLoginError("请输入 11 位手机号码")
            return
        }
        _loginState.update { it.copy(phase = LoginPhase.CaptchaShowing, errorBanner = null, infoBanner = null) }
    }

    fun dismissCaptcha() {
        _loginState.update {
            val next = if (it.countdownSeconds > 0) LoginPhase.CodeCountdown(it.countdownSeconds) else LoginPhase.Idle
            it.copy(phase = next)
        }
    }

    fun onCaptchaError(msg: String) = setLoginError(msg)

    fun onCaptchaTicketReceived(ticket: String, randstr: String) {
        val phone = _loginState.value.phoneDigits
        _loginState.update { it.copy(phase = LoginPhase.VerifyingSlider, errorBanner = null, infoBanner = "滑块校验中...") }
        viewModelScope.launch {
            when (val verify = api.verifySlider(ticket, randstr)) {
                is ApiResult.Success -> {
                    _loginState.update { it.copy(phase = LoginPhase.SendingSms, infoBanner = "正在发送短信验证码...") }
                    when (val sms = api.requestSmsLoginCode(phone, verify.data.captchaPassToken)) {
                        is ApiResult.Success -> {
                            _loginState.update { it.copy(infoBanner = sms.data, errorBanner = null) }
                            startSmsCountdown()
                        }
                        is ApiResult.AuthExpired -> setLoginError(sms.message)
                        is ApiResult.Error -> setLoginError(sms.message)
                    }
                }
                is ApiResult.AuthExpired -> setLoginError(verify.message)
                is ApiResult.Error -> setLoginError(verify.message)
            }
        }
    }

    fun submitSmsLogin() {
        val phone = _loginState.value.phoneDigits
        val code = _loginState.value.smsCode
        if (phone.length != 11) {
            setLoginError("请输入 11 位手机号码")
            return
        }
        if (code.length < 4) {
            setLoginError("请输入 6 位短信验证码")
            return
        }
        _loginState.update { it.copy(phase = LoginPhase.LoggingIn, errorBanner = null, infoBanner = null) }
        viewModelScope.launch {
            when (val res = api.loginWithSms(phone, code)) {
                is ApiResult.Success -> {
                    countdownJob?.cancel()
                    _loginState.update {
                        it.copy(
                            isLoggedIn = true,
                            smsCode = "",
                            phase = LoginPhase.Success,
                            countdownSeconds = 0,
                            errorBanner = null,
                            infoBanner = null
                        )
                    }
                    loadInitialAuthenticatedData()
                    startAutoPolling()
                }
                is ApiResult.AuthExpired -> setLoginError(res.message)
                is ApiResult.Error -> setLoginError(res.message)
            }
        }
    }

    private fun startSmsCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (sec in 60 downTo 1) {
                _loginState.update { it.copy(countdownSeconds = sec, phase = LoginPhase.CodeCountdown(sec)) }
                delay(1000L)
            }
            _loginState.update { it.copy(countdownSeconds = 0, phase = LoginPhase.Idle) }
        }
    }

    private fun setLoginError(message: String) {
        _loginState.update { it.copy(phase = LoginPhase.Error(message), errorBanner = message, infoBanner = null) }
    }

    // ==================== 首页刷新、车辆图片优先级与逆地理编码 ====================

    private fun loadInitialAuthenticatedData() {
        viewModelScope.launch {
            when (val profileRes = api.getUserProfile()) {
                is ApiResult.Success -> _profileState.update { it.copy(userProfile = profileRes.data) }
                is ApiResult.AuthExpired -> {
                    handleSessionExpired(profileRes.message)
                    return@launch
                }
                is ApiResult.Error -> Unit
            }
        }
        refreshDashboard()
    }

    fun refreshDashboard(force: Boolean = false) {
        if (!store.isLoggedIn()) return
        if (!force && _dashboardState.value.isRefreshing) return
        val nowMs = System.currentTimeMillis()
        if (!force && lastFullRefreshCompletedMs > 0L && nowMs - lastFullRefreshCompletedMs < FULL_REFRESH_DEDUPE_MS) {
            return
        }
        if (force) {
            refreshJob?.cancel()
        }
        val gen = carSwitchGeneration.get()
        _dashboardState.update { it.copy(isRefreshing = true, errorBanner = null) }

        refreshJob = viewModelScope.launch(vmExceptionHandler) {
            try {
                var lastError: String? = null
                var bikePhotoUrl: String? = null
                var statusPhotoUrl: String? = null
                var pagePhotoUrl: String? = null

            // 1. 实时车况
            var status: CarStatus? = null
            when (val res = api.getCarStatus()) {
                is ApiResult.Success -> {
                    if (carSwitchGeneration.get() != gen) return@launch
                    status = res.data
                    statusPhotoUrl = res.data.carPhoto?.takeIf { it.startsWith("https://", true) }
                    _dashboardState.update { it.copy(carStatus = res.data) }
                    val latestBle = store.loadBleSettings()
                    _profileState.update {
                        it.copy(
                            bleSettings = latestBle,
                            currentCarSupportsCloudMqtt = res.data.supportsCloudMqtt
                        )
                    }
                    if (!res.data.supportsCloudMqtt || latestBle.controlChannelMode == ControlChannelMode.BLE_ONLY) {
                        mqttManager.disconnect()
                    }
                    if (isAppInForeground) {
                        com.personal.lingdong.service.BleAutoControlService.syncWithSettings(app, latestBle)
                    }

                    // 智能推断标称电压（仅静置未充电且用户未手动锁定时）
                    val currentSpec = store.loadBatterySpec()
                    if (currentSpec.autoInferredVoltage && !res.data.charging && res.data.voltage != null) {
                        val inferred = TelemetryAnalyticsEngine.inferNominalVoltage(res.data.voltage)
                        val updatedSpec = currentSpec.copy(nominalVoltage = inferred)
                        _dashboardState.update { it.copy(batterySpec = updatedSpec) }
                        _profileState.update { it.copy(batterySpec = updatedSpec) }
                    }
                }
                is ApiResult.AuthExpired -> {
                    handleSessionExpired(res.message)
                    _dashboardState.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                is ApiResult.Error -> lastError = res.message
            }

            if (carSwitchGeneration.get() != gen) return@launch

            // 2. 车辆列表
            when (val carsRes = api.getUserCarPage()) {
                is ApiResult.Success -> {
                    val cars = carsRes.data
                    val active = cars.firstOrNull { it.carId == status?.carId }
                        ?: cars.firstOrNull { it.isSupportedNewPlatform }
                        ?: cars.firstOrNull()
                    if (active != null) {
                        store.saveCarInfo(active)
                        pagePhotoUrl = active.carPhoto?.takeIf { it.startsWith("https://", true) }
                    }
                    _dashboardState.update { it.copy(cars = cars, activeCar = active) }
                }
                is ApiResult.AuthExpired -> {
                    handleSessionExpired(carsRes.message)
                    _dashboardState.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                is ApiResult.Error -> Unit
            }

            // 3. 并发获取车辆档案（getBikeInfo）与固件版本（app/car/firmVersion 需传 imei）
            val carId = status?.carId?.takeIf { it.isNotBlank() } ?: store.carId
            val imei = status?.imei?.takeIf { it.isNotBlank() } ?: store.imei
            val frameFallback = status?.frame?.takeIf { it.isNotBlank() }
                ?: _dashboardState.value.activeCar?.frame?.takeIf { it.isNotBlank() }
                ?: store.frame.orEmpty()
            if (frameFallback.isNotBlank()) {
                _profileState.update { it.copy(fallbackFrame = frameFallback) }
            }

            val shouldFetchSlowMetadata = force ||
                carId.isNullOrBlank() ||
                carId != lastMetadataRefreshCarId ||
                (System.currentTimeMillis() - lastMetadataRefreshMs >= METADATA_CACHE_WINDOW_MS)

            if (!carId.isNullOrBlank() && shouldFetchSlowMetadata) {
                when (val bikeRes = api.getBikeInfo(carId)) {
                    is ApiResult.Success -> {
                        bikePhotoUrl = bikeRes.data.carPhoto?.takeIf { it.startsWith("https://", true) }
                        if (bikeRes.data.frame.isNotBlank()) {
                            store.frame = bikeRes.data.frame
                        }
                        _profileState.update {
                            it.copy(
                                bikeInfo = bikeRes.data,
                                fallbackFrame = bikeRes.data.frame.ifBlank { it.fallbackFrame }
                            )
                        }
                    }
                    else -> Unit
                }
                launch {
                    (api.getCarSysSettings(carId, imei) as? ApiResult.Success)?.let { r ->
                        if (carSwitchGeneration.get() == gen) {
                            _dashboardState.update { it.copy(sysSettings = r.data) }
                            _profileState.update { it.copy(ecuSettings = r.data) }
                        }
                    }
                }
                launch {
                    (api.getFenceData(carId) as? ApiResult.Success)?.let { r ->
                        if (carSwitchGeneration.get() == gen) {
                            _profileState.update { it.copy(fenceData = r.data) }
                        }
                    }
                }
            }

            if (!imei.isNullOrBlank() && shouldFetchSlowMetadata) {
                launch {
                    (api.getFirmVersion(imei) as? ApiResult.Success)?.let { r ->
                        if (carSwitchGeneration.get() == gen) {
                            _profileState.update { it.copy(firmVersion = r.data) }
                        }
                        if (!carId.isNullOrBlank()) {
                            store.upsertCachedVehicle(
                                CachedVehicleProfile(
                                    carId = carId,
                                    centralVersion = r.data.centralVersion,
                                    bleVersion = r.data.bleVersion,
                                    motorCtrlVersion = r.data.motorCtrlVersion
                                )
                            )
                            if (carSwitchGeneration.get() == gen) {
                                _profileState.update { it.copy(cachedVehicles = store.loadCachedVehicles()) }
                            }
                        }
                    }
                }
            }

            // 按优先级解析官方车辆图片：getBikeInfo.carPhoto > carStatus.carPhoto > userCarPage.carPhoto
            val resolvedCarPhoto = bikePhotoUrl ?: statusPhotoUrl ?: pagePhotoUrl ?: store.carPhotoUrl
            if (!resolvedCarPhoto.isNullOrBlank()) {
                store.carPhotoUrl = resolvedCarPhoto
                _dashboardState.update { it.copy(officialCarPhotoUrl = resolvedCarPhoto) }
            }

            // 保存多车隔离档案 + 离线车况缓存（含各车独立 BLE 凭据与云端参数，供桌面快捷方式静默直控）
            if (status != null) {
                if (status.carId.isNotBlank()) {
                    store.upsertCachedVehicle(
                        CachedVehicleProfile(
                            carId = status.carId,
                            carName = status.carName,
                            frame = status.frame,
                            imei = status.imei,
                            imeiGps = status.imeiGps,
                            modelType = status.modelType,
                            carPhotoUrl = resolvedCarPhoto,
                            bleMac = status.bleMac,
                            bleName = status.carName,
                            blePasswordMain = status.blePasswordMain,
                            blePasswordChildren = status.blePasswordChildren.ifEmpty {
                                listOfNotNull(status.blePasswordChild)
                            },
                            bleLinkCode = status.linkCode,
                            carUserId = status.carUserId,
                            shareCarFlag = status.shareCarFlag,
                            mqHost = status.mqHost,
                            mqPort = status.mqPort,
                            mqUsername = status.mqUsername,
                            mqPassword = status.mqPassword
                        )
                    )
                    _profileState.update { it.copy(cachedVehicles = store.loadCachedVehicles()) }
                }
                store.saveOfflineCarStatus(
                    OfflineCarStatusCache(
                        carId = status.carId,
                        carName = status.carName,
                        frame = status.frame,
                        modelType = status.modelType,
                        imei = status.imei,
                        online = status.online,
                        acc = status.acc,
                        defenceStatus = status.defenceStatus,
                        charging = status.charging,
                        soc = status.soc,
                        voltage = status.voltage,
                        estimateRange = status.estimateRange,
                        totalMileage = status.totalMileage,
                        lat = status.lat,
                        lng = status.lng,
                        isGps = status.isGps,
                        updateTime = status.updateTime,
                        carPhoto = resolvedCarPhoto
                    )
                )
                _profileState.update {
                    it.copy(
                        cachedVehicles = store.loadCachedVehicles(),
                        currentLat = status.lat,
                        currentLng = status.lng
                    )
                }
            }

            // 4. 总里程（getRidingDetail）
            val carFrame = status?.frame?.takeIf { it.isNotBlank() }
                ?: _dashboardState.value.activeCar?.frame?.takeIf { it.isNotBlank() }
                ?: store.frame
            var ridingMileageKm: Double? = _dashboardState.value.ridingDetailMileageKm
            when (val mileageRes = api.fetchTotalMileageFromRidingDetail(carFrame)) {
                is ApiResult.Success -> {
                    ridingMileageKm = mileageRes.data
                    _dashboardState.update { it.copy(ridingDetailMileageKm = mileageRes.data) }
                    _profileState.update { it.copy(ridingDetailMileageKm = mileageRes.data) }
                }
                is ApiResult.AuthExpired -> {
                    handleSessionExpired(mileageRes.message)
                    _dashboardState.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                is ApiResult.Error -> Unit
            }

            // 5. 充电事件识别 + 电压-电量/电压-里程校准采样 + 高德逆地理编码
            if (status != null) {
                val (events, calibration) = TelemetryAnalyticsEngine.processStatusSnapshot(store, status)
                // 充电结束可能清空了过期里程锚点，此处重新读取最新 batterySpec 保持内存同步
                val latestSpec = store.loadBatterySpec().let { stored ->
                    if (stored.autoInferredVoltage) stored.copy(nominalVoltage = _dashboardState.value.batterySpec.nominalVoltage)
                    else stored
                }
                if (latestSpec != _dashboardState.value.batterySpec) {
                    _dashboardState.update { it.copy(batterySpec = latestSpec) }
                    _profileState.update { it.copy(batterySpec = latestSpec) }
                }
                TelemetryAnalyticsEngine.recordVoltageMileageSample(
                    store = store,
                    voltage = status.voltage,
                    totalMileageKm = store.manualTotalMileageKm ?: ridingMileageKm
                )
                val vmSamples = store.loadVoltageMileageSamples()
                val smartCalibration = BatteryCalibrationEngine.evaluate(
                    voltage = status.voltage,
                    officialSoc = status.soc,
                    isAccOn = status.acc,
                    isCharging = status.charging,
                    currentTotalMileageKm = store.manualTotalMileageKm ?: ridingMileageKm,
                    spec = latestSpec,
                    samples = store.loadVoltageSocSamples(),
                    lastCalibratedSoc = _dashboardState.value.calibrationSummary.calibratedSoc
                )
                _dashboardState.update { it.copy(calibrationSummary = smartCalibration) }
                _profileState.update {
                    it.copy(
                        chargingEvents = events,
                        isActiveChargingSession = store.activeChargeStartMs != null,
                        calibrationSummary = smartCalibration,
                        voltageMileageSamples = vmSamples
                    )
                }

                val lat = status.lat
                val lng = status.lng
                if (lat != null && lng != null && lat in 3.0..54.0 && lng in 73.0..136.0) {
                    launch {
                        // 优先调用内置高德 Search SDK 逆地理，未配置 AMAP_API_KEY 时回退可选 Web Key
                        val addr = AmapRegeoHelper.resolveAddress(app, lat, lng)
                            ?: store.regeoApiKey?.let { key ->
                                api.reverseGeocode(lat, lng, store.regeoProvider, key)
                            }
                        if (!addr.isNullOrBlank() && carSwitchGeneration.get() == gen) {
                            _dashboardState.update { it.copy(resolvedAddress = addr) }
                        }
                    }
                }
            }

            // 6. 电池健康与 SIM 流量（非强制刷新复用 5 分钟缓存窗口，避免重复拉取 8 个接口）
            if (shouldFetchSlowMetadata) {
                when (val batRes = api.getBatteryInfo()) {
                    is ApiResult.Success -> if (carSwitchGeneration.get() == gen) {
                        _dashboardState.update { it.copy(batteryInfo = batRes.data) }
                    }
                    else -> Unit
                }
                val iccid = store.iccid
                if (!iccid.isNullOrBlank()) {
                    (api.getSimDetail(iccid) as? ApiResult.Success)?.let { r ->
                        if (carSwitchGeneration.get() == gen) {
                            _dashboardState.update { it.copy(simDetail = r.data) }
                        }
                    }
                }
                if (!carId.isNullOrBlank()) {
                    lastMetadataRefreshCarId = carId
                    lastMetadataRefreshMs = System.currentTimeMillis()
                }
            }

            if (carSwitchGeneration.get() != gen) return@launch

            lastFullRefreshCompletedMs = System.currentTimeMillis()
            val updatedAt = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
            _dashboardState.update {
                it.copy(
                    isRefreshing = false,
                    lastUpdatedText = updatedAt,
                    errorBanner = lastError
                )
            }

            syncWidgetSnapshot(status ?: _dashboardState.value.carStatus, updatedAt)

            val latestChannelMode = store.loadBleSettings().controlChannelMode
            val carSupportsMqtt = (status ?: _dashboardState.value.carStatus)?.supportsCloudMqtt ?: store.currentCarSupportsCloudMqtt()
            if (!carSupportsMqtt || latestChannelMode == ControlChannelMode.BLE_ONLY) {
                mqttManager.disconnect()
            } else if (mqttState.value.state == MqttConnectionState.HTTP_FALLBACK && !status?.imei.isNullOrBlank()) {
                connectMqtt()
            }

            if (_tripsState.value.trips.isEmpty() && !store.frame.isNullOrBlank()) {
                loadTrips()
            }
            } finally {
                if (refreshJob === coroutineContext[Job] && carSwitchGeneration.get() == gen) {
                    _dashboardState.update { it.copy(isRefreshing = false) }
                }
            }
        }
    }

    private fun syncWidgetSnapshot(status: CarStatus?, updatedAt: String) {
        val accentHex = String.format(Locale.US, "#%06X", (store.accentPreset.darkHex and 0xFFFFFF))
        val activeCarId = status?.carId?.takeIf { it.isNotBlank() } ?: _dashboardState.value.activeCar?.carId ?: store.carId
        val customAlias = store.loadCustomCarAlias(activeCarId)
        val snapshot = WidgetSnapshot(
            vehicleName = customAlias
                ?: status?.carName
                ?: _dashboardState.value.activeCar?.displayName
                ?: store.carName
                ?: "我的台铃电动车",
            soc = status?.soc,
            estimateRange = status?.estimateRange,
            online = status?.online ?: false,
            defenceStatus = status?.defenceStatus ?: false,
            updatedAtText = updatedAt,
            isLoggedIn = store.isLoggedIn(),
            accentHex = accentHex
        )
        store.saveWidgetSnapshot(snapshot)
        VehicleWidgetUpdater.updateAll(getApplication())
    }

    // ==================== 控车指令与本地 ControlLog ====================

    fun executeControlTile(tileKey: String, command: VehicleCommand) {
        if (_dashboardState.value.loadingTileKey != null) return
        val controlGen = carSwitchGeneration.get()
        _dashboardState.update { it.copy(loadingTileKey = tileKey, recentlyCompletedTileKey = null) }

        viewModelScope.launch(vmExceptionHandler) {
            try {
                val bleSettings = store.loadBleSettings()
                val channelMode = bleSettings.controlChannelMode
                val carSupportsMqtt = _dashboardState.value.carStatus?.supportsCloudMqtt ?: store.currentCarSupportsCloudMqtt()
                var bleFailureDetail: String? = null

                // 1. 纯蓝牙或自动（蓝牙优先）模式：先尝试通过 BLE GATT 通道直连下发
                if (channelMode != ControlChannelMode.MQTT_ONLY) {
                    if (com.personal.lingdong.service.BleAutoControlService.isBleGattReady()) {
                        val bleRes = com.personal.lingdong.service.BleAutoControlService.sendCommandViaActiveBle(command)
                        if (bleRes?.success == true) {
                            DiagnosticLogger.log(
                                DiagCategory.BLE,
                                "UI control executed channel=BLE mode=${channelMode.key} cmd=${command.commandKey} ok=true"
                            )
                            val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
                            val entry = ControlLogEntry(
                                timestamp = ts,
                                commandLabel = command.label,
                                commandKey = command.commandKey,
                                success = true,
                                feedback = "[BLE] ${bleRes.detail}"
                            )
                            val nextLogs = (listOf(entry) + store.loadControlLogs()).take(50)
                            store.saveControlLogs(nextLogs)
                            _profileState.update { it.copy(controlLogs = nextLogs) }

                            _dashboardState.update {
                                it.copy(loadingTileKey = null, recentlyCompletedTileKey = tileKey)
                            }
                            showToast("「${command.label}」已通过蓝牙执行 [BLE]")

                            delay(1500L)
                            refreshCarStatusOnly(controlGen)
                            delay(500L)
                            if (_dashboardState.value.recentlyCompletedTileKey == tileKey) {
                                _dashboardState.update { it.copy(recentlyCompletedTileKey = null) }
                            }
                            return@launch
                        } else {
                            bleFailureDetail = bleRes?.detail ?: "BLE 写入或鉴权失败"
                        }
                    } else {
                        bleFailureDetail = "蓝牙未连接或未就绪"
                    }

                    // 纯蓝牙模式：绝不回退 MQTT，明确反馈真实 BLE 失败原因
                    if (channelMode == ControlChannelMode.BLE_ONLY) {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "UI control BLE_ONLY failed ($bleFailureDetail) cmd=${command.commandKey} mqttFallback=blocked"
                        )
                        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
                        val entry = ControlLogEntry(
                            timestamp = ts,
                            commandLabel = command.label,
                            commandKey = command.commandKey,
                            success = false,
                            feedback = "[BLE] 失败：$bleFailureDetail（纯蓝牙模式未回退云端）"
                        )
                        val nextLogs = (listOf(entry) + store.loadControlLogs()).take(50)
                        store.saveControlLogs(nextLogs)
                        _profileState.update { it.copy(controlLogs = nextLogs) }
                        _dashboardState.update { it.copy(loadingTileKey = null) }
                        showToast("蓝牙控车失败：$bleFailureDetail [BLE]")
                        return@launch
                    }

                    // 自动模式：仅当当前车辆具备有效云端通道参数时才允许回退 MQTT
                    if (!carSupportsMqtt) {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "UI control BLE failed ($bleFailureDetail), MQTT fallback blocked (car has no mqHost/mqPort/mqUsername) cmd=${command.commandKey}"
                        )
                        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
                        val entry = ControlLogEntry(
                            timestamp = ts,
                            commandLabel = command.label,
                            commandKey = command.commandKey,
                            success = false,
                            feedback = "[BLE] 失败：$bleFailureDetail（当前车辆不支持云端通道）"
                        )
                        val nextLogs = (listOf(entry) + store.loadControlLogs()).take(50)
                        store.saveControlLogs(nextLogs)
                        _profileState.update { it.copy(controlLogs = nextLogs) }
                        _dashboardState.update { it.copy(loadingTileKey = null) }
                        showToast("蓝牙控车失败（$bleFailureDetail），且当前车辆不支持云端通道")
                        return@launch
                    }

                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "UI control BLE failed ($bleFailureDetail), falling back to MQTT cmd=${command.commandKey}"
                    )
                } else if (!carSupportsMqtt) {
                    DiagnosticLogger.log(
                        DiagCategory.MQTT,
                        "UI control MQTT_ONLY blocked: car has no mqHost/mqPort/mqUsername cmd=${command.commandKey}"
                    )
                    _dashboardState.update { it.copy(loadingTileKey = null) }
                    showToast("当前车辆不支持云端通道")
                    return@launch
                }

                // 2. 纯云端模式，或自动模式下 BLE 失败且当前车辆支持云端时，走全局共享 MQTT 通道
                val expectedImei = _dashboardState.value.carStatus?.imeiGps?.takeIf { it.isNotBlank() }
                    ?: _dashboardState.value.carStatus?.imei?.takeIf { it.isNotBlank() }
                    ?: store.imeiGps?.takeIf { it.isNotBlank() }
                    ?: store.imei
                pendingCommandForReceipt = command
                val mqttResultDef = kotlinx.coroutines.CompletableDeferred<Pair<Boolean, String>>()
                mqttManager.sendCommand(command, expectedImei = expectedImei) { success, feedback ->
                    mqttResultDef.complete(success to feedback)
                }
                val (success, feedback) = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    mqttResultDef.await()
                } ?: (false to "指令发送超时，请稍后重试")

                DiagnosticLogger.log(
                    DiagCategory.MQTT,
                    "UI control executed channel=MQTT cmd=${command.commandKey} ok=$success"
                )
                val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
                val entry = ControlLogEntry(
                    timestamp = ts,
                    commandLabel = command.label,
                    commandKey = command.commandKey,
                    success = success,
                    feedback = "[MQTT] $feedback"
                )
                val nextLogs = (listOf(entry) + store.loadControlLogs()).take(50)
                store.saveControlLogs(nextLogs)
                _profileState.update { it.copy(controlLogs = nextLogs) }

                if (!success) {
                    pendingCommandForReceipt = null
                    delay(250L)
                    _dashboardState.update { it.copy(loadingTileKey = null) }
                    showToast("$feedback [MQTT]")
                    delay(1600L)
                    refreshCarStatusOnly(controlGen)
                    return@launch
                }

                delay(320L)
                _dashboardState.update {
                    it.copy(loadingTileKey = null, recentlyCompletedTileKey = tileKey)
                }
                val isMqttOnline = mqttManager.state.value.state == MqttConnectionState.CONNECTED
                showToast(
                    if (isMqttOnline) "「${command.label}」已通过云端发送，等待车辆响应 [MQTT]"
                    else "$feedback [MQTT]"
                )

                delay(1800L)
                val stillWaiting = pendingCommandForReceipt == command && carSwitchGeneration.get() == controlGen
                if (stillWaiting) {
                    val refreshed = refreshCarStatusOnly(controlGen)
                    pendingCommandForReceipt = null
                    if (refreshed != null) {
                        val confirmedMsg = confirmMessageForCommand(command, refreshed)
                        if (confirmedMsg != null) showToast("$confirmedMsg [MQTT]")
                    }
                }
                delay(500L)
                if (_dashboardState.value.recentlyCompletedTileKey == tileKey) {
                    _dashboardState.update { it.copy(recentlyCompletedTileKey = null) }
                }
            } finally {
                if (_dashboardState.value.loadingTileKey == tileKey) {
                    _dashboardState.update { it.copy(loadingTileKey = null) }
                }
            }
        }
    }

    private fun handleMqttStatusPush(topic: String, payload: String) {
        if (!topic.startsWith("S_APP/STATUS/") || payload.isBlank()) return
        val topicImei = topic.removePrefix("S_APP/STATUS/").trim()
        viewModelScope.launch(vmExceptionHandler) {
            runCatching {
                val obj = org.json.JSONObject(payload)
                val data = obj.optJSONObject("data") ?: obj
                val updatedAt = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
                val accError = data.opt("accErrorStatus")?.toString()?.toIntOrNull()?.takeIf { it != 0 }
                val defenceError = data.opt("defenceErrorStatus")?.toString()?.toIntOrNull()?.takeIf { it != 0 }

                var updatedSnapshot: CarStatus? = null
                _dashboardState.update { state ->
                    updatedSnapshot = null
                    val current = state.carStatus ?: return@update state
                    val expectedImei = current.imeiGps?.takeIf { it.isNotBlank() } ?: current.imei
                    if (topicImei.isNotBlank() && expectedImei.isNotBlank() && topicImei != expectedImei) {
                        return@update state
                    }
                    val updated = current.copy(
                        defenceStatus = parseOptBool(data, "defenceStatus") ?: current.defenceStatus,
                        acc = parseOptBool(data, "ACC") ?: parseOptBool(data, "acc") ?: current.acc,
                        online = parseOptBool(data, "online") ?: current.online,
                        soc = data.opt("electricQuantity")?.toString()?.toDoubleOrNull()?.toInt() ?: current.soc,
                        voltage = data.opt("voltage")?.toString()?.toDoubleOrNull() ?: current.voltage
                    )
                    updatedSnapshot = updated
                    state.copy(carStatus = updated, lastUpdatedText = updatedAt)
                }

                val updated = updatedSnapshot ?: return@launch
                syncWidgetSnapshot(updated, updatedAt)

                val pending = pendingCommandForReceipt
                if (pending != null) {
                    val cmdError = when (pending) {
                        VehicleCommand.START, VehicleCommand.STOP -> accError
                        VehicleCommand.LOCK, VehicleCommand.UNLOCK -> defenceError
                        else -> null
                    }
                    if (cmdError != null) {
                        pendingCommandForReceipt = null
                        DiagnosticLogger.log(DiagCategory.ERROR, "MQTT cmd ${pending.commandKey} rejected errCode=$cmdError")
                        showToast("「${pending.label}」未执行（车辆错误码 $cmdError）")
                    } else {
                        val confirmed = confirmMessageForCommand(pending, updated)
                        if (confirmed != null) {
                            pendingCommandForReceipt = null
                            showToast(confirmed)
                        }
                    }
                }
            }
        }
    }

    private fun parseOptBool(obj: org.json.JSONObject, key: String): Boolean? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return when (val v = obj.opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v == "1" || v.equals("true", ignoreCase = true)
            else -> null
        }
    }

    private suspend fun refreshCarStatusOnly(expectedGen: Long = carSwitchGeneration.get()): CarStatus? {
        if (!store.isLoggedIn() || carSwitchGeneration.get() != expectedGen) return null
        val res = api.getCarStatus(phoneMode = android.os.Build.MODEL)
        if (!store.isLoggedIn() || carSwitchGeneration.get() != expectedGen) return null
        return if (res is ApiResult.Success) {
            val updatedAt = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
            _dashboardState.update { it.copy(carStatus = res.data, lastUpdatedText = updatedAt) }
            syncWidgetSnapshot(res.data, updatedAt)
            res.data
        } else {
            null
        }
    }

    private fun confirmMessageForCommand(command: VehicleCommand, status: CarStatus): String? {
        return when (command) {
            VehicleCommand.LOCK -> if (status.defenceStatus == true) "设防成功" else "设防指令已发送，等待车辆响应"
            VehicleCommand.UNLOCK -> if (status.defenceStatus == false) "解锁成功（已撤防）" else "解锁指令已发送，等待车辆响应"
            VehicleCommand.START -> if (status.acc == true) "车辆已启动" else "启动指令已发送，等待车辆响应"
            VehicleCommand.STOP -> if (status.acc == false) "车辆已关闭" else "关闭指令已发送，等待车辆响应"
            VehicleCommand.SEARCH -> "寻车指令已发送"
            VehicleCommand.OPEN_CUSHION -> "开座桶指令已发送"
        }
    }

    fun saveCustomCarAlias(carId: String, alias: String?) {
        if (carId.isBlank()) return
        store.saveCustomCarAlias(carId, alias)
        val allAliases = store.loadAllCustomCarAliases()
        _dashboardState.update { it.copy(customCarAliases = allAliases) }
        _profileState.update { it.copy(cachedVehicles = store.loadCachedVehicles()) }
        syncWidgetSnapshot(_dashboardState.value.carStatus, _dashboardState.value.lastUpdatedText)
        val clean = alias?.trim()?.takeIf { it.isNotBlank() }
        showToast(if (clean != null) "已将车辆备注为「$clean」" else "已恢复车辆默认名称")
    }

    fun selectActiveCar(car: UserCar) {
        val prevCarId = _dashboardState.value.activeCar?.carId ?: store.carId
        val gen = carSwitchGeneration.incrementAndGet()
        pendingCommandForReceipt = null
        refreshJob?.cancel()
        switchCarJob?.cancel()
        tripsJob?.cancel()
        tripDetailJob?.cancel()

        store.saveCarInfo(car)
        val reloadedBle = store.loadBleSettings()
        if (prevCarId != car.carId) {
            lastFullRefreshCompletedMs = 0L
            lastMetadataRefreshCarId = null
            lastMetadataRefreshMs = 0L
            mqttManager.disconnect()
            store.mqHost = null
            store.mqPort = null
            store.mqUsername = null
            store.mqPassword = null
            store.imeiGps = null
            store.iccid = null
            com.personal.lingdong.service.BleAutoControlService.syncWithSettings(app, reloadedBle)
            _dashboardState.update {
                it.copy(
                    activeCar = car,
                    carStatus = null,
                    batteryInfo = null,
                    simDetail = null,
                    resolvedAddress = null,
                    isRefreshing = false
                )
            }
            _profileState.update {
                it.copy(
                    bleSettings = reloadedBle,
                    currentCarSupportsCloudMqtt = false,
                    bikeInfo = null,
                    firmVersion = null,
                    fenceData = null,
                    bleEcuState = null
                )
            }
            _tripsState.value = TripsUiState()
        } else {
            _dashboardState.update { it.copy(activeCar = car, isRefreshing = false) }
            _profileState.update { it.copy(bleSettings = reloadedBle) }
        }
        switchCarJob = viewModelScope.launch(vmExceptionHandler) {
            if (car.carId.isNotBlank()) {
                when (val res = api.changeUsingCar(car.carId)) {
                    is ApiResult.AuthExpired -> {
                        handleSessionExpired(res.message)
                        return@launch
                    }
                    else -> Unit
                }
            }
            if (carSwitchGeneration.get() == gen) {
                refreshDashboard(force = true)
            }
        }
    }

    // ==================== 车辆照片、主题、电池参数、Regeo、BLE 与调试日志 ====================

    fun onVehiclePhotoPicked(uri: Uri) {
        viewModelScope.launch {
            val saved = VehiclePhotoManager.savePickedPhoto(app, uri)
            if (saved != null) {
                _dashboardState.update { it.copy(localVehiclePhoto = saved) }
                _profileState.update { it.copy(hasLocalVehiclePhoto = true) }
                showToast("自定义爱车照片已保存")
            } else {
                showToast("图片读取失败，请重试")
            }
        }
    }

    fun resetVehiclePhoto() {
        VehiclePhotoManager.deleteSavedPhoto(app)
        _dashboardState.update { it.copy(localVehiclePhoto = null) }
        _profileState.update { it.copy(hasLocalVehiclePhoto = false) }
        showToast("已恢复官方车图 / 默认剪影")
    }

    fun setThemeMode(mode: ThemeMode) {
        store.themeMode = mode
        _profileState.update { it.copy(themeMode = mode) }
    }

    fun setAccentPreset(preset: AccentPreset) {
        store.accentPreset = preset
        _profileState.update { it.copy(accentPreset = preset) }
        syncWidgetSnapshot(_dashboardState.value.carStatus, _dashboardState.value.lastUpdatedText)
    }

    fun saveBatterySpec(spec: BatterySpecConfig) {
        store.saveBatterySpec(spec)
        val status = _dashboardState.value.carStatus
        val recalculated = com.personal.lingdong.data.BatteryCalibrationEngine.evaluate(
            voltage = status?.voltage,
            officialSoc = status?.soc,
            isAccOn = status?.acc == true,
            isCharging = status?.charging == true,
            currentTotalMileageKm = _dashboardState.value.displayTotalMileageKm,
            spec = spec,
            samples = store.loadVoltageSocSamples(),
            lastCalibratedSoc = _dashboardState.value.calibrationSummary.calibratedSoc
        )
        _dashboardState.update { it.copy(batterySpec = spec, calibrationSummary = recalculated) }
        _profileState.update { it.copy(batterySpec = spec, calibrationSummary = recalculated) }
        showToast("已保存电池参数：${spec.nominalVoltage}V ${spec.capacityAh}Ah · ${spec.chemistry.label}")
    }

    fun markFullChargeAnchor() {
        val status = _dashboardState.value.carStatus
        val currentV = status?.voltage?.takeIf { it > 10.0 }
        val currentKm = _dashboardState.value.displayTotalMileageKm
        if (currentV == null && currentKm == null) {
            showToast("请先刷新车况获取当前电压后再标记满电")
            return
        }
        val currentSpec = _dashboardState.value.batterySpec
        val updatedSpec = currentSpec.copy(
            fullChargeAnchorV = currentV ?: currentSpec.fullChargeAnchorV,
            fullChargeAnchorMileageKm = currentKm ?: currentSpec.fullChargeAnchorMileageKm,
            anchorSocPercent = 100
        )
        store.saveBatterySpec(updatedSpec)
        val recalculated = com.personal.lingdong.data.BatteryCalibrationEngine.evaluate(
            voltage = currentV,
            officialSoc = 100,
            isAccOn = false,
            isCharging = false,
            currentTotalMileageKm = currentKm,
            spec = updatedSpec,
            samples = store.loadVoltageSocSamples(),
            lastCalibratedSoc = 100
        )
        _dashboardState.update { it.copy(batterySpec = updatedSpec, calibrationSummary = recalculated) }
        _profileState.update { it.copy(batterySpec = updatedSpec, calibrationSummary = recalculated) }
        val vText = currentV?.let { String.format(Locale.CHINA, "%.1fV", it) } ?: "--V"
        val kmText = currentKm?.let { String.format(Locale.CHINA, "%.1f km", it) } ?: "-- km"
        showToast("已记为满电 100%：$vText · $kmText")
    }

    fun alignBatteryToDashboardSoc(socPercent: Int) {
        val safeSoc = socPercent.coerceIn(1, 100)
        val status = _dashboardState.value.carStatus
        val currentV = status?.voltage?.takeIf { it > 10.0 }
        val currentKm = _dashboardState.value.displayTotalMileageKm
        val currentSpec = _dashboardState.value.batterySpec
        val updatedSpec = currentSpec.copy(
            fullChargeAnchorMileageKm = currentKm ?: currentSpec.fullChargeAnchorMileageKm,
            anchorSocPercent = safeSoc,
            fullChargeAnchorV = if (safeSoc == 100 && currentV != null) currentV else currentSpec.fullChargeAnchorV
        )
        store.saveBatterySpec(updatedSpec)
        val recalculated = com.personal.lingdong.data.BatteryCalibrationEngine.evaluate(
            voltage = currentV,
            officialSoc = safeSoc,
            isAccOn = status?.acc == true,
            isCharging = status?.charging == true,
            currentTotalMileageKm = currentKm,
            spec = updatedSpec,
            samples = store.loadVoltageSocSamples(),
            lastCalibratedSoc = safeSoc
        )
        _dashboardState.update { it.copy(batterySpec = updatedSpec, calibrationSummary = recalculated) }
        _profileState.update { it.copy(batterySpec = updatedSpec, calibrationSummary = recalculated) }
        val kmText = currentKm?.let { String.format(Locale.CHINA, "%.1f km", it) } ?: "当前里程"
        showToast("已按仪表 ${safeSoc}% 对齐（基准 $kmText）")
    }

    fun saveManualTotalMileage(mileageKm: Double?) {
        store.manualTotalMileageKm = mileageKm
        val saved = store.manualTotalMileageKm
        _dashboardState.update { it.copy(manualTotalMileageKm = saved) }
        _profileState.update { it.copy(manualTotalMileageKm = saved) }
        showToast(if (saved != null) "已保存手动校准总里程" else "已恢复自动获取总里程")
    }

    fun clearVoltageCalibrationSamples() {
        store.clearVoltageSocSamples()
        val empty = VoltageCalibrationSummary()
        _dashboardState.update { it.copy(calibrationSummary = empty) }
        _profileState.update { it.copy(calibrationSummary = empty, voltageMileageSamples = emptyList()) }
        showToast("已清空本地电压校准样本")
    }

    fun saveRegeoConfig(provider: RegeoProvider, apiKey: String) {
        store.regeoProvider = provider
        store.regeoApiKey = apiKey.trim().ifBlank { null }
        _profileState.update { it.copy(regeoProvider = provider, regeoApiKey = apiKey.trim()) }
        showToast("地图逆地理编码配置已保存")
        refreshDashboard()
    }

    fun saveAmapSdkKey(apiKey: String) {
        val clean = apiKey.trim()
        store.amapSdkKey = clean.ifBlank { null }
        app.applyAmapSdkKey(clean.ifBlank { null })
        _profileState.update { it.copy(amapSdkKey = clean) }
        showToast(
            if (clean.isNotBlank()) "高德地图 Key 已加密保存并应用（如底图未刷新请重进地图）"
            else "已清除自定义高德地图 Key"
        )
        if (clean.isNotBlank()) refreshDashboard()
    }

    fun updateBleSettings(settings: BleSettings) {
        val carSupportsMqtt = _dashboardState.value.carStatus?.supportsCloudMqtt ?: store.currentCarSupportsCloudMqtt()
        val safeMode = if (settings.controlChannelMode == ControlChannelMode.MQTT_ONLY && !carSupportsMqtt) {
            showToast("当前车辆不支持云端通道")
            _profileState.value.bleSettings.controlChannelMode
        } else {
            settings.controlChannelMode
        }
        val normalized = settings.copy(
            autoStartAfterUnlock = settings.autoUnlock && settings.autoStartAfterUnlock,
            controlChannelMode = safeMode
        )
        store.saveBleSettings(normalized)
        _profileState.update {
            it.copy(
                bleSettings = normalized,
                currentCarSupportsCloudMqtt = carSupportsMqtt
            )
        }
        if (safeMode == ControlChannelMode.BLE_ONLY || !carSupportsMqtt) {
            mqttManager.disconnect()
        } else if (mqttState.value.state == MqttConnectionState.HTTP_FALLBACK && !_dashboardState.value.carStatus?.imei.isNullOrBlank()) {
            connectMqtt()
        }
        com.personal.lingdong.service.BleAutoControlService.syncWithSettings(app, normalized)
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE config enabled=${normalized.enabled} channelMode=${normalized.controlChannelMode.key} autoUnlock=${normalized.autoUnlock} autoStart=${normalized.autoStartAfterUnlock} leave=${normalized.leaveAction.key} rssi=${normalized.rssiThresholdDbm}dBm cooldown=${normalized.cooldownSeconds}s proto=${normalized.effectiveProtocol.key} manual=${normalized.manualProtocolOverride?.key ?: "auto"}"
        )
    }

    fun startBleScan() {
        val targetMac = _profileState.value.bleSettings.pairedDeviceMac
            ?: _dashboardState.value.carStatus?.bleMac
        bleManager.startScan(targetMac = targetMac)
    }

    fun readBleEcuState() {
        val activeCarId = _dashboardState.value.activeCar?.carId ?: store.carId.orEmpty()
        val mac = com.personal.lingdong.data.model.normalizeBleMac(
            _profileState.value.bleSettings.pairedDeviceMac
                ?: _dashboardState.value.carStatus?.bleMac
                ?: store.findCachedVehicle(activeCarId)?.bleMac
        )
        if (mac.isNullOrBlank()) {
            _profileState.update { it.copy(ecuFeedback = "未获取到当前车辆蓝牙 MAC，请先配对或刷新车况") }
            return
        }
        if (_profileState.value.isEcuBusy) return
        _profileState.update { it.copy(isEcuBusy = true, ecuFeedback = "正在通过蓝牙读取 ECU 驾驶参数...") }
        viewModelScope.launch {
            val res = EcuBleController.readEcu(app, activeCarId, mac)
            res.onSuccess { state ->
                _profileState.update {
                    it.copy(
                        isEcuBusy = false,
                        bleEcuState = state,
                        ecuFeedback = "已通过蓝牙读取 ECU 参数（通道 ${state.channel.name}）"
                    )
                }
            }.onFailure { err ->
                _profileState.update {
                    it.copy(
                        isEcuBusy = false,
                        ecuFeedback = err.message ?: "读取 ECU 参数失败"
                    )
                }
            }
        }
    }

    fun writeBleEcuState(nextState: EcuState) {
        val activeCarId = _dashboardState.value.activeCar?.carId ?: store.carId.orEmpty()
        val mac = com.personal.lingdong.data.model.normalizeBleMac(
            _profileState.value.bleSettings.pairedDeviceMac
                ?: _dashboardState.value.carStatus?.bleMac
                ?: store.findCachedVehicle(activeCarId)?.bleMac
        )
        if (mac.isNullOrBlank()) {
            _profileState.update { it.copy(ecuFeedback = "未获取到当前车辆蓝牙 MAC") }
            return
        }
        if (_profileState.value.isEcuBusy) return
        _profileState.update { it.copy(isEcuBusy = true, ecuFeedback = "正在写入 ECU 参数到车机...") }
        viewModelScope.launch {
            val res = EcuBleController.writeEcu(app, activeCarId, mac, nextState)
            res.onSuccess {
                _profileState.update {
                    it.copy(
                        isEcuBusy = false,
                        bleEcuState = nextState,
                        ecuFeedback = "ECU 参数已通过蓝牙写入车机"
                    )
                }
                showToast("ECU 参数已写入车机 [BLE]")
            }.onFailure { err ->
                _profileState.update {
                    it.copy(
                        isEcuBusy = false,
                        ecuFeedback = err.message ?: "ECU 参数写入失败"
                    )
                }
            }
        }
    }

    fun stopBleScan() = bleManager.stopScan()

    fun pairBleDevice(device: BleScannedDevice) {
        bleManager.stopScan()
        val normMac = com.personal.lingdong.data.model.normalizeBleMac(device.address) ?: device.address
        val next = _profileState.value.bleSettings.copy(
            enabled = true,
            pairedDeviceName = device.name,
            pairedDeviceMac = normMac,
            bleMacAutoSynced = false
        )
        // 先保存配置并完成一次性 GATT 协议探测，再启动后台常驻服务，避免双客户端同时抢连同一 MAC
        store.saveBleSettings(next)
        _profileState.update { it.copy(bleSettings = next) }
        showToast("已绑定蓝牙设备：${device.name}，正在探测协议...")

        val status = _dashboardState.value.carStatus
        val hint = next.manualProtocolOverride ?: next.detectedProtocol ?: BleProtocolCodec.inferPreliminaryProtocol(
            modelType = status?.modelType ?: store.modelType,
            isThinkRideBLE = status?.isThinkRideBLE,
            linkCode = status?.linkCode,
            hasPasswordInfo = status?.hasPasswordInfo == true
        )
        bleManager.probeDeviceProtocol(mac = normMac, preliminaryHint = hint) { match ->
            store.saveDetectedBleProtocolForCar(
                targetCarId = status?.carId ?: store.carId,
                protocol = match.protocol,
                fromGatt = true
            )
            val refreshed = store.loadBleSettings()
            _profileState.update { it.copy(bleSettings = refreshed) }
            com.personal.lingdong.service.BleAutoControlService.syncWithSettings(app, refreshed)
            showToast("蓝牙协议自动识别完成：${match.protocol.label}")
        }
        if (next.requiresBackgroundGuard) {
            viewModelScope.launch(vmExceptionHandler) {
                delay(3500L)
                com.personal.lingdong.service.BleAutoControlService.syncWithSettings(app, store.loadBleSettings())
            }
        }
    }

    fun setVerboseLogging(enabled: Boolean) {
        store.verboseLoggingEnabled = enabled
        DiagnosticLogger.verboseEnabled = enabled
        _profileState.update { it.copy(verboseLogging = enabled) }
        DiagnosticLogger.log(DiagCategory.INFO, "Verbose diagnostic mode set to $enabled", forceWrite = true)
    }

    private fun showToast(message: String) {
        toastJob?.cancel()
        _dashboardState.update { it.copy(toastMessage = message) }
        _profileState.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(2800L)
            _dashboardState.update { it.copy(toastMessage = null) }
            _profileState.update { it.copy(toastMessage = null) }
        }
    }

    // ==================== MQTT 通道 ====================

    fun connectMqtt(userInitiated: Boolean = false) {
        val status = _dashboardState.value.carStatus
        val channelMode = store.loadBleSettings().controlChannelMode
        if (channelMode == ControlChannelMode.BLE_ONLY) {
            mqttManager.disconnect()
            if (userInitiated) showToast("当前车辆为纯蓝牙模式，未连接云端通道")
            return
        }
        val host = status?.mqHost?.takeIf { it.isNotBlank() } ?: store.mqHost
        val port = status?.mqPort?.takeIf { it > 0 } ?: store.mqPort
        val username = status?.mqUsername?.takeIf { it.isNotBlank() } ?: store.mqUsername
        if (host.isNullOrBlank() || (port ?: 0) <= 0 || username.isNullOrBlank()) {
            mqttManager.disconnect()
            DiagnosticLogger.log(
                DiagCategory.MQTT,
                "connectMqtt skipped: current car lacks mqHost/mqPort/mqUsername (hasHost=${!host.isNullOrBlank()} hasPort=${(port ?: 0) > 0} hasUser=${!username.isNullOrBlank()})"
            )
            if (userInitiated) showToast("当前车辆不支持云端通道")
            return
        }
        mqttManager.connect(
            host = host,
            port = port,
            username = username,
            password = status?.mqPassword ?: store.mqPassword,
            imei = status?.imei?.takeIf { it.isNotBlank() } ?: store.imei,
            imeiGps = status?.imeiGps?.takeIf { it.isNotBlank() } ?: store.imeiGps,
            uid = store.uid,
            modelType = status?.modelType ?: store.modelType,
            userInitiated = userInitiated
        )
    }

    fun disconnectMqtt() = mqttManager.disconnect()

    // ==================== 行程与轨迹 ====================

    fun loadTrips(month: String = _tripsState.value.selectedMonth) {
        val frame = _dashboardState.value.carStatus?.frame?.takeIf { it.isNotBlank() }
            ?: store.frame.orEmpty()
        val uid = store.uid.orEmpty()
        _tripsState.update { it.copy(selectedMonth = month, isLoading = true, errorMessage = null) }

        if (frame.isBlank()) {
            _tripsState.update { it.copy(isLoading = false, errorMessage = "尚未获取车架号，请先在「车况」页刷新一次") }
            return
        }

        tripsJob?.cancel()
        tripsJob = viewModelScope.launch(vmExceptionHandler) {
            try {
                when (val res = api.getDeviceTravel(uid = uid, queryMonth = month, frame = frame)) {
                    is ApiResult.Success -> {
                        val totalKm = res.data.totalMileageKm ?: res.data.trips.sumOf { it.mileageKm }
                        val totalSec = res.data.totalTimeSeconds ?: res.data.trips.sumOf { it.durationSeconds }
                        val derivedRecord = MonthLatestRecord(
                            month = month,
                            totalMileageKm = totalKm,
                            tripCount = res.data.trips.size,
                            totalTimeSeconds = totalSec
                        )
                        store.saveOfflineTripSummary(
                            OfflineTripCache(
                                month = month,
                                totalMileageKm = totalKm,
                                tripCount = res.data.trips.size,
                                totalTimeSeconds = totalSec
                            )
                        )
                        _tripsState.update {
                            it.copy(
                                isLoading = false,
                                monthRecord = derivedRecord,
                                pageTotalMileageKm = res.data.totalMileageKm,
                                pageTotalTimeSeconds = res.data.totalTimeSeconds,
                                trips = res.data.trips,
                                errorMessage = null
                            )
                        }
                    }
                    is ApiResult.AuthExpired -> {
                        _tripsState.update { it.copy(isLoading = false) }
                        handleSessionExpired(res.message)
                    }
                    is ApiResult.Error -> _tripsState.update {
                        it.copy(isLoading = false, errorMessage = res.message)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLogger.log(DiagCategory.ERROR, "loadTrips crash guard: ${e.javaClass.simpleName}")
                _tripsState.update { it.copy(isLoading = false, errorMessage = "行程加载异常，请点击重试") }
            }
        }
    }

    fun shiftTripMonth(delta: Int) {
        val sdf = SimpleDateFormat("yyyy-MM", Locale.CHINA)
        val cal = Calendar.getInstance()
        runCatching { sdf.parse(_tripsState.value.selectedMonth) }.getOrNull()?.let { cal.time = it }
        cal.add(Calendar.MONTH, delta)
        loadTrips(sdf.format(cal.time))
    }

    fun openTripDetail(trip: TravelSummary) {
        _tripsState.update {
            it.copy(selectedTrip = trip, isDetailLoading = true, trackPoints = emptyList(), detailError = null)
        }
        if (trip.deviceTravelId.isBlank()) {
            _tripsState.update { it.copy(isDetailLoading = false, trackPoints = emptyList()) }
            return
        }
        tripDetailJob?.cancel()
        tripDetailJob = viewModelScope.launch(vmExceptionHandler) {
            try {
                when (val res = api.getDeviceTravelDetail(trip.deviceTravelId)) {
                    is ApiResult.Success -> _tripsState.update {
                        it.copy(isDetailLoading = false, trackPoints = res.data, detailError = null)
                    }
                    is ApiResult.AuthExpired -> {
                        _tripsState.update { it.copy(isDetailLoading = false, selectedTrip = null) }
                        handleSessionExpired(res.message)
                    }
                    is ApiResult.Error -> _tripsState.update {
                        it.copy(isDetailLoading = false, detailError = res.message)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLogger.log(DiagCategory.ERROR, "openTripDetail crash guard: ${e.javaClass.simpleName}")
                _tripsState.update { it.copy(isDetailLoading = false, detailError = "轨迹明细加载异常，请重试") }
            }
        }
    }

    fun dismissTripDetail() {
        tripDetailJob?.cancel()
        tripDetailJob = null
        _tripsState.update { it.copy(selectedTrip = null, trackPoints = emptyList(), detailError = null, isDetailLoading = false) }
    }

    // ==================== 电子围栏与退出 ====================

    fun refreshFenceData() {
        val carId = _dashboardState.value.carStatus?.carId?.takeIf { it.isNotBlank() } ?: store.carId
        if (carId.isNullOrBlank()) {
            _profileState.update { it.copy(fenceFeedback = "尚未获取车辆 ID，请先在车况页刷新") }
            return
        }
        _profileState.update { it.copy(isLoadingFence = true, fenceFeedback = null) }
        viewModelScope.launch {
            when (val res = api.getFenceData(carId)) {
                is ApiResult.Success -> _profileState.update {
                    it.copy(isLoadingFence = false, fenceData = res.data, fenceFeedback = "已同步云端围栏配置")
                }
                is ApiResult.AuthExpired -> {
                    _profileState.update { it.copy(isLoadingFence = false) }
                    handleSessionExpired(res.message)
                }
                is ApiResult.Error -> _profileState.update {
                    it.copy(isLoadingFence = false, fenceFeedback = res.message)
                }
            }
        }
    }

    fun saveFenceData(
        enabled: Boolean,
        lat: Double,
        lng: Double,
        radius: Int,
        timeFr: String,
        timeTo: String
    ) {
        val current = _profileState.value.fenceData
        val status = _dashboardState.value.carStatus
        val minR = current?.fenceRadiusMin ?: 100
        val maxR = current?.fenceRadiusMax ?: 5000
        val safeRadius = radius.coerceIn(minR, maxR)

        val updated = FenceData(
            carId = current?.carId ?: status?.carId ?: store.carId.orEmpty(),
            imei = current?.imei ?: status?.imei ?: store.imei.orEmpty(),
            lat = lat,
            lng = lng,
            fenceRadius = safeRadius,
            fenceRadiusMin = minR,
            fenceRadiusMax = maxR,
            fenceSwitch = enabled,
            fenceTimeFr = timeFr.ifBlank { "00:00" },
            fenceTimeTo = timeTo.ifBlank { "23:59" }
        )
        _profileState.update { it.copy(isSavingFence = true, fenceFeedback = null) }
        viewModelScope.launch {
            when (val res = api.updateFenceData(updated)) {
                is ApiResult.Success -> _profileState.update {
                    it.copy(isSavingFence = false, fenceData = updated, fenceFeedback = res.data)
                }
                is ApiResult.AuthExpired -> {
                    _profileState.update { it.copy(isSavingFence = false) }
                    handleSessionExpired(res.message)
                }
                is ApiResult.Error -> _profileState.update {
                    it.copy(isSavingFence = false, fenceFeedback = res.message)
                }
            }
        }
    }

    fun switchCarByDelta(delta: Int) {
        val cars = _dashboardState.value.cars
        if (cars.size < 2) return
        val curId = _dashboardState.value.activeCar?.carId
        val curIdx = cars.indexOfFirst { it.carId == curId }.coerceAtLeast(0)
        val nextIdx = (curIdx + delta + cars.size) % cars.size
        selectActiveCar(cars[nextIdx])
    }

    fun pinShortcut(
        carId: String,
        carName: String,
        command: VehicleCommand,
        channel: ShortcutChannel
    ) {
        val profile = store.findCachedVehicle(carId)
        val alias = store.loadCustomCarAlias(carId)
        val isCustom = carName.startsWith(CUSTOM_SHORTCUT_LABEL_PREFIX)
        val customLabel = if (isCustom) {
            carName.removePrefix(CUSTOM_SHORTCUT_LABEL_PREFIX).trim()
        } else {
            ShortcutHelper.buildDefaultLabel(command, alias ?: profile?.shortSuffix, carName)
        }
        val (_, feedback) = ShortcutHelper.pinVehicleShortcut(
            context = app,
            carId = carId,
            carName = alias ?: profile?.carName ?: carName,
            command = command,
            channel = channel,
            customLabel = customLabel,
            badgeText = alias?.take(2) ?: profile?.iconBadge
        )
        showToast(feedback)
    }

    companion object {
        const val CUSTOM_SHORTCUT_LABEL_PREFIX = "@custom:"
        private const val FULL_REFRESH_DEDUPE_MS = 40_000L
        private const val METADATA_CACHE_WINDOW_MS = 300_000L
    }

    fun logout() {
        carSwitchGeneration.incrementAndGet()
        pendingCommandForReceipt = null
        lastFullRefreshCompletedMs = 0L
        lastMetadataRefreshCarId = null
        lastMetadataRefreshMs = 0L
        pollingJob?.cancel()
        refreshJob?.cancel()
        switchCarJob?.cancel()
        tripsJob?.cancel()
        tripDetailJob?.cancel()
        countdownJob?.cancel()
        bleManager.stopScan()
        bleManager.closeProbeGatt()
        com.personal.lingdong.service.BleAutoControlService.stop(app)
        mqttManager.disconnect()
        DiagnosticLogger.clearLogs()
        store.clearAll()
        VehiclePhotoManager.deleteSavedPhoto(app)
        VehicleWidgetUpdater.updateAll(getApplication())
        _loginState.value = LoginUiState(isLoggedIn = false, macCode = store.getOrCreateMacCode())
        _dashboardState.value = DashboardUiState()
        _tripsState.value = TripsUiState()
        _profileState.value = ProfileUiState()
    }

    private fun startAutoPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch(vmExceptionHandler) {
            while (isActive) {
                delay(45_000L)
                if (isAppInForeground && store.isLoggedIn()) refreshDashboard()
            }
        }
    }

    private fun handleSessionExpired(message: String) {
        pollingJob?.cancel()
        refreshJob?.cancel()
        switchCarJob?.cancel()
        tripsJob?.cancel()
        tripDetailJob?.cancel()
        bleManager.stopScan()
        bleManager.closeProbeGatt()
        com.personal.lingdong.service.BleAutoControlService.stop(app)
        mqttManager.disconnect()
        store.authorizationToken = null
        VehicleWidgetUpdater.updateAll(getApplication())
        _dashboardState.value = DashboardUiState()
        _tripsState.value = TripsUiState()
        _loginState.update {
            it.copy(isLoggedIn = false, phase = LoginPhase.Error(message), errorBanner = message)
        }
    }

    override fun onCleared() {
        super.onCleared()
        pollingJob?.cancel()
        refreshJob?.cancel()
        switchCarJob?.cancel()
        tripsJob?.cancel()
        tripDetailJob?.cancel()
        countdownJob?.cancel()
        bleManager.stopScan()
        bleManager.closeProbeGatt()
        // 全局单例 MQTT 由 LingDongApp 持有，页面销毁/重建时不 force close 长连接，仅解绑 UI 回调
        mqttManager.setListeners(onStatusMessage = { _, _ -> }, onFeedback = {})
    }
}

private fun currentMonthString(): String {
    return SimpleDateFormat("yyyy-MM", Locale.CHINA).format(Date())
}
