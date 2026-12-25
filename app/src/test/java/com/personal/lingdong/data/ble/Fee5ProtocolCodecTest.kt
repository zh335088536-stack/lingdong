package com.personal.lingdong.data.ble

import com.personal.lingdong.data.model.BleProtocolType
import com.personal.lingdong.data.model.VehicleCommand
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fee5ProtocolCodecTest {

    // 测试专用随机 AES-128 密钥（非真实车型密钥）
    private val testKeyHex = "00112233445566778899AABBCCDDEEFF"

    @Test
    fun packetCodec_roundTrips16ByteBlock() {
        val plain = "850000002EC97FA3518DBFE04A6F5B12"
        val cipher = Fee5PacketCodec.encryptHex(testKeyHex, plain)
        assertEquals(16, cipher.size)
        assertEquals(plain, Fee5PacketCodec.decryptHex(testKeyHex, cipher))
    }

    @Test
    fun authCodec_formatsHex8AndExtractsTokenAndStatus() {
        assertEquals("00003039", Fee5AuthCodec.hex8("12345"))
        assertEquals("A1B2C3D4", Fee5AuthCodec.tokenFrom("85000000A1B2C3D40000000000000000"))
        assertEquals("01", Fee5AuthCodec.statusFrom("8503B511010000000000000000000000"))
    }

    @Test
    fun frame78_buildsTokenAndCommandsAndParsesStopSuccessBeforeFailure() {
        val engine = Fee5ProtocolEngine(BleProtocolType.FRAME_78, testKeyHex)
        assertFalse(engine.requiresLogin)
        assertNull(engine.buildLogin("A1B2C3D4", "12345", "67890"))

        val tokReqPlain = Fee5PacketCodec.decryptHex(testKeyHex, engine.buildTokenRequest())
        assertEquals(Fee5ProtocolEngine.TOKEN_REQ_78, tokReqPlain)

        val tokenReply = Fee5PacketCodec.encryptHex(testKeyHex, "78000000CAFEBABE0000000000000000")
        assertEquals(Fee5Event.Token("CAFEBABE"), engine.parseIncoming(tokenReply))

        val startPlain = Fee5PacketCodec.decryptHex(testKeyHex, engine.buildCommand(VehicleCommand.START, "CAFEBABE"))
        assertEquals("7803C2060011111111111111CAFEBABE", startPlain)

        // 07FF0B02 必须优先判为 STOP 成功，07FF0000 判为 STOP 失败
        val stopOk = Fee5PacketCodec.encryptHex(testKeyHex, "07FF0B02000000000000000000000000")
        assertEquals(Fee5Event.Ack(VehicleCommand.STOP, true), engine.parseIncoming(stopOk))

        val stopFail = Fee5PacketCodec.encryptHex(testKeyHex, "07FF0000000000000000000000000000")
        assertEquals(Fee5Event.Ack(VehicleCommand.STOP, false), engine.parseIncoming(stopFail))
    }

    @Test
    fun frame85_buildsLoginAndCommandsAndParsesAuthAndAcks() {
        val engine = Fee5ProtocolEngine(BleProtocolType.FRAME_85, testKeyHex)
        assertTrue(engine.requiresLogin)

        val tokReqPlain = Fee5PacketCodec.decryptHex(testKeyHex, engine.buildTokenRequest())
        assertEquals(Fee5ProtocolEngine.TOKEN_REQ_85, tokReqPlain)

        val loginCipher = engine.buildLogin("11223344", "12345", "67890")!!
        val loginPlain = Fee5PacketCodec.decryptHex(testKeyHex, loginCipher)
        assertEquals("850A4A11000030390001093211223344", loginPlain)

        val authOk = Fee5PacketCodec.encryptHex(testKeyHex, "8503B511010000000000000000000000")
        assertEquals(Fee5Event.AuthSuccess, engine.parseIncoming(authOk))

        val authFail = Fee5PacketCodec.encryptHex(testKeyHex, "8503B511000000000000000000000000")
        assertEquals(Fee5Event.AuthFailed, engine.parseIncoming(authFail))

        val unlockPlain = Fee5PacketCodec.decryptHex(testKeyHex, engine.buildCommand(VehicleCommand.UNLOCK, "11223344"))
        assertEquals("85034A2100123456789ABCDE11223344", unlockPlain)

        val unlockAck = Fee5PacketCodec.encryptHex(testKeyHex, "8503B521010000000000000000000000")
        assertEquals(Fee5Event.Ack(VehicleCommand.UNLOCK, true), engine.parseIncoming(unlockAck))
    }

    @Test
    fun qgjV2_loginAndControlFrameRoundTrip() {
        val login = BleProtocolCodec.buildQgjLoginFrame(
            BleProtocolCodec.QgjVariant.V2,
            "12345",
            "67890",
            BleProtocolCodec.QgjAuthEncoding.U32_BE_UID_BE
        )!!
        assertEquals(14, login.size)
        val parsed = BleProtocolCodec.parseQgjFrame(login)!!
        assertEquals(BleProtocolCodec.QgjVariant.V2, parsed.variant)
        assertEquals(BleProtocolCodec.QGJ_CMD_V2_LOGIN, parsed.commandId)
        assertArrayEquals(
            byteArrayOf(0x00, 0x00, 0x30, 0x39, 0x00, 0x01, 0x09, 0x32),
            parsed.payload
        )
        assertTrue(BleProtocolCodec.isQgjStatusOk(byteArrayOf(0x00)))
        assertTrue(BleProtocolCodec.isQgjStatusOk(byteArrayOf(0x01)))
        assertFalse(BleProtocolCodec.isQgjStatusOk(byteArrayOf(0x02)))
    }
}
