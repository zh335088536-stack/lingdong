package com.personal.lingdong.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.MainActivity
import com.personal.lingdong.R
import com.personal.lingdong.ShortcutExecActivity
import com.personal.lingdong.data.SecureCredentialStore
import com.personal.lingdong.data.ShortcutHelper
import com.personal.lingdong.data.model.ApiResult
import com.personal.lingdong.data.model.ControlChannelMode
import com.personal.lingdong.data.model.ShortcutChannel
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.model.WidgetSnapshot
import com.personal.lingdong.data.network.TailgApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val ACTION_WIDGET_REFRESH = "com.personal.lingdong.widget.ACTION_REFRESH"

object VehicleWidgetUpdater {

    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.CHINA)
            .withZone(ZoneId.systemDefault())

    internal fun resolveStore(context: Context): SecureCredentialStore =
        (context.applicationContext as? LingDongApp)?.credentialStore ?: SecureCredentialStore(context)

    fun updateAll(context: Context, isRefreshing: Boolean = false) {
        val store = resolveStore(context)
        val snapshot = store.loadWidgetSnapshot()
        val manager = AppWidgetManager.getInstance(context)

        val ids4x2 = manager.getAppWidgetIds(ComponentName(context, VehicleWidget4x2Provider::class.java))
        for (id in ids4x2) {
            render4x2(context, manager, id, snapshot, isRefreshing)
        }

        val ids2x2 = manager.getAppWidgetIds(ComponentName(context, VehicleWidget2x2Provider::class.java))
        for (id in ids2x2) {
            render2x2(context, manager, id, snapshot, isRefreshing)
        }
    }

    fun triggerAsyncRefresh(context: Context, provider: AppWidgetProvider) {
        val pendingResult = provider.goAsync()

        refreshScope.launch {
            try {
                runCatching { updateAll(context, isRefreshing = true) }
                val app = context.applicationContext as? LingDongApp
                val store = app?.credentialStore ?: SecureCredentialStore(context)
                val current = store.loadWidgetSnapshot()
                if (!store.isLoggedIn()) {
                    store.saveWidgetSnapshot(
                        WidgetSnapshot(
                            vehicleName = "铃动 · 台铃",
                            isLoggedIn = false,
                            updatedAtText = "请先在 App 登录"
                        )
                    )
                    updateAll(context, isRefreshing = false)
                    return@launch
                }

                val api = app?.apiClient ?: TailgApiClient(store)
                val now = timeFormatter.format(Instant.now())
                val statusRes = withTimeoutOrNull(8_000L) { api.getCarStatus() }
                val next = when (statusRes) {
                    is ApiResult.Success -> {
                        val alias = store.loadCustomCarAlias(statusRes.data.carId)
                        val accentHex = String.format(Locale.US, "#%06X", (store.accentPreset.darkHex and 0xFFFFFF))
                        WidgetSnapshot(
                            vehicleName = alias
                                ?: statusRes.data.carName.ifBlank { store.carName ?: "我的台铃电动车" },
                            soc = statusRes.data.soc,
                            estimateRange = statusRes.data.estimateRange,
                            online = statusRes.data.online,
                            defenceStatus = statusRes.data.defenceStatus,
                            updatedAtText = now,
                            isLoggedIn = true,
                            accentHex = accentHex
                        )
                    }
                    is ApiResult.AuthExpired -> {
                        store.authorizationToken = null
                        current.copy(
                            isLoggedIn = false,
                            updatedAtText = "会话已过期"
                        )
                    }
                    is ApiResult.Error -> current.copy(updatedAtText = "刷新失败 $now")
                    null -> current.copy(updatedAtText = "刷新超时 $now")
                }
                store.saveWidgetSnapshot(next)
                updateAll(context, isRefreshing = false)
            } finally {
                pendingResult.finish()
            }
        }
    }

    fun render4x2(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        snapshot: WidgetSnapshot,
        isRefreshing: Boolean
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_vehicle_4x2)
        views.setTextViewText(R.id.widget_vehicle_name, snapshot.vehicleName)

        val accentColor = runCatching { Color.parseColor(snapshot.accentHex) }
            .getOrDefault(Color.parseColor("#2ED3A6"))

        if (!snapshot.isLoggedIn) {
            views.setTextViewText(R.id.widget_online_badge, "未登录")
            views.setTextColor(R.id.widget_online_badge, Color.parseColor("#94A0B2"))
            views.setTextViewText(R.id.widget_mileage, "-- km")
            views.setTextViewText(R.id.widget_battery_percent, "电量 --%")
            views.setTextViewText(R.id.widget_defence_status, "设防: --")
            views.setTextViewText(R.id.widget_updated_time, snapshot.updatedAtText)
        } else {
            views.setTextViewText(R.id.widget_online_badge, if (snapshot.online) "● 在线" else "● 离线")
            views.setTextColor(
                R.id.widget_online_badge,
                if (snapshot.online) accentColor else Color.parseColor("#94A0B2")
            )
            views.setTextViewText(
                R.id.widget_mileage,
                snapshot.estimateRange?.let { String.format(Locale.CHINA, "%.0f km", it) } ?: "-- km"
            )
            views.setTextViewText(
                R.id.widget_battery_percent,
                snapshot.soc?.let { "电量 $it%" } ?: "电量 --%"
            )
            views.setTextColor(
                R.id.widget_battery_percent,
                if ((snapshot.soc ?: 100) <= 20) Color.parseColor("#F5B041") else accentColor
            )
            views.setTextViewText(
                R.id.widget_defence_status,
                if (snapshot.defenceStatus) "已设防" else "未设防"
            )
            views.setTextViewText(
                R.id.widget_updated_time,
                if (isRefreshing) "正在刷新..." else "更新于 ${snapshot.updatedAtText}"
            )
        }

        views.setTextColor(R.id.widget_refresh_btn, accentColor)
        views.setTextViewText(R.id.widget_refresh_btn, if (isRefreshing) "刷新中" else "↻ 刷新")

        val refreshPi = PendingIntent.getBroadcast(
            context,
            widgetId,
            Intent(context, VehicleWidget4x2Provider::class.java).apply { action = ACTION_WIDGET_REFRESH },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)

        val openAppPi = PendingIntent.getActivity(
            context,
            widgetId,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPi)

        // 小组件「寻车」「开座桶」直接走透明静默执行器 ShortcutExecActivity，不弹进主界面
        val store = resolveStore(context)
        val activeCarId = store.carId.orEmpty()
        val channelMode = store.loadControlChannelModeForCar(activeCarId)
        val preferChannel = if (channelMode == ControlChannelMode.MQTT_ONLY && store.currentCarSupportsCloudMqtt()) {
            ShortcutChannel.CLOUD
        } else {
            ShortcutChannel.BLE
        }
        val execToken = store.getOrCreateShortcutExecToken()

        fun silentActionPi(reqCodeOffset: Int, cmd: VehicleCommand): PendingIntent {
            val intent = Intent(context, ShortcutExecActivity::class.java).apply {
                action = ShortcutHelper.ACTION_EXEC_SHORTCUT
                putExtra(ShortcutHelper.EXTRA_CAR_ID, activeCarId)
                putExtra(ShortcutHelper.EXTRA_CAR_LABEL, "${cmd.label}·${snapshot.vehicleName.take(4)}")
                putExtra(ShortcutHelper.EXTRA_COMMAND_KEY, cmd.commandKey)
                putExtra(ShortcutHelper.EXTRA_CHANNEL_KEY, preferChannel.key)
                putExtra(ShortcutHelper.EXTRA_EXEC_TOKEN, execToken)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            return PendingIntent.getActivity(
                context,
                widgetId * 10 + reqCodeOffset,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        views.setOnClickPendingIntent(R.id.widget_quick_find, silentActionPi(1, VehicleCommand.SEARCH))
        views.setOnClickPendingIntent(R.id.widget_quick_seat, silentActionPi(2, VehicleCommand.OPEN_CUSHION))

        manager.updateAppWidget(widgetId, views)
    }

    fun render2x2(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        snapshot: WidgetSnapshot,
        isRefreshing: Boolean
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_vehicle_2x2)
        val accentColor = runCatching { Color.parseColor(snapshot.accentHex) }
            .getOrDefault(Color.parseColor("#2ED3A6"))

        if (!snapshot.isLoggedIn) {
            views.setTextViewText(R.id.widget_online_badge, "● 未登录")
            views.setTextColor(R.id.widget_online_badge, Color.parseColor("#94A0B2"))
            views.setTextViewText(R.id.widget_battery_percent, "--%")
            views.setTextViewText(R.id.widget_mileage, "-- km")
            views.setTextViewText(R.id.widget_updated_time, snapshot.updatedAtText)
        } else {
            views.setTextViewText(R.id.widget_online_badge, if (snapshot.online) "● 在线" else "● 离线")
            views.setTextColor(
                R.id.widget_online_badge,
                if (snapshot.online) accentColor else Color.parseColor("#94A0B2")
            )
            views.setTextViewText(
                R.id.widget_battery_percent,
                snapshot.soc?.let { "$it%" } ?: "--%"
            )
            views.setTextColor(
                R.id.widget_battery_percent,
                if ((snapshot.soc ?: 100) <= 20) Color.parseColor("#F5B041") else accentColor
            )
            views.setTextViewText(
                R.id.widget_mileage,
                snapshot.estimateRange?.let { String.format(Locale.CHINA, "%.0f km", it) } ?: "-- km"
            )
            views.setTextViewText(
                R.id.widget_updated_time,
                if (isRefreshing) "刷新中..." else snapshot.updatedAtText
            )
        }
        views.setTextColor(R.id.widget_refresh_btn, accentColor)

        val refreshPi = PendingIntent.getBroadcast(
            context,
            widgetId + 10_000,
            Intent(context, VehicleWidget2x2Provider::class.java).apply { action = ACTION_WIDGET_REFRESH },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)

        val openAppPi = PendingIntent.getActivity(
            context,
            widgetId + 10_000,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPi)

        manager.updateAppWidget(widgetId, views)
    }
}

class VehicleWidget4x2Provider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snapshot = VehicleWidgetUpdater.resolveStore(context).loadWidgetSnapshot()
        for (id in appWidgetIds) {
            VehicleWidgetUpdater.render4x2(context, appWidgetManager, id, snapshot, isRefreshing = false)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_REFRESH) {
            VehicleWidgetUpdater.triggerAsyncRefresh(context, this)
        }
    }
}

class VehicleWidget2x2Provider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snapshot = VehicleWidgetUpdater.resolveStore(context).loadWidgetSnapshot()
        for (id in appWidgetIds) {
            VehicleWidgetUpdater.render2x2(context, appWidgetManager, id, snapshot, isRefreshing = false)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_REFRESH) {
            VehicleWidgetUpdater.triggerAsyncRefresh(context, this)
        }
    }
}
