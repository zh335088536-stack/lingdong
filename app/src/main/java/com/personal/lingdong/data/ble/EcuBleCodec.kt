package com.personal.lingdong.data.ble

/**
 * 85 帧 / QGJ 的 ECU 驾驶模式编解码（对齐开源项目 100pangci/TL-key EcuCodec.kt）。
 *
 * ECU 特征：service `0000fcc0-...`，特征 `fcc1` / `fbb1`（二选一），
 * 读写均为原始字节，不经过 85 帧 AES 加密。
 */
enum class EcuChannel { FCC1, FBB1 }

data class EcuAbilities(
    val tcs: Boolean? = null,
    val sfr: Boolean? = null,
    val pcp: Boolean? = null,
    val hdc: Boolean? = null,
    val cc: Boolean? = null,
    val reverse: Boolean? = null,
    val sfs: Boolean? = null,
    val er: Boolean? = null,
    val lbcm: Boolean? = null,
    val podg: Boolean? = null,
    val hillParking: Boolean? = null,
    val slipSlope: Boolean? = null,
    val nitro: Boolean? = null,
    val temp: Boolean? = null,
    val motorTemp: Boolean? = null,
    val podgFuncType: Int? = null
) {
    fun supports(type: Int): Boolean? = when (type) {
        EcuBleCodec.TYPE_TCS -> tcs
        EcuBleCodec.TYPE_SFR -> sfr
        EcuBleCodec.TYPE_PCP -> pcp
        EcuBleCodec.TYPE_HDC -> hdc
        EcuBleCodec.TYPE_CC -> cc
        EcuBleCodec.TYPE_REVERSE -> reverse
        EcuBleCodec.TYPE_SFS -> sfs
        EcuBleCodec.TYPE_ER -> er
        EcuBleCodec.TYPE_LBCM -> lbcm
        EcuBleCodec.TYPE_PODG -> podg
        EcuBleCodec.TYPE_HILL_PARKING -> hillParking
        EcuBleCodec.TYPE_SLIP_SLOPE -> slipSlope
        EcuBleCodec.TYPE_NITRO -> nitro
        EcuBleCodec.TYPE_TEMP -> temp
        EcuBleCodec.TYPE_MOTOR_TEMP -> motorTemp
        else -> null
    }
}

data class EcuState(
    val channel: EcuChannel,
    val state1: String,
    val state2: String,
    val state3: String,
    val value1: String? = null,
    val value2: String? = null,
    val abilities: EcuAbilities = EcuAbilities(),
    val raw: String = ""
) {
    fun flag(type: Int): Boolean? {
        val index = EcuBleCodec.flagIndex(type) ?: return null
        val state = when (EcuBleCodec.flagState(type)) {
            1 -> state1
            2 -> state2
            3 -> state3
            else -> return null
        }
        return state.getOrNull(index) == '1'
    }

    fun bits(type: Int): String? = when (type) {
        EcuBleCodec.TYPE_HDC -> state3.takeIf { it.length >= 2 }?.take(2)
        EcuBleCodec.TYPE_ER -> state2.takeIf { it.length >= 5 }?.substring(3, 5)
        EcuBleCodec.TYPE_PODG -> state2.takeIf { it.length >= 8 }?.substring(5, 8)
        else -> null
    }
}

data class EcuToggleSpec(
    val type: Int,
    val title: String,
    val subtitle: String
)

object EcuBleCodec {

    const val TYPE_TCS = 1
    const val TYPE_SFR = 2
    const val TYPE_PCP = 3
    const val TYPE_HDC = 4
    const val TYPE_CC = 5
    const val TYPE_REVERSE = 6
    const val TYPE_SFS = 7
    const val TYPE_ER = 8
    const val TYPE_LBCM = 9
    const val TYPE_PODG = 10
    const val TYPE_HILL_PARKING = 11
    const val TYPE_SLIP_SLOPE = 12
    const val TYPE_NITRO = 13
    const val TYPE_TEMP = 14
    const val TYPE_MOTOR_TEMP = 15

    private const val FCC1_PREFIX = "00070002"
    private const val FBB1_PREFIX = "D0018E0A00FFFFFF00"

