package com.personal.lingdong

import android.app.Application
import com.amap.api.maps.MapsInitializer
import com.amap.api.services.core.ServiceSettings
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.SecureCredentialStore
import com.personal.lingdong.data.mqtt.TailgMqttManager
import com.personal.lingdong.data.network.TailgApiClient

class LingDongApp : Application() {

    lateinit var credentialStore: SecureCredentialStore
        private set

    lateinit var apiClient: TailgApiClient
        private set

    lateinit var mqttManager: TailgMqttManager
        private set

    override fun onCreate() {
        super.onCreate()
        credentialStore = SecureCredentialStore(this)
        DiagnosticLogger.init(this, verbose = credentialStore.verboseLoggingEnabled)
        apiClient = TailgApiClient(credentialStore)
        mqttManager = TailgMqttManager(this)

        // 高德地图与搜索 SDK 隐私合规初始化
        runCatching {
            MapsInitializer.updatePrivacyShow(this, true, true)
            MapsInitializer.updatePrivacyAgree(this, true)
            ServiceSettings.updatePrivacyShow(this, true, true)
            ServiceSettings.updatePrivacyAgree(this, true)
        }

        // 优先应用 App 内加密配置的高德 Android Key，其次回退构建期 local.properties 注入的 Key
        val runtimeKey = credentialStore.amapSdkKey?.takeIf { it.isNotBlank() }
            ?: BuildConfig.AMAP_API_KEY.takeIf { it.isNotBlank() }
        applyAmapSdkKey(runtimeKey)
    }

    fun applyAmapSdkKey(apiKey: String?) {
        val clean = apiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: BuildConfig.AMAP_API_KEY.takeIf { it.isNotBlank() }
            ?: ""
        runCatching {
            MapsInitializer.setApiKey(clean)
            ServiceSettings.getInstance().setApiKey(clean)
        }
    }
}
