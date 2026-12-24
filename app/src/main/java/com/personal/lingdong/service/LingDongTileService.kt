package com.personal.lingdong.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.SecureCredentialStore
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.mqtt.TailgMqttManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
            val tempMqtt = TailgMqttManager(applicationContext)
            tempMqtt.connect(
                host = store.mqHost,
                port = store.mqPort,
                username = store.mqUsername,
                password = store.mqPassword,
                imei = imei,
                imeiGps = store.imeiGps,
                uid = store.uid,
                modelType = store.modelType
            )
            delay(1800L)
            tempMqtt.sendCommand(targetCmd) { success, feedback ->
                scope.launch {
                    Toast.makeText(this@LingDongTileService, feedback, Toast.LENGTH_SHORT).show()
                    if (success) {
                        store.saveWidgetSnapshot(snapshot.copy(defenceStatus = targetCmd == VehicleCommand.LOCK))
                    }
                    refreshTileVisual()
                    delay(800L)
                    tempMqtt.disconnect()
                }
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
