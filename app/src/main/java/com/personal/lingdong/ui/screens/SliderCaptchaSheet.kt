package com.personal.lingdong.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 01_LOGIN_AND_CAPTCHA_FIX.md 滑块人机校验圆角 ModalBottomSheet：
 * - 注册桥接名称 `tailgAppJsInterface`，并在 DisposableEffect.onDispose 移除
 * - 严格域名白名单放行，禁止明文 HTTP 与忽略 SSL 错误
 * - setSmsInfo 带一次性防重入原子锁并通过 webView.post 切回主线程
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SliderCaptchaSheet(
    macCode: String,
    captchaUrl: String = DEFAULT_CAPTCHA_URL,
    onTicketReceived: (ticket: String, randstr: String) -> Unit,
    onCaptchaError: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLingDongColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnTicket by rememberUpdatedState(onTicketReceived)
    val latestOnError by rememberUpdatedState(onCaptchaError)
    var isLoading by remember { mutableStateOf(true) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    val webViewHolder = remember { AtomicReference<WebView?>(null) }
    val submittedLock = remember { AtomicBoolean(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val v = webViewHolder.get() ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> runCatching { v.onResume() }
                Lifecycle.Event.ON_PAUSE -> runCatching { v.onPause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webViewHolder.getAndSet(null)?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.onPause()
                    view.removeJavascriptInterface(JS_BRIDGE_NAME)
                    view.webViewClient = WebViewClient()
                    view.loadUrl("about:blank")
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.removeAllViews()
                    view.destroy()
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.bgSurface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "安全滑块验证",
                    style = LingDongType.CardTitle,
                    color = colors.textPrimary
                )
                TextButton(onClick = onDismiss) {
                    Text("取消", color = colors.textSecondary)
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.accentElectric,
                    trackColor = colors.bgSurfaceElevated
                )
            }

            if (!inlineError.isNullOrBlank()) {
                Text(
                    text = inlineError.orEmpty(),
                    style = LingDongType.Caption,
                    color = colors.danger,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                factory = { context ->
                    WebView(context).apply {
                        webViewHolder.set(this)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_NO_CACHE
                        }

                        val jsInterface = object {
                            @JavascriptInterface
                            fun getAppLoginToken(): String = ""

                            @JavascriptInterface
                            fun getDeviceId(): String = macCode

                            @JavascriptInterface
                            fun setError(msg: String?) {
                                val text = msg
                                    ?.replace(Regex("[\\r\\n\\t]+"), " ")
                                    ?.trim()
                                    ?.take(120)
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "滑块验证失败，请重试"
                                post {
                                    inlineError = text
                                    latestOnError(text)
                                }
                            }

                            @JavascriptInterface
                            fun setSmsInfo(jsonStr: String?) {
                                if (jsonStr.isNullOrBlank() || jsonStr.length > 4096) return
                                val parsed = runCatching {
                                    Json.parseToJsonElement(jsonStr) as? JsonObject
                                }.getOrNull() ?: return

                                val ticket = (parsed["ticket"] as? JsonPrimitive)?.content?.trim().orEmpty()
                                val randstr = (parsed["randstr"] as? JsonPrimitive)?.content?.trim().orEmpty()
                                if (ticket.isBlank() || ticket.length > 512 || randstr.isBlank() || randstr.length > 128) return

                                post {
                                    val currentHost = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
                                    if (!isAllowedDomain(currentHost)) return@post
                                    if (submittedLock.compareAndSet(false, true)) {
                                        latestOnTicket(ticket, randstr)
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun setToken(token: String?) {
                                // 预留空实现，严禁打印任何敏感令牌
                            }
                        }

                        addJavascriptInterface(jsInterface, JS_BRIDGE_NAME)

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return true
                                val scheme = uri.scheme?.lowercase()
                                val host = uri.host?.lowercase().orEmpty()
                                if (scheme != "https") return true
                                return !isAllowedDomain(host)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    isLoading = false
                                    inlineError = "滑块页面加载失败（${error?.description ?: "网络异常"}），请检查网络后重试"
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?
                            ) {
                                // 严禁调用 handler.proceed() 绕过 SSL 校验
                                handler?.cancel()
                                isLoading = false
                                inlineError = "TLS 安全校验未通过，已终止加载"
                            }
                        }

                        val safeInitialUrl = runCatching {
                            val u = Uri.parse(captchaUrl)
                            val ok = u.scheme.equals("https", ignoreCase = true) &&
                                isAllowedDomain(u.host?.lowercase().orEmpty())
                            if (ok) captchaUrl else DEFAULT_CAPTCHA_URL
                        }.getOrDefault(DEFAULT_CAPTCHA_URL)
                        loadUrl(safeInitialUrl)
                    }
                }
            )
        }
    }
}

private fun isAllowedDomain(host: String): Boolean {
    if (host.isBlank()) return false
    return ALLOWED_DOMAINS.any { domain ->
        host == domain || host.endsWith(".$domain")
    }
}

private const val JS_BRIDGE_NAME = "tailgAppJsInterface"
const val DEFAULT_CAPTCHA_URL = "https://www.tailgdd.com/document/appCode.html"

private val ALLOWED_DOMAINS = listOf(
    "tailgdd.com",
    "253.com",
    "qq.com",
    "qcloud.com",
    "gtimg.com",
    "tencentcs.com",
    "tencent.com"
)
