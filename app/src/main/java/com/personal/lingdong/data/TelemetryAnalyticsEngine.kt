package com.personal.lingdong.data

import com.personal.lingdong.data.model.CarStatus
import com.personal.lingdong.data.model.ChargingEvent
import com.personal.lingdong.data.model.VoltageCalibrationSummary
import com.personal.lingdong.data.model.VoltageSocSample
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 本地充电事件自动识别与「电压-电量」校准计算引擎（纯本地计算，零额外权限）。
 */
object TelemetryAnalyticsEngine {

    private val timeFormatter = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

    fun processStatusSnapshot(
        store: SecureCredentialStore,
        status: CarStatus
    ): Pair<List<ChargingEvent>, VoltageCalibrationSummary> {
        val nowMs = System.currentTimeMillis()
        val nowText = timeFormatter.format(Date(nowMs))

        val prevVoltage = store.lastSampleVoltage
        val prevSoc = store.lastSampleSoc
        val prevCharging = store.lastSampleCharging
        val activeStartMs = store.activeChargeStartMs

        val curVoltage = status.voltage
        val curSoc = status.soc
        val isRiding = status.acc

        val voltageJumpUp = prevVoltage != null && curVoltage != null && (curVoltage - prevVoltage) >= 1.5 && !isRiding
        val voltageDropDown = prevVoltage != null && curVoltage != null && (prevVoltage - curVoltage) >= 1.2
        val socRiseWhileParked = prevSoc != null && curSoc != null && (curSoc - prevSoc) >= 2 && !isRiding

        val events = store.loadChargingEvents().toMutableList()

        // 1. 充电起止自动识别
        val detectedChargingStart = activeStartMs == null && (
            status.charging ||
                (!prevCharging && (voltageJumpUp || socRiseWhileParked))
            )

        if (detectedChargingStart) {
            store.activeChargeStartMs = nowMs
            store.activeChargeStartText = nowText
            store.activeChargeStartSoc = curSoc ?: prevSoc
            store.activeChargeStartVoltage = curVoltage ?: prevVoltage
        } else if (activeStartMs != null) {
            val detectedChargingEnd = (!status.charging && (prevCharging || voltageDropDown || isRiding))
            if (detectedChargingEnd) {
                val startText = store.activeChargeStartText ?: nowText
                val startSoc = store.activeChargeStartSoc
                val startVoltage = store.activeChargeStartVoltage
                val reason = when {
                    isRiding -> "车辆上电骑行，充电结束"
                    voltageDropDown -> "电压回落，判定充电结束"
                    else -> "充电状态结束"
                }
                val newEvent = ChargingEvent(
                    startTime = startText,
                    endTime = nowText,
                    startSoc = startSoc,
                    endSoc = curSoc,
                    startVoltage = startVoltage,
                    endVoltage = curVoltage,
                    note = reason
                )
                events.add(0, newEvent)
                val trimmed = events.take(15)
                store.saveChargingEvents(trimmed)
                store.clearActiveChargeSession()
            }
        }

        // 更新上一次采样基准
        if (curVoltage != null && curVoltage > 10.0) {
            store.lastSampleVoltage = curVoltage
        }
        if (curSoc != null && curSoc in 0..100) {
            store.lastSampleSoc = curSoc
        }
        store.lastSampleCharging = status.charging

        // 2. 静置状态下积累「电压-电量」校准样本
        val samples = store.loadVoltageSocSamples().toMutableList()
        if (!status.charging && !isRiding && curVoltage != null && curVoltage in 24.0..120.0 && curSoc != null && curSoc in 0..100) {
            val isDuplicate = samples.firstOrNull()?.let { latest ->
                abs(latest.voltage - curVoltage) < 0.15 && latest.soc == curSoc
            } ?: false
            if (!isDuplicate) {
                samples.add(0, VoltageSocSample(voltage = curVoltage, soc = curSoc, timestampMs = nowMs))
                store.saveVoltageSocSamples(samples.take(120))
            }
        }

        val finalEvents = store.loadChargingEvents()
        val finalSamples = store.loadVoltageSocSamples()
        val calibration = computeCalibration(
            samples = finalSamples,
            currentVoltage = curVoltage,
            reportedSoc = curSoc,
            reportedRangeKm = status.estimateRange
        )
        return finalEvents to calibration
    }