    val TOGGLE_SPECS: List<EcuToggleSpec> = listOf(
        EcuToggleSpec(TYPE_TCS, "TCS 牵引力防滑", "湿滑路面防后轮打滑"),
        EcuToggleSpec(TYPE_SFS, "缓启动（柔顺起步）", "降低起步瞬间窜车感"),
        EcuToggleSpec(TYPE_SFR, "运动起步响应", "提升起步加速灵敏度"),
        EcuToggleSpec(TYPE_CC, "定速巡航", "保持匀速骑行省力模式"),
        EcuToggleSpec(TYPE_PCP, "推车助力", "推行车辆时低速电机辅助"),
        EcuToggleSpec(TYPE_REVERSE, "倒车模式", "启用低速电动倒车辅助"),
        EcuToggleSpec(TYPE_HILL_PARKING, "坡道驻车", "坡道停车防后溜辅助"),
        EcuToggleSpec(TYPE_SLIP_SLOPE, "防溜坡保护", "下坡或斜坡自动限速"),
        EcuToggleSpec(TYPE_LBCM, "低电保护模式", "低电量时限功率保续航"),
        EcuToggleSpec(TYPE_NITRO, "超频/强动力模式", "短时释放更高电机输出"),
        EcuToggleSpec(TYPE_TEMP, "控制器温控保护", "FBB1 专属"),
        EcuToggleSpec(TYPE_MOTOR_TEMP, "电机温控保护", "FBB1 专属")
    )

    fun supports(channel: EcuChannel, type: Int): Boolean = when (type) {
        in 1..13 -> true
        TYPE_TEMP, TYPE_MOTOR_TEMP -> channel == EcuChannel.FBB1
        else -> false
    }

    fun flagState(type: Int): Int = when (type) {
        TYPE_TCS, TYPE_SFR, TYPE_PCP, TYPE_CC, TYPE_REVERSE, TYPE_SFS -> 1
        TYPE_LBCM, TYPE_NITRO -> 2
        TYPE_HILL_PARKING, TYPE_SLIP_SLOPE, TYPE_TEMP, TYPE_MOTOR_TEMP -> 3
        else -> throw IllegalArgumentException("type $type 不是单 bit 设置")
    }

    fun flagIndex(type: Int): Int? = when (type) {
        TYPE_TCS -> 0
        TYPE_SFR -> 3
        TYPE_PCP -> 4
        TYPE_CC -> 5
        TYPE_REVERSE -> 6
        TYPE_SFS -> 2
        TYPE_LBCM -> 0
        TYPE_NITRO -> 1
        TYPE_HILL_PARKING -> 3
        TYPE_SLIP_SLOPE -> 2
        TYPE_TEMP -> 6
        TYPE_MOTOR_TEMP -> 7
        else -> null
    }

    fun parseFcc1(bytes: ByteArray): EcuState? = parseFcc1(hex(bytes))

    fun parseFcc1(rawHex: String): EcuState? {
        val hex = normalize(rawHex)
        if (hex.length < 24) return null
        val b4 = bitString(hex, 4) ?: return null
        val b5 = bitString(hex, 5) ?: return null
        val b6 = bitString(hex, 6) ?: return null
        val b8 = bitString(hex, 8) ?: return null
        val b9 = bitString(hex, 9) ?: return null
        val b10 = bitString(hex, 10) ?: return null
        val b11 = bitString(hex, 11) ?: return null

        val abilities = EcuAbilities(
            tcs = b4.bit(0),
            sfs = b4.bit(2),
            sfr = b4.bit(3),
            pcp = b4.bit(4),
            cc = b4.bit(5),
            reverse = b4.bit(6),
            er = b5.bit(5),
            lbcm = b5.bit(2),
            hdc = b6.bit(0),
            slipSlope = b6.bit(2),
            hillParking = b6.bit(3),
            podg = !(b11.bit(4) && !b11.bit(6)),
            nitro = false,
            podgFuncType = podgFuncType(b5)
        )
        return EcuState(
            channel = EcuChannel.FCC1,
            state1 = b8,
            state2 = b9,
            state3 = b10,
            abilities = abilities,
            raw = hex
        )
    }

    fun parseFbb1(bytes: ByteArray): EcuState? = parseFbb1(hex(bytes))

