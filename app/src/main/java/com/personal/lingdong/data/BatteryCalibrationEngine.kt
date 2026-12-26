package com.personal.lingdong.data

import com.personal.lingdong.data.model.BatteryChemistry
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.VoltageCalibrationSummary
import com.personal.lingdong.data.model.VoltageSocSample
import kotlin.math.roundToInt

/**
 * 全电池体系智能电量与真实续航校准引擎：
 * 1. 按电池化学体系 + 实际串数（cellSeriesCount）提供单体精确 OCV（开路电压-电量）查表曲线：
 *    - 铅酸 / 石墨烯：按 12V 单节（48V=4节, 60V=5节, 72V=6节...），静置满电 ~13.15V/节，过滤浮充虚高与骑行大压降；
 *    - 三元锂（NCM）：支持区分 13S / 14S（48V）、16S / 17S（60V）、20S（72V）等，单调线性度高，静置以 OCV 为主；
 *    - 磷酸铁锂（LFP）：支持区分 15S（满充 ~54.5V） / 16S（满充 ~58.4V）等，20%~95% 平台区极平，
 *      有锚点时以里程扣减为主（85%）+ 电压为辅（15%），高低端拐点由电压兜底防漂移。
 * 2. 支持「设为满电 100%」或「按仪表真实电量对齐（任意 1~100%）」建立里程锚点。
 */
object BatteryCalibrationEngine {

    // 铅酸/石墨烯：单节 12V 静置 OCV-SOC 表
    private val LEAD_ACID_CELL_12V = listOf(
        10.50 to 0.0,
        11.30 to 10.0,
        11.65 to 20.0,
        11.90 to 30.0,
        12.05 to 40.0,
        12.20 to 50.0,
        12.35 to 60.0,
        12.52 to 70.0,
        12.70 to 80.0,
        12.90 to 90.0,
        13.15 to 100.0
    )

    // 三元锂（NCM）：单体静置 OCV-SOC 表
    private val NCM_SINGLE_CELL = listOf(
        3.20 to 0.0,
        3.40 to 10.0,
        3.50 to 20.0,
        3.58 to 30.0,
        3.65 to 40.0,
        3.72 to 50.0,
        3.78 to 60.0,
        3.86 to 70.0,
        3.95 to 80.0,
        4.07 to 90.0,
        4.20 to 100.0
    )

    // 磷酸铁锂（LFP）：单体静置 OCV-SOC 表（拔电静置回落后：3.34~3.42V 即满电区间，3.22~3.32V 为平台区）
    private val LFP_SINGLE_CELL = listOf(
        2.80 to 0.0,
        3.08 to 10.0,
        3.18 to 20.0,
        3.22 to 30.0,
        3.25 to 40.0,
        3.27 to 50.0,
        3.29 to 60.0,
        3.30 to 70.0,
        3.32 to 80.0,
        3.34 to 90.0,
        3.38 to 95.0,
        3.45 to 100.0
    )

    /** 各电池类型在不同标称电压下的常见串数选项（Pair<串数, 展示标签>） */
    fun seriesOptionsFor(chemistry: BatteryChemistry, nominalVoltage: Int): List<Pair<Int, String>> {
        return when (chemistry) {
            BatteryChemistry.LEAD_ACID -> emptyList()
            BatteryChemistry.NCM_LITHIUM -> when (nominalVoltage) {
                36 -> listOf(10 to "10串(42V)")
                48 -> listOf(13 to "13串(54.6V)", 14 to "14串(58.8V)")
                60 -> listOf(16 to "16串(67.2V)", 17 to "17串(71.4V)")
                72 -> listOf(20 to "20串(84.0V)")
                84 -> listOf(23 to "23串(96.6V)", 24 to "24串(100.8V)")
                96 -> listOf(26 to "26串(109V)", 27 to "27串(113V)")
                else -> listOf((nominalVoltage / 3.7).roundToInt().coerceIn(8, 30) to "自动串数")
            }
            BatteryChemistry.LFP_LITHIUM -> when (nominalVoltage) {
                36 -> listOf(12 to "12串(43.8V)")
                48 -> listOf(15 to "15串(54.5V)", 16 to "16串(58.4V)")
                60 -> listOf(19 to "19串(69.3V)", 20 to "20串(73.0V)")
                72 -> listOf(23 to "23串(83.9V)", 24 to "24串(87.6V)")
                84 -> listOf(27 to "27串(98.5V)", 28 to "28串(102V)")
                96 -> listOf(30 to "30串(109V)", 32 to "32串(116V)")
                else -> listOf((nominalVoltage / 3.2).roundToInt().coerceIn(10, 36) to "自动串数")
            }
        }
    }

