package com.personal.lingdong.data.ble

import com.personal.lingdong.BuildConfig
import com.personal.lingdong.data.model.BleProtocolType
import com.personal.lingdong.data.model.VehicleCommand
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 78 帧与 85 帧（FEE5 / FEB5 / FEB6）BLE 协议编解码器，严格对齐开源项目 100pangci/TL-key：
 * - 所有帧采用 AES/ECB/NoPadding（16 字节对齐），明文与密文均通过大写十六进制表达；
 * - 互操作 AES 协议常量不硬编码在仓库内，构建期通过 local.properties 或环境变量按需注入；
 * - QGJ（modelType 8 / 283）不使用 AES，不受本配置影响。
 */
object Fee5HexCodec {
    private const val DIGITS = "0123456789ABCDEF"

    fun encode(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = DIGITS[v ushr 4]
            out[i * 2 + 1] = DIGITS[v and 0x0F]
        }
        return String(out)
    }

    fun decode(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "hex length must be even" }
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "invalid hex string" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}

object Fee5PacketCodec {
    fun encryptHex(keyHex: String, plainHex: String): ByteArray {
        val key = Fee5HexCodec.decode(keyHex)
        val plain = Fee5HexCodec.decode(plainHex)
        require(plain.isNotEmpty() && plain.size % 16 == 0) { "plaintext must be non-empty and 16-byte aligned" }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(plain)
    }

    fun decryptHex(keyHex: String, cipherBytes: ByteArray): String {
        require(cipherBytes.isNotEmpty() && cipherBytes.size % 16 == 0) { "ciphertext must be non-empty and 16-byte aligned" }
        val key = Fee5HexCodec.decode(keyHex)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return Fee5HexCodec.encode(cipher.doFinal(cipherBytes))
    }
}

object Fee5AuthCodec {
    fun hex8(decimal: String): String {
        val value = decimal.trim().toLongOrNull()
            ?: throw IllegalArgumentException("凭据不是有效十进制整数")
        require(value in 0L..0xFFFF_FFFFL) { "凭据超出无符号 32 位整数范围" }
        return String.format(Locale.ROOT, "%08X", value)
    }

    fun tokenFrom(hex: String): String {
        require(hex.length >= 16) { "BLE token 帧长度异常" }
        return hex.substring(8, 16)
    }

    fun statusFrom(hex: String): String {
        require(hex.length >= 10) { "BLE 状态帧长度异常" }
        return hex.substring(8, 10)
    }
}

object Fee5ProtocolKeys {
    fun resolveKey(protocol: BleProtocolType, modelType: Int?): String? {
        val raw = when (protocol) {
            BleProtocolType.FRAME_78 -> decodeEncKey("PROTOCOL_78_KEY", BuildConfig.PROTOCOL_78_KEY_ENC)
            BleProtocolType.FRAME_85 -> when (modelType) {
                3, 401 -> decodeEncKey("PROTOCOL_85_BB", BuildConfig.PROTOCOL_85_BB_ENC)
                10, 14, 928 -> decodeEncKey("PROTOCOL_85_JW", BuildConfig.PROTOCOL_85_JW_ENC)
                1501 -> decodeEncKey("PROTOCOL_85_JD", BuildConfig.PROTOCOL_85_JD_ENC)
                1601 -> decodeEncKey("PROTOCOL_85_AX", BuildConfig.PROTOCOL_85_AX_ENC)
                1701 -> decodeEncKey("PROTOCOL_85_HJ", BuildConfig.PROTOCOL_85_HJ_ENC)
                2103 -> decodeEncKey("PROTOCOL_85_XL", BuildConfig.PROTOCOL_85_XL_ENC)
                2201 -> decodeEncKey("PROTOCOL_85_YY", BuildConfig.PROTOCOL_85_YY_ENC)
                else -> decodeEncKey("PROTOCOL_85_BB", BuildConfig.PROTOCOL_85_BB_ENC).takeIf(::isValidKey)
                    ?: decodeEncKey("PROTOCOL_85_JW", BuildConfig.PROTOCOL_85_JW_ENC)
            }
            BleProtocolType.QGJ -> ""
        }.trim()
        return raw.takeIf(::isValidKey)
    }

