package com.personal.lingdong.data

import com.personal.lingdong.data.model.BatteryChemistry
import com.personal.lingdong.data.model.BatterySpecConfig
import com.personal.lingdong.data.model.VoltageCalibrationSummary
import com.personal.lingdong.data.model.VoltageSocSample
import kotlin.math.roundToInt

/**
 * 智能电量与真实续航校准引擎：
 * 1. 按电池化学体系（铅酸/石墨烯、三元锂 NCM、磷酸铁锂 LFP）提供非线性 OCV（开路电压-电量）查表曲线，
 *    并按标称电压（36V~96V）等比缩放；
 * 2. 过滤骑行瞬时压降：仅在断电驻车且未充电时以电压为主锚点；骑行通电中结合满电里程锚点平滑扣减，
 *    避免大电流压降导致电量剧烈跳动；
 * 3. 支持用户「设为满电 100%」锚点（记录满电静置电压与起始总里程），动态校准真实剩余续航。
 */
object BatteryCalibrationEngine {

    // 48V 基准开路电压（OCV）- SOC 分段对照表（升序电压，单调递增）
    private val CURVE_LEAD_ACID_48V = listOf(
        42.0 to 0.0,
        45.2 to 10.0,
        46.6 to 20.0,
        47.6 to 30.0,
        48.2 to 40.0,
        48.8 to 50.0,
        49.4 to 60.0,
        50.1 to 70.0,
        50.8 to 80.0,
        51.6 to 90.0,
        52.6 to 100.0
    )

    // 48V 13S 三元锂（NCM）
    private val CURVE_NCM_48V = listOf(
        41.6 to 0.0,
        44.2 to 10.0,
        45.5 to 20.0,
        46.5 to 30.0,
        47.5 to 40.0,
        48.3 to 50.0,
        49.1 to 60.0,
        50.2 to 70.0,
        51.4 to 80.0,
        52.9 to 90.0,
        54.6 to 100.0
    )

    // 48V 16S 磷酸铁锂（LFP，平台区更平缓）
    private val CURVE_LFP_48V = listOf(
        44.8 to 0.0,
        49.6 to 10.0,
        51.2 to 20.0,
        52.0 to 30.0,
        52.3 to 40.0,
        52.6 to 50.0,
        52.8 to 60.0,
        53.0 to 70.0,
        53.2 to 80.0,
        53.6 to 90.0,
        55.2 to 100.0
    )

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

        if (voltage == null || voltage <= 10.0) {
            return VoltageCalibrationSummary(
                sampleCount = samples.size,
                calibratedSoc = lastCalibratedSoc ?: officialSoc,
                calibratedRangeKm = (lastCalibratedSoc ?: officialSoc)?.let { fullRangeKm * it / 100.0 },
                note = "等待电压数据"
            )
        }

        // 1. 按电池化学体系 + 标称电压计算非线性 OCV 电量
        val ocvSoc = interpolateCurveSoc(
            voltage = voltage,
            nominalVoltage = spec.nominalVoltage,
            chemistry = spec.chemistry,
            fullAnchorV = spec.fullChargeAnchorV
        )

        // 2. 若已设定满电里程锚点，计算基于已行驶里程的耗电估算
        val mileageAnchor = spec.fullChargeAnchorMileageKm
        val mileageBasedSoc: Double? = if (
            mileageAnchor != null &&
            currentTotalMileageKm != null &&
            currentTotalMileageKm >= mileageAnchor &&
            fullRangeKm > 10.0
        ) {
            val deltaKm = currentTotalMileageKm - mileageAnchor
            (100.0 - (deltaKm / fullRangeKm) * 100.0).coerceIn(0.0, 100.0)
        } else {
            null
        }

        // 3. 过滤骑行压降与充电虚高：
        val (resolvedSocDouble, note) = when {
            isCharging -> {
                // 充电中端电压偏高，偏向官方电量或上次校准值平滑上升
                val base = officialSoc?.toDouble() ?: lastCalibratedSoc?.toDouble() ?: ocvSoc
                base.coerceIn(0.0, 100.0) to "充电中（屏蔽充电虚高电压）"
            }
            isAccOn -> {
                // 骑行通电存在负载压降：若有满电里程锚点，以里程扣减为主、OCV 为辅；否则防骤降平滑
                when {
                    mileageBasedSoc != null -> {
                        val blended = mileageBasedSoc * 0.75 + ocvSoc * 0.25
                        blended.coerceIn(0.0, 100.0) to "骑行滤波（里程 + ${spec.chemistry.label}）"
                    }
                    lastCalibratedSoc != null -> {
                        // 骑行中单次压降最多允许向下缓慢收敛，避免一拧电门骤降 20%
                        val clamped = if (ocvSoc < lastCalibratedSoc - 6.0) {
                            lastCalibratedSoc - 4.0
                        } else {
                            lastCalibratedSoc * 0.65 + ocvSoc * 0.35
                        }
                        clamped.coerceIn(0.0, 100.0) to "骑行压降滤波中"
                    }
                    else -> ocvSoc to "骑行中（建议驻车静置校准）"
                }
            }
            else -> {
                // 断电驻车静置（最准确 OCV 窗口）：若有里程锚点则 70% 静置 OCV + 30% 里程融合
                val finalSoc = if (mileageBasedSoc != null) {
                    ocvSoc * 0.70 + mileageBasedSoc * 0.30
                } else {
                    ocvSoc
                }
                val suffix = if (spec.fullChargeAnchorV != null) " · 含满电锚点" else ""
                finalSoc.coerceIn(0.0, 100.0) to "静置 OCV（${spec.chemistry.label}$suffix）"
            }
        }

        val finalSoc = resolvedSocDouble.roundToInt().coerceIn(0, 100)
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
        nominalVoltage: Int,
        chemistry: BatteryChemistry,
        fullAnchorV: Double?
    ): Double {
        val baseCurve = when (chemistry) {
            BatteryChemistry.LEAD_ACID -> CURVE_LEAD_ACID_48V
            BatteryChemistry.NCM_LITHIUM -> CURVE_NCM_48V
            BatteryChemistry.LFP_LITHIUM -> CURVE_LFP_48V
        }
        val scale = nominalVoltage.coerceIn(36, 96) / 48.0
        val scaled = baseCurve.map { (v, soc) -> (v * scale) to soc }.toMutableList()

        // 若用户标记过「满电锚点电压」，微调满电上限（防止电表偏移）
        if (fullAnchorV != null && fullAnchorV > scaled[scaled.size - 2].first + 0.3) {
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
