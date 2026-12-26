package com.personal.lingdong.data.ble

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattService
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.model.BleProtocolType
import com.personal.lingdong.data.model.VehicleCommand
import java.util.Locale
import java.util.UUID

/**
 * 参考开源项目 100pangci/TL-key 对齐的台铃多协议 GATT Service / Characteristic UUID 常量。
 */
object BleUuids {
    // 78 帧与 85 帧共用主通道
    val SERVICE_FEE5: UUID = UUID.fromString("0000fee5-0000-1000-8000-00805f9b34fb")
    val CHAR_FEB5: UUID = UUID.fromString("0000feb5-0000-1000-8000-00805f9b34fb")
    val CHAR_FEB6: UUID = UUID.fromString("0000feb6-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // 85 帧与 QGJ 扩展 ECU 通道（fcc1 / fbb1）
    val SERVICE_FCC0: UUID = UUID.fromString("0000fcc0-0000-1000-8000-00805f9b34fb")
    val CHAR_FCC1: UUID = UUID.fromString("0000fcc1-0000-1000-8000-00805f9b34fb")
    val CHAR_FBB1: UUID = UUID.fromString("0000fbb1-0000-1000-8000-00805f9b34fb")

    // QGJ（Kuyi）V2：service feb0 + write feb1 + indicate feb2
    val SERVICE_QGJ_V2: UUID = UUID.fromString("0000feb0-0000-1000-8000-00805f9b34fb")
    val CHAR_QGJ_V2_TX: UUID = UUID.fromString("0000feb1-0000-1000-8000-00805f9b34fb")
    val CHAR_QGJ_V2_RX: UUID = UUID.fromString("0000feb2-0000-1000-8000-00805f9b34fb")

    // QGJ（Kuyi）V1：service ffe1 + write fee2 + indicate fee3
    val SERVICE_QGJ_V1: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
    val CHAR_QGJ_V1_TX: UUID = UUID.fromString("0000fee2-0000-1000-8000-00805f9b34fb")
    val CHAR_QGJ_V1_RX: UUID = UUID.fromString("0000fee3-0000-1000-8000-00805f9b34fb")

    // QGJ GPS / 仪表通道：fe01 + fe02(write) + fe03(notify/indicate)
    val SERVICE_QGJ_GPS: UUID = UUID.fromString("0000fe01-0000-1000-8000-00805f9b34fb")
    val CHAR_QGJ_GPS_TX: UUID = UUID.fromString("0000fe02-0000-1000-8000-00805f9b34fb")
    val CHAR_QGJ_GPS_RX: UUID = UUID.fromString("0000fe03-0000-1000-8000-00805f9b34fb")
}

data class GattProtocolMatch(
    val protocol: BleProtocolType,
    val serviceUuidPrefix: String,
    val variantLabel: String
)

/**
 * 模块化蓝牙近场协议自动探测与帧编码器（支持 78 帧 / 85 帧 / QGJ 协议）。
 */
object BleProtocolCodec {

    private val LEGACY_78_MODEL_TYPES = setOf(1, 2)
    private val NEW_85_MODEL_TYPES = setOf(3, 10, 14, 401, 928, 1501, 1601, 1701, 2103, 2201)
    private val QGJ_MODEL_TYPES = setOf(8, 283)

    /**
     * 连接前根据 carStatus 返回的 modelType / isThinkRideBLE / linkCode / passwordInfo 做初步协议推断。
     * 注意：此结果仅作为连接前预判，GATT 连接后将以 onServicesDiscovered 实测结果为准。
     */
    fun inferPreliminaryProtocol(
        modelType: Int?,
        isThinkRideBLE: Boolean?,
        linkCode: String?,
        hasPasswordInfo: Boolean
    ): BleProtocolType? {
        return when {
            modelType != null && modelType in QGJ_MODEL_TYPES -> BleProtocolType.QGJ
            modelType != null && modelType in NEW_85_MODEL_TYPES -> BleProtocolType.FRAME_85
            modelType != null && modelType in LEGACY_78_MODEL_TYPES -> BleProtocolType.FRAME_78
            isThinkRideBLE == true || hasPasswordInfo || !linkCode.isNullOrBlank() -> BleProtocolType.FRAME_85
            else -> null
        }
    }