    fun defaultSeriesFor(chemistry: BatteryChemistry, nominalVoltage: Int): Int {
        return when (chemistry) {
            BatteryChemistry.LEAD_ACID -> (nominalVoltage / 12.0).roundToInt().coerceIn(3, 8)
            BatteryChemistry.NCM_LITHIUM -> when (nominalVoltage) {
                36 -> 10
                48 -> 13
                60 -> 16
                72 -> 20
                84 -> 23
                96 -> 26
                else -> (nominalVoltage / 3.7).roundToInt().coerceIn(8, 30)
            }
            BatteryChemistry.LFP_LITHIUM -> when (nominalVoltage) {
                36 -> 12
                48 -> 15
                60 -> 19
                72 -> 23
                84 -> 27
                96 -> 30
                else -> (nominalVoltage / 3.2).roundToInt().coerceIn(10, 36)
            }
        }
    }

    fun resolveSeriesCount(spec: BatterySpecConfig): Int {
        if (spec.chemistry == BatteryChemistry.LEAD_ACID) {
            return defaultSeriesFor(spec.chemistry, spec.nominalVoltage)
        }
        val options = seriesOptionsFor(spec.chemistry, spec.nominalVoltage).map { it.first }
        val chosen = spec.cellSeriesCount
        if (chosen != null && options.isNotEmpty() && chosen in options) {
            return chosen
        }
        return defaultSeriesFor(spec.chemistry, spec.nominalVoltage)
    }

    fun evaluate(
        voltage: Double?,
        officialSoc: Int?,
        isAccOn: Boolean,
        isCharging: Boolean,
        currentTotalMileageKm: Double?,
        spec: BatterySpecConfig,
        samples: List<VoltageSocSample>,
        lastCalibratedSoc: Int?
    ): VoltageCalibrationSummary {
        val fullRangeKm = estimateFullChargeRangeKm(spec)

        if (voltage == null || !voltage.isFinite() || voltage <= 10.0) {
            return VoltageCalibrationSummary(
                sampleCount = samples.size,
                calibratedSoc = lastCalibratedSoc ?: officialSoc,
                calibratedRangeKm = (lastCalibratedSoc ?: officialSoc)?.let { fullRangeKm * it / 100.0 },
                note = "等待电压数据"
            )
        }

        val series = resolveSeriesCount(spec)
        val ocvSoc = interpolateCurveSoc(
            voltage = voltage,
            chemistry = spec.chemistry,
            seriesCount = series,
            fullAnchorV = spec.fullChargeAnchorV?.takeIf { it.isFinite() }
        )

        // 基于「满电 100%」或「仪表对齐电量」锚点的里程扣减估算
        // 若累计里程已超满电续航 115%，或驻车时实测 OCV 比里程推算高出 >=25%（说明中途已充过电），自动失效旧锚点
        val anchorMileage = spec.fullChargeAnchorMileageKm?.takeIf { it.isFinite() }
        val validCurrentKm = currentTotalMileageKm?.takeIf { it.isFinite() }
        val anchorSoc = spec.anchorSocPercent.coerceIn(1, 100).toDouble()
        val rawMileageBasedSoc: Double? = if (
            anchorMileage != null &&
            validCurrentKm != null &&
            validCurrentKm >= anchorMileage &&
            fullRangeKm > 10.0
        ) {
            val deltaKm = validCurrentKm - anchorMileage
            if (deltaKm > fullRangeKm * 1.15) {
                null
            } else {
                (anchorSoc - (deltaKm / fullRangeKm) * 100.0).coerceIn(0.0, 100.0)
            }
        } else {
            null
        }
        val mileageBasedSoc: Double? = rawMileageBasedSoc?.takeUnless { mSoc ->
            if (isAccOn || isCharging) return@takeUnless false
            if (spec.chemistry == BatteryChemistry.LFP_LITHIUM) {
                // 磷酸铁锂中段平台电压极平，仅在接近满电高拐点(>=85%)且偏差>=25%或总偏差>=35%时才自动失效旧锚点
                (ocvSoc >= 85.0 && (ocvSoc - mSoc) >= 25.0) || (ocvSoc - mSoc) >= 35.0
            } else {
                (ocvSoc - mSoc) >= 25.0
            }
        }

        val seriesTag = if (spec.chemistry == BatteryChemistry.LEAD_ACID) {
            "${spec.nominalVoltage}V 铅酸"
        } else {
            "${series}串${spec.chemistry.label}"
        }

        val (resolvedSocDouble, note) = when {
            isCharging -> {
                val base = officialSoc?.toDouble() ?: lastCalibratedSoc?.toDouble() ?: ocvSoc
                base.coerceIn(0.0, 100.0) to "充电中（屏蔽充电虚高电压 · $seriesTag）"
            }
            isAccOn -> {
                // 骑行通电存在负载压降（铅酸压降最大，LFP 平台平缓）：优先里程扣减，否则防骤降平滑
                when {
                    mileageBasedSoc != null -> {
                        val ocvWeight = when (spec.chemistry) {
                            BatteryChemistry.LFP_LITHIUM -> 0.10
                            BatteryChemistry.LEAD_ACID -> 0.20
                            BatteryChemistry.NCM_LITHIUM -> 0.25
                        }
                        val blended = mileageBasedSoc * (1.0 - ocvWeight) + ocvSoc * ocvWeight
                        blended.coerceIn(0.0, 100.0) to "骑行滤波（里程为主 · $seriesTag）"
                    }
                    lastCalibratedSoc != null -> {
                        val maxDrop = if (spec.chemistry == BatteryChemistry.LEAD_ACID) 3.0 else 4.0
                        val clamped = if (ocvSoc < lastCalibratedSoc - 6.0) {
                            lastCalibratedSoc - maxDrop
                        } else {
                            lastCalibratedSoc * 0.65 + ocvSoc * 0.35
                        }
                        clamped.coerceIn(0.0, 100.0) to "骑行压降滤波中（$seriesTag）"
                    }
                    else -> ocvSoc to "骑行中（建议驻车静置或对齐仪表 · $seriesTag）"
                }
            }
            else -> {
                // 断电驻车静置：不同电池体系采用不同权重
                if (mileageBasedSoc != null) {
                    val blended = when (spec.chemistry) {
                        BatteryChemistry.LFP_LITHIUM -> {
                            // 磷酸铁锂 20%~95% 电压平台极平，中段以里程扣减为主(85%)，高低端拐点由电压强纠偏
                            when {
                                ocvSoc <= 12.0 -> ocvSoc * 0.70 + mileageBasedSoc * 0.30
                                ocvSoc >= 98.0 && mileageBasedSoc >= 90.0 -> ocvSoc * 0.40 + mileageBasedSoc * 0.60
                                else -> mileageBasedSoc * 0.85 + ocvSoc * 0.15
                            }
                        }
                        BatteryChemistry.NCM_LITHIUM -> ocvSoc * 0.75 + mileageBasedSoc * 0.25
                        BatteryChemistry.LEAD_ACID -> ocvSoc * 0.70 + mileageBasedSoc * 0.30
                    }
                    val anchorLabel = if (spec.anchorSocPercent == 100) "满电锚点" else "仪表${spec.anchorSocPercent}%锚点"
                    blended.coerceIn(0.0, 100.0) to "融合校准（$seriesTag · $anchorLabel）"
                } else {
                    val suffix = if (spec.fullChargeAnchorV != null) " · 含满电电压" else ""
                    ocvSoc.coerceIn(0.0, 100.0) to "静置 OCV（$seriesTag$suffix）"
                }
            }
        }

        val finalSoc = if (resolvedSocDouble.isFinite()) {
            resolvedSocDouble.roundToInt().coerceIn(0, 100)
        } else {
            (lastCalibratedSoc ?: officialSoc ?: 50).coerceIn(0, 100)
        }
        val calibratedRange = (fullRangeKm * finalSoc / 100.0).coerceAtLeast(0.0)

        return VoltageCalibrationSummary(
            sampleCount = samples.size,
            calibratedSoc = finalSoc,
            calibratedRangeKm = calibratedRange,
            note = note
        )
    }

