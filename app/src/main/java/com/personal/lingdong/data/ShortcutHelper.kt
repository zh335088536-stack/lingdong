package com.personal.lingdong.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.ShortcutExecActivity
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.VehicleCommand

/**
 * 桌面快捷方式（Pinned Shortcuts）创建助手：
 * - 指向透明无界面中转页 [ShortcutExecActivity]，点击直接后台控车、不弹进主应用；
 * - 按动作类型（启动/解锁/设防/关闭/开座桶/寻车）动态绘制专属配色与矢量图形图标；
 * - 多车场景在图标右下角叠加 2 字符车辆角标，短名称与长名称统一防桌面截断。
 */
object ShortcutHelper {

    const val ACTION_EXEC_SHORTCUT = "com.personal.lingdong.action.EXEC_SHORTCUT"
    const val EXTRA_CAR_ID = "extra_car_id"
    const val EXTRA_CAR_LABEL = "extra_car_label"
    const val EXTRA_COMMAND_KEY = "extra_command_key"
    const val EXTRA_CHANNEL_KEY = "extra_channel_key"
    const val EXTRA_EXEC_TOKEN = "extra_exec_token"

    fun buildDefaultLabel(command: VehicleCommand, carSuffix: String?, carName: String): String {
        val cleanSuffix = carSuffix?.trim()?.take(4).orEmpty()
        return if (cleanSuffix.isNotBlank()) {
            "${command.label}·$cleanSuffix"
        } else {
            "${command.label}·${carName.trim().take(3).ifBlank { "台铃" }}"
        }
    }

    fun pinVehicleShortcut(
        context: Context,
        carId: String,
        carName: String,
        command: VehicleCommand,
        channel: ShortcutChannel,
        customLabel: String? = null,
        badgeText: String? = null
    ): Pair<Boolean, String> {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return false to "当前桌面启动器不支持固定快捷方式"
        }

        val cleanCarId = carId.trim().ifBlank { "default" }
        val cleanBadge = badgeText?.trim()?.take(2)?.uppercase().orEmpty()
        val finalLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
            ?: buildDefaultLabel(command, cleanBadge.ifBlank { null }, carName)
        // shortLabel 与 longLabel 均使用精简名称，避免 OriginOS / MIUI 等桌面按 longLabel 截断成「我的台铃电…」
        val shortLabel = finalLabel.take(8)
        val longLabel = finalLabel.take(14)

        val shortcutId = buildShortcutId(cleanCarId, command, channel)
        val shortcutUri = buildShortcutUri(cleanCarId, command, channel)

        val execToken = (context.applicationContext as? LingDongApp)
            ?.credentialStore?.getOrCreateShortcutExecToken()
            ?: SecureCredentialStore(context).getOrCreateShortcutExecToken()

        // 必须设置唯一 data URI：Android Intent.filterEquals() 不比较 extras，
        // 若缺少 data URI，vivo OriginOS 等桌面会把不同车辆的同功能快捷方式判重并相互覆盖。
        val intent = Intent(context, ShortcutExecActivity::class.java).apply {
            action = ACTION_EXEC_SHORTCUT
            data = shortcutUri
            putExtra(EXTRA_CAR_ID, cleanCarId)
            putExtra(EXTRA_CAR_LABEL, finalLabel)
            putExtra(EXTRA_COMMAND_KEY, command.commandKey)
            putExtra(EXTRA_CHANNEL_KEY, channel.key)
            putExtra(EXTRA_EXEC_TOKEN, execToken)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }

        DiagnosticLogger.log(
            DiagCategory.INFO,
            "pinVehicleShortcut id=$shortcutId cmd=${command.commandKey} ch=${channel.key}"
        )

        val iconBitmap = renderShortcutIconBitmap(command, channel, cleanBadge)
        val icon = IconCompat.createWithAdaptiveBitmap(iconBitmap)

        val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(shortLabel)
            .setLongLabel(longLabel)
            .setIcon(icon)
            .setIntent(intent)
            .build()