    /**
     * 在 GATT onServicesDiscovered 中按实际枚举到的 Service / Characteristic UUID 自动匹配协议。
     */
    fun detectProtocolFromGattServices(
        services: List<BluetoothGattService>,
        preliminaryHint: BleProtocolType? = null
    ): GattProtocolMatch? {
        if (services.isEmpty()) return null

        val serviceMap = services.associateBy { it.uuid }

        // 1. 优先匹配 QGJ V2 (feb0 + feb1/feb2)
        serviceMap[BleUuids.SERVICE_QGJ_V2]?.let { svc ->
            val hasTxRx = svc.getCharacteristic(BleUuids.CHAR_QGJ_V2_TX) != null ||
                svc.getCharacteristic(BleUuids.CHAR_QGJ_V2_RX) != null
            if (hasTxRx) {
                return GattProtocolMatch(
                    protocol = BleProtocolType.QGJ,
                    serviceUuidPrefix = shortUuidPrefix(svc.uuid),
                    variantLabel = "QGJ-V2"
                )
            }
        }

        // 2. 匹配 QGJ V1 (ffe1 + fee2/fee3)
        serviceMap[BleUuids.SERVICE_QGJ_V1]?.let { svc ->
            val hasTxRx = svc.getCharacteristic(BleUuids.CHAR_QGJ_V1_TX) != null ||
                svc.getCharacteristic(BleUuids.CHAR_QGJ_V1_RX) != null
            if (hasTxRx) {
                return GattProtocolMatch(
                    protocol = BleProtocolType.QGJ,
                    serviceUuidPrefix = shortUuidPrefix(svc.uuid),
                    variantLabel = "QGJ-V1"
                )
            }
        }

        // 3. 优先匹配 78 / 85 帧主通道 (fee5 + feb5/feb6)
        // 注意：部分 85 帧中控（如 modelType=3）会同时广播 0000fee5 与 0000fe01(GPS/仪表)，
        // 因此 fee5 必须排在 fe01 之前，避免被误判为 QGJ-GPS。
        serviceMap[BleUuids.SERVICE_FEE5]?.let { svc ->
            val hasTxRx = svc.getCharacteristic(BleUuids.CHAR_FEB5) != null ||
                svc.getCharacteristic(BleUuids.CHAR_FEB6) != null
            if (hasTxRx) {
                val hasFcc0 = serviceMap[BleUuids.SERVICE_FCC0]?.let { ecu ->
                    ecu.getCharacteristic(BleUuids.CHAR_FCC1) != null ||
                        ecu.getCharacteristic(BleUuids.CHAR_FBB1) != null
                } == true
                val resolved = when {
                    preliminaryHint == BleProtocolType.FRAME_85 || hasFcc0 -> BleProtocolType.FRAME_85
                    preliminaryHint == BleProtocolType.FRAME_78 -> BleProtocolType.FRAME_78
                    else -> BleProtocolType.FRAME_85
                }
                val variant = if (resolved == BleProtocolType.FRAME_85) {
                    if (hasFcc0) "85-FEE5+FCC0" else "85-FEE5"
                } else {
                    "78-FEE5"
                }
                return GattProtocolMatch(
                    protocol = resolved,
                    serviceUuidPrefix = shortUuidPrefix(svc.uuid),
                    variantLabel = variant
                )
            }
        }

        // 4. 兜底匹配 QGJ GPS/仪表通道 (fe01 + fe02/fe03)
        serviceMap[BleUuids.SERVICE_QGJ_GPS]?.let { svc ->
            val hasTxRx = svc.getCharacteristic(BleUuids.CHAR_QGJ_GPS_TX) != null ||
                svc.getCharacteristic(BleUuids.CHAR_QGJ_GPS_RX) != null
            if (hasTxRx) {
                return GattProtocolMatch(
                    protocol = BleProtocolType.QGJ,
                    serviceUuidPrefix = shortUuidPrefix(svc.uuid),
                    variantLabel = "QGJ-GPS"
                )
            }
        }

        return null
    }

    fun shortUuidPrefix(uuid: UUID?): String {
        val raw = uuid?.toString()?.lowercase(Locale.US) ?: return "none"
        return raw.substringBefore('-').take(8)
    }

    fun gattStatusName(status: Int): String = when (status) {
        BluetoothGatt.GATT_SUCCESS -> "GATT_SUCCESS"
        8 -> "GATT_CONN_TIMEOUT"
        19 -> "GATT_CONN_TERMINATE_PEER_USER"
        22 -> "GATT_CONN_TERMINATE_LOCAL_HOST"
        62 -> "GATT_CONN_FAIL_ESTABLISH"
        133 -> "GATT_ERROR_133"
        257 -> "GATT_FAILURE"
        else -> "GATT_STATUS_$status"
    }

    // ==================== QGJ (Kuyi V1 / V2) 协议编解码（对齐 100pangci/TL-key） ====================

    enum class QgjVariant { V1, V2 }

