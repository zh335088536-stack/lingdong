package com.personal.lingdong.data.network

import com.personal.lingdong.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val hasUpdate: Boolean
)

/**
 * 轻量级 GitHub Releases 版本检查器：
 * 对比 BuildConfig.VERSION_NAME 与最新 Release tag，有新版时引导通过系统浏览器下载正式签名 APK。
 */
object AppUpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/zh335088536-stack/lingdong/releases/latest"
    private const val FALLBACK_RELEASES_URL =
        "https://github.com/zh335088536-stack/lingdong/releases"
    private val ALLOWED_RELEASE_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    internal fun sanitizeReleaseUrl(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val parsed = clean.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps) return null
        val host = parsed.host.lowercase()
        val allowed = ALLOWED_RELEASE_HOSTS.any { it == host || host.endsWith(".$it") }
        return if (allowed) parsed.toString() else null
    }

    suspend fun checkLatestRelease(): Result<AppReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LingDong-Android/${BuildConfig.VERSION_NAME}")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("检查更新失败（HTTP ${resp.code}）")
                }
                val body = resp.body?.string().orEmpty()
                val obj = JSONObject(body)
                val tag = obj.optString("tag_name").trim()
                val title = obj.optString("name").trim().ifBlank { tag }
                val notes = obj.optString("body").trim()
                val htmlUrl = sanitizeReleaseUrl(obj.optString("html_url")) ?: FALLBACK_RELEASES_URL

                var apkUrl: String? = null
                val assets = obj.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = sanitizeReleaseUrl(asset.optString("browser_download_url"))
                            if (apkUrl != null) break
                        }
                    }
                }

                AppReleaseInfo(
                    tagName = tag,
                    title = title,
                    releaseNotes = notes,
                    htmlUrl = htmlUrl,
                    apkDownloadUrl = apkUrl,
                    hasUpdate = isNewerVersion(remoteTag = tag, currentVersion = BuildConfig.VERSION_NAME)
                )
            }
        }
    }

    internal fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseSemver(remoteTag)
        val current = parseSemver(currentVersion)
        for (i in 0 until 3) {
            if (remote[i] != current[i]) return remote[i] > current[i]
        }
        return false
    }

    private fun parseSemver(raw: String): IntArray {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        val parts = clean.split(".")
        return IntArray(3) { idx -> parts.getOrNull(idx)?.toIntOrNull() ?: 0 }
    }
}
