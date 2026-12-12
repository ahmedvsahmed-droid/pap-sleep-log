package com.example.fixtures

import com.example.domain.analytics.TherapyMetricsCalculator
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.MeasurementOrigin
import com.example.domain.model.NightSummary
import com.example.domain.model.RespiratoryEventType
import com.example.domain.model.RespiratorySample
import com.example.domain.model.TherapyMode
import com.example.domain.model.TherapySession
import com.example.domain.validation.TherapyDataValidator
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * TEST-ONLY synthetic fixtures relocated out of `src/main` so production code can NEVER
 * compile against, import, load, persist, or report synthetic datasets.
 *
 * Every session & event produced here is tagged [DataSourceType.TEST_SYNTHETIC] by default,
 * with a separate helper [buildRealisticDeviceSession] for unit-testing genuine BLE/SD-card paths.
 */
enum class SyntheticScenario(
    val id: String,
    val title: String,
    val expectedOutcomeLabel: String
) {
    CONTROLLED_OSA("controlled_osa", "Controlled OSA", "Keep Current Settings"),
    INSUFFICIENT_MAX_PRESSURE("insufficient_max", "Insufficient Max Pressure", "Maximum Pressure Review"),
    INSUFFICIENT_MIN_PRESSURE("insufficient_min", "Insufficient Min Pressure", "Minimum Pressure Review"),
    SEVERE_LEAK("severe_leak", "Severe Mask Leak", "Fix Mask Leak First"),
    TREATMENT_EMERGENT_CENTRAL("tecsa_central", "Treatment-Emergent Central Pattern", "Central Events Review"),
    MIXED_OBSTRUCTIVE_CENTRAL("mixed_events", "Mixed Obstructive & Central Events", "Central Events Review"),
    INSUFFICIENT_DURATION("insufficient_duration", "Insufficient Therapy Duration", "Insufficient Valid Real Data")
}

data class FixtureNightBundle(
    val session: TherapySession,
    val samples: List<RespiratorySample>,
    val events: List<DetailedRespiratoryEvent>,
    val summary: NightSummary
)

object SyntheticTestFixtures {

