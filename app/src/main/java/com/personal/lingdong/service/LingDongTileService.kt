package com.personal.lingdong.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.SecureCredentialStore
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.mqtt.MqttConnectionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 下拉控制中心磁贴（TileService）：
 * 支持不打开 App 一键切换「解锁 / 设防」并反馈结果。
 */
class LingDongTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val store = SecureCredentialStore(this)
        if (!store.isLoggedIn()) {
            Toast.makeText(this, "请先打开「铃动」完成登录", Toast.LENGTH_SHORT).show()
            return
        }

        val snapshot = store.loadWidgetSnapshot()
        val targetCmd = if (snapshot.defenceStatus) VehicleCommand.UNLOCK else VehicleCommand.LOCK
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = "正在${targetCmd.label}..."
            updateTile()
        }

        val imei = store.imei
        if (imei.isNullOrBlank()) {
            Toast.makeText(this, "未获取到车辆 IMEI，请先刷新车况", Toast.LENGTH_SHORT).show()
            refreshTileVisual()
            return
        }

        DiagnosticLogger.log(DiagCategory.MQTT, "TileService quick action=${targetCmd.commandKey}")

        scope.launch(Dispatchers.IO) {
            val app = application as? LingDongApp ?: return@launch
            val mqtt = app.mqttManager

            // 优先尝试已连接的 BLE GATT 通道，不可用时回退全局唯一 MQTT 长连接
            if (BleAutoControlService.isBleGattReady()) {
                val bleRes = BleAutoControlService.sendCommandViaActiveBle(targetCmd)
                if (bleRes?.success == true) {
                    DiagnosticLogger.log(DiagCategory.BLE, "TileService executed channel=BLE cmd=${targetCmd.commandKey}")
                    scope.launch(Dispatchers.Main) {
                        Toast.makeText(this@LingDongTileService, "${bleRes.detail} [BLE]", Toast.LENGTH_SHORT).show()
                        store.saveWidgetSnapshot(snapshot.copy(defenceStatus = targetCmd == VehicleCommand.LOCK))
                        refreshTileVisual()
                    }
                    return@launch
                }
            }

            if (mqtt.state.value.state != MqttConnectionState.CONNECTED) {
                mqtt.connect(
                    host = store.mqHost,
                    port = store.mqPort,
                    username = store.mqUsername,
                    password = store.mqPassword,
                    imei = imei,
                    imeiGps = store.imeiGps,
                    uid = store.uid,
                    modelType = store.modelType
                )
                val connected = withTimeoutOrNull(6000L) {
                    while (mqtt.state.value.state != MqttConnectionState.CONNECTED) {
                        delay(150L)
                    }
                    true
                } ?: false
                if (!connected) {
                    scope.launch(Dispatchers.Main) {
                        Toast.makeText(this@LingDongTileService, "实时通道未连通，请稍后重试 [MQTT]", Toast.LENGTH_SHORT).show()
                        refreshTileVisual()
                    }
                    return@launch
                }
            }

            val resultDeferred = CompletableDeferred<Pair<Boolean, String>>()
            mqtt.sendCommand(targetCmd) { success, feedback ->
                resultDeferred.complete(success to feedback)
            }
            val (success, feedback) = withTimeoutOrNull(3000L) { resultDeferred.await() }
                ?: (false to "指令发送超时")
            DiagnosticLogger.log(DiagCategory.MQTT, "TileService executed channel=MQTT cmd=${targetCmd.commandKey} ok=$success")
            scope.launch(Dispatchers.Main) {
                Toast.makeText(this@LingDongTileService, "$feedback [MQTT]", Toast.LENGTH_SHORT).show()
                if (success) {
                    store.saveWidgetSnapshot(snapshot.copy(defenceStatus = targetCmd == VehicleCommand.LOCK))
                }
                refreshTileVisual()
            }
        }
    }

    private fun refreshTileVisual() {
        val tile = qsTile ?: return
        val store = SecureCredentialStore(this)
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