    fun parseFbb1(rawHex: String): EcuState? {
        val hex = normalize(rawHex)
        if (hex.length < 30 || hex.length % 2 != 0) return null
        val lengthByte = hex.substring(6, 8).toIntOrNull(16) ?: return null
        if (lengthByte < 1) return null
        val payloadStart = (lengthByte + 6) * 2
        if (payloadStart + 10 > hex.length) return null

        val b4 = bitString(hex, 4) ?: return null
        val b5 = bitString(hex, 5) ?: return null
        val b6 = bitString(hex, 6) ?: return null
        val value1 = hex.substring(payloadStart, payloadStart + 2)
        if (value1.toIntOrNull(16) == null) return null
        val state1 = bitString(hex, lengthByte + 7) ?: return null
        val state2 = bitString(hex, lengthByte + 8) ?: return null
        val state3 = bitString(hex, lengthByte + 9) ?: return null
        val value2 = hex.substring(payloadStart + 8, payloadStart + 10)
        if (value2.toIntOrNull(16) == null) return null
        val value2Bits = runCatching { bits(value2) }.getOrNull()

        val abilities = EcuAbilities(
            tcs = b4.bit(0),
            sfs = b4.bit(2),
            sfr = b4.bit(3),
            pcp = b4.bit(4),
            cc = b4.bit(5),
            reverse = b4.bit(6),
            er = b5.bit(5),
            nitro = b5.bit(1),
            hdc = b6.bit(0),
            slipSlope = b6.bit(2),
            hillParking = b6.bit(3),
            temp = b6.bit(6),
            motorTemp = b6.bit(7),
            lbcm = false,
            podg = value2Bits?.let { !(it.bit(4) && !it.bit(6)) },
            podgFuncType = podgFuncType(b5)
        )
        return EcuState(
            channel = EcuChannel.FBB1,
            state1 = state1,
            state2 = state2,
            state3 = state3,
            value1 = value1,
            value2 = value2,
            abilities = abilities,
            raw = hex
        )
    }

    fun setFlag(state: EcuState, type: Int, enabled: Boolean): EcuState {
        require(supports(state.channel, type)) { "通道 ${state.channel} 不支持 type $type" }
        val index = flagIndex(type) ?: throw IllegalArgumentException("type $type 需要多位值")
        val bit = if (enabled) '1' else '0'
        fun replace(source: String) = source.substring(0, index) + bit + source.substring(index + 1)

        return when (flagState(type)) {
            1 -> state.copy(state1 = replace(state.state1))
            2 -> state.copy(state2 = replace(state.state2))
            3 -> state.copy(state3 = replace(state.state3))
            else -> error("unreachable")
        }
    }

    fun setBits(state: EcuState, type: Int, value: String): EcuState {
        require(supports(state.channel, type)) { "通道 ${state.channel} 不支持 type $type" }
        val (start, length) = when (type) {
            TYPE_HDC -> 0 to 2
            TYPE_ER -> 3 to 2
            TYPE_PODG -> 5 to 3
            else -> throw IllegalArgumentException("type $type 不是多位设置")
        }
        require(value.length == length && value.all { it == '0' || it == '1' }) {
            "type $type 需要 $length 位 0/1"
        }
        return when (type) {
            TYPE_HDC -> state.copy(state3 = state.state3.substring(0, start) + value + state.state3.substring(start + length))
            TYPE_ER -> state.copy(state2 = state.state2.substring(0, start) + value + state.state2.substring(start + length))
            TYPE_PODG -> state.copy(state2 = state.state2.substring(0, start) + value + state.state2.substring(start + length))
            else -> error("unreachable")
        }
    }

    fun frame(state: EcuState): ByteArray {
        val s1 = byteHex(state.state1)
        val s2 = byteHex(state.state2)
        val s3 = byteHex(state.state3)
        val frameHex = when (state.channel) {
            EcuChannel.FCC1 -> FCC1_PREFIX + s1 + s2 + s3
            EcuChannel.FBB1 -> {
                val v1 = state.value1?.takeIf { it.length == 2 && it.toIntOrNull(16) != null }
                    ?: throw IllegalStateException("fbb1 缺少有效 value1，无法写入")
                val v2 = state.value2?.takeIf { it.length == 2 && it.toIntOrNull(16) != null }
                    ?: throw IllegalStateException("fbb1 缺少有效 value2，无法写入")
                FBB1_PREFIX + v1 + s1 + s2 + s3 + v2
            }
        }
        return frameHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    private fun normalize(raw: String): String =
        raw.trim().filterNot { it.isWhitespace() }.uppercase()

    private fun bitString(hex: String, byteIndex: Int): String? {
        val start = byteIndex * 2
        if (start + 2 > hex.length) return null
        return runCatching { bits(hex.substring(start, start + 2)) }.getOrNull()
    }

    private fun bits(hexByte: String): String {
        require(hexByte.length == 2) { "需要 2 个 hex 字符" }
        return hexByte.toInt(16).toString(2).padStart(8, '0')
    }

    private fun byteHex(bits: String): String {
        require(bits.length == 8 && bits.all { it == '0' || it == '1' }) { "状态必须是 8 位 0/1" }
        return bits.toInt(2).toString(16).uppercase().padStart(2, '0')
    }

    private fun String.bit(index: Int): Boolean = getOrNull(index) == '1'

    private fun podgFuncType(abilityByte: String): Int? = when {
        abilityByte.bit(6) -> 4
        abilityByte.bit(7) -> 3
        else -> null
    }
}
