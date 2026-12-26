package com.personal.lingdong.data

import com.personal.lingdong.data.model.BatteryChemistry
import com.personal.lingdong.data.model.BatterySpecConfig
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryCalibrationEngineTest {

    @Test
    fun lfp15S_at52_1V_isHighSocNot33Percent() {
        val spec = BatterySpecConfig(
            nominalVoltage = 48,
            capacityAh = 48,
            chemistry = BatteryChemistry.LFP_LITHIUM,
            cellSeriesCount = 15
        )
        val res = BatteryCalibrationEngine.evaluate(
            voltage = 52.1,
            officialSoc = 100,
            isAccOn = false,
            isCharging = false,
            currentTotalMileageKm = 11227.2,
            spec = spec,
            samples = emptyList(),
            lastCalibratedSoc = null
        )
        // 15S LFP 52.1V -> 3.47V/cell，满电静置高位，不再误报 33%
        assertTrue("Expected >= 90% for 15S LFP at 52.1V, got ${res.calibratedSoc}", (res.calibratedSoc ?: 0) >= 90)
    }

    @Test
    fun lfp16S_withDashboard88Anchor_tracksMileageAccurately() {
        val spec = BatterySpecConfig(
            nominalVoltage = 48,
            capacityAh = 48,
            chemistry = BatteryChemistry.LFP_LITHIUM,
            cellSeriesCount = 16,
            fullChargeAnchorMileageKm = 11227.2,
            anchorSocPercent = 88,
            estimatedFullRangeKm = 96.0
        )
        // 刚对齐 88%（骑行 0 km）时，尽管 16S LFP 52.1V 处于平台区，里程主导(85%)应保持在 80~88% 附近
        val res0 = BatteryCalibrationEngine.evaluate(
            voltage = 52.1,
            officialSoc = 100,
            isAccOn = false,
            isCharging = false,
            currentTotalMileageKm = 11227.2,
            spec = spec,
            samples = emptyList(),
            lastCalibratedSoc = 88
        )
        assertTrue("Expected ~81..88%, got ${res0.calibratedSoc}", (res0.calibratedSoc ?: 0) in 80..89)

        // 再骑行 10 km（消耗约 10.4%），校准电量应平滑回落到 ~72..79%
        val res10 = BatteryCalibrationEngine.evaluate(
            voltage = 52.0,
            officialSoc = 100,
            isAccOn = false,
            isCharging = false,
            currentTotalMileageKm = 11237.2,
            spec = spec,
            samples = emptyList(),
            lastCalibratedSoc = res0.calibratedSoc
        )
        assertTrue("Expected drop after 10km, got ${res10.calibratedSoc}", (res10.calibratedSoc ?: 100) < (res0.calibratedSoc ?: 0))
    }

    @Test
    fun ncm13S_vs_14S_distinguishesFullChargeVoltage() {
        val spec13 = BatterySpecConfig(nominalVoltage = 48, capacityAh = 30, chemistry = BatteryChemistry.NCM_LITHIUM, cellSeriesCount = 13)
        val spec14 = BatterySpecConfig(nominalVoltage = 48, capacityAh = 30, chemistry = BatteryChemistry.NCM_LITHIUM, cellSeriesCount = 14)

        val soc13 = BatteryCalibrationEngine.evaluate(54.0, null, false, false, null, spec13, emptyList(), null).calibratedSoc!!
        val soc14 = BatteryCalibrationEngine.evaluate(54.0, null, false, false, null, spec14, emptyList(), null).calibratedSoc!!
        assertTrue("13S at 54.0V ($soc13%) should be much higher than 14S at 54.0V ($soc14%)", soc13 > soc14 + 15)
    }

    @Test
    fun leadAcid48V_filtersRidingVoltageSag() {
        val spec = BatterySpecConfig(nominalVoltage = 48, capacityAh = 20, chemistry = BatteryChemistry.LEAD_ACID)
        val res = BatteryCalibrationEngine.evaluate(
            voltage = 46.0,
            officialSoc = 80,
            isAccOn = true,
            isCharging = false,
            currentTotalMileageKm = null,
            spec = spec,
            samples = emptyList(),
            lastCalibratedSoc = 80
        )
        // 骑行瞬时压降最多允许单步下调 3%，绝不骤降到 15%
        assertTrue("Expected sag-clamped SOC >= 75%, got ${res.calibratedSoc}", (res.calibratedSoc ?: 0) >= 75)
    }
}
