package com.personal.lingdong

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.ShortcutHelper
import com.personal.lingdong.data.ble.BleProtocolCodec
import com.personal.lingdong.data.ble.BleUuids
import com.personal.lingdong.data.ble.Fee5Event
import com.personal.lingdong.data.ble.Fee5ProtocolEngine
import com.personal.lingdong.data.ble.Fee5ProtocolKeys
import com.personal.lingdong.data.model.BleProtocolType
import com.personal.lingdong.data.model.CachedVehicleProfile
import com.personal.lingdong.data.model.ControlChannelMode
import com.personal.lingdong.data.model.ControlLogEntry
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.model.normalizeBleMac
import com.personal.lingdong.data.mqtt.MqttConnectionState
import com.personal.lingdong.data.mqtt.TailgMqttManager
import com.personal.lingdong.service.BleAutoControlService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 透明无界面桌面快捷方式执行入口：
 * - 点击桌面快捷方式后立即 finish()，不把 MainActivity 唤到前台、不留在最近任务列表；
 * - 在 Application 级后台协程中按目标 carId 与通道（BLE / 云端 MQTT）静默执行控车并弹出 Toast + 轻震动反馈。
 */
class ShortcutExecActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 设为 1x1 不可触摸/不可获焦窗口，确保静默执行期间绝不拦截桌面点击或返回键
        window?.addFlags(
            android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        )
        window?.setLayout(1, 1)
        disableTransitions()

        val app = application as? LingDongApp
        val actionOk = intent?.action == ShortcutHelper.ACTION_EXEC_SHORTCUT
        val token = intent?.getStringExtra(ShortcutHelper.EXTRA_EXEC_TOKEN)
        val tokenOk = app != null && app.credentialStore.verifyShortcutExecToken(token)
        if (!actionOk || !tokenOk) {
            DiagnosticLogger.log(
                DiagCategory.ERROR,
                "ShortcutExecActivity rejected unauthorized intent (actionOk=$actionOk tokenOk=$tokenOk)"
            )
            if (actionOk && !tokenOk) {
                showToast(this, "快捷方式已升级失效，请在铃动中重新添加到桌面")
            }
            finish()
            disableTransitions()
            return
        }

        val carId = intent?.getStringExtra(ShortcutHelper.EXTRA_CAR_ID)?.trim().orEmpty()
        val carLabel = intent?.getStringExtra(ShortcutHelper.EXTRA_CAR_LABEL)?.trim().orEmpty()
        val commandKey = intent?.getStringExtra(ShortcutHelper.EXTRA_COMMAND_KEY)?.trim().orEmpty()
        val channelKey = intent?.getStringExtra(ShortcutHelper.EXTRA_CHANNEL_KEY)?.trim().orEmpty()

        if (commandKey.isBlank()) {
            finish()
            disableTransitions()
            return
        }

        // 保持透明无界面 Activity 存活至本次控车执行完成（上限 16s），避免 Android 10-15 App Freezer 冻结进程导致握手中断
        execScope.launch {
            try {
                withTimeoutOrNull(16_000L) {
                    execMutex.withLock {
                        executeShortcutSilently(
                            app = app,
                            carId = carId,
                            carLabel = carLabel,
                            commandKey = commandKey,
                            channelKey = channelKey
                        )
                    }
                }
            } finally {
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                        disableTransitions()
                    }
                }
            }
        }
    }

    private fun disableTransitions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        private val execScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        internal val execMutex = Mutex()
        private val mainHandler = Handler(Looper.getMainLooper())
        private val logTsFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.CHINA)
                .withZone(ZoneId.systemDefault())
        private const val BLE_CONNECT_TIMEOUT_MS = 8000L
        private const val BLE_OP_TIMEOUT_MS = 3500L
        private const val MQTT_CONNECT_TIMEOUT_MS = 6000L

        private data class PendingQgjAck(
            val variant: BleProtocolCodec.QgjVariant,
            val expectedCmdId: Int,
            val deferred: CompletableDeferred<BleProtocolCodec.QgjFrame?>
        )

        private fun showToast(context: Context, message: String) {
            mainHandler.post {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            }
        }

        private fun vibrateFeedback(context: Context, success: Boolean) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val effect = if (success) {
                        VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
                    } else {
                        VibrationEffect.createWaveform(longArrayOf(0L, 45L, 70L, 45L), -1)
                    }
                    vibrator.vibrate(effect)
                } else {
                    @Suppress("DEPRECATION")
                    if (success) vibrator.vibrate(45L) else vibrator.vibrate(longArrayOf(0L, 45L, 70L, 45L), -1)
                }
            }
        }

        private suspend fun executeShortcutSilently(
            app: LingDongApp,
            carId: String,
            carLabel: String,
            commandKey: String,
            channelKey: String
        ) {
            val store = app.credentialStore
            if (!store.isLoggedIn()) {
                showToast(app, "请先打开铃动登录账号")
                vibrateFeedback(app, false)
                return
            }

            val cmd = VehicleCommand.entries.firstOrNull { it.commandKey == commandKey } ?: return
            val channel = ShortcutChannel.fromKey(channelKey)
            val resolvedCarId = carId.takeIf { it.isNotBlank() && it != "default" } ?: store.carId.orEmpty()
            val profile = store.findCachedVehicle(resolvedCarId)
            val isCurrentCar = resolvedCarId.isBlank() || resolvedCarId == store.carId
            val channelMode = store.loadControlChannelModeForCar(resolvedCarId)
            val displayTag = carLabel.ifBlank {
                profile?.shortSuffix?.takeIf { it.isNotBlank() }?.let { "${cmd.label}·$it" } ?: cmd.label
            }

            val targetMac = normalizeBleMac(profile?.bleMac)
                ?: if (isCurrentCar) normalizeBleMac(store.loadBleSettings().pairedDeviceMac) else null

            val mqHost = profile?.mqHost?.takeIf { it.isNotBlank() }
                ?: if (isCurrentCar) store.mqHost else null
            val mqPort = profile?.mqPort?.takeIf { it > 0 }
                ?: if (isCurrentCar) store.mqPort else null
            val mqUser = profile?.mqUsername?.takeIf { it.isNotBlank() }
                ?: if (isCurrentCar) store.mqUsername else null
            val mqPass = profile?.mqPassword?.takeIf { it.isNotBlank() }
                ?: if (isCurrentCar) store.mqPassword else null
            val imei = profile?.imei?.takeIf { it.isNotBlank() }
                ?: if (isCurrentCar) store.imei else null
            val imeiGps = profile?.imeiGps?.takeIf { it.isNotBlank() }
                ?: if (isCurrentCar) store.imeiGps else null
            val modelType = profile?.modelType ?: if (isCurrentCar) store.modelType else null
            val carSupportsMqtt = !mqHost.isNullOrBlank() && (mqPort ?: 0) > 0 && !mqUser.isNullOrBlank()

            DiagnosticLogger.log(
                DiagCategory.INFO,
                "SilentShortcut exec cmd=${cmd.commandKey} channel=${channel.key} mode=${channelMode.key} isCurrentCar=$isCurrentCar hasMac=${targetMac != null} carSupportsMqtt=$carSupportsMqtt"
            )

            // 1. 蓝牙通道（优先复用已连 GATT，否则后台短连一次）
            if (channel == ShortcutChannel.BLE) {
                showToast(app, "蓝牙执行「$displayTag」...")
                val bleResult = executeBleForTargetCar(app, resolvedCarId, targetMac, cmd)
                if (bleResult.success) {
                    recordControlLog(app, cmd, true, "[BLE快捷] ${bleResult.detail}")
                    showToast(app, "「$displayTag」已执行 [BLE]")
                    vibrateFeedback(app, true)
                    return
                }

                // 仅在非纯蓝牙模式且目标车支持云端通道时才允许回退 MQTT
                if (channelMode == ControlChannelMode.BLE_ONLY || !carSupportsMqtt) {
                    val reason = bleResult.detail
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "SilentShortcut BLE failed ($reason), MQTT fallback blocked mode=${channelMode.key} carSupportsMqtt=$carSupportsMqtt"
                    )
                    recordControlLog(app, cmd, false, "[BLE快捷] 失败：$reason")
                    showToast(app, "蓝牙执行失败：$reason")
                    vibrateFeedback(app, false)
                    return
                }

                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "SilentShortcut BLE failed (${bleResult.detail}), falling back to MQTT"
                )
            } else {
                // 显式选择云控通道
                if (channelMode == ControlChannelMode.BLE_ONLY) {
                    showToast(app, "该车已设为纯蓝牙模式，未走云端")
                    vibrateFeedback(app, false)
                    return
                }
                if (!carSupportsMqtt) {
                    showToast(app, "当前车辆不支持云端通道")
                    vibrateFeedback(app, false)
                    return
                }
                showToast(app, "云端执行「$displayTag」...")
            }

            // 2. 云端 MQTT 执行
            val (mqttOk, mqttFeedback) = executeMqttForTargetCar(
                app = app,
                host = mqHost,
                port = mqPort,
                username = mqUser,
                password = mqPass,
                imei = imei,
                imeiGps = imeiGps,
                modelType = modelType,
                command = cmd
            )
            recordControlLog(app, cmd, mqttOk, "[MQTT快捷] $mqttFeedback")
            showToast(app, if (mqttOk) "「$displayTag」已发送 [MQTT]" else "执行失败：$mqttFeedback")
            vibrateFeedback(app, mqttOk)
        }

        internal suspend fun executeBleForTargetCar(
            app: LingDongApp,
            carId: String,
            targetMac: String?,
            command: VehicleCommand
        ): BleAutoControlService.BleCommandResult {
            if (targetMac.isNullOrBlank()) {
                return BleAutoControlService.BleCommandResult(false, "BLE", "未缓存该车蓝牙地址，请先在 App 切到该车刷新一次")
            }

            // 优先复用后台服务已连接且匹配同一 MAC 的 GATT 会话（秒发）
            if (BleAutoControlService.isBleGattReadyForMac(targetMac)) {
                val fastRes = BleAutoControlService.sendCommandViaActiveBle(command)
                if (fastRes != null) return fastRes
            }

            // 否则发起一次轻量级后台直连 QGJ-V2/V1 GATT（执行完自动释放，不干扰主 App）
            return executeOneShotQgjBle(app, carId, targetMac, command)
        }

        @SuppressLint("MissingPermission")
        private suspend fun executeOneShotQgjBle(
            app: LingDongApp,
            carId: String,
            mac: String,
            command: VehicleCommand
        ): BleAutoControlService.BleCommandResult {
            val hasConnectPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            if (!hasConnectPerm) {
                return BleAutoControlService.BleCommandResult(false, "BLE", "缺少蓝牙连接权限")
            }
            val bm = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter == null || !adapter.isEnabled) {
                return BleAutoControlService.BleCommandResult(false, "BLE", "手机蓝牙未开启")
            }
            val device = runCatching { adapter.getRemoteDevice(mac) }.getOrNull()
                ?: return BleAutoControlService.BleCommandResult(false, "BLE", "无效的车辆蓝牙地址")

            val connectedDef = CompletableDeferred<Boolean>()
            val discoveredDef = CompletableDeferred<Boolean>()
            val pendingDescRef = AtomicReference<CompletableDeferred<Int>?>(null)
            val pendingWriteRef = AtomicReference<CompletableDeferred<Int>?>(null)
            val pendingAckRef = AtomicReference<PendingQgjAck?>(null)
            val activeFee5EngineRef = AtomicReference<Fee5ProtocolEngine?>(null)
            val pendingFee5TokenRef = AtomicReference<CompletableDeferred<String?>?>(null)
            val pendingFee5AuthRef = AtomicReference<CompletableDeferred<Boolean>?>(null)
            val pendingFee5AckRef = AtomicReference<CompletableDeferred<Boolean>?>(null)
            val isConnected = AtomicBoolean(false)

            fun failAllPendingOnDisconnect() {
                pendingDescRef.getAndSet(null)?.complete(-1)
                pendingWriteRef.getAndSet(null)?.complete(-1)
                pendingAckRef.getAndSet(null)?.deferred?.complete(null)
                pendingFee5TokenRef.getAndSet(null)?.complete(null)
                pendingFee5AuthRef.getAndSet(null)?.complete(false)
                pendingFee5AckRef.getAndSet(null)?.complete(false)
            }

            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                        isConnected.set(true)
                        connectedDef.complete(true)
                        runCatching { gatt.discoverServices() }
                    } else {
                        isConnected.set(false)
                        connectedDef.complete(false)
                        discoveredDef.complete(false)
                        failAllPendingOnDisconnect()
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    discoveredDef.complete(status == BluetoothGatt.GATT_SUCCESS)
                }

                override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                    pendingDescRef.getAndSet(null)?.complete(status)
                }

                override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    pendingWriteRef.getAndSet(null)?.complete(status)
                }

                override fun onCharacteristicChanged(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray
                ) {
                    handleNotify(value)
                }

                @Suppress("DEPRECATION")
                @Deprecated("Deprecated in Android 13")
                override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        handleNotify(characteristic.value ?: ByteArray(0))
                    }
                }

                private fun handleNotify(value: ByteArray) {
                    val fEngine = activeFee5EngineRef.get()
                    if (fEngine != null) {
                        when (val ev = runCatching { fEngine.parseIncoming(value) }.getOrNull()) {
                            is Fee5Event.Token -> pendingFee5TokenRef.getAndSet(null)?.complete(ev.token)
                            is Fee5Event.AuthSuccess -> pendingFee5AuthRef.getAndSet(null)?.complete(true)
                            is Fee5Event.AuthFailed -> pendingFee5AuthRef.getAndSet(null)?.complete(false)
                            is Fee5Event.Ack -> if (ev.command == command) pendingFee5AckRef.getAndSet(null)?.complete(ev.success)
                            else -> Unit
                        }
                        return
                    }
                    val parsed = BleProtocolCodec.parseQgjFrame(value) ?: return
                    val pending = pendingAckRef.get() ?: return
                    if (parsed.matches(pending.variant, pending.expectedCmdId)) {
                        pendingAckRef.compareAndSet(pending, null)
                        pending.deferred.complete(parsed)
                    }
                }
            }

            val gatt = runCatching {
                device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
            }.getOrNull() ?: return BleAutoControlService.BleCommandResult(false, "BLE", "蓝牙连接发起失败")

            try {
                val connOk = withTimeoutOrNull(BLE_CONNECT_TIMEOUT_MS) { connectedDef.await() } == true
                if (!connOk) {
                    return BleAutoControlService.BleCommandResult(false, "BLE", "车辆蓝牙连接超时（请靠近车辆）")
                }
                val discOk = withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { discoveredDef.await() } == true
                if (!discOk) {
                    return BleAutoControlService.BleCommandResult(false, "BLE", "蓝牙服务发现失败")
                }

                val svcV2 = gatt.getService(BleUuids.SERVICE_QGJ_V2)
                val v2Tx = svcV2?.getCharacteristic(BleUuids.CHAR_QGJ_V2_TX)
                val v2Rx = svcV2?.getCharacteristic(BleUuids.CHAR_QGJ_V2_RX)
                val svcV1 = gatt.getService(BleUuids.SERVICE_QGJ_V1)
                val v1Tx = svcV1?.getCharacteristic(BleUuids.CHAR_QGJ_V1_TX)
                val v1Rx = svcV1?.getCharacteristic(BleUuids.CHAR_QGJ_V1_RX)
                val svcFee5 = gatt.getService(BleUuids.SERVICE_FEE5)
                val feb5Tx = svcFee5?.getCharacteristic(BleUuids.CHAR_FEB5)
                val feb6Rx = svcFee5?.getCharacteristic(BleUuids.CHAR_FEB6)

                // 若非 QGJ 但存在 FEE5（78/85 帧），走 FEE5 短连直控流程
                if (v2Tx == null && v1Tx == null && feb5Tx != null && feb6Rx != null) {
                    val store = app.credentialStore
                    val profile = store.findCachedVehicle(carId)
                    val mType = profile?.modelType ?: store.modelType
                    val overrideProto = profile?.manualBleProtocolKey?.let { BleProtocolType.fromKey(it) }
                        ?: store.loadBleSettings().manualProtocolOverride
                    val proto = when (overrideProto) {
                        BleProtocolType.FRAME_78, BleProtocolType.FRAME_85 -> overrideProto
                        else -> if (mType == 1 || mType == 2) BleProtocolType.FRAME_78 else BleProtocolType.FRAME_85
                    }
                    val aesKey = Fee5ProtocolKeys.resolveKey(proto, mType)
                        ?: return BleAutoControlService.BleCommandResult(false, "BLE", "未配置 ${proto.label} 协议密钥")
                    val engine = Fee5ProtocolEngine(proto, aesKey)
                    activeFee5EngineRef.set(engine)

                    runCatching { gatt.setCharacteristicNotification(feb6Rx, true) }
                    val cccd = feb6Rx.getDescriptor(BleUuids.CCCD)
                        ?: return BleAutoControlService.BleCommandResult(false, "BLE", "缺少蓝牙通知描述符")
                    val cccdVal = if ((feb6Rx.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    }
                    val descDef = CompletableDeferred<Int>()
                    pendingDescRef.set(descDef)
                    if (!writeDescriptorCompat(gatt, cccd, cccdVal) ||
                        withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { descDef.await() } != BluetoothGatt.GATT_SUCCESS
                    ) {
                        return BleAutoControlService.BleCommandResult(false, "BLE", "开启蓝牙通知失败")
                    }

                    suspend fun writeRaw(bytes: ByteArray): Boolean {
                        val wDef = CompletableDeferred<Int>()
                        pendingWriteRef.set(wDef)
                        val wt = if ((feb5Tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        } else {
                            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                        }
                        if (!writeCharCompat(gatt, feb5Tx, bytes, wt)) return false
                        return withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { wDef.await() } == BluetoothGatt.GATT_SUCCESS
                    }

                    val tokDef = CompletableDeferred<String?>()
                    pendingFee5TokenRef.set(tokDef)
                    if (!writeRaw(engine.buildTokenRequest())) {
                        return BleAutoControlService.BleCommandResult(false, "BLE", "蓝牙 Token 请求写入失败")
                    }
                    val token = withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { tokDef.await() }
                        ?: return BleAutoControlService.BleCommandResult(false, "BLE", "等待车端 Token 超时")

                    if (engine.requiresLogin) {
                        val isTargetActiveCar = carId.isBlank() || carId == store.carId
                        val pw = (if (profile?.shareCarFlag == true) {
                            profile.blePasswordChildren.firstOrNull()
                                ?: profile.blePasswordMain
                                ?: profile.bleLinkCode
                        } else {
                            profile?.blePasswordMain
                                ?: profile?.blePasswordChildren?.firstOrNull()
                                ?: profile?.bleLinkCode
                        }) ?: (if (isTargetActiveCar) store.resolveQgjBlePassword() else null).orEmpty()
                        val uid = store.uid?.takeIf { it.isNotBlank() }
                            ?: profile?.carUserId?.takeIf { it.isNotBlank() }
                            ?: (if (isTargetActiveCar) store.carUserId else null).orEmpty()
                        val loginFrame = runCatching { engine.buildLogin(token, pw, uid) }.getOrNull()
                            ?: return BleAutoControlService.BleCommandResult(false, "BLE", "缺少 85 帧蓝牙密码或 UID")
                        val aDef = CompletableDeferred<Boolean>()
                        pendingFee5AuthRef.set(aDef)
                        if (!writeRaw(loginFrame) || withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { aDef.await() } != true) {
                            return BleAutoControlService.BleCommandResult(false, "BLE", "85 帧蓝牙鉴权失败")
                        }
                    }

                    val ackDef = CompletableDeferred<Boolean>()
                    pendingFee5AckRef.set(ackDef)
                    if (!writeRaw(engine.buildCommand(command, token))) {
                        return BleAutoControlService.BleCommandResult(false, "BLE", "蓝牙控车帧写入失败")
                    }
                    val ok = withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { ackDef.await() } == true
                    return BleAutoControlService.BleCommandResult(
                        success = ok,
                        channelLabel = "BLE",
                        detail = if (ok) "「${command.label}」已通过蓝牙静默执行" else "蓝牙控车回执失败"
                    )
                }

                val (variant, txChar, rxChar) = when {
                    v2Tx != null && v2Rx != null -> Triple(BleProtocolCodec.QgjVariant.V2, v2Tx, v2Rx)
                    v1Tx != null && v1Rx != null -> Triple(BleProtocolCodec.QgjVariant.V1, v1Tx, v1Rx)
                    else -> return BleAutoControlService.BleCommandResult(false, "BLE", "未识别到支持的蓝牙控车服务")
                }

                // 开启 INDICATE / NOTIFY
                runCatching { gatt.setCharacteristicNotification(rxChar, true) }
                val cccd = rxChar.getDescriptor(BleUuids.CCCD)
                    ?: return BleAutoControlService.BleCommandResult(false, "BLE", "缺少蓝牙通知描述符")
                val cccdVal = if ((rxChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                }
                val descDef = CompletableDeferred<Int>()
                pendingDescRef.set(descDef)
                val descReqOk = writeDescriptorCompat(gatt, cccd, cccdVal)
                if (!descReqOk || withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { descDef.await() } != BluetoothGatt.GATT_SUCCESS) {
                    return BleAutoControlService.BleCommandResult(false, "BLE", "开启蓝牙通知失败")
                }

                suspend fun sendFrame(frame: ByteArray, cmdId: Int): Pair<Boolean, BleProtocolCodec.QgjFrame?> {
                    val wDef = CompletableDeferred<Int>()
                    val aDef = CompletableDeferred<BleProtocolCodec.QgjFrame?>()
                    pendingWriteRef.set(wDef)
                    pendingAckRef.set(PendingQgjAck(variant, cmdId, aDef))
                    val writeType = if ((txChar.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    } else {
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    }
                    if (!writeCharCompat(gatt, txChar, frame, writeType)) return false to null
                    val wStatus = withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { wDef.await() }
                    if (wStatus != BluetoothGatt.GATT_SUCCESS) return false to null
                    val ack = withTimeoutOrNull(BLE_OP_TIMEOUT_MS) { aDef.await() }
                    return true to ack
                }

                // 鉴权（优先使用该车缓存的成功策略）
                val store = app.credentialStore
                val candidates = store.resolveQgjAuthCandidatesForCar(
                    targetCarId = carId,
                    requireUid = variant == BleProtocolCodec.QgjVariant.V2
                )
                val loginCmdId = if (variant == BleProtocolCodec.QgjVariant.V2) {
                    BleProtocolCodec.QGJ_CMD_V2_LOGIN
                } else {
                    BleProtocolCodec.QGJ_CMD_V1_LOGIN
                }
                var authPassed = false
                val seen = mutableSetOf<String>()
                for (cand in candidates) {
                    val frame = BleProtocolCodec.buildQgjLoginFrame(variant, cand.password, cand.uid, cand.encoding) ?: continue
                    val key = frame.joinToString(",") { (it.toInt() and 0xFF).toString() }
                    if (!seen.add(key)) continue
                    val (wOk, ack) = sendFrame(frame, loginCmdId)
                    val ackOk = wOk && ack != null && ack.errorCode == null && BleProtocolCodec.isQgjStatusOk(ack.payload)
                    val stayed = if (ackOk) {
                        delay(300L)
                        isConnected.get()
                    } else {
                        isConnected.get()
                    }
                    DiagnosticLogger.log(
                        DiagCategory.BLE,
                        "SilentShortcut qgj auth variant=$variant strategy=${cand.strategyKey} writeOk=$wOk ackByte=${BleProtocolCodec.formatQgjAckByte(ack?.payload)} stayed=$stayed"
                    )
                    if (ackOk && stayed) {
                        store.saveQgjAuthStrategyForCar(carId, cand.strategyKey)
                        authPassed = true
                        break
                    }
                    if (!wOk || ack == null || !stayed) break
                }

                if (!authPassed) {
                    return BleAutoControlService.BleCommandResult(false, "BLE", "蓝牙鉴权握手失败")
                }

                // 下发控制帧
                val ctrlFrame = BleProtocolCodec.buildQgjControlFrame(variant, command)
                val ctrlCmdId = if (variant == BleProtocolCodec.QgjVariant.V2) {
                    BleProtocolCodec.QGJ_CMD_V2_SET_STATUS
                } else {
                    BleProtocolCodec.QGJ_CMD_V1_SET_STATUS
                }
                val (ctrlWOk, ctrlAck) = sendFrame(ctrlFrame, ctrlCmdId)
                val ctrlAckOk = ctrlAck?.let { it.errorCode == null && BleProtocolCodec.isQgjStatusOk(it.payload) }
                val ctrlStayed = if (variant == BleProtocolCodec.QgjVariant.V2 && ctrlAckOk == true && ctrlAck.payload.firstOrNull() == 0x01.toByte()) {
                    delay(300L)
                    isConnected.get()
                } else {
                    true
                }
                val finalOk = if (variant == BleProtocolCodec.QgjVariant.V2) {
                    ctrlWOk && (ctrlAckOk == true) && ctrlStayed
                } else {
                    ctrlWOk && (ctrlAckOk ?: true)
                }
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "SilentShortcut bleCommandResult variant=$variant cmd=${command.commandKey} writeOk=$ctrlWOk ackByte=${BleProtocolCodec.formatQgjAckByte(ctrlAck?.payload)} stayed=$ctrlStayed success=$finalOk"
                )
                return BleAutoControlService.BleCommandResult(
                    success = finalOk,
                    channelLabel = "BLE",
                    detail = if (finalOk) "「${command.label}」已通过蓝牙静默执行" else "蓝牙指令回执失败"
                )
            } finally {
                withContext(NonCancellable) {
                    runCatching { gatt.disconnect() }
                    delay(100L)
                    runCatching { gatt.close() }
                }
            }
        }

        private suspend fun executeMqttForTargetCar(
            app: LingDongApp,
            host: String?,
            port: Int?,
            username: String?,
            password: String?,
            imei: String?,
            imeiGps: String?,
            modelType: Int?,
            command: VehicleCommand
        ): Pair<Boolean, String> {
            val store = app.credentialStore
            if (host.isNullOrBlank() || (port ?: 0) <= 0 || username.isNullOrBlank()) {
                return false to "车辆不支持云端通道"
            }
            val targetImei = imeiGps?.trim()?.takeIf { it.isNotBlank() }
                ?: imei?.trim()?.takeIf { it.isNotBlank() }
            if (targetImei.isNullOrBlank()) {
                return false to "缺少车辆 IMEI，请先打开 App 刷新一次"
            }

            // 若全局长连接恰好连着同一台目标车，直接复用；否则使用独立短生命周期客户端，避免劫持或泄漏全局会话
            val reuseGlobal = app.mqttManager.isConnectedTo(targetImei, host, port)
            val mqtt = if (reuseGlobal) app.mqttManager else TailgMqttManager(app)
            try {
                if (!reuseGlobal) {
                    mqtt.connect(
                        host = host,
                        port = port,
                        username = username,
                        password = password,
                        imei = imei,
                        imeiGps = imeiGps,
                        uid = store.uid,
                        modelType = modelType
                    )
                    val connected = withTimeoutOrNull(MQTT_CONNECT_TIMEOUT_MS) {
                        while (!mqtt.isConnectedTo(targetImei, host, port)) {
                            delay(120L)
                        }
                        true
                    } ?: false
                    if (!connected) {
                        return false to "云端通道连接超时"
                    }
                }

                val resultDef = CompletableDeferred<Pair<Boolean, String>>()
                mqtt.sendCommand(command, expectedImei = targetImei) { ok, fb -> resultDef.complete(ok to fb) }
                val res = withTimeoutOrNull(3500L) { resultDef.await() } ?: (false to "指令发送超时")
                if (!reuseGlobal && res.first) {
                    delay(600L)
                }
                return res
            } finally {
                if (!reuseGlobal) {
                    mqtt.disconnect()
                }
            }
        }

        private fun recordControlLog(app: LingDongApp, command: VehicleCommand, success: Boolean, feedback: String) {
            runCatching {
                val ts = logTsFormatter.format(Instant.now())
                val entry = ControlLogEntry(
                    timestamp = ts,
                    commandLabel = command.label,
                    commandKey = command.commandKey,
                    success = success,
                    feedback = feedback
                )
                val next = (listOf(entry) + app.credentialStore.loadControlLogs()).take(50)
                app.credentialStore.saveControlLogs(next)
            }
        }

        @SuppressLint("MissingPermission")
        private fun writeDescriptorCompat(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            value: ByteArray
        ): Boolean = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        }.getOrDefault(false)

        @SuppressLint("MissingPermission")
        private fun writeCharCompat(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            writeType: Int
        ): Boolean = runCatching {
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
}
