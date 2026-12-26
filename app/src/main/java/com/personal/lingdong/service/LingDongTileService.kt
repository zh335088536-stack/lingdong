package com.personal.lingdong.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.ShortcutExecActivity
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.SecureCredentialStore
import com.personal.lingdong.data.model.ControlChannelMode
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.model.normalizeBleMac
import com.personal.lingdong.data.mqtt.MqttConnectionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 下拉控制中心磁贴（TileService）：
 * - 支持不打开 App 一键切换「解锁 / 设防」；
 * - 锁屏状态下点击强制先解锁手机（unlockAndRun），防止他人免解锁操控车辆；
 * - 严格遵守当前车辆的通道模式（纯蓝牙 / 纯云端 / 自动蓝牙优先）与目标 IMEI 校验。
 */
class LingDongTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val inFlight = AtomicBoolean(false)

    private fun store(): SecureCredentialStore =
        (application as? LingDongApp)?.credentialStore ?: SecureCredentialStore(applicationContext)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileVisual()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { executeTileToggle() }
        } else {
            executeTileToggle()
        }
    }

    private fun executeTileToggle() {
        val store = store()
        if (!store.isLoggedIn()) {
            Toast.makeText(applicationContext, "请先打开「铃动」完成登录", Toast.LENGTH_SHORT).show()
            return
        }
        if (!inFlight.compareAndSet(false, true)) {
            return
        }

        val snapshot = store.loadWidgetSnapshot()
        val targetCmd = if (snapshot.defenceStatus) VehicleCommand.UNLOCK else VehicleCommand.LOCK
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = "正在${targetCmd.label}..."
            updateTile()
        }

        val activeCarId = store.carId.orEmpty()
        val channelMode = store.loadControlChannelModeForCar(activeCarId)
        val carSupportsMqtt = store.currentCarSupportsCloudMqtt()
        val targetMac = normalizeBleMac(store.findCachedVehicle(activeCarId)?.bleMac)
            ?: normalizeBleMac(store.loadBleSettings().pairedDeviceMac)

        DiagnosticLogger.log(
            DiagCategory.INFO,
            "TileService quick action=${targetCmd.commandKey} mode=${channelMode.key} hasMac=${targetMac != null} carSupportsMqtt=$carSupportsMqtt"
        )

        scope.launch(Dispatchers.IO) {
            try {
                val app = application as? LingDongApp ?: return@launch

                // 1. 纯蓝牙或自动（蓝牙优先）模式：优先通过蓝牙直控（与 ShortcutExecActivity 共享互斥锁防并发抢 GATT）
                var bleFailureDetail: String? = null
                if (channelMode != ControlChannelMode.MQTT_ONLY) {
                    val bleRes = ShortcutExecActivity.execMutex.withLock {
                        ShortcutExecActivity.executeBleForTargetCar(app, activeCarId, targetMac, targetCmd)
                    }
                    if (bleRes.success) {
                        DiagnosticLogger.log(DiagCategory.BLE, "TileService executed channel=BLE cmd=${targetCmd.commandKey}")
                        store.saveWidgetSnapshot(snapshot.copy(defenceStatus = targetCmd == VehicleCommand.LOCK))
                        scope.launch(Dispatchers.Main) {
                            Toast.makeText(applicationContext, "${bleRes.detail} [BLE]", Toast.LENGTH_SHORT).show()
                            refreshTileVisual()
                        }
                        return@launch
                    } else {
                        bleFailureDetail = bleRes.detail
                    }

                    if (channelMode == ControlChannelMode.BLE_ONLY || !carSupportsMqtt) {
                        val msg = if (channelMode == ControlChannelMode.BLE_ONLY) {
                            "蓝牙失败：$bleFailureDetail [BLE]"
                        } else {
                            "蓝牙失败（$bleFailureDetail），且当前车辆不支持云端"
                        }
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "TileService BLE failed ($bleFailureDetail), MQTT blocked mode=${channelMode.key} carSupportsMqtt=$carSupportsMqtt"
                        )
                        scope.launch(Dispatchers.Main) {
                            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                            refreshTileVisual()
                        }
                        return@launch
                    }
                } else if (!carSupportsMqtt) {
                    scope.launch(Dispatchers.Main) {
                        Toast.makeText(applicationContext, "当前车辆不支持云端通道", Toast.LENGTH_SHORT).show()
                        refreshTileVisual()
                    }
                    return@launch
                }

                // 2. 纯云端或自动模式下车辆支持云端时，校验目标 IMEI 后走全局共享 MQTT 通道
                val imei = store.imei
                val imeiGps = store.imeiGps
                val targetImei = imeiGps?.trim()?.takeIf { it.isNotBlank() }
                    ?: imei?.trim()?.takeIf { it.isNotBlank() }
                if (targetImei.isNullOrBlank()) {
                    scope.launch(Dispatchers.Main) {
                        Toast.makeText(applicationContext, "未获取到车辆 IMEI，请先刷新车况", Toast.LENGTH_SHORT).show()
                        refreshTileVisual()
                    }
                    return@launch
                }

                val mqtt = app.mqttManager
                if (!mqtt.isConnectedTo(targetImei, store.mqHost, store.mqPort)) {
                    mqtt.connect(
                        host = store.mqHost,
                        port = store.mqPort,
                        username = store.mqUsername,
                        password = store.mqPassword,
                        imei = imei,
                        imeiGps = imeiGps,
                        uid = store.uid,
                        modelType = store.modelType
                    )
                    val connected = withTimeoutOrNull(6000L) {
                        while (!mqtt.isConnectedTo(targetImei, store.mqHost, store.mqPort)) {
                            delay(150L)
                        }
                        true
                    } ?: false
                    if (!connected) {
                        scope.launch(Dispatchers.Main) {
                            Toast.makeText(applicationContext, "实时通道未连通，请稍后重试 [MQTT]", Toast.LENGTH_SHORT).show()
                            refreshTileVisual()
                        }
                        return@launch
                    }
                }

                val resultDeferred = CompletableDeferred<Pair<Boolean, String>>()
                mqtt.sendCommand(targetCmd, expectedImei = targetImei) { success, feedback ->
                    resultDeferred.complete(success to feedback)
                }
                val (success, feedback) = withTimeoutOrNull(3000L) { resultDeferred.await() }
                    ?: (false to "指令发送超时")
                DiagnosticLogger.log(DiagCategory.MQTT, "TileService executed channel=MQTT cmd=${targetCmd.commandKey} ok=$success")
                if (success) {
                    store.saveWidgetSnapshot(snapshot.copy(defenceStatus = targetCmd == VehicleCommand.LOCK))
                }
                scope.launch(Dispatchers.Main) {
                    Toast.makeText(applicationContext, "$feedback [MQTT]", Toast.LENGTH_SHORT).show()
                    refreshTileVisual()
                }
            } finally {
                inFlight.set(false)
                scope.launch(Dispatchers.Main) { refreshTileVisual() }
            }
        }
    }

    private fun refreshTileVisual() {
        val tile = qsTile ?: return
        val store = store()
        val snapshot = store.loadWidgetSnapshot()
        if (!store.isLoggedIn()) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "铃动(未登录)"
        } else {
            tile.state = if (snapshot.defenceStatus) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = if (snapshot.defenceStatus) "铃动·已设防" else "铃动·已解锁"
        }
        tile.updateTile()
    }
}