    fun estimateFullChargeRangeKm(spec: BatterySpecConfig): Double {
        spec.estimatedFullRangeKm?.takeIf { it in 15.0..400.0 }?.let { return it }
        // 按经验能耗 ~24 Wh/km 估算满电理论续航（如 48V 48Ah = 2304Wh -> 96 km）
        val wh = spec.ratedWh.coerceAtLeast(500)
        return (wh / 24.0).coerceIn(25.0, 260.0)
    }

    private fun interpolateCurveSoc(
        voltage: Double,
        chemistry: BatteryChemistry,
        seriesCount: Int,
        fullAnchorV: Double?
    ): Double {
        val perCellCurve = when (chemistry) {
            BatteryChemistry.LEAD_ACID -> LEAD_ACID_CELL_12V
            BatteryChemistry.NCM_LITHIUM -> NCM_SINGLE_CELL
            BatteryChemistry.LFP_LITHIUM -> LFP_SINGLE_CELL
        }
        val scaled = perCellCurve.map { (cellV, soc) -> (cellV * seriesCount) to soc }.toMutableList()

        // 若用户标记过「满电锚点电压」，仅在合理静置范围内微调满电上限（过滤刚拔充电器的浮充虚高）
        val maxReasonableFullV = when (chemistry) {
            BatteryChemistry.LEAD_ACID -> 13.45 * seriesCount
            BatteryChemistry.NCM_LITHIUM -> 4.25 * seriesCount
            BatteryChemistry.LFP_LITHIUM -> 3.55 * seriesCount
        }
        if (fullAnchorV != null && fullAnchorV > scaled[scaled.size - 2].first + 0.3 && fullAnchorV <= maxReasonableFullV) {
            scaled[scaled.lastIndex] = fullAnchorV to 100.0
        }

        if (voltage <= scaled.first().first) return 0.0
        if (voltage >= scaled.last().first) return 100.0

        for (i in 0 until scaled.size - 1) {
            val (v0, s0) = scaled[i]
            val (v1, s1) = scaled[i + 1]
            if (voltage in v0..v1 && v1 > v0) {
                val ratio = (voltage - v0) / (v1 - v0)
                return (s0 + ratio * (s1 - s0)).coerceIn(0.0, 100.0)
            }
        }
        return 50.0
    }
}
