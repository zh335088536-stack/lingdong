package com.personal.lingdong.data

import com.personal.lingdong.data.ble.BleProtocolCodec
import com.personal.lingdong.data.ble.EcuBleCodec
import com.personal.lingdong.data.ble.EcuChannel
import com.personal.lingdong.data.ble.EcuState
import com.personal.lingdong.data.ble.Fee5AuthCodec
import com.personal.lingdong.data.model.BatteryChemistry
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.BleRssiThreshold
import com.personal.lingdong.data.model.VehicleCommand
import com.personal.lingdong.data.model.VoltageSocSample
import com.personal.lingdong.data.mqtt.MqttStatusSnapshot
import com.personal.lingdong.data.network.AppUpdateChecker
import com.personal.lingdong.service.BleAutoControlService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AuditRegressionTest {

    @Test
    fun diagnosticLogger_redactsBearerJwtNestedPasswordInfoAndImei() {
        val raw = """Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig "passwordInfo":{"main":"1234567890","children":["7890123"]} key=AMAP_SECRET_KEY S_APP/STATUS/861234567890123 bare=869876543210987"""
        val out = DiagnosticLogger.redact(raw)
        assertFalse("JWT leaked: $out", out.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse("passwordInfo main leaked: $out", out.contains("1234567890"))
        assertFalse("passwordInfo children leaked: $out", out.contains("7890123"))
        assertFalse("API key leaked: $out", out.contains("AMAP_SECRET_KEY"))
        assertFalse("MQTT IMEI leaked: $out", out.contains("861234567890123"))
        assertFalse("Bare IMEI leaked: $out", out.contains("869876543210987"))

        // 确认词边界与 schema 诊断字段不被误脱敏
        val diagLine = "Connecting useImeiGps=true imeiEqualsImeiGps=false schema -> {imei:Str,passwordInfo:Obj,linkCode:Str}"
        val outDiag = DiagnosticLogger.redact(diagLine)
        assertTrue("useImeiGps should be preserved: $outDiag", outDiag.contains("useImeiGps=true"))
        assertTrue("imeiEqualsImeiGps should be preserved: $outDiag", outDiag.contains("imeiEqualsImeiGps=false"))
        assertTrue("schema Str should be preserved: $outDiag", outDiag.contains("imei:Str"))
    }

    @Test
    fun appUpdateChecker_enforcesHttpsGithubAllowlist() {
        assertNotNull(AppUpdateChecker.sanitizeReleaseUrl("https://github.com/zh335088536-stack/lingdong/releases/tag/v1.5.0"))
        assertNotNull(AppUpdateChecker.sanitizeReleaseUrl("https://objects.githubusercontent.com/assets/app.apk"))
        assertNull(AppUpdateChecker.sanitizeReleaseUrl("http://github.com/zh335088536-stack/lingdong/releases"))
        assertNull(AppUpdateChecker.sanitizeReleaseUrl("https://evil.example.com/fake.apk"))
        assertNull(AppUpdateChecker.sanitizeReleaseUrl("intent://scan/#Intent;end"))
        assertNull(AppUpdateChecker.sanitizeReleaseUrl("file:///sdcard/app.apk"))
    }

    @Test
    fun batteryCalibration_leadAcidIgnoresStaleCellSeriesCount() {
        val spec36 = BatterySpecConfig(nominalVoltage = 36, chemistry = BatteryChemistry.LEAD_ACID, cellSeriesCount = 15)
        val spec60 = BatterySpecConfig(nominalVoltage = 60, chemistry = BatteryChemistry.LEAD_ACID, cellSeriesCount = 4)
        assertEquals(3, BatteryCalibrationEngine.resolveSeriesCount(spec36))
        assertEquals(5, BatteryCalibrationEngine.resolveSeriesCount(spec60))
    }

    @Test
    fun batteryCalibration_invalidatesStaleMileageAnchorAfterRechargeAndHandlesNaN() {
        val lfpSpec = BatterySpecConfig(
            nominalVoltage = 48,
            capacityAh = 48,
            chemistry = BatteryChemistry.LFP_LITHIUM,
            cellSeriesCount = 15,
            fullChargeAnchorMileageKm = 100.0,
            anchorSocPercent = 100
        )
        // 骑了 90km 后充满电（OCV=51.8V -> 100%），旧里程锚点推算仅 ~6%，应自动失效而不拉低到 15%
        val recharged = BatteryCalibrationEngine.evaluate(
            voltage = 51.8,
            officialSoc = 100,
            isAccOn = false,
            isCharging = false,
            currentTotalMileageKm = 190.0,
            spec = lfpSpec,
            samples = emptyList(),
            lastCalibratedSoc = 88
        )
        assertTrue("Recharged LFP SOC should stay >= 95%, got ${recharged.calibratedSoc}", (recharged.calibratedSoc ?: 0) >= 95)

        val nanResult = BatteryCalibrationEngine.evaluate(
            voltage = Double.NaN,
            officialSoc = 80,
            isAccOn = false,
            isCharging = false,
            currentTotalMileageKm = Double.POSITIVE_INFINITY,
            spec = lfpSpec,
            samples = emptyList(),
            lastCalibratedSoc = 80
        )
        assertEquals(80, nanResult.calibratedSoc)
    }

    @Test
    fun telemetryAnalytics_inferNominalVoltageCoversLithiumFullChargeAndHandlesNaN() {
        assertEquals(48, TelemetryAnalyticsEngine.inferNominalVoltage(58.4))
        assertEquals(48, TelemetryAnalyticsEngine.inferNominalVoltage(58.8))
        assertEquals(60, TelemetryAnalyticsEngine.inferNominalVoltage(73.0))
        assertEquals(72, TelemetryAnalyticsEngine.inferNominalVoltage(87.6))
        assertEquals(48, TelemetryAnalyticsEngine.inferNominalVoltage(Double.NaN))

        val nanCal = TelemetryAnalyticsEngine.computeCalibration(
            samples = listOf(
                VoltageSocSample(50.0, 40, 1L),
                VoltageSocSample(52.0, 70, 2L),
                VoltageSocSample(54.0, 95, 3L)
            ),
            currentVoltage = Double.NaN,
            reportedSoc = 80,
            reportedRangeKm = 50.0
        )
        assertNull(nanCal.calibratedSoc)
    }

    @Test
    fun fee5AndQgj_supportUnsigned32BitCredentials() {
        assertEquals("B2D05E00", Fee5AuthCodec.hex8("3000000000"))
        val qgjFrame = BleProtocolCodec.buildQgjLoginFrame(
            variant = BleProtocolCodec.QgjVariant.V2,
            passwordRaw = "3000000000",
            uidDecimal = "2500000000"
        )
        assertNotNull(qgjFrame)
        assertEquals(14, qgjFrame!!.size)
        assertNull(
            BleProtocolCodec.buildQgjLoginFrame(
                variant = BleProtocolCodec.QgjVariant.V2,
                passwordRaw = "-1",
                uidDecimal = "100"
            )
        )
    }

    @Test
    fun ecuBleCodec_rejectsNonHexFbb1AndHandlesShortBits() {
        assertNull(EcuBleCodec.parseFbb1("55AA01000000000000000000000000")) // lengthByte = 0
        assertNull(EcuBleCodec.parseFbb1("55AA0101000000ZZ000000GG000000")) // non-hex value1/value2
        val shortState = EcuState(channel = EcuChannel.FCC1, state1 = "0", state2 = "0", state3 = "0")
        assertNull(shortState.bits(EcuBleCodec.TYPE_HDC))
        assertNull(shortState.bits(EcuBleCodec.TYPE_ER))
        assertNull(shortState.bits(EcuBleCodec.TYPE_PODG))
    }

    @Test
    fun coordTransform_handlesNaNAndRoundTripsBeijing() {
        val nanPair = CoordTransform.wgs84ToGcj02(Double.NaN, 116.4)
        assertTrue(nanPair.first.isNaN())

        val (gcjLat, gcjLng) = CoordTransform.wgs84ToGcj02(39.9042, 116.4074)
        val (backLat, backLng) = CoordTransform.gcj02ToWgs84(gcjLat, gcjLng)
        assertTrue(abs(backLat - 39.9042) < 0.0001)
        assertTrue(abs(backLng - 116.4074) < 0.0001)
    }

    @Test
    fun bleAutoControl_mqttStopLockRequiresExactStateConfirmation() {
        val stopLock = listOf(VehicleCommand.STOP, VehicleCommand.LOCK)
        // 假成功场景：回执到了但仍是 acc=true, defence=false
        assertFalse(
            BleAutoControlService.matchesExpectedMqttState(
                stopLock,
                MqttStatusSnapshot(arrivalMs = 1000L, acc = true, defenceStatus = false)
            )
        )
        // 中间态：仅关电尚未设防
        assertFalse(
            BleAutoControlService.matchesExpectedMqttState(
                stopLock,
                MqttStatusSnapshot(arrivalMs = 1001L, acc = false, defenceStatus = false)
            )
        )
        // 真正生效：acc=false 且 defence=true
        assertTrue(
            BleAutoControlService.matchesExpectedMqttState(
                stopLock,
                MqttStatusSnapshot(arrivalMs = 1002L, acc = false, defenceStatus = true)
            )
        )
        // 近距离阈值已收紧至 -55dBm
        assertEquals(-55, BleRssiThreshold.NEAR.dbm)
    }

    @Test
    fun shortcutHelper_generatesDistinctIdsForDifferentCars() {
        val idCarA = ShortcutHelper.buildShortcutId("car_fengshen", VehicleCommand.START, com.personal.lingdong.data.model.ShortcutChannel.BLE)
        val idCarB = ShortcutHelper.buildShortcutId("car_chitu", VehicleCommand.START, com.personal.lingdong.data.model.ShortcutChannel.BLE)
        assertFalse("Different cars must not share shortcutId", idCarA == idCarB)
        assertTrue(idCarA.contains("car_fengshen"))
        assertTrue(idCarB.contains("car_chitu"))
    }

    @Test
    fun fee5ProtocolKeys_xorDecodeRoundTrips() {
        val sampleHex = "0123456789ABCDEF0011223344556677"
        val keyName = "PROTOCOL_85_BB"
        val seed = keyName.hashCode()
        val encoded = ByteArray(16) { idx ->
            val raw = sampleHex.substring(idx * 2, idx * 2 + 2).toInt(16)
            val mask = ((seed + idx * 31) xor 0x5A) and 0xFF
            (raw xor mask).toByte()
        }
        assertEquals(sampleHex, com.personal.lingdong.data.ble.Fee5ProtocolKeys.decodeEncKey(keyName, encoded))
        assertEquals("", com.personal.lingdong.data.ble.Fee5ProtocolKeys.decodeEncKey(keyName, ByteArray(0)))
    }
}
