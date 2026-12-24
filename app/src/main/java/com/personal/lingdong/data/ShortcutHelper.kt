package com.personal.lingdong.data

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.personal.lingdong.MainActivity
import com.personal.lingdong.R
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.VehicleCommand

/**
 * 桌面快捷方式（Pinned Shortcuts）创建助手：
 * 支持任意缓存车辆 + 控车动作 + 执行通道（云控 / BLE 近场）。
 */
object ShortcutHelper {

    const val ACTION_EXEC_SHORTCUT = "com.personal.lingdong.action.EXEC_SHORTCUT"
    const val EXTRA_CAR_ID = "extra_car_id"
    const val EXTRA_COMMAND_KEY = "extra_command_key"
    const val EXTRA_CHANNEL_KEY = "extra_channel_key"

    fun pinVehicleShortcut(
        context: Context,
        carId: String,
        carName: String,
        command: VehicleCommand,
        channel: ShortcutChannel
    ): Pair<Boolean, String> {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return false to "当前桌面启动器不支持固定快捷方式"
        }

        val shortcutId = "lingdong_${carId.ifBlank { "default" }}_${command.commandKey}_${channel.key}"
        val shortLabel = "${command.label}·${carName.take(4)}"
        val longLabel = "${carName} - ${command.label}（${channel.label}）"

        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_EXEC_SHORTCUT
            putExtra(EXTRA_CAR_ID, carId)
            putExtra(EXTRA_COMMAND_KEY, command.commandKey)
            putExtra(EXTRA_CHANNEL_KEY, channel.key)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(shortLabel)
            .setLongLabel(longLabel)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_launcher_lingdong))
            .setIntent(intent)
            .build()

        val requested = ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        return if (requested) {
            true to "已请求添加桌面快捷方式「$shortLabel」"
        } else {
            false to "未能添加快捷方式，请检查系统桌面权限"
        }
    }
}
