package com.personal.lingdong.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.MainActivity
import com.personal.lingdong.R
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.ble.BleProtocolCodec
import com.personal.lingdong.data.ble.BleUuids
import com.personal.lingdong.data.ble.Fee5Event
import com.personal.lingdong.data.ble.Fee5ProtocolEngine
import com.personal.lingdong.data.ble.Fee5ProtocolKeys
import com.personal.lingdong.data.model.ApiResult
import com.personal.lingdong.data.model.BleLeaveAction
import com.personal.lingdong.data.model.BleSettings
import com.personal.lingdong.data.model.CarStatus
import com.personal.lingdong.data.model.ControlChannelMode
import com.personal.lingdong.data.model.ControlLogEntry
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.model.normalizeBleMac
import com.personal.lingdong.data.mqtt.MqttConnectionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 按需启动的 BLE 近场无感控车前台服务：
 * - 仅在用户主动开启「靠近自动解锁」或「离开/断连处理」且已配对车辆蓝牙时启动；关闭即立即停止，不平时耗电。
 * - 息屏/锁屏稳定性策略：
 *   1. 扫描必传明确 ScanFilter(setDeviceAddress)，符合 Android 息屏硬件过滤要求；
 *   2. 同步建立 connectGatt(autoConnect = true, TRANSPORT_LE) 后台重连通道，在 onServicesDiscovered 自动识别 78/85/QGJ 协议并完成 QGJ-V2/V1 CCCD 订阅与登录鉴权；
 *   3. 靠近控车优先通过 BLE GATT 实际 writeCharacteristic 下发，仅 BLE 不可用或写入失败时才回退全局共享 MQTT；
 *   4. 监听 ACTION_SCREEN_ON / ACTION_USER_PRESENT 唤醒事件做 6 秒快速补扫（LOW_LATENCY -> LOW_POWER）。
 * - 多重防误触防抖：RSSI 阈值 + 连续 2 次命中 + 断连冷却去重 + carStatus 状态校验。
 */