    fun computeCalibration(
        samples: List<VoltageSocSample>,
        currentVoltage: Double?,
        reportedSoc: Int?,
        reportedRangeKm: Double?
    ): VoltageCalibrationSummary {
        if (samples.size < 3 || currentVoltage == null || currentVoltage <= 20.0) {
            return VoltageCalibrationSummary(
                sampleCount = samples.size,
                calibratedSoc = null,
                calibratedRangeKm = null,
                minVoltage = samples.minOfOrNull { it.voltage },
                maxVoltage = samples.maxOfOrNull { it.voltage }
            )
        }

        // 最小二乘线性拟合 soc = a * voltage + b
        val n = samples.size.toDouble()
        val meanV = samples.sumOf { it.voltage } / n
        val meanS = samples.sumOf { it.soc.toDouble() } / n
        val numerator = samples.sumOf { (it.voltage - meanV) * (it.soc - meanS) }
        val denominator = samples.sumOf { (it.voltage - meanV) * (it.voltage - meanV) }

        val estimatedSoc = if (denominator > 0.05) {
            val slope = numerator / denominator
            val intercept = meanS - slope * meanV
            (slope * currentVoltage + intercept).roundToInt().coerceIn(0, 100)
        } else {
            // 电压跨度不足时取最接近电压的样本均值
            samples.sortedBy { abs(it.voltage - currentVoltage) }
                .take(3)
                .map { it.soc }
                .average()
                .roundToInt()
                .coerceIn(0, 100)
        }

        val estimatedRange = if (reportedRangeKm != null && reportedSoc != null && reportedSoc > 5) {
            (reportedRangeKm * (estimatedSoc.toDouble() / reportedSoc.toDouble()))
                .coerceIn(0.0, 300.0)
        } else {
            null
        }

        return VoltageCalibrationSummary(
            sampleCount = samples.size,
            calibratedSoc = estimatedSoc,
            calibratedRangeKm = estimatedRange,
            minVoltage = samples.minOfOrNull { it.voltage },
            maxVoltage = samples.maxOfOrNull { it.voltage }
        )
    }

    /**
     * 根据实测电压智能推断标称电压档位（48V / 60V / 72V / 84V / 96V）。
     */
    fun inferNominalVoltage(voltage: Double?): Int {
        if (voltage == null || voltage <= 20.0) return 48
        return when {
            voltage < 42.0 -> 36
            voltage < 56.5 -> 48
            voltage < 68.0 -> 60
            voltage < 80.0 -> 72
            voltage < 92.0 -> 84
            else -> 96
        }
    }

    fun recordVoltageMileageSample(
        store: SecureCredentialStore,
        voltage: Double?,
        totalMileageKm: Double?
    ) {
        if (voltage == null || voltage !in 24.0..120.0) return
        if (totalMileageKm == null || totalMileageKm !in 1.0..1_000_000.0) return
        val existing = store.loadVoltageMileageSamples().toMutableList()
        val latest = existing.firstOrNull()
        if (latest != null && abs(latest.voltage - voltage) < 0.2 && abs(latest.totalMileageKm - totalMileageKm) < 0.5) {
            return
        }
        val ts = timeFormatter.format(Date())
        existing.add(
            0,
            com.personal.lingdong.data.model.VoltageMileageSample(
                timestampText = ts,
                voltage = voltage,
                totalMileageKm = totalMileageKm
            )
        )
        store.saveVoltageMileageSamples(existing.take(60))
    }
}