    data class QgjFrame(
        val variant: QgjVariant,
        val commandId: Int,
        val payload: ByteArray,
        val errorCode: Int? = null
    ) {
        fun matches(expectedVariant: QgjVariant, expectedCommandId: Int): Boolean {
            if (variant != expectedVariant) return false
            if (commandId == expectedCommandId) return true
            return errorCode != null && when (variant) {
                QgjVariant.V1 -> (commandId ushr 12) == 0x0F
                QgjVariant.V2 -> commandId == -1
            }
        }
    }

    const val QGJ_CMD_V1_LOGIN = 4098
    const val QGJ_CMD_V1_SET_STATUS = 8193
    const val QGJ_CMD_V2_LOGIN = 4097
    const val QGJ_CMD_V2_SET_STATUS = 4098

    private const val QGJ_HEADER_V1 = 0xA5
    private const val QGJ_HEADER_V2 = 0xA7

    fun qgjOpCode(command: VehicleCommand): Int = when (command) {
        VehicleCommand.UNLOCK -> 1       // DeviceOutSafe
        VehicleCommand.LOCK -> 2         // DeviceSetSafe
        VehicleCommand.START -> 3        // DeviceOpenEleDoor
        VehicleCommand.STOP -> 4         // DeviceCloseEleDoor
        VehicleCommand.OPEN_CUSHION -> 7 // DeviceOpenSeat
        VehicleCommand.SEARCH -> 8       // DeviceFindBike
    }

    fun buildQgjFrame(variant: QgjVariant, commandId: Int, payload: ByteArray): ByteArray {
        val header = if (variant == QgjVariant.V2) QGJ_HEADER_V2 else QGJ_HEADER_V1
        val lengthField = if (variant == QgjVariant.V2) payload.size + 2 else payload.size + 6
        return ByteArray(6 + payload.size).also { out ->
            out[0] = header.toByte()
            out[1] = 0
            out[2] = (lengthField ushr 8).toByte()
            out[3] = lengthField.toByte()
            out[4] = (commandId ushr 8).toByte()
            out[5] = commandId.toByte()
            payload.copyInto(out, 6)
        }
    }

    enum class QgjAuthEncoding(val tag: String) {
        U32_BE_UID_BE("u32be"),
        U32_LE_UID_LE("u32le"),
        U32_LE_UID_BE("u32le_uidbe"),
        U32_BE_UID_ZERO("u32be_uid0"),
        BCD4_UID_BE("bcd"),
        HEX4_UID_BE("hex4_uidbe"),
        ASCII4_UID_BE("ascii4_uidbe")
    }