class BleAutoControlService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gattOpMutex = Mutex()
    private var scanCallback: ScanCallback? = null
    private var watchdogJob: Job? = null
    private var burstRescanJob: Job? = null
    private var gattReconnectJob: Job? = null
    private var fastRssiCheckJob: Job? = null
    private var activeMonitoredMac: String? = null

    @Volatile
    private var activeGatt: BluetoothGatt? = null

    @Volatile
    private var cachedBleSettings: BleSettings? = null

    @Volatile
    private var lastWakeupBurstMs: Long = 0L

    private fun currentBleSettings(): BleSettings =
        cachedBleSettings ?: (application as LingDongApp).credentialStore.loadBleSettings().also {
            cachedBleSettings = it
        }

    @Volatile
    private var qgjVariant: BleProtocolCodec.QgjVariant? = null

    @Volatile
    private var qgjTxChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var qgjRxChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var isQgjNotificationEnabled = false

    @Volatile
    private var isQgjAuthenticated = false

    @Volatile
    private var pendingDescriptorWrite: CompletableDeferred<Int>? = null

    @Volatile
    private var pendingCharWrite: CompletableDeferred<Int>? = null

    private data class PendingQgjAck(
        val variant: BleProtocolCodec.QgjVariant,
        val expectedCmdId: Int,
        val deferred: CompletableDeferred<BleProtocolCodec.QgjFrame?> = CompletableDeferred()
    )

    @Volatile
    private var pendingQgjAck: PendingQgjAck? = null

    // 78 帧 / 85 帧（FEE5 -> FEB5 写 / FEB6 通知）会话状态
    @Volatile
    private var fee5Engine: Fee5ProtocolEngine? = null

    @Volatile
    private var fee5TxChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var fee5RxChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var fee5Token: String? = null

    @Volatile
    private var isFee5NotificationEnabled = false

    @Volatile
    private var isFee5Authenticated = false

    @Volatile
    private var pendingFee5Token: CompletableDeferred<String>? = null

    @Volatile
    private var pendingFee5Auth: CompletableDeferred<Boolean>? = null

    private data class PendingFee5Ack(
        val expectedCommand: VehicleCommand,
        val deferred: CompletableDeferred<Boolean> = CompletableDeferred()
    )

    @Volatile
    private var pendingFee5Ack: PendingFee5Ack? = null

    @Volatile
    private var isGattConnected = false

    @Volatile
    private var gattConnectStartMs = 0L

    @Volatile
    private var targetHitCount = 0

    @Volatile
    private var consecutiveHits = 0

    @Volatile
    private var lastConsecutiveHitMs = 0L

    @Volatile
    private var lastKnownLat: Double? = null

    @Volatile
    private var lastKnownLng: Double? = null

    @Volatile
    private var lastKnownPosMs: Long = 0L

    @Volatile
    private var isNearSessionActive = false

    @Volatile
    private var lastNearSignalMs = 0L

    @Volatile
    private var disconnectedSinceMs = 0L

    @Volatile
    private var lastAutoTriggerMs = 0L

    @Volatile
    private var isExecutingAutoAction = false

    @Volatile
    private var leaveHandledForCurrentDisconnect = false

    private var receiverRegistered = false

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE wakeup event=$action -> burst rescan")
                    triggerWakeupBurstRescan()
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON) {
                        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE bluetooth adapter ON -> restarting monitor")
                        val settings = (application as LingDongApp).credentialStore.loadBleSettings()
                        cachedBleSettings = settings
                        if (settings.requiresBackgroundGuard && hasRequiredPermissions()) {
                            startProximityMonitor(settings, forceRestart = true)
                        }
                    } else if (state == BluetoothAdapter.STATE_OFF) {
                        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE bluetooth adapter OFF")
                        closeActiveGatt()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureNotificationChannels()
        registerSystemEvents()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as LingDongApp
        val settings = app.credentialStore.loadBleSettings()
        cachedBleSettings = settings
        if (!settings.requiresBackgroundGuard || !hasRequiredPermissions()) {
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE service stopped: guardRequired=${settings.requiresBackgroundGuard} permOk=${hasRequiredPermissions()}"
            )
            stopSelf()
            return START_NOT_STICKY
        }

        val guardNotification = buildGuardNotification(settings)
        val fgStarted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID_GUARD,
                    guardNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIF_ID_GUARD, guardNotification)
            }
        }.onFailure { e ->
            DiagnosticLogger.log(
                DiagCategory.ERROR,
                "source=AUTO_BLE startForeground failed: ${e.javaClass.simpleName}"
            )
        }.isSuccess
        if (!fgStarted) {
            stopSelf()
            return START_NOT_STICKY
        }

        startProximityMonitor(settings, forceRestart = false)
        return START_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        unregisterSystemEvents()
        stopProximityMonitor()
        scope.cancel()
        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE service destroyed")
        super.onDestroy()
    }

    private fun registerSystemEvents() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(systemEventReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(systemEventReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    private fun unregisterSystemEvents() {
        if (!receiverRegistered) return
        receiverRegistered = false
        runCatching { unregisterReceiver(systemEventReceiver) }
    }

    @SuppressLint("MissingPermission")
    private fun startProximityMonitor(settings: BleSettings, forceRestart: Boolean) {
        val pairedMac = normalizeBleMac(settings.pairedDeviceMac)
        if (pairedMac.isNullOrBlank()) {
            DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE monitor aborted: invalid or empty paired MAC")
            stopSelf()
            return
        }

        // 若正在监控同一辆车的 MAC（扫描中或 GATT 已连/看门狗存活）且非强制重启，仅热更新配置与通知，绝不强断当前 GATT 会话
        val alreadyMonitoringSameMac = activeMonitoredMac.equals(pairedMac, ignoreCase = true) &&
            (scanCallback != null || isGattConnected || activeGatt != null || watchdogJob?.isActive == true)
        if (!forceRestart && alreadyMonitoringSameMac) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID_GUARD, buildGuardNotification(settings))
            if (activeGatt == null) {
                connectBackgroundGatt(pairedMac)
            }
            if (!isGattConnected && scanCallback == null) {
                startFilteredScan(pairedMac, ScanSettings.SCAN_MODE_LOW_POWER, "LOW_POWER")
            }
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE config hot-reloaded near=$isNearSessionActive gattConnected=$isGattConnected rssiThreshold=${settings.rssiThresholdDbm}dBm leaveAction=${settings.leaveAction.key}"
            )
            return
        }

        stopProximityMonitor()

        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE monitor skipped: bluetooth adapter off")
            return
        }

        // 启动时默认视为已断开超过冷却期，确保首次走近可正常触发
        val now = System.currentTimeMillis()
        disconnectedSinceMs = now - (settings.cooldownSeconds * 1000L)
        isNearSessionActive = false
        consecutiveHits = 0
        lastConsecutiveHitMs = 0L
        targetHitCount = 0
        lastNearSignalMs = 0L
        leaveHandledForCurrentDisconnect = true
        activeMonitoredMac = pairedMac

        startFilteredScan(pairedMac, ScanSettings.SCAN_MODE_LOW_POWER, "LOW_POWER")
        connectBackgroundGatt(pairedMac)

        _liveProximity.value = LiveBleProximityState(
            isMonitoring = true,
            isNearVehicle = false,
            lastRssiDbm = null
        )
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE monitor started autoSynced=${settings.bleMacAutoSynced} scanFilter=MAC_EXACT autoConnectGatt=true rssiThreshold=${settings.rssiThresholdDbm}dBm cooldownSec=${settings.cooldownSeconds} autoUnlock=${settings.autoUnlock} autoStart=${settings.autoStartAfterUnlock} leaveAction=${settings.leaveAction.key}"
        )

        // 离开 / 真正断连检测 + GATT 活跃 RSSI 轮询看门狗（使用内存缓存配置，避免高频解密 EncryptedSharedPreferences）
        watchdogJob = scope.launch {
            var rssiTickCounter = 0
            while (isActive) {
                delay(5000L)
                val currentSettings = currentBleSettings()
                if (!currentSettings.requiresBackgroundGuard) {
                    stopSelf()
                    break
                }
                if (isGattConnected) {
                    rssiTickCounter++
                    // 靠近阶段或已有命中计数时每 5 秒读一次 RSSI，非靠近空闲期每 15 秒读一次
                    if (isNearSessionActive || consecutiveHits > 0 || rssiTickCounter % 3 == 0) {
                        runCatching { activeGatt?.readRemoteRssi() }
                    }
                }
                val t = System.currentTimeMillis()
                val awayMs = if (lastNearSignalMs > 0L) t - lastNearSignalMs else Long.MAX_VALUE
                val leaveThresholdMs = currentSettings.leaveDelaySeconds.coerceAtLeast(5) * 1000L

                if (isNearSessionActive && awayMs >= leaveThresholdMs) {
                    isNearSessionActive = false
                    consecutiveHits = 0
                    lastConsecutiveHitMs = 0L
                    disconnectedSinceMs = t
                    _liveProximity.value = _liveProximity.value.copy(
                        isMonitoring = true,
                        isNearVehicle = false,
                        lastRssiDbm = null,
                        isGattConnected = isGattConnected,
                        isQgjAuthenticated = isQgjAuthenticated || isFee5Authenticated
                    )
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE leave detected awaySec=${awayMs / 1000L} gattConnected=$isGattConnected leaveAction=${currentSettings.leaveAction.key}"
                    )
                    if (!leaveHandledForCurrentDisconnect && currentSettings.leaveAction != BleLeaveAction.OFF) {
                        leaveHandledForCurrentDisconnect = true
                        triggerLeaveAction(currentSettings)
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startFilteredScan(pairedMac: String, scanMode: Int, modeLabel: String) {
        if (!hasRequiredPermissions()) return
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return

        scanCallback?.let { oldCb ->
            runCatching { scanner.stopScan(oldCb) }
            scanCallback = null
        }

        // 明确指定 setDeviceAddress 的 ScanFilter，确保 Android 息屏/锁屏状态下仍由蓝牙芯片硬件过滤唤醒
        val filters = listOf(ScanFilter.Builder().setDeviceAddress(pairedMac).build())
        val scanSettings = ScanSettings.Builder()
            .setScanMode(scanMode)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                val res = result ?: return
                val addr = normalizeBleMac(res.device?.address) ?: return
                if (!addr.equals(pairedMac, ignoreCase = true)) return
                targetHitCount++
                if (targetHitCount == 1) {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE targetMacHit=true firstRssi=${res.rssi}dBm mode=$modeLabel"
                    )
                }
                handleTargetSignal(res.rssi, source = "SCAN")
            }

            override fun onScanFailed(errorCode: Int) {
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE scanFailed errorCode=$errorCode mode=$modeLabel targetHitCount=$targetHitCount"
                )
            }
        }

        scanCallback = cb
        runCatching {
            scanner.startScan(filters, scanSettings, cb)
        }.onFailure { e ->
            DiagnosticLogger.log(
                DiagCategory.ERROR,
                "source=AUTO_BLE startScan error=${e.javaClass.simpleName} mode=$modeLabel"
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopFilteredScanOnly() {
        val cb = scanCallback ?: return
        scanCallback = null
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    @SuppressLint("MissingPermission")
    private fun triggerWakeupBurstRescan() {
        val pairedMac = activeMonitoredMac ?: return
        if (!hasRequiredPermissions()) return
        if (isGattConnected) {
            runCatching { activeGatt?.readRemoteRssi() }
            return
        } else if (activeGatt == null) {
            connectBackgroundGatt(pairedMac)
        }
        // 20 秒冷却去重，防止 SCREEN_ON + USER_PRESENT 双广播撞 Android 5 次/30 秒扫描限流
        val now = System.currentTimeMillis()
        if (now - lastWakeupBurstMs < 20_000L) return
        lastWakeupBurstMs = now
        burstRescanJob?.cancel()
        burstRescanJob = scope.launch {
            if (!isGattConnected) {
                startFilteredScan(pairedMac, ScanSettings.SCAN_MODE_LOW_LATENCY, "WAKEUP_BURST")
                delay(WAKEUP_BURST_MS)
                if (isActive && !isGattConnected && activeMonitoredMac.equals(pairedMac, ignoreCase = true)) {
                    startFilteredScan(pairedMac, ScanSettings.SCAN_MODE_LOW_POWER, "LOW_POWER")
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectBackgroundGatt(pairedMac: String) {
        if (!hasRequiredPermissions()) return
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter?.takeIf { it.isEnabled } ?: return
        val device = runCatching { adapter.getRemoteDevice(pairedMac) }.getOrNull() ?: return

        closeActiveGatt()
        gattConnectStartMs = System.currentTimeMillis()
        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE gatt autoConnect=true initiated targetMacHit=true")

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                val elapsedMs = if (gattConnectStartMs > 0L) System.currentTimeMillis() - gattConnectStartMs else 0L
                val statusName = BleProtocolCodec.gattStatusName(status)
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE gattStateChange status=$status($statusName) newState=$newState connectMs=$elapsedMs"
                )
                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    isGattConnected = true
                    // GATT 已连接时暂停 LE 扫描（改用低频 readRemoteRssi），显著降低后台功耗
                    stopFilteredScanOnly()
                    updateLiveGattState()
                    runCatching { gatt.discoverServices() }
                    runCatching { gatt.readRemoteRssi() }
                } else {
                    resetQgjSessionState()
                    isGattConnected = false
                    updateLiveGattState()
                    if (activeMonitoredMac.equals(pairedMac, ignoreCase = true)) {
                        startFilteredScan(pairedMac, ScanSettings.SCAN_MODE_LOW_POWER, "LOW_POWER")
                    }
                    if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                        // GATT_ERROR 133 等异常必须 close 释放客户端资源，再延迟重建 autoConnect 通道
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            runCatching { gatt.close() }
                            if (activeGatt === gatt) activeGatt = null
                            scheduleGattReconnect(pairedMac)
                        }
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val elapsedMs = if (gattConnectStartMs > 0L) System.currentTimeMillis() - gattConnectStartMs else 0L
                val services = gatt.services.orEmpty()
                val app = application as LingDongApp
                val store = app.credentialStore
                val currentSettings = currentBleSettings()
                val hint = currentSettings.manualProtocolOverride
                    ?: currentSettings.detectedProtocol
                    ?: BleProtocolCodec.inferPreliminaryProtocol(
                        modelType = store.modelType,
                        isThinkRideBLE = null,
                        linkCode = null,
                        hasPasswordInfo = false
                    )
                val match = BleProtocolCodec.detectProtocolFromGattServices(services, hint)
                val allPrefixes = services.joinToString(",") { BleProtocolCodec.shortUuidPrefix(it.uuid) }
                val hasCts1805 = services.any { BleProtocolCodec.shortUuidPrefix(it.uuid).equals("00001805", ignoreCase = true) }
                val fullGattDump = services.joinToString("; ") { svc ->
                    val svcPrefix = BleProtocolCodec.shortUuidPrefix(svc.uuid)
                    val chars = svc.characteristics.orEmpty().joinToString(",") { ch ->
                        val p = ch.properties
                        val flags = buildString {
                            if ((p and BluetoothGattCharacteristic.PROPERTY_READ) != 0) append('R')
                            if ((p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) append('W')
                            if ((p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) append('w')
                            if ((p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) append('N')
                            if ((p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) append('I')
                        }.ifEmpty { "-" }
                        "${BleProtocolCodec.shortUuidPrefix(ch.uuid)}:$flags"
                    }
                    "$svcPrefix($chars)"
                }
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE gattServicesDiscovered status=$status(${BleProtocolCodec.gattStatusName(status)}) serviceCount=${services.size} matchedProtocol=${match?.protocol?.key ?: "unknown"} variant=${match?.variantLabel ?: "none"} servicePrefix=${match?.serviceUuidPrefix ?: "none"} hasCts1805=$hasCts1805 seenPrefixes=[$allPrefixes] connectMs=$elapsedMs"
                )
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE gattServicesFull [$fullGattDump]"
                )
                if (status != BluetoothGatt.GATT_SUCCESS) return

                if (match != null) {
                    store.saveDetectedBleProtocolForCar(
                        targetCarId = store.carId,
                        protocol = match.protocol,
                        fromGatt = true
                    )
                    cachedBleSettings = store.loadBleSettings()
                }

                // 定位 QGJ-V2 (feb0 -> feb1/feb2) 或 QGJ-V1 (ffe1 -> fee2/fee3) 特征值，开启 CCCD 并完成鉴权握手
                val svcV2 = gatt.getService(BleUuids.SERVICE_QGJ_V2)
                val v2Tx = svcV2?.getCharacteristic(BleUuids.CHAR_QGJ_V2_TX)
                val v2Rx = svcV2?.getCharacteristic(BleUuids.CHAR_QGJ_V2_RX)

                val svcV1 = gatt.getService(BleUuids.SERVICE_QGJ_V1)
                val v1Tx = svcV1?.getCharacteristic(BleUuids.CHAR_QGJ_V1_TX)
                val v1Rx = svcV1?.getCharacteristic(BleUuids.CHAR_QGJ_V1_RX)

                when {
                    v2Tx != null && v2Rx != null -> {
                        qgjVariant = BleProtocolCodec.QgjVariant.V2
                        qgjTxChar = v2Tx
                        qgjRxChar = v2Rx
                        isQgjNotificationEnabled = false
                        isQgjAuthenticated = false
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE qgj chars located variant=QGJ-V2 txPrefix=${BleProtocolCodec.shortUuidPrefix(v2Tx.uuid)} rxPrefix=${BleProtocolCodec.shortUuidPrefix(v2Rx.uuid)}"
                        )
                        scope.launch { setupQgjSession(gatt) }
                    }
                    v1Tx != null && v1Rx != null -> {
                        qgjVariant = BleProtocolCodec.QgjVariant.V1
                        qgjTxChar = v1Tx
                        qgjRxChar = v1Rx
                        isQgjNotificationEnabled = false
                        isQgjAuthenticated = false
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE qgj chars located variant=QGJ-V1 txPrefix=${BleProtocolCodec.shortUuidPrefix(v1Tx.uuid)} rxPrefix=${BleProtocolCodec.shortUuidPrefix(v1Rx.uuid)}"
                        )
                        scope.launch { setupQgjSession(gatt) }
                    }
                    else -> {
                        resetQgjSessionState()
                        // 尝试定位 78 帧 / 85 帧主通道 (fee5 -> feb5/feb6)
                        val svcFee5 = gatt.getService(BleUuids.SERVICE_FEE5)
                        val feb5Tx = svcFee5?.getCharacteristic(BleUuids.CHAR_FEB5)
                        val feb6Rx = svcFee5?.getCharacteristic(BleUuids.CHAR_FEB6)
                        if (feb5Tx != null && feb6Rx != null) {
                            val resolvedProto = if (match?.protocol == com.personal.lingdong.data.model.BleProtocolType.FRAME_78) {
                                com.personal.lingdong.data.model.BleProtocolType.FRAME_78
                            } else {
                                com.personal.lingdong.data.model.BleProtocolType.FRAME_85
                            }
                            val aesKey = Fee5ProtocolKeys.resolveKey(resolvedProto, store.modelType)
                            if (aesKey != null) {
                                fee5Engine = Fee5ProtocolEngine(resolvedProto, aesKey)
                                fee5TxChar = feb5Tx
                                fee5RxChar = feb6Rx
                                fee5Token = null
                                isFee5NotificationEnabled = false
                                isFee5Authenticated = false
                                DiagnosticLogger.log(
                                    DiagCategory.BLE,
                                    "source=AUTO_BLE fee5 chars located protocol=${resolvedProto.key} txPrefix=${BleProtocolCodec.shortUuidPrefix(feb5Tx.uuid)} rxPrefix=${BleProtocolCodec.shortUuidPrefix(feb6Rx.uuid)}"
                                )
                                scope.launch { setupFee5Session(gatt) }
                            } else {
                                DiagnosticLogger.log(
                                    DiagCategory.BLE,
                                    "source=AUTO_BLE fee5 protocol=${resolvedProto.key} detected but AES protocol key not configured (modelType=${store.modelType})"
                                )
                            }
                        }
                    }
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE onDescriptorWrite charPrefix=${BleProtocolCodec.shortUuidPrefix(descriptor.characteristic?.uuid)} status=$status(${BleProtocolCodec.gattStatusName(status)})"
                )
                pendingDescriptorWrite?.complete(status)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE onCharacteristicWrite charPrefix=${BleProtocolCodec.shortUuidPrefix(characteristic.uuid)} status=$status(${BleProtocolCodec.gattStatusName(status)})"
                )
                pendingCharWrite?.complete(status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleCharacteristicNotify(characteristic, value)
            }

            @Suppress("DEPRECATION")
            @Deprecated("Deprecated in Android 13")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    val value = characteristic.value ?: ByteArray(0)
                    handleCharacteristicNotify(characteristic, value)
                }
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleTargetSignal(rssi, source = "GATT_RSSI")
                }
            }
        }

        activeGatt = runCatching {
            device.connectGatt(this, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.onFailure { e ->
            DiagnosticLogger.log(DiagCategory.ERROR, "source=AUTO_BLE connectGatt error=${e.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun scheduleGattReconnect(pairedMac: String) {
        gattReconnectJob?.cancel()
        gattReconnectJob = scope.launch {
            delay(5000L)
            if (isActive && activeMonitoredMac.equals(pairedMac, ignoreCase = true) && activeGatt == null) {
                connectBackgroundGatt(pairedMac)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeActiveGatt() {
        gattReconnectJob?.cancel()
        gattReconnectJob = null
        resetQgjSessionState()
        isGattConnected = false
        updateLiveGattState()
        val g = activeGatt ?: return
        activeGatt = null
        runCatching { g.disconnect() }
        runCatching { g.close() }
    }

    private fun resetQgjSessionState() {
        qgjVariant = null
        qgjTxChar = null
        qgjRxChar = null
        isQgjNotificationEnabled = false
        isQgjAuthenticated = false
        // 必须 complete(失败哨兵) 而非 cancel()，防止 CancellationException 穿透 withTimeoutOrNull 取消外层控车协程导致 UI 永久锁死
        pendingDescriptorWrite?.complete(-1)
        pendingDescriptorWrite = null
        pendingCharWrite?.complete(-1)
        pendingCharWrite = null
        pendingQgjAck?.deferred?.complete(null)
        pendingQgjAck = null

        fee5Engine = null
        fee5TxChar = null
        fee5RxChar = null
        fee5Token = null
        isFee5NotificationEnabled = false
        isFee5Authenticated = false
        pendingFee5Token?.complete("")
        pendingFee5Token = null
        pendingFee5Auth?.complete(false)
        pendingFee5Auth = null
        pendingFee5Ack?.deferred?.complete(false)
        pendingFee5Ack = null
    }

    private fun updateLiveGattState() {
        _liveProximity.value = _liveProximity.value.copy(
            isGattConnected = isGattConnected,
            isQgjAuthenticated = isQgjAuthenticated || isFee5Authenticated
        )
    }

    private fun handleCharacteristicNotify(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        val charPrefix = BleProtocolCodec.shortUuidPrefix(characteristic.uuid)

        // 若当前为 78 / 85 帧（FEE5/FEB6）通道，交由 Fee5ProtocolEngine 解密解析（绝不打印明文）
        val activeFee5 = fee5Engine
        if (activeFee5 != null && characteristic.uuid == BleUuids.CHAR_FEB6) {
            val event = runCatching { activeFee5.parseIncoming(value) }.getOrDefault(Fee5Event.Unknown(value.size))
            when (event) {
                is Fee5Event.Token -> {
                    fee5Token = event.token
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE fee5 notify charPrefix=$charPrefix bytes=${value.size} event=Token"
                    )
                    pendingFee5Token?.complete(event.token)
                }
                is Fee5Event.AuthSuccess -> {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE fee5 notify charPrefix=$charPrefix bytes=${value.size} event=AuthSuccess"
                    )
                    pendingFee5Auth?.complete(true)
                }
                is Fee5Event.AuthFailed -> {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE fee5 notify charPrefix=$charPrefix bytes=${value.size} event=AuthFailed"
                    )
                    pendingFee5Auth?.complete(false)
                }
                is Fee5Event.Ack -> {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE fee5 notify charPrefix=$charPrefix bytes=${value.size} event=Ack cmd=${event.command.commandKey} ok=${event.success}"
                    )
                    val p = pendingFee5Ack
                    if (p != null && p.expectedCommand == event.command) {
                        p.deferred.complete(event.success)
                    }
                }
                is Fee5Event.Unknown -> {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE fee5 notify charPrefix=$charPrefix bytes=${value.size} event=Unknown"
                    )
                }
            }
            return
        }

        val parsed = BleProtocolCodec.parseQgjFrame(value)
        val ackByte = BleProtocolCodec.formatQgjAckByte(parsed?.payload)
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE onCharacteristicChanged charPrefix=$charPrefix notifyBytes=${value.size} parsedCmd=${parsed?.commandId ?: -1} payloadBytes=${parsed?.payload?.size ?: 0} ackByte=$ackByte errCode=${parsed?.errorCode ?: 0}"
        )
        val pending = pendingQgjAck
        if (pending != null && parsed != null && parsed.matches(pending.variant, pending.expectedCmdId)) {
            pending.deferred.complete(parsed)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun setupQgjSession(gatt: BluetoothGatt) {
        gattOpMutex.withLock {
            if (!isGattConnected || activeGatt !== gatt) return
            val variant = qgjVariant ?: return
            val txChar = qgjTxChar ?: return
            val rxChar = qgjRxChar ?: return
            if (!enableQgjNotificationsLocked(gatt, rxChar)) return
            authenticateQgjLocked(gatt, variant, txChar)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableQgjNotificationsLocked(
        gatt: BluetoothGatt,
        rxChar: BluetoothGattCharacteristic
    ): Boolean {
        if (isQgjNotificationEnabled) return true
        val charPrefix = BleProtocolCodec.shortUuidPrefix(rxChar.uuid)
        val localNotifyOk = runCatching { gatt.setCharacteristicNotification(rxChar, true) }.getOrDefault(false)
        val cccd = rxChar.getDescriptor(BleUuids.CCCD)
        if (!localNotifyOk || cccd == null) {
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE cccdEnable failed charPrefix=$charPrefix localNotifyOk=$localNotifyOk cccdFound=${cccd != null}"
            )
            return false
        }

        val useIndicate = (rxChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        val cccdValue = if (useIndicate) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        val modeLabel = if (useIndicate) "INDICATE" else "NOTIFY"

        val deferred = CompletableDeferred<Int>()
        pendingDescriptorWrite = deferred
        val writeInitiated = writeDescriptorCompat(gatt, cccd, cccdValue)
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE cccdEnable charPrefix=$charPrefix mode=$modeLabel writeReqOk=$writeInitiated"
        )
        if (!writeInitiated) {
            pendingDescriptorWrite = null
            return false
        }
        val status = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { deferred.await() }
        if (pendingDescriptorWrite === deferred) pendingDescriptorWrite = null
        val ok = status == BluetoothGatt.GATT_SUCCESS
        isQgjNotificationEnabled = ok
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE cccdEnable result charPrefix=$charPrefix mode=$modeLabel status=${status ?: -1} ok=$ok"
        )
        return ok
    }

    @SuppressLint("MissingPermission")
    private suspend fun authenticateQgjLocked(
        gatt: BluetoothGatt,
        variant: BleProtocolCodec.QgjVariant,
        txChar: BluetoothGattCharacteristic
    ): Boolean {
        if (isQgjAuthenticated) return true
        val store = (application as LingDongApp).credentialStore
        val requireUid = variant == BleProtocolCodec.QgjVariant.V2
        val candidates = store.resolveQgjAuthCandidates(requireUid = requireUid)
        if (candidates.isEmpty()) {
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE qgj auth skipped variant=$variant candidates=0 hasMain=${!store.blePasswordMain.isNullOrBlank()} childCount=${store.blePasswordChildren.size} loginUidSet=${!store.uid.isNullOrBlank()} carUidSet=${!store.carUserId.isNullOrBlank()}"
            )
            return false
        }

        val expectedCmdId = if (variant == BleProtocolCodec.QgjVariant.V2) {
            BleProtocolCodec.QGJ_CMD_V2_LOGIN
        } else {
            BleProtocolCodec.QGJ_CMD_V1_LOGIN
        }

        // 按实际编码后的帧字节去重，避免重复向车机写入完全相同的鉴权报文
        val builtAttempts = mutableListOf<Pair<com.personal.lingdong.data.SecureCredentialStore.QgjAuthCandidate, ByteArray>>()
        val seenFrames = mutableSetOf<String>()
        for (cand in candidates) {
            val frame = BleProtocolCodec.buildQgjLoginFrame(variant, cand.password, cand.uid, cand.encoding) ?: continue
            val frameKey = frame.joinToString(",") { (it.toInt() and 0xFF).toString() }
            if (seenFrames.add(frameKey)) {
                builtAttempts.add(cand to frame)
            }
        }
        if (builtAttempts.isEmpty()) {
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE qgj auth skipped variant=$variant buildableAttempts=0"
            )
            return false
        }

        for ((idx, pair) in builtAttempts.withIndex()) {
            val (cand, loginFrame) = pair
            val (writeOk, ackFrame) = writeAndAwaitQgjFrameLocked(
                gatt = gatt,
                variant = variant,
                txChar = txChar,
                frame = loginFrame,
                expectedCmdId = expectedCmdId,
                cmdTag = "qgj_auth_${cand.strategyKey}"
            )
            val ackByte = BleProtocolCodec.formatQgjAckByte(ackFrame?.payload)
            val ackStatusOk = writeOk &&
                ackFrame != null &&
                ackFrame.errorCode == null &&
                BleProtocolCodec.isQgjStatusOk(ackFrame.payload)
            // QGJ-V2 错误鉴权可能在回包后 1~8ms 内触发 status=19 主动踢断，等待 300ms 确认连接保持存活
            val stayedConnected = if (ackStatusOk) {
                delay(300L)
                isGattConnected && activeGatt === gatt
            } else {
                isGattConnected && activeGatt === gatt
            }
            val authOk = ackStatusOk && stayedConnected
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE qgj auth result variant=$variant attempt=${idx + 1}/${builtAttempts.size} strategy=${cand.strategyKey} pwSrc=${cand.pwSource} pwLen=${cand.password.length} uidSrc=${cand.uidSource} uidLen=${cand.uid.length} payloadLen=${loginFrame.size - 6} writeOk=$writeOk ackReceived=${ackFrame != null} ackPayloadBytes=${ackFrame?.payload?.size ?: 0} ackByte=$ackByte errCode=${ackFrame?.errorCode ?: 0} stayedConnected=$stayedConnected authOk=$authOk"
            )
            if (authOk) {
                store.saveQgjAuthStrategyForCar(store.carId, cand.strategyKey)
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE qgj auth strategy cached strategy=${cand.strategyKey}"
                )
                isQgjAuthenticated = true
                updateLiveGattState()
                return true
            }
            // 若写入失败、未收到回包或已被车机踢断，说明链路断开，不再继续重试其它候选
            if (!writeOk || ackFrame == null || !stayedConnected) {
                break
            }
        }

        isQgjAuthenticated = false
        updateLiveGattState()
        return false
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeAndAwaitQgjFrameLocked(
        gatt: BluetoothGatt,
        variant: BleProtocolCodec.QgjVariant,
        txChar: BluetoothGattCharacteristic,
        frame: ByteArray,
        expectedCmdId: Int,
        cmdTag: String
    ): Pair<Boolean, BleProtocolCodec.QgjFrame?> {
        val charPrefix = BleProtocolCodec.shortUuidPrefix(txChar.uuid)
        val writeDeferred = CompletableDeferred<Int>()
        val ackHolder = PendingQgjAck(variant = variant, expectedCmdId = expectedCmdId)
        pendingCharWrite = writeDeferred
        pendingQgjAck = ackHolder

        val writeType = if ((txChar.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val writeInitiated = writeCharacteristicCompat(gatt, txChar, frame, writeType)
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE writeCharacteristic charPrefix=$charPrefix cmd=$cmdTag len=${frame.size} writeReqOk=$writeInitiated"
        )
        if (!writeInitiated) {
            if (pendingCharWrite === writeDeferred) pendingCharWrite = null
            if (pendingQgjAck === ackHolder) pendingQgjAck = null
            return false to null
        }

        val writeStatus = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { writeDeferred.await() }
        if (pendingCharWrite === writeDeferred) pendingCharWrite = null
        val writeOk = writeStatus == BluetoothGatt.GATT_SUCCESS
        if (!writeOk) {
            if (pendingQgjAck === ackHolder) pendingQgjAck = null
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE writeCharacteristic failed charPrefix=$charPrefix cmd=$cmdTag writeStatus=${writeStatus ?: -1}"
            )
            return false to null
        }

        val ackFrame = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { ackHolder.deferred.await() }
        if (pendingQgjAck === ackHolder) pendingQgjAck = null
        return true to ackFrame
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int
    ): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = value
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
        }.getOrDefault(false)
    }

    fun isBleCommandReady(): Boolean {
        val qgjReady = isGattConnected && activeGatt != null && qgjVariant != null && qgjTxChar != null && qgjRxChar != null
        val fee5Ready = isGattConnected && activeGatt != null && fee5Engine != null && fee5TxChar != null && fee5RxChar != null
        return qgjReady || fee5Ready
    }

    @SuppressLint("MissingPermission")
    private suspend fun setupFee5Session(gatt: BluetoothGatt) {
        gattOpMutex.withLock {
            if (!isGattConnected || activeGatt !== gatt) return
            val engine = fee5Engine ?: return
            val txChar = fee5TxChar ?: return
            val rxChar = fee5RxChar ?: return
            if (!enableFee5NotificationsLocked(gatt, rxChar)) return
            authenticateFee5Locked(gatt, engine, txChar)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableFee5NotificationsLocked(
        gatt: BluetoothGatt,
        rxChar: BluetoothGattCharacteristic
    ): Boolean {
        if (isFee5NotificationEnabled) return true
        val charPrefix = BleProtocolCodec.shortUuidPrefix(rxChar.uuid)
        val localOk = runCatching { gatt.setCharacteristicNotification(rxChar, true) }.getOrDefault(false)
        val cccd = rxChar.getDescriptor(BleUuids.CCCD)
        if (!localOk || cccd == null) return false

        val useIndicate = (rxChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        val cccdVal = if (useIndicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val deferred = CompletableDeferred<Int>()
        pendingDescriptorWrite = deferred
        if (!writeDescriptorCompat(gatt, cccd, cccdVal)) {
            pendingDescriptorWrite = null
            return false
        }
        val status = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { deferred.await() }
        if (pendingDescriptorWrite === deferred) pendingDescriptorWrite = null
        val ok = status == BluetoothGatt.GATT_SUCCESS
        isFee5NotificationEnabled = ok
        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE fee5 cccdEnable charPrefix=$charPrefix status=${status ?: -1} ok=$ok")
        return ok
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeFee5BytesLocked(
        gatt: BluetoothGatt,
        txChar: BluetoothGattCharacteristic,
        payload: ByteArray,
        cmdTag: String
    ): Boolean {
        val writeDeferred = CompletableDeferred<Int>()
        pendingCharWrite = writeDeferred
        val writeType = if ((txChar.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val reqOk = writeCharacteristicCompat(gatt, txChar, payload, writeType)
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE fee5 write charPrefix=${BleProtocolCodec.shortUuidPrefix(txChar.uuid)} cmd=$cmdTag len=${payload.size} writeReqOk=$reqOk"
        )
        if (!reqOk) {
            if (pendingCharWrite === writeDeferred) pendingCharWrite = null
            return false
        }
        val status = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { writeDeferred.await() }
        if (pendingCharWrite === writeDeferred) pendingCharWrite = null
        return status == BluetoothGatt.GATT_SUCCESS
    }

    @SuppressLint("MissingPermission")
    private suspend fun authenticateFee5Locked(
        gatt: BluetoothGatt,
        engine: Fee5ProtocolEngine,
        txChar: BluetoothGattCharacteristic
    ): Boolean {
        if (isFee5Authenticated && !fee5Token.isNullOrBlank()) return true

        // 1. 请求车端随机 Token
        val tokenDef = CompletableDeferred<String>()
        pendingFee5Token = tokenDef
        val reqOk = writeFee5BytesLocked(gatt, txChar, engine.buildTokenRequest(), "fee5_token_req")
        if (!reqOk) {
            if (pendingFee5Token === tokenDef) pendingFee5Token = null
            return false
        }
        val token = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { tokenDef.await() }
        if (pendingFee5Token === tokenDef) pendingFee5Token = null
        if (token.isNullOrBlank()) {
            DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE fee5 token timeout protocol=${engine.protocol.key}")
            return false
        }
        fee5Token = token

        // 2. 78 帧无需登录，拿到 Token 即就绪；85 帧发送 AES 登录帧
        if (!engine.requiresLogin) {
            isFee5Authenticated = true
            updateLiveGattState()
            DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE fee5 auth ok protocol=frame_78 (no login required)")
            return true
        }

        val store = (application as LingDongApp).credentialStore
        val password = store.resolveQgjBlePassword().orEmpty()
        val uid = store.uid?.takeIf { it.isNotBlank() } ?: store.carUserId.orEmpty()
        val loginFrame = runCatching { engine.buildLogin(token, password, uid) }.getOrNull()
        if (loginFrame == null) {
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE fee5 login skipped protocol=frame_85 pwPresent=${password.isNotBlank()} uidPresent=${uid.isNotBlank()}"
            )
            return false
        }
        val authDef = CompletableDeferred<Boolean>()
        pendingFee5Auth = authDef
        val loginWriteOk = writeFee5BytesLocked(gatt, txChar, loginFrame, "fee5_login")
        if (!loginWriteOk) {
            if (pendingFee5Auth === authDef) pendingFee5Auth = null
            return false
        }
        val authOk = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { authDef.await() } == true
        if (pendingFee5Auth === authDef) pendingFee5Auth = null
        isFee5Authenticated = authOk
        updateLiveGattState()
        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE fee5 auth result protocol=frame_85 authOk=$authOk")
        return authOk
    }

    /**
     * 通过已连接的 BLE GATT 通道直接下发 QGJ-V2/V1 或 78/85 帧控车指令。
     */
    @SuppressLint("MissingPermission")
    suspend fun sendBleCommand(command: VehicleCommand): BleCommandResult {
        return gattOpMutex.withLock {
            val gatt = activeGatt
            val activeFee5 = fee5Engine
            val fTx = fee5TxChar
            val fRx = fee5RxChar
            if (isGattConnected && gatt != null && activeFee5 != null && fTx != null && fRx != null) {
                if (!enableFee5NotificationsLocked(gatt, fRx)) {
                    return@withLock BleCommandResult(false, "BLE", "BLE 通知订阅失败")
                }
                if (!authenticateFee5Locked(gatt, activeFee5, fTx)) {
                    return@withLock BleCommandResult(false, "BLE", "78/85 帧 BLE 鉴权失败")
                }
                val token = fee5Token ?: return@withLock BleCommandResult(false, "BLE", "缺少 BLE Token")
                val cmdFrame = activeFee5.buildCommand(command, token)
                val ackHolder = PendingFee5Ack(command)
                pendingFee5Ack = ackHolder
                val wOk = writeFee5BytesLocked(gatt, fTx, cmdFrame, "fee5_${command.commandKey}")
                if (!wOk) {
                    if (pendingFee5Ack === ackHolder) pendingFee5Ack = null
                    return@withLock BleCommandResult(false, "BLE", "BLE 特征写入失败")
                }
                val ackOk = withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { ackHolder.deferred.await() }
                if (pendingFee5Ack === ackHolder) pendingFee5Ack = null
                val finalOk = ackOk == true
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE bleCommandResult channel=BLE protocol=${activeFee5.protocol.key} cmd=${command.commandKey} writeOk=$wOk ackOk=$ackOk success=$finalOk"
                )
                return@withLock BleCommandResult(
                    success = finalOk,
                    channelLabel = "BLE",
                    detail = if (finalOk) "「${command.label}」已通过蓝牙近场执行" else "BLE 控车回执失败或超时"
                )
            }

            val variant = qgjVariant
            val txChar = qgjTxChar
            val rxChar = qgjRxChar
            if (!isGattConnected || gatt == null || variant == null || txChar == null || rxChar == null) {
                return@withLock BleCommandResult(
                    success = false,
                    channelLabel = "BLE",
                    detail = "BLE GATT 未就绪"
                )
            }
            if (!enableQgjNotificationsLocked(gatt, rxChar)) {
                return@withLock BleCommandResult(
                    success = false,
                    channelLabel = "BLE",
                    detail = "BLE 通知订阅失败"
                )
            }
            if (!authenticateQgjLocked(gatt, variant, txChar)) {
                return@withLock BleCommandResult(
                    success = false,
                    channelLabel = "BLE",
                    detail = "BLE 鉴权握手失败"
                )
            }

            val controlFrame = BleProtocolCodec.buildQgjControlFrame(variant, command)
            val expectedCmdId = if (variant == BleProtocolCodec.QgjVariant.V2) {
                BleProtocolCodec.QGJ_CMD_V2_SET_STATUS
            } else {
                BleProtocolCodec.QGJ_CMD_V1_SET_STATUS
            }

            var (writeOk, ackFrame) = writeAndAwaitQgjFrameLocked(
                gatt = gatt,
                variant = variant,
                txChar = txChar,
                frame = controlFrame,
                expectedCmdId = expectedCmdId,
                cmdTag = command.commandKey
            )

            // 若车机返回鉴权失效错误码 (-3)，重新鉴权并重试一次
            if (writeOk && ackFrame?.errorCode == -3) {
                isQgjAuthenticated = false
                updateLiveGattState()
                DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE qgj session expired (-3), re-authenticating")
                if (authenticateQgjLocked(gatt, variant, txChar)) {
                    val retry = writeAndAwaitQgjFrameLocked(
                        gatt = gatt,
                        variant = variant,
                        txChar = txChar,
                        frame = controlFrame,
                        expectedCmdId = expectedCmdId,
                        cmdTag = "${command.commandKey}_retry"
                    )
                    writeOk = retry.first
                    ackFrame = retry.second
                }
            }

            val ackByte = BleProtocolCodec.formatQgjAckByte(ackFrame?.payload)
            val ackStatusOk = ackFrame?.let { it.errorCode == null && BleProtocolCodec.isQgjStatusOk(it.payload) }
            val ctrlStayed = if (variant == BleProtocolCodec.QgjVariant.V2 && ackStatusOk == true && ackFrame?.payload?.firstOrNull() == 0x01.toByte()) {
                delay(300L)
                isGattConnected
            } else {
                true
            }
            // QGJ-V2 必须收到车机回执且状态通过（含 0x01 保活校验）；QGJ-V1 为 no-reply 命令，写入成功即视为下发
            val finalOk = if (variant == BleProtocolCodec.QgjVariant.V2) {
                writeOk && (ackStatusOk == true) && ctrlStayed
            } else {
                writeOk && (ackStatusOk ?: true)
            }
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "source=AUTO_BLE bleCommandResult channel=BLE variant=$variant cmd=${command.commandKey} writeOk=$writeOk ackReceived=${ackFrame != null} ackPayloadBytes=${ackFrame?.payload?.size ?: 0} ackByte=$ackByte stayed=$ctrlStayed errCode=${ackFrame?.errorCode ?: 0} success=$finalOk"
            )
            BleCommandResult(
                success = finalOk,
                channelLabel = "BLE",
                detail = if (finalOk) "「${command.label}」已通过蓝牙近场执行" else "BLE 写入或车机回执失败"
            )
        }
    }

    /**
     * 复用全局唯一 MQTT 长连接发送云端兜底指令：
     * - 若未连接则自动建连并等待 CONNECTED（最多 6 秒）；
     * - 绝不在发送后 force close 全局客户端，而是等待 S_APP/STATUS 回执（最长 5 秒）后保持长连接。
     */
    private suspend fun sendCommandsViaGlobalMqtt(
        status: CarStatus?,
        commands: List<VehicleCommand>
    ): Boolean {
        if (commands.isEmpty()) return false
        val app = application as LingDongApp
        val store = app.credentialStore
        val mqtt = app.mqttManager

        val channelMode = store.loadBleSettings().controlChannelMode
        if (channelMode == ControlChannelMode.BLE_ONLY) {
            DiagnosticLogger.log(DiagCategory.MQTT, "source=AUTO_BLE globalMqtt aborted: controlChannelMode=ble_only")
            return false
        }

        val mqHost = status?.mqHost?.takeIf { it.isNotBlank() } ?: store.mqHost
        val mqPort = status?.mqPort?.takeIf { it > 0 } ?: store.mqPort
        val mqUsername = status?.mqUsername?.takeIf { it.isNotBlank() } ?: store.mqUsername
        if (mqHost.isNullOrBlank() || (mqPort ?: 0) <= 0 || mqUsername.isNullOrBlank()) {
            DiagnosticLogger.log(
                DiagCategory.MQTT,
                "source=AUTO_BLE globalMqtt aborted: current car lacks mqHost/mqPort/mqUsername (hasHost=${!mqHost.isNullOrBlank()} hasPort=${(mqPort ?: 0) > 0} hasUser=${!mqUsername.isNullOrBlank()})"
            )
            mqtt.disconnect()
            return false
        }

        val imei = status?.imei?.takeIf { it.isNotBlank() } ?: store.imei
        val imeiGps = status?.imeiGps?.takeIf { it.isNotBlank() } ?: store.imeiGps
        if (imeiGps.isNullOrBlank() && imei.isNullOrBlank()) {
            DiagnosticLogger.log(DiagCategory.MQTT, "source=AUTO_BLE globalMqtt fallback skipped: empty imei/imeiGps")
            return false
        }

        if (mqtt.state.value.state != MqttConnectionState.CONNECTED) {
            mqtt.connect(
                host = mqHost,
                port = mqPort,
                username = mqUsername,
                password = status?.mqPassword ?: store.mqPassword,
                imei = imei,
                imeiGps = imeiGps,
                uid = store.uid,
                modelType = status?.modelType ?: store.modelType
            )
            val connected = withTimeoutOrNull(MQTT_CONNECT_WAIT_MS) {
                while (mqtt.state.value.state != MqttConnectionState.CONNECTED) {
                    delay(150L)
                }
                true
            } ?: false
            if (!connected) {
                DiagnosticLogger.log(DiagCategory.MQTT, "source=AUTO_BLE globalMqtt connect wait timed out")
                return false
            }
        }

        val beforeSnap = mqtt.lastStatusSnapshot.value
        val beforeStatusMs = beforeSnap.arrivalMs
        var sentCount = 0
        for ((index, cmd) in commands.withIndex()) {
            val sendDeferred = CompletableDeferred<Boolean>()
            mqtt.sendCommand(cmd) { ok, _ -> sendDeferred.complete(ok) }
            val ok = withTimeoutOrNull(3000L) { sendDeferred.await() } ?: false
            if (ok) sentCount++
            if (index < commands.lastIndex) {
                delay(600L)
            }
        }

        if (sentCount > 0) {
            val requiresStateConfirm = commands.any {
                it == VehicleCommand.STOP ||
                    it == VehicleCommand.LOCK ||
                    it == VehicleCommand.UNLOCK ||
                    it == VehicleCommand.START
            }
            // 等待 S_APP/STATUS 回执并校验目标状态真正生效（如 stop+lock 必须确认 afterAcc==false && afterDef==true）
            val stateConfirmed = if (requiresStateConfirm) {
                withTimeoutOrNull(MQTT_RECEIPT_WAIT_MS) {
                    mqtt.lastStatusSnapshot.first {
                        it.arrivalMs > beforeStatusMs && matchesExpectedMqttState(commands, it)
                    }
                    true
                } ?: false
            } else {
                withTimeoutOrNull(MQTT_RECEIPT_WAIT_MS) {
                    mqtt.lastStatusArrivalMs.first { it > beforeStatusMs }
                    true
                } ?: false
            }
            val afterSnap = mqtt.lastStatusSnapshot.value
            val receiptArrived = afterSnap.arrivalMs > beforeStatusMs
            DiagnosticLogger.log(
                DiagCategory.MQTT,
                "source=AUTO_BLE globalMqtt fallback sent=$sentCount/${commands.size} receiptArrived=$receiptArrived stateConfirmed=$stateConfirmed beforeAcc=${beforeSnap.acc} afterAcc=${afterSnap.acc} beforeDef=${beforeSnap.defenceStatus} afterDef=${afterSnap.defenceStatus} accChanged=${beforeSnap.acc != afterSnap.acc} defChanged=${beforeSnap.defenceStatus != afterSnap.defenceStatus} keepAlive=true"
            )
            return if (requiresStateConfirm) stateConfirmed else true
        }
        return false
    }

    private fun freshMqttSnapshot(nowMs: Long): com.personal.lingdong.data.mqtt.MqttStatusSnapshot? {
        val snap = (application as LingDongApp).mqttManager.lastStatusSnapshot.value
        return snap.takeIf { it.arrivalMs > 0L && nowMs - it.arrivalMs <= MQTT_SNAPSHOT_MAX_AGE_MS }
    }

    private fun recordAndCheckMovement(
        lat: Double?,
        lng: Double?,
        speed: Double?,
        nowMs: Long
    ): Boolean {
        val speedMoving = speed != null && speed > MOVING_SPEED_THRESHOLD
        var posMoving = false
        if (lat != null && lng != null && lat != 0.0 && lng != 0.0) {
            val prevLat = lastKnownLat
            val prevLng = lastKnownLng
            val prevMs = lastKnownPosMs
            if (prevLat != null && prevLng != null && prevMs > 0L && nowMs - prevMs in 1L..MOVING_POS_WINDOW_MS) {
                val movedMeters = haversineMeters(prevLat, prevLng, lat, lng)
                if (movedMeters > STATIONARY_MAX_DRIFT_METERS) {
                    posMoving = true
                }
            }
            lastKnownLat = lat
            lastKnownLng = lng
            lastKnownPosMs = nowMs
        }
        return speedMoving || posMoving
    }

    private fun handleTargetSignal(rssi: Int, source: String) {
        val currentSettings = currentBleSettings()
        if (!currentSettings.requiresBackgroundGuard) {
            stopSelf()
            return
        }

        val hitNow = System.currentTimeMillis()
        // 迟滞离开阈值：比靠近阈值低 12dBm（不低于 -90dBm），防止走远后仍收到微弱广播包导致永远不触发离开
        val leaveRssiDbm = (currentSettings.rssiThresholdDbm - LEAVE_RSSI_HYSTERESIS_DBM).coerceAtLeast(-90)
        if (rssi >= leaveRssiDbm) {
            lastNearSignalMs = hitNow
        }

        if (rssi >= currentSettings.rssiThresholdDbm) {
            // 连续命中必须在时间窗内完成，防止边界偶发毛刺跨分钟累积误触发
            if (lastConsecutiveHitMs > 0L && hitNow - lastConsecutiveHitMs > CONSECUTIVE_HIT_WINDOW_MS) {
                consecutiveHits = 0
            }
            lastConsecutiveHitMs = hitNow
            consecutiveHits++
            if (consecutiveHits in 1 until REQUIRED_CONSECUTIVE_HITS && source == "GATT_RSSI" && isGattConnected) {
                // GATT RSSI 命中靠近阈值后 1.5s 内快速复核，单飞防叠加强制节流
                if (fastRssiCheckJob?.isActive != true) {
                    fastRssiCheckJob = scope.launch {
                        delay(1500L)
                        if (isGattConnected && !isNearSessionActive) {
                            runCatching { activeGatt?.readRemoteRssi() }
                        }
                    }
                }
            }
            if (consecutiveHits >= REQUIRED_CONSECUTIVE_HITS) {
                val wasDisconnectedLongEnough = !isNearSessionActive &&
                    (hitNow - disconnectedSinceMs >= currentSettings.cooldownSeconds * 1000L) &&
                    (hitNow - lastAutoTriggerMs >= currentSettings.cooldownSeconds * 1000L)

                isNearSessionActive = true
                leaveHandledForCurrentDisconnect = false
                _liveProximity.value = _liveProximity.value.copy(
                    isMonitoring = true,
                    isNearVehicle = true,
                    lastRssiDbm = rssi,
                    isGattConnected = isGattConnected,
                    isQgjAuthenticated = isQgjAuthenticated || isFee5Authenticated
                )

                if (currentSettings.autoUnlock && wasDisconnectedLongEnough && !isExecutingAutoAction) {
                    lastAutoTriggerMs = hitNow
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE approach triggered via=$source rssi=${rssi}dBm threshold=${currentSettings.rssiThresholdDbm}dBm hits=$consecutiveHits"
                    )
                    triggerAutoApproachControl(currentSettings, rssi)
                }
            }
        } else {
            consecutiveHits = 0
            lastConsecutiveHitMs = 0L
            if (isNearSessionActive) {
                _liveProximity.value = _liveProximity.value.copy(lastRssiDbm = rssi)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopProximityMonitor() {
        watchdogJob?.cancel()
        watchdogJob = null
        burstRescanJob?.cancel()
        burstRescanJob = null
        fastRssiCheckJob?.cancel()
        fastRssiCheckJob = null
        consecutiveHits = 0
        lastConsecutiveHitMs = 0L
        closeActiveGatt()
        activeMonitoredMac = null
        _liveProximity.value = LiveBleProximityState(
            isMonitoring = false,
            isNearVehicle = false,
            lastRssiDbm = null
        )
        val cb = scanCallback ?: return
        scanCallback = null
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    private fun triggerAutoApproachControl(settings: BleSettings, rssi: Int) {
        isExecutingAutoAction = true
        scope.launch {
            try {
                val app = application as LingDongApp
                val store = app.credentialStore
                val api = app.apiClient

                // 1. 状态校验：纯蓝牙模式下不阻塞等云端 HTTP；其他模式限制 2.5 秒超时，超时/失败时回退读取最近有效 MQTT 状态
                val status = if (settings.controlChannelMode == ControlChannelMode.BLE_ONLY) {
                    null
                } else {
                    val statusRes = withTimeoutOrNull(2500L) { api.getCarStatus(phoneMode = Build.MODEL) }
                    (statusRes as? ApiResult.Success)?.data
                }
                val nowMs = System.currentTimeMillis()
                val mqttSnap = freshMqttSnapshot(nowMs)
                val isCurrentlyArmed = status?.defenceStatus ?: mqttSnap?.defenceStatus
                val isCurrentlyAccOn = status?.acc ?: mqttSnap?.acc
                val resolvedSpeed = status?.speed ?: mqttSnap?.speed
                val isMoving = recordAndCheckMovement(status?.lat, status?.lng, resolvedSpeed, nowMs)
                val statusSource = when {
                    status != null -> "carStatus"
                    mqttSnap != null && (mqttSnap.acc != null || mqttSnap.defenceStatus != null) -> "mqttCache"
                    else -> "none"
                }

                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE approach check rssi=${rssi}dBm threshold=${settings.rssiThresholdDbm}dBm defenceStatus=$isCurrentlyArmed acc=$isCurrentlyAccOn statusSource=$statusSource moving=$isMoving protocol=${settings.effectiveProtocol.key}"
                )

                // 骑行/开机防呆：已知 acc=true 或车辆正在移动，直接拦截靠近自动解锁/启动（防止路上重复发指令响“滴滴滴滴”）
                if (isCurrentlyAccOn == true || isMoving) {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE approach skipped: riding/power-on guard (acc=$isCurrentlyAccOn moving=$isMoving)"
                    )
                    return@launch
                }

                // carStatus 超时/返回 null 且最近 MQTT 状态也无法确认时，非纯蓝牙模式禁止盲发控车指令
                if (settings.controlChannelMode != ControlChannelMode.BLE_ONLY &&
                    (isCurrentlyArmed == null || isCurrentlyAccOn == null)
                ) {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE approach skipped: carStatus & mqtt status unavailable (defenceStatus=$isCurrentlyArmed acc=$isCurrentlyAccOn), no blind send"
                    )
                    return@launch
                }

                if (isCurrentlyArmed == false && (!settings.autoStartAfterUnlock || isCurrentlyAccOn == true)) {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE skipped: already unlocked (defenceStatus=false, acc=$isCurrentlyAccOn)"
                    )
                    return@launch
                }

                // 2. 优先走 BLE GATT 实际写入（主通道），仅当 BLE 不可用或写入失败时才回退全局 MQTT
                val actionsToRun = buildList {
                    if (isCurrentlyArmed != false) add(VehicleCommand.UNLOCK)
                    if (settings.autoStartAfterUnlock && isCurrentlyAccOn != true) add(VehicleCommand.START)
                }
                if (actionsToRun.isEmpty()) return@launch

                val effectiveProto = settings.effectiveProtocol
                val channelMode = settings.controlChannelMode
                val carSupportsMqtt = status?.supportsCloudMqtt ?: store.currentCarSupportsCloudMqtt()
                val failedForCloudFallback = mutableListOf<VehicleCommand>()
                var bleSuccessCount = 0
                var lastBleFailureReason: String? = null

                if (channelMode != ControlChannelMode.MQTT_ONLY) {
                    if (isBleCommandReady()) {
                        for ((idx, cmd) in actionsToRun.withIndex()) {
                            val bleRes = sendBleCommand(cmd)
                            if (bleRes.success) {
                                bleSuccessCount++
                            } else {
                                lastBleFailureReason = bleRes.detail
                                failedForCloudFallback.add(cmd)
                            }
                            if (idx < actionsToRun.lastIndex) {
                                delay(500L)
                            }
                        }
                    } else {
                        lastBleFailureReason = "BLE GATT 未就绪"
                        failedForCloudFallback.addAll(actionsToRun)
                    }
                } else {
                    failedForCloudFallback.addAll(actionsToRun)
                }

                var cloudSent = false
                val allowCloudFallback = when (channelMode) {
                    ControlChannelMode.BLE_ONLY -> false
                    ControlChannelMode.MQTT_ONLY -> carSupportsMqtt
                    ControlChannelMode.AUTO_BLE_FIRST -> carSupportsMqtt
                }
                if (failedForCloudFallback.isNotEmpty() && allowCloudFallback) {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE BLE unavailable/failed for [${failedForCloudFallback.joinToString("+") { it.commandKey }}] mode=${channelMode.key}, falling back to global MQTT"
                    )
                    cloudSent = sendCommandsViaGlobalMqtt(status, failedForCloudFallback)
                } else if (failedForCloudFallback.isNotEmpty()) {
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE MQTT fallback blocked mode=${channelMode.key} carSupportsMqtt=$carSupportsMqtt bleReason=${lastBleFailureReason ?: "none"}"
                    )
                }

                val allSent = (bleSuccessCount == actionsToRun.size) || cloudSent
                val executedChannel = when {
                    bleSuccessCount == actionsToRun.size -> "BLE"
                    bleSuccessCount > 0 && cloudSent -> "BLE+MQTT"
                    cloudSent -> "MQTT"
                    else -> "NONE"
                }

                val actionSummary = if (actionsToRun.contains(VehicleCommand.START)) {
                    "已自动解锁并启动"
                } else {
                    "已自动解锁"
                }
                val resultText = when {
                    executedChannel == "BLE" -> "蓝牙近场 (${rssi}dBm) · $actionSummary [BLE]"
                    executedChannel == "BLE+MQTT" -> "蓝牙+云端 (${rssi}dBm) · $actionSummary [BLE+MQTT]"
                    executedChannel == "MQTT" -> "蓝牙靠近 (${rssi}dBm) · 云端$actionSummary [MQTT]"
                    channelMode == ControlChannelMode.BLE_ONLY -> "蓝牙靠近 (${rssi}dBm) · 纯蓝牙控车失败（${lastBleFailureReason ?: "蓝牙未就绪"}）"
                    !carSupportsMqtt -> "蓝牙靠近 (${rssi}dBm) · 蓝牙失败（${lastBleFailureReason ?: "蓝牙未就绪"}），当前车辆不支持云端通道"
                    else -> "蓝牙靠近 (${rssi}dBm) · 蓝牙与云控均未连通"
                }

                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "source=AUTO_BLE executed channel=$executedChannel mode=${channelMode.key} actions=${actionsToRun.joinToString("+") { it.commandKey }} protocol=${effectiveProto.key} rssi=${rssi}dBm bleOkCount=$bleSuccessCount cloudFallback=${failedForCloudFallback.isNotEmpty() && allowCloudFallback} cloudSent=$cloudSent"
                )
                appendAutoControlLog(
                    commandLabel = if (actionsToRun.contains(VehicleCommand.START)) "无感解锁+启动" else "无感自动解锁",
                    commandKey = actionsToRun.joinToString("+") { it.commandKey },
                    success = allSent,
                    feedback = "[$executedChannel] $resultText"
                )
                postEventNotification("铃动无感控车", resultText)
            } catch (e: Exception) {
                DiagnosticLogger.log(DiagCategory.ERROR, "source=AUTO_BLE approach exception=${e.javaClass.simpleName}")
            } finally {
                isExecutingAutoAction = false
            }
        }
    }

    private fun triggerLeaveAction(settings: BleSettings) {
        scope.launch {
            try {
                val app = application as LingDongApp
                val store = app.credentialStore
                val api = app.apiClient

                val status1 = (withTimeoutOrNull(3000L) { api.getCarStatus(phoneMode = Build.MODEL) } as? ApiResult.Success)?.data
                val nowMs = System.currentTimeMillis()
                val mqttSnap = freshMqttSnapshot(nowMs)
                val resolvedAcc = status1?.acc ?: mqttSnap?.acc
                val resolvedArmed = status1?.defenceStatus ?: mqttSnap?.defenceStatus
                val resolvedSpeed = status1?.speed ?: mqttSnap?.speed
                val isMoving = recordAndCheckMovement(status1?.lat, status1?.lng, resolvedSpeed, nowMs)

                if (resolvedAcc == null || resolvedArmed == null) {
                    if (settings.leaveAction == BleLeaveAction.NOTIFY_ONLY) {
                        val msg = "蓝牙已离开超过 ${settings.leaveDelaySeconds} 秒（离线未能核对车况），请确认车辆已锁好"
                        appendAutoControlLog("离开提醒", "leave_notify", true, "[AUTO_BLE] $msg")
                        postEventNotification("铃动离开提醒", msg)
                    } else {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE leave skipped: carStatus & mqtt status unavailable (acc=$resolvedAcc defenceStatus=$resolvedArmed)"
                        )
                    }
                    return@launch
                }

                // 已断电且已设防，无需重复执行
                if (!resolvedAcc && resolvedArmed) {
                    DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE leave skipped: already off & armed")
                    return@launch
                }

                if (settings.leaveAction == BleLeaveAction.NOTIFY_ONLY) {
                    val stateText = if (resolvedAcc) "车辆仍处于通电开机状态" else "车辆当前未设防"
                    val msg = "蓝牙已离开超过 ${settings.leaveDelaySeconds} 秒，${stateText}，请注意安全"
                    DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE leave notify posted acc=$resolvedAcc")
                    appendAutoControlLog("离开提醒", "leave_notify", true, "[AUTO_BLE] $msg")
                    postEventNotification("铃动离开提醒", msg)
                    return@launch
                }

                if (settings.leaveAction == BleLeaveAction.CLOUD_LOCK ||
                    settings.leaveAction == BleLeaveAction.CLOUD_STOP_AND_LOCK
                ) {
                    val channelMode = settings.controlChannelMode
                    val carSupportsMqtt = status1?.supportsCloudMqtt ?: store.currentCarSupportsCloudMqtt()
                    if (channelMode == ControlChannelMode.BLE_ONLY) {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE leave skipped cloud action=${settings.leaveAction.key}: controlChannelMode=ble_only"
                        )
                        val msg = "蓝牙已离开超过 ${settings.leaveDelaySeconds} 秒（纯蓝牙模式已禁用云端离车锁车，请确认车辆已落锁）"
                        appendAutoControlLog("离开提醒", "leave_ble_only_skip", true, "[BLE] $msg")
                        postEventNotification("铃动离开提醒", msg)
                        return@launch
                    }
                    if (!carSupportsMqtt) {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE leave skipped cloud action=${settings.leaveAction.key}: current car lacks mqHost/mqPort/mqUsername"
                        )
                        val msg = "蓝牙已离开超过 ${settings.leaveDelaySeconds} 秒（当前车辆不支持云端通道，请确认车辆已落锁）"
                        appendAutoControlLog("离开提醒", "leave_no_mqtt_skip", false, "[NONE] $msg")
                        postEventNotification("铃动离开提醒", msg)
                        return@launch
                    }
                    // 骑行/开机防呆：当前已知 acc=true 或车辆正在移动时，直接拦截离车自动 stop+lock / lock，杜绝骑行中误触发
                    if (resolvedAcc || isMoving) {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE leave ${settings.leaveAction.key} blocked: riding/power-on guard (acc=$resolvedAcc moving=$isMoving)"
                        )
                        return@launch
                    }
                }

                if (settings.leaveAction == BleLeaveAction.CLOUD_LOCK) {
                    var lockedOk = sendCommandsViaGlobalMqtt(status1, listOf(VehicleCommand.LOCK))
                    if (!lockedOk && !isNearSessionActive) {
                        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE leave lock unconfirmed, retrying once")
                        delay(1500L)
                        if (!isNearSessionActive) {
                            lockedOk = sendCommandsViaGlobalMqtt(status1, listOf(VehicleCommand.LOCK))
                        }
                    }

                    val msg = if (lockedOk) {
                        "蓝牙已离开（已断电）· 已确认云控设防 [MQTT]"
                    } else {
                        "蓝牙已离开 · 云控设防未确认生效，请手动检查车辆状态 [MQTT]"
                    }
                    DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE leave channel=MQTT action=lock ok=$lockedOk")
                    appendAutoControlLog("离开自动设防", "lock", lockedOk, "[MQTT] $msg")
                    postEventNotification("铃动离开设防", msg)
                    return@launch
                }

                if (settings.leaveAction == BleLeaveAction.CLOUD_STOP_AND_LOCK) {
                    val commands = buildList {
                        if (resolvedAcc) add(VehicleCommand.STOP)
                        if (!resolvedArmed) add(VehicleCommand.LOCK)
                    }
                    if (commands.isEmpty()) {
                        DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE leave stop+lock skipped: already off & armed")
                        return@launch
                    }

                    var ok = sendCommandsViaGlobalMqtt(status1, commands)
                    if (!ok && !isNearSessionActive) {
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "source=AUTO_BLE leave actions=${commands.joinToString("+") { it.commandKey }} unconfirmed, retrying once"
                        )
                        delay(1500L)
                        if (!isNearSessionActive) {
                            ok = sendCommandsViaGlobalMqtt(status1, commands)
                        }
                    }
                    val actionTitle = if (commands.contains(VehicleCommand.STOP)) "离开自动关机+设防" else "离开自动设防"
                    val msg = if (ok) {
                        if (commands.contains(VehicleCommand.STOP)) {
                            "蓝牙已离开且确认驻车静止 · 已确认关机并设防 [MQTT]"
                        } else {
                            "蓝牙已离开 · 已确认自动设防 [MQTT]"
                        }
                    } else {
                        "蓝牙已离开 · 云控离车指令未确认生效，请手动检查车辆状态 [MQTT]"
                    }
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "source=AUTO_BLE leave channel=MQTT actions=${commands.joinToString("+") { it.commandKey }} ok=$ok"
                    )
                    appendAutoControlLog(actionTitle, commands.joinToString("+") { it.commandKey }, ok, "[MQTT] $msg")
                    postEventNotification("铃动离开自动关机", msg)
                }
            } catch (e: Exception) {
                DiagnosticLogger.log(DiagCategory.ERROR, "source=AUTO_BLE leave exception=${e.javaClass.simpleName}")
            }
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        val c = 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
        return r * c
    }

    private fun appendAutoControlLog(
        commandLabel: String,
        commandKey: String,
        success: Boolean,
        feedback: String
    ) {
        val store = (application as LingDongApp).credentialStore
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val entry = ControlLogEntry(
            timestamp = ts,
            commandLabel = commandLabel,
            commandKey = commandKey,
            success = success,
            feedback = feedback
        )
        val next = (listOf(entry) + store.loadControlLogs()).take(50)
        store.saveControlLogs(next)
    }

    private fun hasRequiredPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val guardChannel = NotificationChannel(
                CHANNEL_GUARD,
                "蓝牙近场无感守护",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "开启蓝牙无感解锁/离开提醒时按需运行，关闭开关自动停止"
                setShowBadge(false)
            }
            val eventChannel = NotificationChannel(
                CHANNEL_EVENT,
                "无感控车执行通知",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "自动解锁、启动或离开设防执行结果提醒"
            }
            nm.createNotificationChannel(guardChannel)
            nm.createNotificationChannel(eventChannel)
        }
    }

    private fun buildGuardNotification(settings: BleSettings): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val desc = buildString {
            append(settings.pairedDeviceName ?: "已配对车辆")
            append(" · 阈值 ")
            append(settings.rssiThresholdDbm)
            append("dBm · 冷却 ")
            append(settings.cooldownSeconds)
            append("s")
        }
        return NotificationCompat.Builder(this, CHANNEL_GUARD)
            .setSmallIcon(R.drawable.ic_launcher_lingdong)
            .setContentTitle("铃动 · 蓝牙近场无感守护中")
            .setContentText(desc)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    private fun postEventNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, CHANNEL_EVENT)
            .setSmallIcon(R.drawable.ic_launcher_lingdong)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID_EVENT, notif)
    }

    data class BleCommandResult(
        val success: Boolean,
        val channelLabel: String,
        val detail: String
    )

    data class LiveBleProximityState(
        val isMonitoring: Boolean = false,
        val isNearVehicle: Boolean = false,
        val lastRssiDbm: Int? = null,
        val isGattConnected: Boolean = false,
        val isQgjAuthenticated: Boolean = false
    )

    companion object {
        private const val CHANNEL_GUARD = "lingdong_ble_guard"
        private const val CHANNEL_EVENT = "lingdong_ble_events"
        private const val NOTIF_ID_GUARD = 4101
        private const val NOTIF_ID_EVENT = 4102
        private const val REQUIRED_CONSECUTIVE_HITS = 3
        private const val CONSECUTIVE_HIT_WINDOW_MS = 10_000L
        private const val LEAVE_RSSI_HYSTERESIS_DBM = 12
        private const val STATIONARY_MAX_DRIFT_METERS = 12.0
        private const val MOVING_SPEED_THRESHOLD = 0.5
        private const val MOVING_POS_WINDOW_MS = 120_000L
        private const val MQTT_SNAPSHOT_MAX_AGE_MS = 120_000L
        private const val WAKEUP_BURST_MS = 6000L
        private const val GATT_OP_TIMEOUT_MS = 3500L
        private const val MQTT_CONNECT_WAIT_MS = 6000L
        private const val MQTT_RECEIPT_WAIT_MS = 8000L

        internal fun matchesExpectedMqttState(
            commands: List<VehicleCommand>,
            snapshot: com.personal.lingdong.data.mqtt.MqttStatusSnapshot
        ): Boolean {
            if (VehicleCommand.STOP in commands && snapshot.acc != false) return false
            if (VehicleCommand.LOCK in commands && snapshot.defenceStatus != true) return false
            if (VehicleCommand.UNLOCK in commands && snapshot.defenceStatus != false) return false
            if (VehicleCommand.START in commands && snapshot.acc != true) return false
            return true
        }

        @Volatile
        private var activeInstance: BleAutoControlService? = null

        private val _liveProximity = MutableStateFlow(LiveBleProximityState())
        val liveProximity: StateFlow<LiveBleProximityState> = _liveProximity.asStateFlow()

        fun isBleGattReady(): Boolean = activeInstance?.isBleCommandReady() == true

        fun isBleGattReadyForMac(targetMac: String?): Boolean {
            val inst = activeInstance ?: return false
            if (!inst.isBleCommandReady()) return false
            val normTarget = normalizeBleMac(targetMac) ?: return true
            return inst.activeMonitoredMac.equals(normTarget, ignoreCase = true)
        }

        suspend fun sendCommandViaActiveBle(command: VehicleCommand): BleCommandResult? {
            return activeInstance?.sendBleCommand(command)
        }

        private fun hasRequiredBlePermissions(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun syncWithSettings(context: Context, settings: BleSettings) {
            val appCtx = context.applicationContext
            activeInstance?.cachedBleSettings = settings
            if (settings.requiresBackgroundGuard) {
                if (!hasRequiredBlePermissions(appCtx)) {
                    DiagnosticLogger.log(DiagCategory.BLE, "source=AUTO_BLE startService skipped: missing BLE permissions")
                    return
                }
                val intent = Intent(appCtx, BleAutoControlService::class.java)
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        appCtx.startForegroundService(intent)
                    } else {
                        appCtx.startService(intent)
                    }
                }.onFailure { e ->
                    DiagnosticLogger.log(DiagCategory.ERROR, "source=AUTO_BLE startService failed: ${e.javaClass.simpleName}")
                }
            } else {
                stop(appCtx)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(Intent(context.applicationContext, BleAutoControlService::class.java))
            }
        }
    }
}