    /**
     * Generates a synthetic test scenario tagged [DataSourceType.TEST_SYNTHETIC] (blocked in production).
     * Pass [overrideSourceForUnitTesting] ONLY inside unit tests exercising real-data analytics pipelines.
     */
    fun generateScenario(
        scenario: SyntheticScenario,
        nowEpochMs: Long = 1_765_400_000_000L, // Deterministic past anchor
        overrideSourceForUnitTesting: DataSourceType = DataSourceType.TEST_SYNTHETIC
    ): List<FixtureNightBundle> {
        return when (scenario) {
            SyntheticScenario.CONTROLLED_OSA -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 7,
                pMin = 5.0,
                pMax = 10.0,
                usageHoursList = listOf(7.6, 8.1, 7.8, 7.4, 8.3, 7.9, 8.0),
                oaPerNight = listOf(4, 5, 3, 6, 4, 5, 4),
                caPerNight = listOf(5, 6, 4, 5, 6, 5, 5),
                hPerNight = listOf(5, 6, 5, 4, 5, 5, 6),
                basePressure = 6.8,
                peakPressure = 8.4,
                baseLeak = 6.5,
                peakLeak = 14.0,
                clusterOaNearMin = false,
                highPressureCentralSurge = false,
                csrMinutes = 0.0
            )
            SyntheticScenario.INSUFFICIENT_MAX_PRESSURE -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 7,
                pMin = 4.0,
                pMax = 8.0,
                usageHoursList = listOf(7.8, 7.5, 8.2, 7.9, 7.4, 8.0, 8.3),
                oaPerNight = listOf(28, 30, 32, 27, 29, 31, 30),
                caPerNight = listOf(8, 9, 7, 8, 9, 8, 9),
                hPerNight = listOf(16, 15, 18, 17, 15, 16, 18),
                basePressure = 7.2,
                peakPressure = 8.0,
                baseLeak = 8.0,
                peakLeak = 15.0,
                clusterOaNearMin = false,
                highPressureCentralSurge = false,
                csrMinutes = 0.0,
                forceCeilingCapRatio = 0.36
            )
            SyntheticScenario.INSUFFICIENT_MIN_PRESSURE -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 6,
                pMin = 4.0,
                pMax = 12.0,
                usageHoursList = listOf(7.5, 7.8, 7.4, 8.0, 7.6, 7.9),
                oaPerNight = listOf(22, 24, 21, 25, 22, 23),
                caPerNight = listOf(5, 6, 4, 5, 6, 5),
                hPerNight = listOf(14, 15, 13, 14, 15, 14),
                basePressure = 4.3,
                peakPressure = 8.8,
                baseLeak = 7.0,
                peakLeak = 14.5,
                clusterOaNearMin = true,
                highPressureCentralSurge = false,
                csrMinutes = 0.0
            )
            SyntheticScenario.SEVERE_LEAK -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 5,
                pMin = 5.0,
                pMax = 11.0,
                usageHoursList = listOf(6.8, 7.1, 6.9, 7.3, 7.0),
                oaPerNight = listOf(26, 29, 24, 28, 27),
                caPerNight = listOf(9, 10, 8, 9, 10),
                hPerNight = listOf(14, 16, 15, 15, 14),
                basePressure = 7.4,
                peakPressure = 10.6,
                baseLeak = 21.0,
                peakLeak = 38.0,
                clusterOaNearMin = false,
                highPressureCentralSurge = false,
                csrMinutes = 0.0
            )
            SyntheticScenario.TREATMENT_EMERGENT_CENTRAL -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 6,
                pMin = 6.0,
                pMax = 12.0,
                usageHoursList = listOf(7.2, 7.5, 7.1, 7.6, 7.4, 7.3),
                oaPerNight = listOf(7, 6, 7, 8, 6, 7),
                caPerNight = listOf(38, 42, 46, 48, 52, 54),
                hPerNight = listOf(10, 11, 10, 11, 10, 10),
                basePressure = 6.5,
                peakPressure = 10.8,
                baseLeak = 7.5,
                peakLeak = 15.0,
                clusterOaNearMin = false,
                highPressureCentralSurge = true,
                csrMinutes = 18.0
            )
            SyntheticScenario.MIXED_OBSTRUCTIVE_CENTRAL -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 6,
                pMin = 5.0,
                pMax = 10.0,
                usageHoursList = listOf(7.4, 7.2, 7.6, 7.5, 7.3, 7.7),
                oaPerNight = listOf(18, 20, 19, 18, 21, 19),
                caPerNight = listOf(36, 39, 38, 40, 41, 39),
                hPerNight = listOf(12, 13, 11, 12, 13, 12),
                basePressure = 6.8,
                peakPressure = 9.7,
                baseLeak = 8.0,
                peakLeak = 16.0,
                clusterOaNearMin = false,
                highPressureCentralSurge = true,
                csrMinutes = 4.0
            )
            SyntheticScenario.INSUFFICIENT_DURATION -> buildMultiNight(
                scenario = scenario,
                nowEpochMs = nowEpochMs,
                sourceType = overrideSourceForUnitTesting,
                nightCount = 2,
                pMin = 4.0,
                pMax = 9.0,
                usageHoursList = listOf(2.8, 3.1),
                oaPerNight = listOf(5, 6),
                caPerNight = listOf(2, 2),
                hPerNight = listOf(3, 4),
                basePressure = 5.8,
                peakPressure = 7.4,
                baseLeak = 6.0,
                peakLeak = 12.0,
                clusterOaNearMin = false,
                highPressureCentralSurge = false,
                csrMinutes = 0.0
            )
        }
    }

    private fun buildMultiNight(
        scenario: SyntheticScenario,
        nowEpochMs: Long,
        sourceType: DataSourceType,
        nightCount: Int,
        pMin: Double,
        pMax: Double,
        usageHoursList: List<Double>,
        oaPerNight: List<Int>,
        caPerNight: List<Int>,
        hPerNight: List<Int>,
        basePressure: Double,
        peakPressure: Double,
        baseLeak: Double,
        peakLeak: Double,
        clusterOaNearMin: Boolean,
        highPressureCentralSurge: Boolean,
        csrMinutes: Double,
        forceCeilingCapRatio: Double = 0.0
    ): List<FixtureNightBundle> {
        val tzId = "UTC"
        val dayMs = 86_400_000L
        return (0 until nightCount).map { idx ->
            val startMs = nowEpochMs - ((nightCount - idx).toLong() * dayMs) - (9 * 3600_000L)
            val therapyDate = TherapyDataValidator.computeClinicalTherapyDate(startMs, tzId)
            val usageHours = usageHoursList[idx % usageHoursList.size]
            val durationSec = (usageHours * 3600.0).toLong()
            val stepSec = 30L
            val sampleCount = (durationSec / stepSec).toInt().coerceAtLeast(30)
            val samples = ArrayList<RespiratorySample>(sampleCount)

            for (i in 0 until sampleCount) {
                val frac = i.toDouble() / sampleCount.toDouble()
                val tMs = startMs + i * stepSec * 1000L
                val cycleWave = 0.5 + 0.5 * sin(2.0 * PI * (frac * 3.5 + idx * 0.03))
                val rawPressure = when {
                    forceCeilingCapRatio > 0.0 && frac in 0.28..(0.28 + forceCeilingCapRatio) -> pMax
                    clusterOaNearMin && frac < 0.35 -> pMin + 0.35 * (frac / 0.35)
                    clusterOaNearMin -> (pMin + 1.2) + (peakPressure - pMin - 1.2) * cycleWave
                    highPressureCentralSurge && frac in 0.42..0.84 ->
                        (9.2 + (peakPressure - 9.2) * cycleWave).coerceAtMost(pMax)
                    else -> basePressure + (peakPressure - basePressure) * cycleWave
                }.coerceIn(pMin, pMax)
                val leakWave = 0.5 + 0.5 * sin(2.0 * PI * (frac * 5.0 + 0.4))
                val leak = (baseLeak + (peakLeak - baseLeak) * leakWave * leakWave).coerceAtLeast(0.0)
                val fl = (0.1 + 0.2 * abs(sin(i * 0.1))).toFloat()
                samples.add(
                    RespiratorySample(
                        timestampEpochMs = tMs,
                        flowLpm = (22f * sin(2.0 * PI * i * 0.5)).toFloat(),
                        maskPressureCmH2O = (rawPressure - 0.1).toFloat(),
                        therapyPressureCmH2O = rawPressure.toFloat(),
                        leakLpm = leak.toFloat(),
                        respiratoryRateBpm = 14.5f,
                        tidalVolumeMl = 460f,
                        minuteVentilationLpm = 6.67f,
                        flowLimitation = fl,
                        snoreIndex = (fl * 0.5f),
                        maskOn = true,
                        sourceType = sourceType
                    )
                )
            }

            val sessionId = "${if (sourceType == DataSourceType.TEST_SYNTHETIC) "sim" else "sd"}_${scenario.id}_$therapyDate"
            val events = mutableListOf<DetailedRespiratoryEvent>()
            var evIdx = 0
            fun addEvents(count: Int, type: RespiratoryEventType, candidates: List<Int>, baseDur: Double) {
                if (count <= 0 || candidates.isEmpty()) return
                for (k in 0 until count) {
                    val s = samples[candidates[(k * candidates.size / count).coerceIn(0, candidates.lastIndex)]]
                    events.add(
                        DetailedRespiratoryEvent(
                            eventId = "${sessionId}_ev_${evIdx++}",
                            sessionId = sessionId,
                            eventType = type,
                            startTimestamp = s.timestampEpochMs,
                            durationSeconds = baseDur + (k % 5),
                            source = sourceType,
                            origin = MeasurementOrigin.DEVICE_REPORTED,
                            pressureAtEvent = s.therapyPressureCmH2O?.toDouble(),
                            leakAtEvent = s.leakLpm?.toDouble(),
                            flowLimitationAtEvent = s.flowLimitation?.toDouble()
                        )
                    )
                }
            }

            val allIdx = samples.indices.toList()
            val oaCand = when {
                forceCeilingCapRatio > 0.0 -> samples.indices.filter { (samples[it].therapyPressureCmH2O ?: 0f) >= pMax - 0.3 }.ifEmpty { allIdx }
                clusterOaNearMin -> samples.indices.filter { (samples[it].therapyPressureCmH2O ?: 99f) <= pMin + 0.9 }.ifEmpty { allIdx }
                else -> allIdx
            }
            val caCand = when {
                highPressureCentralSurge -> samples.indices.filter { (samples[it].therapyPressureCmH2O ?: 0f) > 9.0 }.ifEmpty { allIdx }
                else -> allIdx
            }

            addEvents(oaPerNight[idx % oaPerNight.size], RespiratoryEventType.OBSTRUCTIVE_APNEA, oaCand, 14.0)
            addEvents(caPerNight[idx % caPerNight.size], RespiratoryEventType.CENTRAL_APNEA, caCand, 16.0)
            addEvents(hPerNight[idx % hPerNight.size], RespiratoryEventType.HYPOPNEA, oaCand, 18.0)
            if (csrMinutes > 0.0) {
                val s = samples[(samples.size * 0.6).toInt().coerceIn(0, samples.lastIndex)]
                events.add(
                    DetailedRespiratoryEvent(
                        eventId = "${sessionId}_csr_0",
                        sessionId = sessionId,
                        eventType = RespiratoryEventType.CHEYNE_STOKES,
                        startTimestamp = s.timestampEpochMs,
                        durationSeconds = csrMinutes * 60.0,
                        source = sourceType,
                        origin = MeasurementOrigin.DEVICE_REPORTED,
                        pressureAtEvent = s.therapyPressureCmH2O?.toDouble(),
                        leakAtEvent = s.leakLpm?.toDouble()
                    )
                )
            }

            val baseSession = TherapySession(
                sessionId = sessionId,
                deviceId = if (sourceType == DataSourceType.TEST_SYNTHETIC) "SIM-AS11-TEST" else "AA:BB:CC:DD:EE:11",
                deviceSerial = if (sourceType == DataSourceType.TEST_SYNTHETIC) null else "23241234567",
                deviceModel = "ResMed AirSense 11 AutoSet",
                firmwareVersion = "SW04600.11.8.2",
                therapyDate = therapyDate,
                startTimestamp = startMs,
                endTimestamp = startMs + durationSec * 1000L,
                timezoneId = tzId,
                utcOffsetMinutes = TimeZone.getTimeZone(tzId).getOffset(startMs) / 60_000,
                usageMinutes = usageHours * 60.0,
                durationSeconds = durationSec,
                maskOffSeconds = 0L,
                interruptionCount = 0,
                isFinalized = true,
                sourceType = sourceType,
                origin = MeasurementOrigin.DEVICE_REPORTED,
                qualityStatus = DataQualityStatus.VALID,
                timestampSource = if (sourceType == DataSourceType.SD_CARD) "SD_CARD_EDF" else "DEVICE_RTC",
                rawPayloadId = "raw_$sessionId",
                rawPayloadHashSha256 = TherapyDataValidator.sha256Hex(sessionId),
                mode = TherapyMode.APAP,
                minimumPressure = pMin,
                maximumPressure = pMax,
                eprEnabled = true,
                eprLevel = 2,
                packetCompletenessPct = 99.5
            )
            val populated = TherapyMetricsCalculator.populateSessionMetricsFromDetailedData(
                baseSession = baseSession,
                samples = samples,
                events = events,
                advisoryLeakThresholdLpm = 24.0
            )
            val summary = TherapyMetricsCalculator.aggregateSessionsToNightSummaries(listOf(populated)).firstOrNull()
                ?: NightSummary(
                    therapyDate = populated.therapyDate,
                    primarySessionId = populated.sessionId,
                    sessionIds = listOf(populated.sessionId),
                    sessionCount = 1,
                    timezoneId = populated.timezoneId,
                    utcOffsetMinutes = populated.utcOffsetMinutes,
                    startTimestamp = populated.startTimestamp,
                    endTimestamp = populated.endTimestamp,
                    usageMinutes = populated.usageMinutes,
                    maskOffMinutes = 0.0,
                    ahi = populated.ahi,
                    totalAi = populated.totalAi,
                    oai = populated.oai,
                    cai = populated.cai,
                    uai = populated.uai,
                    hi = populated.hi,
                    reraIndex = populated.reraIndex,
                    csrDurationMinutes = populated.csrDurationMinutes,
                    csrPercent = populated.csrPercentage,
                    mode = populated.mode,
                    pressureMinConfigured = populated.minimumPressure,
                    pressureMaxConfigured = populated.maximumPressure,
                    fixedPressureConfigured = populated.fixedPressure,
                    pressureMedian = populated.pressureMedian,
                    pressure95 = populated.pressure95,
                    pressureMaxObserved = populated.pressureMax,
                    singleDevicePressure = populated.singleDevicePressure,
                    pctTimeAtMaxPressure = populated.pctTimeAtMaxPressure,
                    pctTimeNearMinPressure = populated.pctTimeNearMinPressure,
                    obstructiveEventsNearMinPct = populated.obstructiveEventsNearMinPct,
                    leakMedian = populated.leakMedian,
                    leak95 = populated.leak95,
                    largeLeakMinutes = populated.largeLeakMinutes,
                    largeLeakPct = populated.largeLeakPercent,
                    deviceLargeLeakFlag = populated.deviceLargeLeakFlag,
                    deviceLargeLeakThresholdLpm = populated.deviceLargeLeakThresholdLpm,
                    advisoryLeakThresholdLpm = populated.advisoryLeakThresholdLpm,
                    respiratoryRateMedian = populated.respiratoryRate,
                    tidalVolumeMedianMl = populated.tidalVolumeMl,
                    minuteVentilationMedianLpm = populated.minuteVentilationLpm,
                    flowLimitation95 = populated.flowLimitationMetric,
                    snore95 = populated.snoreMetric,
                    packetCompletenessPct = populated.packetCompletenessPct,
                    totalOaCount = populated.totalOaCount,
                    totalCaCount = populated.totalCaCount,
                    totalHCount = populated.totalHCount,
                    totalUaCount = populated.totalUaCount,
                    sourceTypes = setOf(sourceType),
                    qualityStatus = populated.qualityStatus,
                    qualityNotes = populated.qualityNotes,
                    hasDetailedEventData = true,
                    hasDetailedWaveformData = true,
                    isFinalized = true
                )
            FixtureNightBundle(populated, samples, events, summary)
        }
    }
}