    fun buildQgjLoginFrame(
        variant: QgjVariant,
        passwordRaw: String,
        uidDecimal: String,
        encoding: QgjAuthEncoding = QgjAuthEncoding.U32_BE_UID_BE
    ): ByteArray? {
        val cleanPw = passwordRaw.trim()
        if (cleanPw.isBlank()) return null

        val pwBytes: ByteArray = when (encoding) {
            QgjAuthEncoding.U32_BE_UID_BE,
            QgjAuthEncoding.U32_BE_UID_ZERO -> {
                val pwVal = cleanPw.toLongOrNull()?.toInt() ?: return null
                int32Be(pwVal)
            }
            QgjAuthEncoding.U32_LE_UID_LE,
            QgjAuthEncoding.U32_LE_UID_BE -> {
                val pwVal = cleanPw.toLongOrNull()?.toInt() ?: return null
                int32Le(pwVal)
            }
            QgjAuthEncoding.BCD4_UID_BE -> {
                if (!cleanPw.all { it.isDigit() }) return null
                val digits8 = cleanPw.takeLast(8).padStart(8, '0')
                ByteArray(4) { i ->
                    val hi = digits8[i * 2] - '0'
                    val lo = digits8[i * 2 + 1] - '0'
                    ((hi shl 4) or lo).toByte()
                }
            }
            QgjAuthEncoding.HEX4_UID_BE -> {
                val hex = cleanPw.removePrefix("0x").removePrefix("0X")
                if (hex.length != 8 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                ByteArray(4) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            }
            QgjAuthEncoding.ASCII4_UID_BE -> {
                val raw = cleanPw.toByteArray(Charsets.US_ASCII)
                ByteArray(4) { i -> if (i < raw.size) raw[i] else 0 }
            }
        }

        val payload = if (variant == QgjVariant.V1) {
            pwBytes
        } else {
            val uidBytes = when (encoding) {
                QgjAuthEncoding.U32_BE_UID_ZERO -> int32Be(0)
                QgjAuthEncoding.U32_LE_UID_LE -> {
                    val uidVal = uidDecimal.trim().toLongOrNull()?.toInt() ?: return null
                    int32Le(uidVal)
                }
                else -> {
                    val uidVal = uidDecimal.trim().toLongOrNull()?.toInt() ?: return null
                    int32Be(uidVal)
                }
            }
            pwBytes + uidBytes
        }
        val cmdId = if (variant == QgjVariant.V2) QGJ_CMD_V2_LOGIN else QGJ_CMD_V1_LOGIN
        return buildQgjFrame(variant, cmdId, payload)
    }

    fun buildQgjControlFrame(variant: QgjVariant, command: VehicleCommand): ByteArray {
        val cmdId = if (variant == QgjVariant.V2) QGJ_CMD_V2_SET_STATUS else QGJ_CMD_V1_SET_STATUS
        return buildQgjFrame(variant, cmdId, byteArrayOf(qgjOpCode(command).toByte()))
    }

    fun parseQgjFrame(data: ByteArray): QgjFrame? {
        if (data.size < 4) return null
        val variant = when (data[0].toInt() and 0xFF) {
            QGJ_HEADER_V1 -> QgjVariant.V1
            QGJ_HEADER_V2 -> QgjVariant.V2
            else -> return null
        }
        if (variant == QgjVariant.V2) {
            val statusNibble = (data[1].toInt() shr 4) and 0x0F
            if (statusNibble != 0) {
                val err = if (statusNibble in 1..6) -statusNibble else -255
                return QgjFrame(variant, -1, ByteArray(0), err)
            }
        }
        if (data.size < 6) return null
        val lengthField = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val validLen = if (variant == QgjVariant.V2) lengthField == data.size - 4 else lengthField == data.size
        if (!validLen) return null

        val cmdId = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        if (variant == QgjVariant.V1 && (cmdId ushr 12) == 0x0F) {
            val err = if (cmdId == 0xF001) -3 else -1
            return QgjFrame(variant, cmdId, ByteArray(0), err)
        }
        return QgjFrame(variant, cmdId, data.copyOfRange(6, data.size))
    }

    /**
     * 实车验证（QGJ-V2）：鉴权/控车成功返回 0x00 且保持长连接，失败返回 0x01 并触发 status=19 主动断连；
     * 兼容部分旧固件以 0x01 表示成功且不断连的情况，由调用方结合 errCode==null 与 300ms 保活校验最终确认。
     */
    fun isQgjStatusOk(payload: ByteArray): Boolean {
        if (payload.isEmpty()) return false
        val code = payload[0].toInt() and 0xFF
        return code == 0x00 || code == 0x01
    }

    /**
     * 仅提取单字节回包状态码（脱敏日志用，绝不暴露任何密钥或原始鉴权帧）。
     */
    fun formatQgjAckByte(payload: ByteArray?): String {
        if (payload == null || payload.isEmpty()) return "none"
        val code = payload[0].toInt() and 0xFF
        val label = when (code) {
            0 -> "OK_V2_OR_ZERO"
            1 -> "OK_LEGACY_OR_REJECT"
            else -> "CODE_$code"
        }
        return String.format(Locale.US, "0x%02X(%d:%s)", code, code, label)
    }

    private fun int32Be(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )

    private fun int32Le(value: Int): ByteArray = byteArrayOf(
        value.toByte(),
        (value ushr 8).toByte(),
        (value ushr 16).toByte(),
        (value ushr 24).toByte()
    )

    fun buildCommandFrame(protocol: BleProtocolType, command: VehicleCommand): ByteArray {
        val opCode: Byte = when (command) {
            VehicleCommand.LOCK -> 0x01
            VehicleCommand.UNLOCK -> 0x02
            VehicleCommand.START -> 0x03
            VehicleCommand.STOP -> 0x04
            VehicleCommand.SEARCH -> 0x05
            VehicleCommand.OPEN_CUSHION -> 0x06
        }
        val frame = when (protocol) {
            BleProtocolType.FRAME_78 -> {
                val payload = byteArrayOf(0x78, 0x78, 0x03, 0x10, opCode)
                payload + xorChecksum(payload) + byteArrayOf(0x0D, 0x0A)
            }
            BleProtocolType.FRAME_85 -> {
                val payload = byteArrayOf(0x85.toByte(), 0x04, 0x20, opCode, 0x00)
                payload + xorChecksum(payload)
            }
            BleProtocolType.QGJ -> {
                buildQgjControlFrame(QgjVariant.V2, command)
            }
        }
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "Built BLE frame protocol=${protocol.key} cmd=${command.commandKey} len=${frame.size}"
        )
        return frame
    }

    private fun xorChecksum(bytes: ByteArray): Byte {
        var acc = 0
        for (b in bytes) acc = acc xor (b.toInt() and 0xFF)
        return (acc and 0xFF).toByte()
    }
}
