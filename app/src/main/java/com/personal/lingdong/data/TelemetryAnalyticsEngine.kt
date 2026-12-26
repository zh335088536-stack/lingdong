package com.personal.lingdong.data

import com.personal.lingdong.data.model.CarStatus
import com.personal.lingdong.data.model.ChargingEvent
import com.personal.lingdong.data.model.VoltageCalibrationSummary
import com.personal.lingdong.data.model.VoltageSocSample
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 本地充电事件自动识别与「电压-电量」校准计算引擎（纯本地计算，零额外权限）。
 */
object TelemetryAnalyticsEngine {

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA)
            .withZone(ZoneId.systemDefault())
    private const val STALE_HEURISTIC_CHARGE_MS = 30L * 60L * 1000L

    @Volatile
    private var lastHeuristicChargeActivityMs: Long = 0L

    fun processStatusSnapshot(
        store: SecureCredentialStore,
        status: CarStatus
    ): Pair<List<ChargingEvent>, VoltageCalibrationSummary> {
        val nowMs = System.currentTimeMillis()
        val nowText = timeFormatter.format(Instant.ofEpochMilli(nowMs))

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
            lastHeuristicChargeActivityMs = nowMs
            store.activeChargeStartMs = nowMs
            store.activeChargeStartText = nowText
            store.activeChargeStartSoc = curSoc ?: prevSoc
            // 电压跃升触发时记录跃升前的静置电压 prevVoltage 作为基准，避免恒压阶段被误判电压未抬升
            store.activeChargeStartVoltage = if (voltageJumpUp) prevVoltage else (curVoltage ?: prevVoltage)
        } else if (activeStartMs != null) {
            val startVoltageRef = store.activeChargeStartVoltage
            val stillElevatedVoltage = curVoltage != null && startVoltageRef != null && curVoltage >= startVoltageRef + 0.5
            if (status.charging || voltageJumpUp || socRiseWhileParked || stillElevatedVoltage) {
                lastHeuristicChargeActivityMs = nowMs
            }
            val lastAct = lastHeuristicChargeActivityMs.takeIf { it > 0L } ?: activeStartMs
            val staleHeuristicEnd = !status.charging && !voltageJumpUp && !socRiseWhileParked && !stillElevatedVoltage &&
                (nowMs - lastAct) >= STALE_HEURISTIC_CHARGE_MS
            val detectedChargingEnd = (!status.charging && (prevCharging || voltageDropDown || isRiding || staleHeuristicEnd))
            if (detectedChargingEnd) {
                val startText = store.activeChargeStartText ?: nowText
                val startSoc = store.activeChargeStartSoc
                val startVoltage = store.activeChargeStartVoltage
                val reason = when {
                    isRiding -> "车辆上电骑行，充电结束"
                    voltageDropDown -> "电压回落，判定充电结束"
                    staleHeuristicEnd -> "电压平稳，判定充电结束"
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
                lastHeuristicChargeActivityMs = 0L
                // 充电结束后清空过期的旧里程锚点，防止旧锚点把满电 SOC 拉低
                val curSpec = store.loadBatterySpec()
                if (curSpec.fullChargeAnchorMileageKm != null) {
                    store.saveBatterySpec(curSpec.copy(fullChargeAnchorMileageKm = null))
                }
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
        val validSamples = samples.filter { it.voltage.isFinite() && it.voltage > 10.0 && it.soc in 0..100 }
        if (validSamples.size < 3 || currentVoltage == null || !currentVoltage.isFinite() || currentVoltage <= 20.0) {
            return VoltageCalibrationSummary(
                sampleCount = validSamples.size,
                calibratedSoc = null,
                calibratedRangeKm = null,
                minVoltage = validSamples.minOfOrNull { it.voltage },
                maxVoltage = validSamples.maxOfOrNull { it.voltage }
            )
        }

        // 最小二乘线性拟合 soc = a * voltage + b
        val n = validSamples.size.toDouble()
        val meanV = validSamples.sumOf { it.voltage } / n
        val meanS = validSamples.sumOf { it.soc.toDouble() } / n
        val numerator = validSamples.sumOf { (it.voltage - meanV) * (it.soc - meanS) }
        val denominator = validSamples.sumOf { (it.voltage - meanV) * (it.voltage - meanV) }

        val rawSlope = if (denominator > 0.05) numerator / denominator else Double.NaN
        val estimatedSoc = if (rawSlope.isFinite() && rawSlope in 0.5..60.0) {
            val intercept = meanS - rawSlope * meanV
            val predicted = rawSlope * currentVoltage + intercept
            if (predicted.isFinite()) predicted.roundToInt().coerceIn(0, 100) else meanS.roundToInt().coerceIn(0, 100)
        } else {
            // 电压跨度不足或斜率异常时取最接近电压的样本均值
            validSamples.sortedBy { abs(it.voltage - currentVoltage) }
                .take(3)
                .map { it.soc }
                .average()
                .let { if (it.isFinite()) it.roundToInt().coerceIn(0, 100) else 50 }
        }

        val estimatedRange = if (
            reportedRangeKm != null && reportedRangeKm.isFinite() &&
            reportedSoc != null && reportedSoc > 5
        ) {
            (reportedRangeKm * (estimatedSoc.toDouble() / reportedSoc.toDouble()))
                .coerceIn(0.0, 300.0)
        } else {
            null
        }

        return VoltageCalibrationSummary(
            sampleCount = validSamples.size,
            calibratedSoc = estimatedSoc,
            calibratedRangeKm = estimatedRange,
            minVoltage = validSamples.minOfOrNull { it.voltage },
            maxVoltage = validSamples.maxOfOrNull { it.voltage }
        )
    }

    /**
     * 根据静置实测电压智能推断标称电压档位（36V / 48V / 60V / 72V / 84V / 96V）。
     * 阈值兼容三元锂与磷酸铁锂满电电压（48V 14S/16S 满电 58.8V、60V 17S/20S 满电 73.0V、72V 24S 满电 87.6V）。
     */
    fun inferNominalVoltage(voltage: Double?): Int {
        if (voltage == null || !voltage.isFinite() || voltage <= 20.0) return 48
        return when {
            voltage < 44.5 -> 36
            voltage < 59.5 -> 48
            voltage < 74.0 -> 60
            voltage < 88.5 -> 72
            voltage < 102.5 -> 84
            else -> 96
        }
    }

    fun recordVoltageMileageSample(
        store: SecureCredentialStore,
        voltage: Double?,
        totalMileageKm: Double?
    ) {
        if (voltage == null || !voltage.isFinite() || voltage !in 24.0..120.0) return
        if (totalMileageKm == null || !totalMileageKm.isFinite() || totalMileageKm !in 1.0..1_000_000.0) return
        val existing = store.loadVoltageMileageSamples().toMutableList()
        val latest = existing.firstOrNull()
        if (latest != null && abs(latest.voltage - voltage) < 0.2 && abs(latest.totalMileageKm - totalMileageKm) < 0.5) {
            return
        }
        val ts = timeFormatter.format(Instant.now())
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
