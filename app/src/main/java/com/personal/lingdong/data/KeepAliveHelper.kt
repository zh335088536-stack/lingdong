package com.personal.lingdong.data

import android.annotation.SuppressLint
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.personal.lingdong.data.model.normalizeBleMac
import java.util.concurrent.Executor

/**
 * 正规 Android 后台保活助手：
 * 1. 查询与一键申请「忽略电池优化」白名单；
 * 2. 跳转系统应用详情页（便于在 OriginOS / MIUI / ColorOS 开启自启动与允许后台高耗电）；
 * 3. Android 原生 CompanionDeviceManager（蓝牙伴侣设备）绑定与状态查询，赋予系统级后台唤醒豁免。
 */
object KeepAliveHelper {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(directIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (!runCatching { context.startActivity(listIntent); true }.getOrDefault(false)) {
                openAppDetailsSettings(context)
            }
        }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun isCompanionDeviceAssociated(context: Context, mac: String?): Boolean {
        val normMac = normalizeBleMac(mac) ?: return false
        val cdm = context.getSystemService(Context.COMPANION_DEVICE_SERVICE) as? CompanionDeviceManager
            ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.myAssociations.any { info ->
                    normalizeBleMac(info.deviceMacAddress?.toString()).equals(normMac, ignoreCase = true)
                }
            } else {
                @Suppress("DEPRECATION")
                cdm.associations.any { addr ->
                    normalizeBleMac(addr).equals(normMac, ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    fun requestCompanionAssociation(
        context: Context,
        mac: String?,
        mainExecutor: Executor,
        onIntentSenderReady: (IntentSender) -> Unit,
        onAssociated: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        val normMac = normalizeBleMac(mac)
        if (normMac.isNullOrBlank()) {
            onFailure("请先配对车辆蓝牙设备")
            return
        }
        val cdm = context.getSystemService(Context.COMPANION_DEVICE_SERVICE) as? CompanionDeviceManager
        if (cdm == null) {
            onFailure("当前系统不支持蓝牙伴侣设备绑定")
            return
        }
        if (isCompanionDeviceAssociated(context, normMac)) {
            onAssociated()
            return
        }

        runCatching {
            val scanFilter = ScanFilter.Builder()
                .setDeviceAddress(normMac)
                .build()
            val leFilter = BluetoothLeDeviceFilter.Builder()
                .setScanFilter(scanFilter)
                .build()
            val request = AssociationRequest.Builder()
                .addDeviceFilter(leFilter)
                .setSingleDevice(true)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.associate(
                    request,
                    mainExecutor,
                    object : CompanionDeviceManager.Callback() {
                        override fun onAssociationPending(intentSender: IntentSender) {
                            onIntentSenderReady(intentSender)
                        }

                        override fun onAssociationCreated(associationInfo: AssociationInfo) {
                            DiagnosticLogger.log(DiagCategory.BLE, "CompanionDevice associated (API 33+)")
                            onAssociated()
                        }

                        override fun onFailure(error: CharSequence?) {
                            val msg = error?.toString().orEmpty().ifBlank { "未发现附近车机或系统取消绑定" }
                            DiagnosticLogger.log(DiagCategory.BLE, "CompanionDevice associate failed: $msg")
                            onFailure(msg)
                        }
                    }
                )
            } else {
                @Suppress("DEPRECATION")
                cdm.associate(
                    request,
                    object : CompanionDeviceManager.Callback() {
                        override fun onDeviceFound(chooserLauncher: IntentSender) {
                            onIntentSenderReady(chooserLauncher)
                        }

                        override fun onFailure(error: CharSequence?) {
                            val msg = error?.toString().orEmpty().ifBlank { "未发现附近车机或系统取消绑定" }
                            DiagnosticLogger.log(DiagCategory.BLE, "CompanionDevice associate failed: $msg")
                            onFailure(msg)
                        }
                    },
                    null
                )
            }
        }.onFailure { e ->
            DiagnosticLogger.log(DiagCategory.ERROR, "CompanionDevice associate exception: ${e.javaClass.simpleName}")
            onFailure("发起系统伴侣绑定失败，请确认车辆蓝牙在附近并已开启蓝牙")
        }
    }
}
