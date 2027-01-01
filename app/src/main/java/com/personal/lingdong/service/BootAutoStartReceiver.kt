package com.personal.lingdong.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger

/**
 * 系统开机完成或应用覆盖升级后，若用户已开启蓝牙近场无感守护，自动恢复后台前台服务。
 * 仅在用户解锁后（Credential-Encrypted 存储就绪）读取配置，避免 Direct Boot 阶段解密失败。
 */
class BootAutoStartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val userManager = ctx.getSystemService(Context.USER_SERVICE) as? UserManager
        if (userManager != null && !userManager.isUserUnlocked) {
            return
        }

        val app = ctx as? LingDongApp ?: return
        val settings = runCatching { app.credentialStore.loadBleSettings() }.getOrNull() ?: return
        if (!app.credentialStore.isLoggedIn() || !settings.requiresBackgroundGuard) {
            return
        }

        DiagnosticLogger.log(
            DiagCategory.BLE,
            "source=AUTO_BLE auto-resume via $action -> starting BleAutoControlService"
        )
        BleAutoControlService.syncWithSettings(ctx, settings)
    }
}