        val requested = ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        return if (requested) {
            true to "已请求添加桌面快捷方式「$shortLabel」"
        } else {
            false to "未能添加快捷方式，请检查系统桌面权限"
        }
    }

    internal fun buildShortcutId(
        carId: String,
        command: VehicleCommand,
        channel: ShortcutChannel
    ): String {
        val safeCarId = carId.trim().ifBlank { "default" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return "lingdong_v3_${safeCarId}_${command.commandKey}_${channel.key}"
    }

    internal fun buildShortcutUri(
        carId: String,
        command: VehicleCommand,
        channel: ShortcutChannel
    ): Uri {
        val safeCarId = Uri.encode(carId.trim().ifBlank { "default" })
        return Uri.parse("lingdong://shortcut/$safeCarId/${command.commandKey}/${channel.key}")
    }

    /**
     * 动态渲染 AdaptiveIcon 尺寸（108x108 @ xxhdpi = 216x216 px），安全区为中间 72/108。
     */
    private fun renderShortcutIconBitmap(
        command: VehicleCommand,
        channel: ShortcutChannel,
        badgeText: String
    ): Bitmap {
        val size = 216
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgColor = when (command) {
            VehicleCommand.UNLOCK -> Color.parseColor("#10B981")       // 翡翠绿
            VehicleCommand.START -> Color.parseColor("#0EA5E9")        // 电光蓝
            VehicleCommand.LOCK -> Color.parseColor("#F59E0B")         // 琥珀橙
            VehicleCommand.STOP -> Color.parseColor("#EF4444")         // 警示红
            VehicleCommand.OPEN_CUSHION -> Color.parseColor("#8B5CF6") // 紫罗兰
            VehicleCommand.SEARCH -> Color.parseColor("#14B8A6")       // 青碧色
        }
        canvas.drawColor(bgColor)

        val cx = size / 2f
        val cy = size / 2f - 4f

        // 微弱内圈高光，增强桌面图标立体感
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 255, 255, 255)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, 56f, glowPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        when (command) {
            VehicleCommand.START -> {
                // 闪电 / 启动符号
                val p = Path().apply {
                    moveTo(cx + 6f, cy - 34f)
                    lineTo(cx - 20f, cy + 4f)
                    lineTo(cx - 2f, cy + 4f)
                    lineTo(cx - 8f, cy + 34f)
                    lineTo(cx + 22f, cy - 6f)
                    lineTo(cx + 4f, cy - 6f)
                    close()
                }
                canvas.drawPath(p, fillPaint)
            }
            VehicleCommand.STOP -> {
                // 电源关闭符号（开口圆 + 竖线）
                val arcRect = RectF(cx - 26f, cy - 22f, cx + 26f, cy + 30f)
                canvas.drawArc(arcRect, -55f, 290f, false, strokePaint)
                canvas.drawLine(cx, cy - 32f, cx, cy - 4f, strokePaint)
            }
            VehicleCommand.LOCK -> {
                // 上锁图标
                val shackle = RectF(cx - 16f, cy - 32f, cx + 16f, cy + 2f)
                canvas.drawArc(shackle, 180f, 180f, false, strokePaint)
                val body = RectF(cx - 25f, cy - 8f, cx + 25f, cy + 28f)
                canvas.drawRoundRect(body, 9f, 9f, fillPaint)
            }
            VehicleCommand.UNLOCK -> {
                // 开锁图标（右侧抬起锁梁）
                val shackle = RectF(cx - 16f, cy - 34f, cx + 16f, cy)
                canvas.drawArc(shackle, 180f, 130f, false, strokePaint)
                val body = RectF(cx - 25f, cy - 8f, cx + 25f, cy + 28f)
                canvas.drawRoundRect(body, 9f, 9f, fillPaint)
            }
            VehicleCommand.OPEN_CUSHION -> {
                // 座桶开启（向上弧形盖 + 底座）
                canvas.drawLine(cx - 26f, cy + 16f, cx + 26f, cy + 16f, strokePaint)
                canvas.drawLine(cx - 22f, cy + 6f, cx + 16f, cy - 22f, strokePaint)
                canvas.drawCircle(cx - 22f, cy + 6f, 6f, fillPaint)
            }
            VehicleCommand.SEARCH -> {
                // 寻车声波 / 定位圆环
                canvas.drawCircle(cx, cy, 10f, fillPaint)
                val r1 = RectF(cx - 24f, cy - 24f, cx + 24f, cy + 24f)
                val r2 = RectF(cx - 38f, cy - 38f, cx + 38f, cy + 38f)
                strokePaint.strokeWidth = 7f
                canvas.drawArc(r1, -45f, 90f, false, strokePaint)
                canvas.drawArc(r1, 135f, 90f, false, strokePaint)
                canvas.drawArc(r2, -45f, 90f, false, strokePaint)
                canvas.drawArc(r2, 135f, 90f, false, strokePaint)
            }
        }

        // 左上角叠加 2 字符车辆角标（位于 AdaptiveIcon 安全区内，避开系统强制覆盖在右下角的应用小图标）
        val tag = badgeText.ifBlank { if (channel == ShortcutChannel.BLE) "BT" else "云" }
        val badgeRect = RectF(42f, 40f, 100f, 76f)
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 15, 23, 42)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(badgeRect, 14f, 14f, badgeBg)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val textBaseline = badgeRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(tag.take(2), badgeRect.centerX(), textBaseline, textPaint)

        return bmp
    }
}
