package com.personal.lingdong.data

import android.content.Context
import android.os.Build
import com.personal.lingdong.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class DiagCategory(val tag: String, val label: String) {
    ALL("ALL", "全部"),
    ERROR("ERROR", "错误"),
    NET("NET", "网络"),
    MQTT("MQTT", "MQTT"),
    BLE("BLE", "BLE"),
    INFO("INFO", "常规")
}

/**
 * 内置「自动脱敏调试日志中心」：
 * - 写入 filesDir/logs/lingdong_diag.log，超过 5 MB 自动滚动截断保留最新内容
 * - 写入前强制脱敏所有凭据、手机号、设备标识与精确经纬度
 * - 注册全局 UncaughtExceptionHandler 捕获崩溃堆栈
 */
object DiagnosticLogger {

    private const val LOG_DIR = "logs"
    private const val LOG_FILE = "lingdong_diag.log"
    private const val EXPORT_FILE = "lingdong_diag_export.txt"
    private const val MAX_BYTES = 5L * 1024L * 1024L // 5 MB

    private val lock = Any()
    private val tsFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            .withZone(ZoneId.systemDefault())

    private fun nowFormatted(): String = tsFormatter.format(Instant.now())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    var verboseEnabled: Boolean = false

    private val authBearerRegex = Regex(
        pattern = """(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{6,}"""
    )
    private val passwordInfoObjRegex = Regex(
        pattern = """(?i)("?passwordInfo"?\s*[:=]\s*)(\{[^{}]*\}|\[[^\[\]]*\])"""
    )
    private val sensitiveKeyValueRegex = Regex(
        pattern = """(?i)(?<![A-Za-z0-9_])("?(?:authorization|token|phone|smsCode|imei|imeiGps|vin|frame|iccId|iccid|mqUsername|mqPassword|btPin|password|passwordInfo|linkCode|captchaPassToken|ticket|randstr|regeoKey|apiKey|key|uid|userId|macCode)"?\s*[:=]\s*)("[^"]*"|[^\s,}&]+)""",
        option = RegexOption.IGNORE_CASE
    )
    private val schemaTypeLiteralRegex = Regex("""^(?:Str|Obj|Num|Bool|Null|Arr\(\d+\)|true|false)$""")
    private val mqttImeiTopicRegex = Regex("""(S_APP/[A-Za-z0-9_]+/)\d{10,20}""")
    private val bareImeiRegex = Regex("""(?<!\d)\d{15}(?!\d)""")
    private val mobilePhoneRegex = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")
    private val fullMacAddressRegex = Regex("""(?i)(?<![0-9a-f:])(?:[0-9a-f]{2}:){5}[0-9a-f]{2}(?![0-9a-f:])""")
    private val coordPairRegex = Regex("""(?<!\d)-?\d{1,3}\.\d{4,}\s*[,，]\s*-?\d{1,3}\.\d{4,}(?!\d)""")
    private val latLngFieldRegex = Regex(
        pattern = """(?i)("?(?:lat|lng|latitude|longitude)"?\s*[:=]\s*)("?-?\d{1,3}\.\d+"?)"""
    )

