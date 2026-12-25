package com.personal.lingdong.data.ble

import com.personal.lingdong.data.network.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EcuBleCodecTest {

    private val fcc1Read = "00000000B424A000948A5000"

    @Test
    fun parseFcc1_andModifyFlagsAndMultiBits() {
        val state = EcuBleCodec.parseFcc1(fcc1Read)!!
        assertEquals(EcuChannel.FCC1, state.channel)
        assertTrue(state.flag(EcuBleCodec.TYPE_TCS)!!)
        assertTrue(state.flag(EcuBleCodec.TYPE_SFR)!!)
        assertFalse(state.flag(EcuBleCodec.TYPE_PCP)!!)
        assertEquals("01", state.bits(EcuBleCodec.TYPE_HDC))
        assertEquals("01", state.bits(EcuBleCodec.TYPE_ER))

        val next = EcuBleCodec.setFlag(state, EcuBleCodec.TYPE_TCS, false)
        assertEquals("00070002148A50", EcuBleCodec.hex(EcuBleCodec.frame(next)))

        val hdc = EcuBleCodec.setBits(state, EcuBleCodec.TYPE_HDC, "10")
        assertEquals("00070002948A90", EcuBleCodec.hex(EcuBleCodec.frame(hdc)))
    }

    @Test
    fun parseFbb1_roundTripsValue1AndValue2() {
        val read = "D0018E04B424A0000000AA948A5000"
        val state = EcuBleCodec.parseFbb1(read)!!
        assertEquals(EcuChannel.FBB1, state.channel)
        assertEquals("AA", state.value1)
        assertEquals("00", state.value2)
        assertEquals("D0018E0A00FFFFFF00AA948A5000", EcuBleCodec.hex(EcuBleCodec.frame(state)))
    }

    @Test
    fun malformedInput_returnsNull() {
        assertNull(EcuBleCodec.parseFcc1("00"))
        assertNull(EcuBleCodec.parseFbb1("D0018E04"))
    }

    @Test
    fun semverComparison_worksForReleases() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.4.0", "1.3.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.4.0", "1.4.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.2.2", "1.4.0"))
    }
}