    internal fun decodeEncKey(keyName: String, encoded: ByteArray): String {
        if (encoded.size != 16) return ""
        val seed = keyName.hashCode()
        val sb = StringBuilder(32)
        for (idx in 0 until 16) {
            val mask = ((seed + idx * 31) xor 0x5A) and 0xFF
            val plain = (encoded[idx].toInt() and 0xFF) xor mask
            sb.append(String.format(Locale.US, "%02X", plain))
        }
        return sb.toString()
    }

    fun isValidKey(key: String): Boolean =
        key.length == 32 && key.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

sealed interface Fee5Event {
    data class Token(val token: String) : Fee5Event
    data object AuthSuccess : Fee5Event
    data object AuthFailed : Fee5Event
    data class Ack(val command: VehicleCommand, val success: Boolean) : Fee5Event
    data class Unknown(val length: Int) : Fee5Event
}

/**
 * 78 帧与 85 帧协议引擎（统一封装 Token 请求、85 帧登录、控车帧与回包解析）。
 */
class Fee5ProtocolEngine(
    val protocol: BleProtocolType,
    private val aesKeyHex: String
) {
    init {
        require(protocol == BleProtocolType.FRAME_78 || protocol == BleProtocolType.FRAME_85) {
            "Fee5ProtocolEngine only supports FRAME_78 or FRAME_85"
        }
        require(Fee5ProtocolKeys.isValidKey(aesKeyHex)) { "invalid 32-hex AES key" }
    }

    val requiresLogin: Boolean
        get() = protocol == BleProtocolType.FRAME_85

    fun buildTokenRequest(): ByteArray {
        val plain = if (protocol == BleProtocolType.FRAME_78) TOKEN_REQ_78 else TOKEN_REQ_85
        return Fee5PacketCodec.encryptHex(aesKeyHex, plain)
    }

    fun buildLogin(token: String, passwordDecimal: String, uidDecimal: String): ByteArray? {
        if (!requiresLogin) return null
        require(token.length == 8) { "BLE token 长度异常" }
        val plain = LOGIN_HEADER_85 +
            Fee5AuthCodec.hex8(passwordDecimal) +
            Fee5AuthCodec.hex8(uidDecimal) +
            token
        return Fee5PacketCodec.encryptHex(aesKeyHex, plain)
    }

    fun buildCommand(command: VehicleCommand, token: String): ByteArray {
        require(token.length == 8) { "BLE token 长度异常" }
        val plain = if (protocol == BleProtocolType.FRAME_78) {
            val op = when (command) {
                VehicleCommand.START -> "06"
                VehicleCommand.STOP -> "07"
                VehicleCommand.LOCK -> "01"
                VehicleCommand.UNLOCK -> "02"
                VehicleCommand.OPEN_CUSHION -> "05"
                VehicleCommand.SEARCH -> "08"
            }
            CMD_PREFIX_78 + op + "00" + FILLER_78 + token
        } else {
            val prefix = when (command) {
                VehicleCommand.START -> CMD_85_START
                VehicleCommand.STOP -> CMD_85_STOP
                VehicleCommand.LOCK -> CMD_85_LOCK
                VehicleCommand.UNLOCK -> CMD_85_UNLOCK
                VehicleCommand.SEARCH -> CMD_85_SEARCH
                VehicleCommand.OPEN_CUSHION -> CMD_85_SEAT
            }
            prefix + token
        }
        return Fee5PacketCodec.encryptHex(aesKeyHex, plain)
    }

    fun parseIncoming(cipherBytes: ByteArray): Fee5Event {
        if (cipherBytes.isEmpty() || cipherBytes.size % 16 != 0) {
            return Fee5Event.Unknown(cipherBytes.size)
        }
        val hex = Fee5PacketCodec.decryptHex(aesKeyHex, cipherBytes)
        return if (protocol == BleProtocolType.FRAME_78) {
            parse78(hex, cipherBytes.size)
        } else {
            parse85(hex, cipherBytes.size)
        }
    }

    private fun parse78(hex: String, rawLen: Int): Fee5Event {
        if (hex.startsWith(TOKEN_REPLY_78)) {
            return Fee5Event.Token(Fee5AuthCodec.tokenFrom(hex))
        }
        // 先判成功：断电成功 07FF0B02 也以 07FF 开头
        val okCmd = when {
            hex.startsWith("060B02") -> VehicleCommand.START
            hex.startsWith("07FF0B02") -> VehicleCommand.STOP
            hex.startsWith("010B01") -> VehicleCommand.LOCK
            hex.startsWith("020B02") -> VehicleCommand.UNLOCK
            hex.startsWith("0501") -> VehicleCommand.OPEN_CUSHION
            hex.startsWith("0801") -> VehicleCommand.SEARCH
            else -> null
        }
        if (okCmd != null) return Fee5Event.Ack(okCmd, true)

        val failCmd = when {
            hex.startsWith("06FF") -> VehicleCommand.START
            hex.startsWith("07FF") -> VehicleCommand.STOP
            hex.startsWith("01FF") -> VehicleCommand.LOCK
            hex.startsWith("02FF") -> VehicleCommand.UNLOCK
            hex.startsWith("05FF") -> VehicleCommand.OPEN_CUSHION
            hex.startsWith("08FF") -> VehicleCommand.SEARCH
            else -> null
        }
        if (failCmd != null) return Fee5Event.Ack(failCmd, false)
        return Fee5Event.Unknown(rawLen)
    }

    private fun parse85(hex: String, rawLen: Int): Fee5Event {
        return when {
            hex.startsWith(TOKEN_REPLY_85) -> Fee5Event.Token(Fee5AuthCodec.tokenFrom(hex))
            hex.startsWith(AUTH_REPLY_85) -> {
                if (Fee5AuthCodec.statusFrom(hex) == "01") Fee5Event.AuthSuccess
                else Fee5Event.AuthFailed
            }
            hex.startsWith(REPLY_85_START) -> Fee5Event.Ack(VehicleCommand.START, Fee5AuthCodec.statusFrom(hex) == "01")
            hex.startsWith(REPLY_85_STOP) -> Fee5Event.Ack(VehicleCommand.STOP, Fee5AuthCodec.statusFrom(hex) == "01")
            hex.startsWith(REPLY_85_LOCK) -> Fee5Event.Ack(VehicleCommand.LOCK, Fee5AuthCodec.statusFrom(hex) == "01")
            hex.startsWith(REPLY_85_UNLOCK) -> Fee5Event.Ack(VehicleCommand.UNLOCK, Fee5AuthCodec.statusFrom(hex) == "01")
            hex.startsWith(REPLY_85_SEARCH) -> Fee5Event.Ack(VehicleCommand.SEARCH, Fee5AuthCodec.statusFrom(hex) == "01")
            hex.startsWith(REPLY_85_SEAT) -> Fee5Event.Ack(VehicleCommand.OPEN_CUSHION, Fee5AuthCodec.statusFrom(hex) == "01")
            else -> Fee5Event.Unknown(rawLen)
        }
    }

    companion object {
        const val TOKEN_REQ_78 = "780000002D1A683D48271A18316E471A"
        const val TOKEN_REPLY_78 = "78000000"
        private const val CMD_PREFIX_78 = "7803C2"
        private const val FILLER_78 = "11111111111111"

        const val TOKEN_REQ_85 = "850000002EC97FA3518DBFE04A6F5B12"
        const val TOKEN_REPLY_85 = "85000000"
        const val LOGIN_HEADER_85 = "850A4A11"
        const val AUTH_REPLY_85 = "8503B511"

        private const val CMD_85_START = "85034A2200123456789ABCDE"
        private const val CMD_85_STOP = "85034A2300123456789ABCDE"
        private const val CMD_85_LOCK = "85034A2000123456789ABCDE"
        private const val CMD_85_UNLOCK = "85034A2100123456789ABCDE"
        private const val CMD_85_SEARCH = "85034A2500123456789ABCDE"
        private const val CMD_85_SEAT = "85034A2400123456789ABCDE"

        private const val REPLY_85_START = "8503B522"
        private const val REPLY_85_STOP = "8503B523"
        private const val REPLY_85_LOCK = "8503B520"
        private const val REPLY_85_UNLOCK = "8503B521"
        private const val REPLY_85_SEARCH = "8503B525"
        private const val REPLY_85_SEAT = "8503B524"
    }
}