    fun init(context: Context, verbose: Boolean = false) {
        appContext = context.applicationContext
        verboseEnabled = verbose
        installCrashHandler()
        log(DiagCategory.INFO, "DiagnosticLogger initialized (verbose=$verbose)")
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                log(
                    DiagCategory.ERROR,
                    "UNCAUGHT CRASH on thread=${thread.name}: ${throwable.javaClass.simpleName}: ${throwable.message}\n$sw",
                    forceWrite = true
                )
            } catch (_: Throwable) {
                // 避免日志本身引发二次异常
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    fun log(category: DiagCategory, rawMessage: String, forceWrite: Boolean = false) {
        val ctx = appContext ?: return
        val sanitized = redact(rawMessage)
        val line = "${nowFormatted()} [${category.tag}] $sanitized\n"
        synchronized(lock) {
            try {
                val file = getLogFile(ctx)
                file.parentFile?.mkdirs()
                file.appendText(line, Charsets.UTF_8)
                if (file.length() > MAX_BYTES) {
                    trimToHalf(file)
                }
            } catch (_: Exception) {
                // 静默忽略 IO 错误，不影响主流程
            }
        }
    }

    fun logVerbose(category: DiagCategory, rawMessage: String) {
        if (!verboseEnabled) return
        log(category, rawMessage, forceWrite = true)
    }

    fun redact(input: String): String {
        var out = input
        out = authBearerRegex.replace(out) { m -> "${m.groupValues[1]} <redacted>" }
        out = passwordInfoObjRegex.replace(out) { m -> "${m.groupValues[1]}<redacted>" }
        out = sensitiveKeyValueRegex.replace(out) { m ->
            val v = m.groupValues[2].trim('"')
            if (schemaTypeLiteralRegex.matches(v)) m.value else "${m.groupValues[1]}<redacted>"
        }
        out = mqttImeiTopicRegex.replace(out) { m -> "${m.groupValues[1]}<redacted>" }
        out = latLngFieldRegex.replace(out) { m -> "${m.groupValues[1]}<redacted>" }
        out = coordPairRegex.replace(out, "<redacted>")
        out = fullMacAddressRegex.replace(out, "<redacted-mac>")
        out = mobilePhoneRegex.replace(out, "<redacted>")
        out = bareImeiRegex.replace(out, "<redacted-imei>")
        return out
    }

    fun readLines(filter: DiagCategory = DiagCategory.ALL, maxLines: Int = 300): List<String> {
        val ctx = appContext ?: return emptyList()
        synchronized(lock) {
            val file = getLogFile(ctx)
            if (!file.exists()) return emptyList()
            val all = runCatching { file.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            val filtered = when (filter) {
                DiagCategory.ALL -> all
                else -> all.filter { it.contains("[${filter.tag}]") }
            }
            return filtered.takeLast(maxLines)
        }
    }

    fun buildDeviceHeader(): String {
        return buildString {
            appendLine("=== LingDong Diagnostic Log ===")
            appendLine("App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.BRAND} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ExportedAt: ${nowFormatted()}")
            appendLine("===============================")
        }
    }

    fun buildCopyText(lastN: Int = 100): String {
        val lines = readLines(DiagCategory.ALL, maxLines = lastN)
        return buildDeviceHeader() + if (lines.isEmpty()) "(暂无日志记录)" else lines.joinToString("\n")
    }

    fun prepareExportTxtFile(context: Context): File? {
        synchronized(lock) {
            return try {
                val dir = File(context.filesDir, LOG_DIR).apply { mkdirs() }
                val exportFile = File(dir, EXPORT_FILE)
                val lines = readLines(DiagCategory.ALL, maxLines = 2000)
                val content = buildDeviceHeader() + lines.joinToString("\n")
                exportFile.writeText(content, Charsets.UTF_8)
                exportFile
            } catch (_: Exception) {
                null
            }
        }
    }

    fun clearLogs() {
        val ctx = appContext ?: return
        synchronized(lock) {
            runCatching {
                val file = getLogFile(ctx)
                if (file.exists()) file.writeText("", Charsets.UTF_8)
                val exportFile = File(File(ctx.filesDir, LOG_DIR), EXPORT_FILE)
                if (exportFile.exists()) exportFile.delete()
            }
        }
    }

    private fun getLogFile(context: Context): File {
        return File(File(context.filesDir, LOG_DIR), LOG_FILE)
    }

    private fun trimToHalf(file: File) {
        val bytes = file.readBytes()
        val keepFrom = (bytes.size / 2).coerceAtLeast(0)
        // 对齐到下一个换行符避免截断半行
        var idx = keepFrom
        while (idx < bytes.size && bytes[idx] != '\n'.code.toByte()) {
            idx++
        }
        val start = if (idx < bytes.size) idx + 1 else keepFrom
        file.writeBytes(bytes.copyOfRange(start, bytes.size))
    }
}
