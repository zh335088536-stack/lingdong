package com.personal.lingdong.data.mqtt

import android.content.Context
import com.personal.lingdong.R
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.model.VehicleCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

enum class MqttConnectionState {
    HTTP_FALLBACK,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class MqttChannelState(
    val state: MqttConnectionState = MqttConnectionState.HTTP_FALLBACK,
    val brokerSummary: String = "ssl://excluster4.tailgdd.com:6668",
    val subscribedTopics: List<String> = emptyList(),
    val statusNote: String = "当前使用 HTTP 轮询模式"
)

/**
 * 标准 MQTT over TLS 客户端：
 * - 动态使用 carStatus 下发的 mqHost / mqPort（兜底 excluster4.tailgdd.com:6668）
 * - 优先使用系统默认 CA 信任链与标准 HTTPS/SAN 主机名校验；
 * - 仅针对台铃官方 *.tailgdd.com:6668 端口的旧版无 SAN 私有证书，使用内置官方公钥证书
 *   （res/raw/tailg_mqtt_6668.crt）做精确证书钉扎（CN + SHA-256 + 有效期校验），
 *   严禁 trust-all 跳过校验，且绝不影响全局 HTTPS/OkHttp 校验策略。
 * - 使用互斥锁 + connecting 防重入 + 连接代数校验，杜绝并发建连产生双实例。
 */
data class MqttStatusSnapshot(
    val arrivalMs: Long = 0L,
    val acc: Boolean? = null,
    val defenceStatus: Boolean? = null,
    val speed: Double? = null
)

class TailgMqttManager(
    context: Context,
    onStatusMessage: (topic: String, payload: String) -> Unit = { _, _ -> },
    onFeedback: (String) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(MqttChannelState())
    val state: StateFlow<MqttChannelState> = _state.asStateFlow()

    private val _lastStatusArrivalMs = MutableStateFlow(0L)
    val lastStatusArrivalMs: StateFlow<Long> = _lastStatusArrivalMs.asStateFlow()

    private val _lastStatusSnapshot = MutableStateFlow(MqttStatusSnapshot())
    val lastStatusSnapshot: StateFlow<MqttStatusSnapshot> = _lastStatusSnapshot.asStateFlow()

    @Volatile
    private var statusMessageListener: (topic: String, payload: String) -> Unit = onStatusMessage

    @Volatile
    private var feedbackListener: (String) -> Unit = onFeedback

    fun setListeners(
        onStatusMessage: (topic: String, payload: String) -> Unit,
        onFeedback: (String) -> Unit
    ) {
        statusMessageListener = onStatusMessage
        feedbackListener = onFeedback
    }

    private val connectLock = Any()
    private val connectionGeneration = AtomicLong(0L)

    @Volatile
    private var client: MqttAsyncClient? = null

    @Volatile
    private var isConnecting: Boolean = false

    @Volatile
    private var isReconnecting: Boolean = false

    @Volatile
    private var lastProbeSentMs: Long = 0L

    @Volatile
    private var activeEndpointKey: String? = null

    @Volatile
    private var activeImei: String? = null

    private val pinnedTailgCert: X509Certificate? by lazy { loadPinnedTailgCert() }
    private val pinnedTailgSha256: String? by lazy { pinnedTailgCert?.let { sha256Fingerprint(it) } }
    private val pinnedTailgCn: String? by lazy { pinnedTailgCert?.let { extractCommonName(it) } }

    fun connect(
        host: String?,
        port: Int?,
        username: String?,
        password: String?,
        imei: String?,
        imeiGps: String? = null,
        uid: String?,
        modelType: Int?,
        userInitiated: Boolean = false
    ) {
        val cleanImei = imei?.trim()?.takeIf { it.isNotBlank() }
        val cleanImeiGps = imeiGps?.trim()?.takeIf { it.isNotBlank() }
        // 新平台 4G 中控（C18/QGJ）的 MQTT clientId、主题与载荷均优先使用 imeiGps，缺失时回退 imei
        val targetImei = cleanImeiGps ?: cleanImei
        if (targetImei.isNullOrBlank()) {
            val msg = "carStatus 未返回设备 IMEI/imeiGps，无法连接实时通道"
            DiagnosticLogger.log(DiagCategory.MQTT, "connect aborted: empty imei and imeiGps")
            _state.update { it.copy(state = MqttConnectionState.HTTP_FALLBACK, statusNote = msg) }
            if (userInitiated) feedbackListener(msg)
            return
        }

        val useImeiGps = cleanImeiGps != null
        val imeiEqualsImeiGps = cleanImei != null && cleanImeiGps != null && cleanImei == cleanImeiGps

        if (username.isNullOrBlank() || password.isNullOrBlank()) {
            val msg = "carStatus 未下发 MQTT 账号或密码"
            DiagnosticLogger.log(
                DiagCategory.MQTT,
                "connect warning: empty mqUsername=${username.isNullOrBlank()} empty mqPassword=${password.isNullOrBlank()}"
            )
            if (userInitiated) feedbackListener(msg)
        }

        val cleanedHost = normalizeHost(host) ?: DEFAULT_HOST
        val resolvedPort = port?.takeIf { it > 0 } ?: DEFAULT_TLS_PORT
        val brokerUri = "ssl://$cleanedHost:$resolvedPort"
        val passHash = password.orEmpty().hashCode()
        val endpointKey = "$brokerUri|$targetImei|${username.orEmpty()}|$passHash"

        val gen: Long
        val oldClient: MqttAsyncClient?
        synchronized(connectLock) {
            // 防重入 + 防自动重连竞态：若同一目标正在建连、自动重连中或已连接（且非用户手动强刷），直接复用避免并发双实例
            val existingClient = client
            val sameEndpoint = activeEndpointKey == endpointKey
            if (!userInitiated && sameEndpoint && (isConnecting || isReconnecting || existingClient?.isConnected == true)) {
                DiagnosticLogger.log(
                    DiagCategory.MQTT,
                    "connect skipped (re-entrant guard): isConnecting=$isConnecting isReconnecting=$isReconnecting isConnected=${existingClient?.isConnected == true}"
                )
                return
            }
            if (userInitiated && sameEndpoint && existingClient?.isConnected == true) {
                feedbackListener("实时通道已连接")
                return
            }

            // 递增连接代数并摘除旧实例，释放锁后异步关闭避免阻塞调用线程/死锁
            gen = connectionGeneration.incrementAndGet()
            isConnecting = true
            isReconnecting = false
            activeEndpointKey = endpointKey
            activeImei = targetImei
            oldClient = client
            client = null
        }
        closeClientAsync(oldClient)

        val safeUid = uid?.takeIf { it.isNotBlank() } ?: "0"
        val rand3 = Random.nextInt(0, 1000).toString().padStart(3, '0')
        val clientId = "app_${targetImei}_${safeUid}_android_$rand3"

        val topics = buildList {
            add("S_APP/STATUS/$targetImei")
            add("S_APP/OTA/$targetImei")
            if (modelType == 10 || modelType == 14) {
                add("S_APP/CHARGER/$targetImei")
                add("S_APP/CHECK/$targetImei")
            }
        }

        DiagnosticLogger.log(
            DiagCategory.MQTT,
            "Connecting TLS gen=$gen broker=$brokerUri (sourceHostProvided=${!host.isNullOrBlank()} useImeiGps=$useImeiGps imeiEqualsImeiGps=$imeiEqualsImeiGps uidPresent=${safeUid != "0"}) topics=${topics.size}"
        )

        _state.update {
            it.copy(
                state = MqttConnectionState.CONNECTING,
                brokerSummary = brokerUri,
                subscribedTopics = topics,
                statusNote = "正在建立 TLS 实时通道..."
            )
        }

        var createdClient: MqttAsyncClient? = null
        try {
            val mqttClient = MqttAsyncClient(brokerUri, clientId, MemoryPersistence())
            createdClient = mqttClient
            val stale = synchronized(connectLock) {
                if (connectionGeneration.get() != gen) {
                    true
                } else {
                    client = mqttClient
                    false
                }
            }
            if (stale) {
                closeClientAsync(mqttClient)
                return
            }

            mqttClient.setCallback(object : MqttCallbackExtended {
                override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                    val stale = synchronized(connectLock) {
                        if (connectionGeneration.get() != gen) {
                            true
                        } else {
                            isConnecting = false
                            isReconnecting = false
                            false
                        }
                    }
                    if (stale) {
                        closeClientAsync(mqttClient)
                        return
                    }
                    DiagnosticLogger.log(DiagCategory.MQTT, "connectComplete gen=$gen reconnect=$reconnect uri=$brokerUri")
                    _state.update {
                        it.copy(
                            state = MqttConnectionState.CONNECTED,
                            statusNote = if (reconnect) "已自动重连" else "已连接"
                        )
                    }
                    subscribeTopics(mqttClient, topics)
                    val now = System.currentTimeMillis()
                    if (!reconnect || now - lastProbeSentMs >= PROBE_MIN_INTERVAL_MS) {
                        lastProbeSentMs = now
                        sendStatusProbe(mqttClient, targetImei)
                    }
                }

                override fun connectionLost(cause: Throwable?) {
                    synchronized(connectLock) {
                        if (connectionGeneration.get() != gen) return
                        // Paho automaticReconnect 会在后台接管重连，标记 isReconnecting 防止外部并发重建双实例
                        isReconnecting = true
                    }
                    val reason = classifyMqttFailure(cause, cleanedHost, resolvedPort)
                    DiagnosticLogger.log(DiagCategory.MQTT, "connectionLost gen=$gen: $reason | chain=${formatCauseChain(cause)}")
                    _state.update {
                        it.copy(state = MqttConnectionState.CONNECTING, statusNote = "连接断开，重连中...")
                    }
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    if (connectionGeneration.get() != gen) return
                    val payload = message?.payload?.toString(Charsets.UTF_8).orEmpty()
                    var parsedAcc: Boolean? = null
                    var parsedDefence: Boolean? = null
                    var parsedSpeed: Double? = null
                    val safeKeys = runCatching {
                        val obj = org.json.JSONObject(payload)
                        val data = obj.optJSONObject("data") ?: obj
                        parsedAcc = parseLooseBoolean(data.opt("ACC")) ?: parseLooseBoolean(data.opt("acc"))
                        parsedDefence = parseLooseBoolean(data.opt("defenceStatus"))
                        parsedSpeed = data.opt("speed")?.toString()?.toDoubleOrNull()
                            ?: data.opt("gpsSpeed")?.toString()?.toDoubleOrNull()
                        obj.keys().asSequence().take(16).joinToString(",")
                    }.getOrDefault("non-json")
                    val topicStr = topic.orEmpty()
                    if (topicStr.startsWith("S_APP/STATUS")) {
                        val now = System.currentTimeMillis()
                        _lastStatusSnapshot.value = MqttStatusSnapshot(
                            arrivalMs = now,
                            acc = parsedAcc,
                            defenceStatus = parsedDefence,
                            speed = parsedSpeed
                        )
                        _lastStatusArrivalMs.value = now
                    }
                    DiagnosticLogger.log(
                        DiagCategory.MQTT,
                        "messageArrived topicPrefix=${topicStr.substringBeforeLast('/')} bytes=${payload.length} acc=$parsedAcc defence=$parsedDefence keys=[$safeKeys]"
                    )
                    statusMessageListener(topicStr, payload)
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
            })

            val isOfficialTailg6668 = isOfficialTailgMqttEndpoint(cleanedHost, resolvedPort)
            val scopedSslFactory = createScopedSslSocketFactory(
                targetHost = cleanedHost,
                targetPort = resolvedPort,
                allowPinnedTailg6668 = isOfficialTailg6668
            )

            val options = MqttConnectOptions().apply {
                isCleanSession = true
                isAutomaticReconnect = true
                // 放宽后台断网重连最大退避至 30s，避免网络波动/UnknownHostException 时高频重连风暴
                maxReconnectDelay = 30_000
                connectionTimeout = 15
                // 30s 心跳避免后台 NAT/服务端约 90s 空闲超时触发 EOFException
                keepAliveInterval = 30
                if (!username.isNullOrBlank()) userName = username
                if (!password.isNullOrBlank()) this.password = password.toCharArray()
                socketFactory = scopedSslFactory
                if (isOfficialTailg6668) {
                    // 官方 6668 端口使用旧版无 SAN 证书，关闭底层自动 HTTPS SAN 强制检查，
                    // 改由下方严格限定域名的 TailgMqttHostnameVerifier 完成 CN + SHA-256 精确核验。
                    isHttpsHostnameVerificationEnabled = false
                    sslHostnameVerifier = TailgMqttHostnameVerifier(
                        targetHost = cleanedHost,
                        targetPort = resolvedPort,
                        expectedCn = pinnedTailgCn,
                        expectedSha256 = pinnedTailgSha256
                    )
                } else {
                    isHttpsHostnameVerificationEnabled = true
                    sslHostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
                }
            }

            mqttClient.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    val stale = synchronized(connectLock) {
                        if (connectionGeneration.get() != gen) {
                            true
                        } else {
                            isConnecting = false
                            isReconnecting = false
                            false
                        }
                    }
                    if (stale) {
                        closeClientAsync(mqttClient)
                        return
                    }
                    DiagnosticLogger.log(DiagCategory.MQTT, "TLS connected successfully gen=$gen to $brokerUri")
                    _state.update { it.copy(state = MqttConnectionState.CONNECTED, statusNote = "已连接") }
                    // subscribeTopics + sendStatusProbe 由 MqttCallbackExtended.connectComplete 统一触发，避免首次连接发两次探测
                    if (userInitiated) feedbackListener("实时通道已连接")
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    if (connectionGeneration.get() != gen) {
                        closeClientAsync(mqttClient)
                        return
                    }
                    synchronized(connectLock) {
                        if (connectionGeneration.get() == gen) {
                            isConnecting = false
                            isReconnecting = false
                            if (client === mqttClient) {
                                client = null
                                activeEndpointKey = null
                            }
                        }
                    }
                    closeClientAsync(mqttClient)
                    val reason = classifyMqttFailure(exception, cleanedHost, resolvedPort)
                    DiagnosticLogger.log(
                        DiagCategory.ERROR,
                        "MQTT connect failed gen=$gen host=$cleanedHost port=$resolvedPort | reason=$reason | chain=${formatCauseChain(exception)}"
                    )
                    _state.update { it.copy(state = MqttConnectionState.ERROR, statusNote = reason) }
                    if (userInitiated) feedbackListener("连接失败：$reason")
                }
            })
        } catch (e: Exception) {
            synchronized(connectLock) {
                if (connectionGeneration.get() == gen) {
                    isConnecting = false
                    isReconnecting = false
                    if (client === createdClient) {
                        client = null
                        activeEndpointKey = null
                    }
                }
            }
            closeClientAsync(createdClient)
            if (connectionGeneration.get() == gen) {
                val reason = classifyMqttFailure(e, cleanedHost, resolvedPort)
                DiagnosticLogger.log(
                    DiagCategory.ERROR,
                    "MQTT init exception gen=$gen host=$cleanedHost port=$resolvedPort | reason=$reason | chain=${formatCauseChain(e)}"
                )
                _state.update { it.copy(state = MqttConnectionState.ERROR, statusNote = reason) }
                if (userInitiated) feedbackListener("连接失败：$reason")
            }
        }
    }

    private fun createScopedSslSocketFactory(
        targetHost: String,
        targetPort: Int,
        allowPinnedTailg6668: Boolean
    ): SSLSocketFactory {
        val systemTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        val systemTm = systemTmf.trustManagers.filterIsInstance<X509TrustManager>().first()

        val pinnedTm = if (allowPinnedTailg6668) {
            pinnedTailgCert?.let { cert ->
                val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                    load(null, null)
                    setCertificateEntry("tailg_mqtt_6668", cert)
                }
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                    init(ks)
                }.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            }
        } else {
            null
        }

        val scopedTm = ScopedTailgMqttTrustManager(
            systemTrustManager = systemTm,
            pinnedTrustManager = pinnedTm,
            targetHost = targetHost,
            targetPort = targetPort,
            expectedCn = pinnedTailgCn,
            expectedSha256 = pinnedTailgSha256
        )

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(scopedTm), null)
        }
        return SniEnabledSslSocketFactory(
            delegate = sslContext.socketFactory,
            targetHost = targetHost,
            enableHttpsEndpointId = !allowPinnedTailg6668
        )
    }

    private fun loadPinnedTailgCert(): X509Certificate? {
        return runCatching {
            appContext.resources.openRawResource(R.raw.tailg_mqtt_6668).use { stream ->
                CertificateFactory.getInstance("X.509").generateCertificate(stream) as? X509Certificate
            }
        }.onFailure { e ->
            DiagnosticLogger.log(DiagCategory.ERROR, "Failed to load pinned MQTT cert: ${e.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun isOfficialTailgMqttEndpoint(host: String, port: Int): Boolean {
        val normalized = host.lowercase(Locale.US)
        return port == DEFAULT_TLS_PORT &&
            (normalized == "tailgdd.com" || normalized.endsWith(".tailgdd.com"))
    }

    private fun parseLooseBoolean(raw: Any?): Boolean? = when (raw) {
        is Boolean -> raw
        is Number -> raw.toInt() != 0
        is String -> when (raw.trim().lowercase(Locale.US)) {
            "true", "1", "yes", "on" -> true
            "false", "0", "no", "off" -> false
            else -> null
        }
        else -> null
    }

    private fun normalizeHost(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val noScheme = trimmed
            .removePrefix("ssl://")
            .removePrefix("tcp://")
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
        return noScheme.substringBefore(":").takeIf { it.isNotBlank() }
    }

    private fun formatCauseChain(t: Throwable?): String {
        if (t == null) return "none"
        return generateSequence(t) { it.cause }
            .take(6)
            .joinToString(" -> ") { "${it.javaClass.simpleName}(${it.message.orEmpty()})" }
    }

    private fun classifyMqttFailure(t: Throwable?, host: String, port: Int): String {
        if (t == null) return "连接失败，已回退 HTTP 轮询"
        val chain = generateSequence(t) { it.cause }.toList()
        val names = chain.map { it.javaClass.simpleName }
        val fullMsg = chain.mapNotNull { it.message }.joinToString(" ").lowercase(Locale.US)
        return when {
            names.any { it.contains("UnknownHost") } -> "域名解析失败（$host），请检查网络或 VPN"
            fullMsg.contains("no subjectaltnames") ||
                fullMsg.contains("subjectaltnames") ||
                names.any { it.contains("SSLPeerUnverified") } ||
                fullMsg.contains("hostname") ->
                "服务端证书域名/SAN 不匹配（$host:$port）"
            names.any { it.contains("CertPathValidator") || it.contains("CertificateException") } ||
                fullMsg.contains("trust anchor") || fullMsg.contains("certpath") ->
                "服务端证书链校验失败（非信任证书或受 VPN 代理干扰）"
            names.any { it.contains("SSLHandshake") || it.contains("SSLException") } ->
                "TLS 握手失败（$host:$port，可能受 TLS 版本或 VPN 干扰）"
            names.any { it.contains("MqttSecurityException") } ||
                fullMsg.contains("not authorized") ||
                fullMsg.contains("bad user name") ->
                "MQTT 鉴权被拒（账号或权限无效）"
            names.any { it.contains("SocketTimeout") } -> "服务器连接超时（$host:$port）"
            names.any { it.contains("ConnectException") } -> "无法连接端口 $host:$port"
            else -> "实时通道未连通（${t.javaClass.simpleName}）"
        }
    }

    private fun subscribeTopics(mqttClient: MqttAsyncClient, topics: List<String>) {
        val qos = IntArray(topics.size) { 0 }
        runCatching { mqttClient.subscribe(topics.toTypedArray(), qos) }
    }

    private fun sendStatusProbe(mqttClient: MqttAsyncClient, targetImei: String) {
        val topic = "APP_S/CMD/$targetImei"
        val payload = buildJsonObject {
            put("imei", targetImei)
            put("command", "searchDeviceInfo")
        }.toString()
        val message = MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply {
            qos = 0
            isRetained = false
        }
        runCatching {
            mqttClient.publish(topic, message)
            DiagnosticLogger.log(DiagCategory.MQTT, "Probe searchDeviceInfo published (qos=0)")
        }
    }

    fun isConnectedTo(expectedImei: String?, expectedHost: String? = null, expectedPort: Int? = null): Boolean {
        val cleanImei = expectedImei?.trim()?.takeIf { it.isNotBlank() } ?: return false
        synchronized(connectLock) {
            val c = client ?: return false
            if (!c.isConnected || activeImei != cleanImei) return false
            if (!expectedHost.isNullOrBlank()) {
                val uri = "ssl://${normalizeHost(expectedHost) ?: DEFAULT_HOST}:${expectedPort?.takeIf { it > 0 } ?: DEFAULT_TLS_PORT}"
                if (activeEndpointKey?.startsWith("$uri|$cleanImei|") != true) return false
            }
            return true
        }
    }

    fun sendCommand(
        command: VehicleCommand,
        expectedImei: String? = null,
        onComplete: (success: Boolean, feedback: String) -> Unit
    ) {
        val (mqttClient, imei) = synchronized(connectLock) {
            client to activeImei
        }
        val cleanExpected = expectedImei?.trim()?.takeIf { it.isNotBlank() }
        if (cleanExpected != null && imei != cleanExpected) {
            DiagnosticLogger.log(DiagCategory.MQTT, "sendCommand(${command.commandKey}) rejected: activeImei mismatch")
            onComplete(false, "实时通道与当前目标车辆不匹配，请稍后重试")
            return
        }
        if (mqttClient == null || !mqttClient.isConnected || imei.isNullOrBlank()) {
            DiagnosticLogger.log(DiagCategory.MQTT, "sendCommand(${command.commandKey}) skipped: disconnected")
            onComplete(false, "MQTT 通道未连接，请先在「我的」页建立实时通道")
            return
        }

        val topic = "APP_S/CMD/$imei"
        val payload = buildJsonObject {
            put("imei", imei)
            put("command", command.commandKey)
        }.toString()

        val message = MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply {
            qos = 0
            isRetained = false
        }

        try {
            mqttClient.publish(topic, message, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    DiagnosticLogger.log(DiagCategory.MQTT, "CMD ${command.commandKey} published (qos=0)")
                    onComplete(true, "「${command.label}」指令已下发")
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "CMD ${command.commandKey} failed: ${exception?.javaClass?.simpleName}")
                    onComplete(false, "「${command.label}」下发失败，请稍后重试")
                }
            })
        } catch (e: Exception) {
            DiagnosticLogger.log(DiagCategory.ERROR, "CMD ${command.commandKey} exception: ${e.javaClass.simpleName}")
            onComplete(false, "「${command.label}」指令发送异常")
        }
    }

    fun disconnect() {
        val existing: MqttAsyncClient?
        synchronized(connectLock) {
            connectionGeneration.incrementAndGet()
            isConnecting = false
            isReconnecting = false
            activeEndpointKey = null
            existing = client
            client = null
            activeImei = null
        }
        closeClientAsync(existing)
        _state.update {
            it.copy(state = MqttConnectionState.HTTP_FALLBACK, statusNote = "当前仅 HTTP 轮询")
        }
    }

    private fun closeClientAsync(target: MqttAsyncClient?) {
        if (target == null) return
        closeExecutor.execute {
            closeClientSafely(target)
        }
    }

    private fun closeClientSafely(target: MqttAsyncClient?) {
        if (target == null) return
        DiagnosticLogger.log(DiagCategory.MQTT, "Disconnecting MQTT client (force close)")
        runCatching { target.setCallback(null) }
        runCatching { target.disconnectForcibly(500, 500) }
        runCatching { target.close(true) }.onFailure {
            runCatching { target.close() }
        }
    }

    /**
     * 仅作用于当前 MQTT Socket 的严格证书校验器（绝非 trust-all）：
     * 1. 每次握手均记录服务端公开叶子证书信息（Subject CN、SAN、Issuer、有效期、SHA-256 指纹）；
     * 2. 优先走系统默认 CA 信任链校验；
     * 3. 仅当目标为 *.tailgdd.com:6668 且系统链未覆盖私有根时，通过内置官方公钥证书做严格钉扎校验
     *    （验证有效期 + 精确 Subject CN + 精确 SHA-256 指纹）。
     */
    private class ScopedTailgMqttTrustManager(
        private val systemTrustManager: X509TrustManager,
        private val pinnedTrustManager: X509TrustManager?,
        private val targetHost: String,
        private val targetPort: Int,
        private val expectedCn: String?,
        private val expectedSha256: String?
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            systemTrustManager.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull()
            if (leaf != null) {
                logServerLeafCertificate(targetHost, targetPort, leaf)
            }
            try {
                systemTrustManager.checkServerTrusted(chain, authType)
                return
            } catch (sysErr: CertificateException) {
                val ptm = pinnedTrustManager
                if (ptm != null && leaf != null && !expectedSha256.isNullOrBlank()) {
                    val actualSha256 = sha256Fingerprint(leaf)
                    val actualCn = extractCommonName(leaf)
                    if (actualSha256.equals(expectedSha256, ignoreCase = true) &&
                        (expectedCn == null || actualCn.equals(expectedCn, ignoreCase = true))
                    ) {
                        ptm.checkServerTrusted(chain, authType)
                        leaf.checkValidity()
                        DiagnosticLogger.log(
                            DiagCategory.MQTT,
                            "TLS pinned cert matched for $targetHost:$targetPort (CN=$actualCn)"
                        )
                        return
                    }
                }
                throw sysErr
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrustManager.acceptedIssuers
    }

    /**
     * 仅作用于官方 *.tailgdd.com:6668 MQTT Socket 的主机名校验器：
     * 1. 优先使用系统默认 HostnameVerifier（标准 SAN 匹配）；
     * 2. 仅当证书为官方 6668 旧版无 SAN 证书时，验证精确 Subject CN 与内置官方证书 SHA-256 指纹。
     */
    private class TailgMqttHostnameVerifier(
        private val targetHost: String,
        private val targetPort: Int,
        private val expectedCn: String?,
        private val expectedSha256: String?
    ) : HostnameVerifier {
        private val defaultVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

        override fun verify(hostname: String?, session: SSLSession?): Boolean {
            if (hostname.isNullOrBlank() || session == null) return false
            if (defaultVerifier.verify(hostname, session)) return true

            val normalizedHost = hostname.lowercase(Locale.US)
            val isTailg6668 = targetPort == DEFAULT_TLS_PORT &&
                (normalizedHost == "tailgdd.com" || normalizedHost.endsWith(".tailgdd.com"))
            if (!isTailg6668) return false

            val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
                ?: return false
            val sans = extractSanList(leaf)
            val cn = extractCommonName(leaf)
            val sha256 = sha256Fingerprint(leaf)
            val matchesPinnedLegacyCert = sans.isEmpty() &&
                !expectedCn.isNullOrBlank() &&
                !expectedSha256.isNullOrBlank() &&
                cn.equals(expectedCn, ignoreCase = true) &&
                sha256.equals(expectedSha256, ignoreCase = true)

            if (matchesPinnedLegacyCert) {
                DiagnosticLogger.log(
                    DiagCategory.MQTT,
                    "HostnameVerifier accepted pinned legacy no-SAN cert for $targetHost:$targetPort (CN=$cn)"
                )
            } else {
                DiagnosticLogger.log(
                    DiagCategory.ERROR,
                    "HostnameVerifier rejected host=$hostname port=$targetPort CN=$cn SAN=$sans"
                )
            }
            return matchesPinnedLegacyCert
        }
    }

    /**
     * 显式启用 SNI 与 TLSv1.3/TLSv1.2，并在握手成功时记录协商协议与加密套件。
     */
    private class SniEnabledSslSocketFactory(
        private val delegate: SSLSocketFactory,
        private val targetHost: String,
        private val enableHttpsEndpointId: Boolean
    ) : SSLSocketFactory() {

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket {
            return configure(delegate.createSocket(s, host ?: targetHost, port, autoClose), host ?: targetHost)
        }

        override fun createSocket(host: String?, port: Int): Socket {
            return configure(delegate.createSocket(host ?: targetHost, port), host ?: targetHost)
        }

        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket {
            return configure(delegate.createSocket(host ?: targetHost, port, localHost, localPort), host ?: targetHost)
        }

        override fun createSocket(host: InetAddress?, port: Int): Socket {
            return configure(delegate.createSocket(host, port), targetHost)
        }

        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket {
            return configure(delegate.createSocket(address, port, localAddress, localPort), targetHost)
        }

        override fun createSocket(): Socket {
            return configure(delegate.createSocket(), targetHost)
        }

        private fun configure(socket: Socket, host: String): Socket {
            if (socket is SSLSocket) {
                val supported = socket.supportedProtocols.toSet()
                val desired = listOf("TLSv1.3", "TLSv1.2").filter { it in supported }
                if (desired.isNotEmpty()) {
                    socket.enabledProtocols = desired.toTypedArray()
                }
                val params = socket.sslParameters
                if (enableHttpsEndpointId) {
                    params.endpointIdentificationAlgorithm = "HTTPS"
                }
                if (host.isNotBlank() && !host.all { it.isDigit() || it == '.' || it == ':' }) {
                    runCatching { params.serverNames = listOf(SNIHostName(host)) }
                }
                socket.sslParameters = params
                socket.addHandshakeCompletedListener { event ->
                    DiagnosticLogger.log(
                        DiagCategory.MQTT,
                        "TLS handshake ok host=$host protocol=${event.session.protocol} cipher=${event.cipherSuite}"
                    )
                }
            }
            return socket
        }
    }

    companion object {
        const val DEFAULT_HOST = "excluster4.tailgdd.com"
        const val DEFAULT_TLS_PORT = 6668
        private const val PROBE_MIN_INTERVAL_MS = 60_000L

        private val closeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "lingdong-mqtt-close").apply { isDaemon = true }
        }

        private fun logServerLeafCertificate(host: String, port: Int, cert: X509Certificate) {
            val cn = extractCommonName(cert) ?: "none"
            val sans = extractSanList(cert)
            val sanText = if (sans.isEmpty()) "none" else sans.joinToString(",")
            val issuer = cert.issuerX500Principal.name
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val validity = "${sdf.format(cert.notBefore)}..${sdf.format(cert.notAfter)}"
            val sha256 = sha256Fingerprint(cert)
            DiagnosticLogger.log(
                DiagCategory.MQTT,
                "Server leaf cert host=$host:$port CN=$cn SAN=[$sanText] Issuer=[$issuer] valid=$validity SHA256=$sha256"
            )
        }

        private fun extractCommonName(cert: X509Certificate): String? {
            val dn = cert.subjectX500Principal.name
            return dn.split(",")
                .map { it.trim() }
                .firstOrNull { it.startsWith("CN=", ignoreCase = true) }
                ?.substringAfter("=")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }

        private fun extractSanList(cert: X509Certificate): List<String> {
            return runCatching {
                cert.subjectAlternativeNames?.mapNotNull { entry ->
                    entry?.getOrNull(1)?.toString()?.takeIf { it.isNotBlank() }
                } ?: emptyList()
            }.getOrDefault(emptyList())
        }

        private fun sha256Fingerprint(cert: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            return digest.joinToString(":") { b -> String.format(Locale.US, "%02X", b) }
        }
    }
}
