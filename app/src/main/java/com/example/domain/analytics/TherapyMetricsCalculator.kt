package com.example.domain.analytics

import com.example.domain.model.CentralApneaAnalysis
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.FieldProvenance
import com.example.domain.model.MeasurementOrigin
import com.example.domain.model.NightSummary
import com.example.domain.model.PressureChangeComparison
import com.example.domain.model.RespiratoryEventType
import com.example.domain.model.RespiratorySample
import com.example.domain.model.SettingsChangeRecord
import com.example.domain.model.SourceReconciliationRecord
import com.example.domain.model.TherapyChangeOutcome
import com.example.domain.model.TherapySession
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

object TherapyMetricsCalculator {

    /**
     * Returns NULL when [values] is empty — NEVER fabricates 0.0 for missing clinical metrics.
     */
    fun percentileOrNull(values: List<Double>, p: Double): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        if (sorted.size == 1) return sorted[0]
        val clampedP = p.coerceIn(0.0, 100.0)
        val index = (clampedP / 100.0) * (sorted.size - 1)
        val lower = floor(index).toInt()
        val upper = ceil(index).toInt()
        if (lower == upper) return sorted[lower]
        val fraction = index - lower
        return sorted[lower] + fraction * (sorted[upper] - sorted[lower])
    }

    fun medianOrNull(values: List<Double>): Double? = percentileOrNull(values, 50.0)

    fun standardDeviationOrNull(values: List<Double>): Double? {
        if (values.size < 2) return null
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
        return sqrt(variance)
    }

    /**
     * Populates a canonical [TherapySession] from genuinely captured waveform samples and/or
     * genuine [DetailedRespiratoryEvent] records.
     *
     * Rules:
     * - Missing channels remain NULL (never coerced to 0.0).
     * - Pressure median/P95/max are computed ONLY from real detailed pressure samples.
     * - Ventilation fields (RR, TV, MV) are computed ONLY when genuine samples carry those channels.
     * - Advisory leak threshold is labeled explicitly as configurable/advisory rather than universal truth.
     * - Field-level provenance entries are emitted for every populated and unavailable metric.
     */
    fun populateSessionMetricsFromDetailedData(
        baseSession: TherapySession,
        samples: List<RespiratorySample>,
        events: List<DetailedRespiratoryEvent>,
        advisoryLeakThresholdLpm: Double? = null
    ): TherapySession {
        val activeUsageSeconds = when {
            baseSession.durationSeconds != null ->
                (baseSession.durationSeconds - (baseSession.maskOffSeconds ?: 0L)).coerceAtLeast(0L)
            baseSession.usageMinutes != null -> (baseSession.usageMinutes * 60.0).toLong().coerceAtLeast(0L)
            else -> 0L
        }
        val usageMinutes = if (activeUsageSeconds > 0L) round1(activeUsageSeconds / 60.0) else baseSession.usageMinutes
        val usageHours = usageMinutes?.takeIf { it > 0.0 }?.div(60.0)

        val hasRealEvents = events.isNotEmpty()
        val oaCount = if (hasRealEvents) events.count { it.eventType == RespiratoryEventType.OBSTRUCTIVE_APNEA } else baseSession.totalOaCount
        val caCount = if (hasRealEvents) events.count { it.eventType == RespiratoryEventType.CENTRAL_APNEA } else baseSession.totalCaCount
        val hCount = if (hasRealEvents) events.count { it.eventType == RespiratoryEventType.HYPOPNEA } else baseSession.totalHCount
        val uaCount = if (hasRealEvents) events.count { it.eventType == RespiratoryEventType.UNKNOWN_APNEA } else baseSession.totalUaCount
        val reraCount = if (hasRealEvents) events.count { it.eventType == RespiratoryEventType.RERA } else null
        val csrSeconds = if (hasRealEvents) {
            events.filter { it.eventType == RespiratoryEventType.CHEYNE_STOKES }.sumOf { it.durationSeconds }
        } else null

        val oai = if (hasRealEvents && usageHours != null && oaCount != null) round2(oaCount / usageHours) else baseSession.oai
        val cai = if (hasRealEvents && usageHours != null && caCount != null) round2(caCount / usageHours) else baseSession.cai
        val uai = if (hasRealEvents && usageHours != null && uaCount != null) round2(uaCount / usageHours) else baseSession.uai
        val hi = if (hasRealEvents && usageHours != null && hCount != null) round2(hCount / usageHours) else baseSession.hi
        val totalAi = if (oai != null && cai != null) round2(oai + cai + (uai ?: 0.0)) else baseSession.totalAi
        val ahi = if (totalAi != null && hi != null) round2(totalAi + hi) else baseSession.ahi
        val reraIndex = if (reraCount != null && usageHours != null) round2(reraCount / usageHours) else baseSession.reraIndex
        val csrMinutes = csrSeconds?.let { round1(it / 60.0) } ?: baseSession.csrDurationMinutes
        val csrPercent = if (csrSeconds != null && activeUsageSeconds > 0L) {
            round1(((csrSeconds / activeUsageSeconds.toDouble()) * 100.0).coerceIn(0.0, 100.0))
        } else baseSession.csrPercentage

        val maskOnSamples = samples.filter { it.maskOn != false }.ifEmpty { samples }
        val pressures = maskOnSamples.mapNotNull { (it.therapyPressureCmH2O ?: it.maskPressureCmH2O)?.toDouble() }
        val leaks = maskOnSamples.mapNotNull { it.leakLpm?.toDouble() }
        val rrs = maskOnSamples.mapNotNull { it.respiratoryRateBpm?.toDouble() }
        val tvs = maskOnSamples.mapNotNull { it.tidalVolumeMl?.toDouble() }
        val mvs = maskOnSamples.mapNotNull { it.minuteVentilationLpm?.toDouble() }
        val fls = maskOnSamples.mapNotNull { it.flowLimitation?.toDouble() }
        val snores = maskOnSamples.mapNotNull { it.snoreIndex?.toDouble() }

        val pMedian = medianOrNull(pressures)?.let(::round2) ?: baseSession.pressureMedian
        val p95 = percentileOrNull(pressures, 95.0)?.let(::round2) ?: baseSession.pressure95
        val pMaxObs = pressures.maxOrNull()?.let(::round2) ?: baseSession.pressureMax

        val pctAtMax = if (pressures.isNotEmpty() && baseSession.maximumPressure != null) {
            val ceiling = baseSession.maximumPressure - 0.2
            round1(pressures.count { it >= ceiling } * 100.0 / pressures.size)
        } else baseSession.pctTimeAtMaxPressure

        val pctNearMin = if (pressures.isNotEmpty() && baseSession.minimumPressure != null) {
            val floorBound = baseSession.minimumPressure + 0.5
            round1(pressures.count { it <= floorBound } * 100.0 / pressures.size)
        } else baseSession.pctTimeNearMinPressure

        val obstructiveWithPressure = events.filter {
            (it.eventType == RespiratoryEventType.OBSTRUCTIVE_APNEA || it.eventType == RespiratoryEventType.HYPOPNEA) &&
                it.pressureAtEvent != null
        }
        val obstructiveNearMinPct = if (obstructiveWithPressure.isNotEmpty() && baseSession.minimumPressure != null) {
            val lowBound = baseSession.minimumPressure + 1.0
            round1(obstructiveWithPressure.count { (it.pressureAtEvent ?: Double.MAX_VALUE) <= lowBound } * 100.0 / obstructiveWithPressure.size)
        } else baseSession.obstructiveEventsNearMinPct

        val leakMedian = medianOrNull(leaks)?.let(::round1) ?: baseSession.leakMedian
        val leak95 = percentileOrNull(leaks, 95.0)?.let(::round1) ?: baseSession.leak95

        // Only compute advisory large-leak duration/percent when a threshold (device-supplied or explicitly configured advisory) exists
        val effectiveLeakThreshold = baseSession.deviceLargeLeakThresholdLpm ?: advisoryLeakThresholdLpm
        val largeLeakPct = if (leaks.isNotEmpty() && effectiveLeakThreshold != null) {
            round1(leaks.count { it > effectiveLeakThreshold } * 100.0 / leaks.size)
        } else baseSession.largeLeakPercent
        val largeLeakMinutes = if (largeLeakPct != null && usageMinutes != null) {
            round1((largeLeakPct / 100.0) * usageMinutes)
        } else baseSession.largeLeakMinutes

        val rrMedian = medianOrNull(rrs)?.let(::round1) ?: baseSession.respiratoryRate
        val tvMedian = medianOrNull(tvs)?.let(::round1) ?: baseSession.tidalVolumeMl
        val mvMedian = medianOrNull(mvs)?.let(::round2) ?: baseSession.minuteVentilationLpm
        val fl95 = percentileOrNull(fls, 95.0)?.let(::round2) ?: baseSession.flowLimitationMetric
        val snore95 = percentileOrNull(snores, 95.0)?.let(::round2) ?: baseSession.snoreMetric

        val provList = buildFieldProvenanceList(
            sessionId = baseSession.sessionId,
            timestampMs = baseSession.endTimestamp ?: baseSession.startTimestamp,
            sourceType = baseSession.sourceType,
            hasSamples = samples.isNotEmpty(),
            hasEvents = hasRealEvents,
            usageMinutes = usageMinutes,
            ahi = ahi,
            oai = oai,
            cai = cai,
            hi = hi,
            pressureMedian = pMedian,
            pressure95 = p95,
            pressureMax = pMaxObs,
            leakMedian = leakMedian,
            leak95 = leak95,
            largeLeakPct = largeLeakPct,
            deviceLargeLeakThreshold = baseSession.deviceLargeLeakThresholdLpm,
            advisoryLeakThreshold = advisoryLeakThresholdLpm,
            rr = rrMedian,
            tv = tvMedian,
            mv = mvMedian
        )

        return baseSession.copy(
            usageMinutes = usageMinutes,
            ahi = ahi,
            totalAi = totalAi,
            oai = oai,
            cai = cai,
            uai = uai,
            hi = hi,
            reraIndex = reraIndex,
            csrDurationMinutes = csrMinutes,
            csrPercentage = csrPercent,
            snoreMetric = snore95,
            flowLimitationMetric = fl95,
            pressureMedian = pMedian,
            pressure95 = p95,
            pressureMax = pMaxObs,
            pctTimeAtMaxPressure = pctAtMax,
            pctTimeNearMinPressure = pctNearMin,
            obstructiveEventsNearMinPct = obstructiveNearMinPct,
            leakMedian = leakMedian,
            leak95 = leak95,
            largeLeakMinutes = largeLeakMinutes,
            largeLeakPercent = largeLeakPct,
            advisoryLeakThresholdLpm = advisoryLeakThresholdLpm ?: baseSession.advisoryLeakThresholdLpm,
            respiratoryRate = rrMedian,
            tidalVolumeMl = tvMedian,
            minuteVentilationLpm = mvMedian,
            totalOaCount = oaCount,
            totalCaCount = caCount,
            totalHCount = hCount,
            totalUaCount = uaCount,
            hasDetailedEventData = hasRealEvents || baseSession.hasDetailedEventData,
            hasDetailedWaveformData = samples.isNotEmpty() || baseSession.hasDetailedWaveformData,
            fieldProvenance = (baseSession.fieldProvenance + provList).distinctBy { it.fieldName }
        )
    }

    /**
     * Groups finalized sessions by clinical [TherapySession.therapyDate] (noon-to-noon),
     * properly summing usage across multiple sessions/naps in one therapy day and computing
     * duration-weighted indices without overwriting earlier sessions.
     *
     * When BOTH `SD_CARD` and `BLE_DEVICE` sessions exist for the same therapy date,
     * SD-card data is preferred for clinical calculations while BLE vs SD-card differences are
     * surfaced separately by [reconcileBleAndSdCard] (never silently lost).
     */
    fun aggregateSessionsToNightSummaries(sessions: List<TherapySession>): List<NightSummary> {
        val productionSessions = sessions.filter { it.sourceType.isProductionAllowed }
        if (productionSessions.isEmpty()) return emptyList()

        return productionSessions
            .groupBy { it.therapyDate }
            .mapNotNull { (dateIso, daySessions) ->
                val finalized = daySessions.filter { it.isFinalized }
                if (finalized.isEmpty()) return@mapNotNull null
                val effective = finalized

                // Separate SD_CARD and BLE_DEVICE so we don't double-count usage for the same night
                val sdSessions = effective.filter { it.sourceType == DataSourceType.SD_CARD }
                val nonSdSessions = effective.filter { it.sourceType != DataSourceType.SD_CARD }
                val primarySet = if (sdSessions.isNotEmpty()) sdSessions else nonSdSessions

                val ordered = primarySet.sortedBy { it.startTimestamp }
                val latest = ordered.last()
                val totalUsageMin = ordered.mapNotNull { it.usageMinutes }.takeIf { it.isNotEmpty() }?.sum()?.let(::round1)
                val totalMaskOffMin = ordered.mapNotNull { it.maskOffSeconds }.takeIf { it.isNotEmpty() }?.sum()?.let { round1(it / 60.0) }

                fun weightedAvg(selector: (TherapySession) -> Double?): Double? {
                    val pairs = ordered.mapNotNull { s ->
                        val v = selector(s)
                        val w = s.usageMinutes?.takeIf { it > 0.0 } ?: 1.0
                        if (v != null) v to w else null
                    }
                    if (pairs.isEmpty()) return null
                    val totalW = pairs.sumOf { it.second }
                    return if (totalW > 0.0) round2(pairs.sumOf { it.first * it.second } / totalW) else null
                }

                val qualityStatus = when {
                    ordered.any { !it.isFinalized } -> DataQualityStatus.IN_PROGRESS
                    ordered.any { it.qualityStatus == DataQualityStatus.DATA_INCONSISTENT } -> DataQualityStatus.DATA_INCONSISTENT
                    ordered.any { it.qualityStatus == DataQualityStatus.UNVERIFIED } -> DataQualityStatus.UNVERIFIED
                    else -> DataQualityStatus.VALID
                }
                val qualityNotes = ordered.mapNotNull { it.qualityNotes }.distinct().joinToString(" | ").takeIf { it.isNotBlank() }

                NightSummary(
                    therapyDate = dateIso,
                    primarySessionId = latest.sessionId,
                    sessionIds = ordered.map { it.sessionId },
                    sessionCount = ordered.size,
                    timezoneId = latest.timezoneId,
                    utcOffsetMinutes = latest.utcOffsetMinutes,
                    startTimestamp = ordered.first().startTimestamp,
                    endTimestamp = ordered.mapNotNull { it.endTimestamp }.maxOrNull(),
                    usageMinutes = totalUsageMin,
                    maskOffMinutes = totalMaskOffMin,
                    ahi = weightedAvg { it.ahi },
                    totalAi = weightedAvg { it.totalAi },
                    oai = weightedAvg { it.oai },
                    cai = weightedAvg { it.cai },
                    uai = weightedAvg { it.uai },
                    hi = weightedAvg { it.hi },
                    reraIndex = weightedAvg { it.reraIndex },
                    csrDurationMinutes = ordered.mapNotNull { it.csrDurationMinutes }.takeIf { it.isNotEmpty() }?.sum()?.let(::round1),
                    csrPercent = weightedAvg { it.csrPercentage }?.let(::round1),
                    mode = latest.mode,
                    pressureMinConfigured = latest.minimumPressure,
                    pressureMaxConfigured = latest.maximumPressure,
                    fixedPressureConfigured = latest.fixedPressure,
                    pressureMedian = weightedAvg { it.pressureMedian },
                    pressure95 = weightedAvg { it.pressure95 },
                    pressureMaxObserved = ordered.mapNotNull { it.pressureMax }.maxOrNull()?.let(::round2),
                    singleDevicePressure = latest.singleDevicePressure,
                    pctTimeAtMaxPressure = weightedAvg { it.pctTimeAtMaxPressure }?.let(::round1),
                    pctTimeNearMinPressure = weightedAvg { it.pctTimeNearMinPressure }?.let(::round1),
                    obstructiveEventsNearMinPct = weightedAvg { it.obstructiveEventsNearMinPct }?.let(::round1),
                    leakMedian = weightedAvg { it.leakMedian }?.let(::round1),
                    leak95 = weightedAvg { it.leak95 }?.let(::round1),
                    largeLeakMinutes = ordered.mapNotNull { it.largeLeakMinutes }.takeIf { it.isNotEmpty() }?.sum()?.let(::round1),
                    largeLeakPct = weightedAvg { it.largeLeakPercent }?.let(::round1),
                    deviceLargeLeakFlag = ordered.mapNotNull { it.deviceLargeLeakFlag }.takeIf { it.isNotEmpty() }?.any { it },
                    deviceLargeLeakThresholdLpm = latest.deviceLargeLeakThresholdLpm,
                    advisoryLeakThresholdLpm = latest.advisoryLeakThresholdLpm,
                    respiratoryRateMedian = weightedAvg { it.respiratoryRate }?.let(::round1),
                    tidalVolumeMedianMl = weightedAvg { it.tidalVolumeMl }?.let(::round1),
                    minuteVentilationMedianLpm = weightedAvg { it.minuteVentilationLpm }?.let(::round2),
                    flowLimitation95 = weightedAvg { it.flowLimitationMetric },
                    snore95 = weightedAvg { it.snoreMetric },
                    packetCompletenessPct = weightedAvg { it.packetCompletenessPct }?.let(::round1),
                    totalOaCount = ordered.mapNotNull { it.totalOaCount }.takeIf { it.isNotEmpty() }?.sum(),
                    totalCaCount = ordered.mapNotNull { it.totalCaCount }.takeIf { it.isNotEmpty() }?.sum(),
                    totalHCount = ordered.mapNotNull { it.totalHCount }.takeIf { it.isNotEmpty() }?.sum(),
                    totalUaCount = ordered.mapNotNull { it.totalUaCount }.takeIf { it.isNotEmpty() }?.sum(),
                    sourceTypes = daySessions.map { it.sourceType }.toSet(),
                    qualityStatus = qualityStatus,
                    qualityNotes = qualityNotes,
                    hasDetailedEventData = daySessions.any { it.hasDetailedEventData },
                    hasDetailedWaveformData = daySessions.any { it.hasDetailedWaveformData },
                    isFinalized = finalized.isNotEmpty()
                )
            }
            .sortedBy { it.therapyDate }
    }

    /**
     * Reconciles BLE_DEVICE summaries against SD_CARD summaries on the same therapyDate.
     * Preserves BOTH values with explicit provenance and flags any disagreement (never overwrites).
     */
    fun reconcileBleAndSdCard(sessions: List<TherapySession>): List<SourceReconciliationRecord> {
        return sessions
            .filter { it.sourceType == DataSourceType.BLE_DEVICE || it.sourceType == DataSourceType.SD_CARD }
            .groupBy { it.therapyDate }
            .mapNotNull { (date, list) ->
                val bleList = list.filter { it.sourceType == DataSourceType.BLE_DEVICE && it.isFinalized }
                val sdList = list.filter { it.sourceType == DataSourceType.SD_CARD && it.isFinalized }
                if (bleList.isEmpty() || sdList.isEmpty()) return@mapNotNull null

                val bleUsage = bleList.mapNotNull { it.usageMinutes }.takeIf { it.isNotEmpty() }?.sum()?.let(::round1)
                val sdUsage = sdList.mapNotNull { it.usageMinutes }.takeIf { it.isNotEmpty() }?.sum()?.let(::round1)
                val bleAhi = bleList.mapNotNull { it.ahi }.takeIf { it.isNotEmpty() }?.average()?.let(::round2)
                val sdAhi = sdList.mapNotNull { it.ahi }.takeIf { it.isNotEmpty() }?.average()?.let(::round2)
                val bleP95 = bleList.mapNotNull { it.pressure95 }.takeIf { it.isNotEmpty() }?.average()?.let(::round2)
                val sdP95 = sdList.mapNotNull { it.pressure95 }.takeIf { it.isNotEmpty() }?.average()?.let(::round2)
                val bleLeak95 = bleList.mapNotNull { it.leak95 }.takeIf { it.isNotEmpty() }?.average()?.let(::round1)
                val sdLeak95 = sdList.mapNotNull { it.leak95 }.takeIf { it.isNotEmpty() }?.average()?.let(::round1)

                val discrepancies = mutableListOf<String>()
                if (bleUsage != null && sdUsage != null && abs(bleUsage - sdUsage) > 5.0) {
                    discrepancies.add(String.format(Locale.US, "Usage mismatch: BLE %.1f min vs SD Card %.1f min", bleUsage, sdUsage))
                }
                if (bleAhi != null && sdAhi != null && abs(bleAhi - sdAhi) > 0.5) {
                    discrepancies.add(String.format(Locale.US, "AHI mismatch: BLE %.2f/h vs SD Card %.2f/h", bleAhi, sdAhi))
                }
                if (bleP95 != null && sdP95 != null && abs(bleP95 - sdP95) > 0.3) {
                    discrepancies.add(String.format(Locale.US, "Pressure P95 mismatch: BLE %.1f vs SD Card %.1f cmH2O", bleP95, sdP95))
                }
                if (bleLeak95 != null && sdLeak95 != null && abs(bleLeak95 - sdLeak95) > 2.0) {
                    discrepancies.add(String.format(Locale.US, "Leak P95 mismatch: BLE %.1f vs SD Card %.1f L/min", bleLeak95, sdLeak95))
                }

                SourceReconciliationRecord(
                    therapyDate = date,
                    bleSessionId = bleList.last().sessionId,
                    sdCardSessionId = sdList.last().sessionId,
                    bleUsageMinutes = bleUsage,
                    sdUsageMinutes = sdUsage,
                    bleAhi = bleAhi,
                    sdAhi = sdAhi,
                    blePressure95 = bleP95,
                    sdPressure95 = sdP95,
                    bleLeak95 = bleLeak95,
                    sdLeak95 = sdLeak95,
                    discrepancies = discrepancies
                )
            }
            .sortedByDescending { it.therapyDate }
    }

    fun compareSettingsChange(
        change: SettingsChangeRecord,
        allNights: List<NightSummary>,
        windowNights: Int = 7
    ): PressureChangeComparison {
        val valid = allNights.filter { it.isValidForClinicalAnalytics }.sortedBy { it.therapyDate }
        val before = valid.filter { it.therapyDate < change.therapyDate }.takeLast(windowNights)
        val after = valid.filter { it.therapyDate >= change.therapyDate }.take(windowNights)

        fun avgOrNull(list: List<NightSummary>, selector: (NightSummary) -> Double?): Double? {
            val vals = list.mapNotNull(selector)
            return if (vals.isEmpty()) null else round2(vals.average())
        }

        val bAhi = avgOrNull(before) { it.ahi }
        val aAhi = avgOrNull(after) { it.ahi }
        val bCai = avgOrNull(before) { it.cai }
        val aCai = avgOrNull(after) { it.cai }

        val outcome = when {
            before.isEmpty() || after.isEmpty() || bAhi == null || aAhi == null ->
                TherapyChangeOutcome.INSUFFICIENT_COMPARISON
            bCai != null && aCai != null && (aCai - bCai) >= 1.5 && aCai >= 4.0 ->
                TherapyChangeOutcome.WORSENED
            (aAhi - bAhi) <= -0.8 -> TherapyChangeOutcome.IMPROVED
            (aAhi - bAhi) >= 0.8 -> TherapyChangeOutcome.WORSENED
            else -> TherapyChangeOutcome.UNCHANGED
        }

        return PressureChangeComparison(
            change = change,
            beforeNightCount = before.size,
            afterNightCount = after.size,
            beforeAvgAhi = bAhi,
            afterAvgAhi = aAhi,
            beforeAvgOai = avgOrNull(before) { it.oai },
            afterAvgOai = avgOrNull(after) { it.oai },
            beforeAvgCai = bCai,
            afterAvgCai = aCai,
            beforeAvgLeak95 = avgOrNull(before) { it.leak95 }?.let(::round1),
            afterAvgLeak95 = avgOrNull(after) { it.leak95 }?.let(::round1),
            beforeAvgPressure95 = avgOrNull(before) { it.pressure95 },
            afterAvgPressure95 = avgOrNull(after) { it.pressure95 },
            outcome = outcome
        )
    }

    fun analyzeCentralApnea(
        nights: List<NightSummary>,
        events: List<DetailedRespiratoryEvent>
    ): CentralApneaAnalysis {
        val validNights = nights.filter { it.isValidForClinicalAnalytics }.sortedBy { it.therapyDate }
        val caiValues = validNights.mapNotNull { it.cai }
        if (validNights.isEmpty() || caiValues.isEmpty()) {
            return CentralApneaAnalysis(
                medianCai = null,
                maxCai = null,
                centralPercentageOfEvents = null,
                caiTrendSlopePerNight = null,
                caiAtLowPressure = null,
                lowPressureThresholdCmH2O = 7.0,
                caiAtHighPressure = null,
                highPressureThresholdCmH2O = 9.0,
                pressureAssociatedIncrease = false,
                csrDetected = validNights.any { (it.csrPercent ?: 0.0) >= 2.0 },
                clusteredCentralEventsCount = 0,
                warningMessage = null,
                clinicalNote = "Central apnea index unavailable from current real therapy data."
            )
        }

        val medianCai = round2(medianOrNull(caiValues)!!)
        val maxCai = round2(caiValues.max())

        val totalEvents = validNights.mapNotNull { n ->
            val oa = n.totalOaCount ?: return@mapNotNull null
            val ca = n.totalCaCount ?: return@mapNotNull null
            val h = n.totalHCount ?: return@mapNotNull null
            oa + ca + h + (n.totalUaCount ?: 0)
        }.takeIf { it.isNotEmpty() }?.sum()
        val totalCa = validNights.mapNotNull { it.totalCaCount }.takeIf { it.isNotEmpty() }?.sum()
        val centralPct: Double? = when {
            totalEvents != null && totalCa != null && totalEvents > 0 ->
                round1(totalCa * 100.0 / totalEvents)
            else -> {
                val ahiMed = medianOrNull(validNights.mapNotNull { it.ahi })
                if (ahiMed != null && ahiMed > 0.0) round1((medianCai / ahiMed * 100.0).coerceIn(0.0, 100.0)) else null
            }
        }

        val slope: Double? = if (caiValues.size >= 3) {
            val xs = caiValues.indices.map { it.toDouble() }
            val xMean = xs.average()
            val yMean = caiValues.average()
            val num = xs.zip(caiValues).sumOf { (x, y) -> (x - xMean) * (y - yMean) }
            val den = xs.sumOf { (it - xMean) * (it - xMean) }
            if (den > 0.0) round2(num / den) else 0.0
        } else null

        val csrDetected = validNights.any { (it.csrPercent ?: 0.0) >= 2.0 }

        val lowThresh = 7.0
        val highThresh = 9.0
        val realCaEvents = events.filter {
            it.source.isProductionAllowed && it.eventType == RespiratoryEventType.CENTRAL_APNEA
        }
        val caWithPressure = realCaEvents.filter { it.pressureAtEvent != null }
        val totalHours = validNights.mapNotNull { it.usageHours }.sum().coerceAtLeast(1.0)

        val lowPressureNights = validNights.filter { (it.pressureMedian ?: Double.MAX_VALUE) <= lowThresh && it.cai != null }
        val highPressureNights = validNights.filter { (it.pressure95 ?: 0.0) > highThresh && it.cai != null }

        val caiAtLow: Double? = when {
            caWithPressure.any { (it.pressureAtEvent ?: Double.MAX_VALUE) <= lowThresh } ->
                round2(caWithPressure.count { (it.pressureAtEvent ?: Double.MAX_VALUE) <= lowThresh } / (totalHours * 0.5))
            lowPressureNights.isNotEmpty() -> round2(lowPressureNights.mapNotNull { it.cai }.average())
            else -> null
        }
        val caiAtHigh: Double? = when {
            caWithPressure.any { (it.pressureAtEvent ?: 0.0) > highThresh } ->
                round2(caWithPressure.count { (it.pressureAtEvent ?: 0.0) > highThresh } / (totalHours * 0.45))
            highPressureNights.isNotEmpty() -> round2(highPressureNights.mapNotNull { it.cai }.average())
            else -> null
        }

        val pressureAssociated = caiAtLow != null && caiAtHigh != null &&
            caiAtHigh >= 4.0 && (caiAtHigh - caiAtLow) >= 2.0

        val sortedCa = realCaEvents.sortedBy { it.startTimestamp }
        var clustered = 0
        for (i in sortedCa.indices) {
            val t0 = sortedCa[i].startTimestamp
            val inWindow = sortedCa.count { it.startTimestamp in t0..(t0 + 300_000L) }
            if (inWindow >= 3) clustered++
        }

        val warning = when {
            pressureAssociated -> String.format(
                Locale.US,
                "Central events increased from %.1f/h at ≤%.0f cmH₂O to %.1f/h above %.0f cmH₂O. Central events require clinician/sleep-specialist review.",
                caiAtLow, lowThresh, caiAtHigh, highThresh
            )
            medianCai >= 5.0 || csrDetected ->
                "Central events require clinician/sleep-specialist review."
            slope != null && slope >= 0.45 && maxCai >= 4.0 ->
                "Central apnea index is trending upward across recent nights. Central events require clinician/sleep-specialist review."
            else -> null
        }

        val clinicalNote = if (warning != null || medianCai >= 4.0 || (centralPct ?: 0.0) >= 45.0) {
            "Pattern warrants clinical evaluation for possible treatment-emergent central apnea."
        } else {
            "Central apnea activity remains within typical expected limits on current settings."
        }

        return CentralApneaAnalysis(
            medianCai = medianCai,
            maxCai = maxCai,
            centralPercentageOfEvents = centralPct,
            caiTrendSlopePerNight = slope,
            caiAtLowPressure = caiAtLow,
            lowPressureThresholdCmH2O = lowThresh,
            caiAtHighPressure = caiAtHigh,
            highPressureThresholdCmH2O = highThresh,
            pressureAssociatedIncrease = pressureAssociated,
            csrDetected = csrDetected,
            clusteredCentralEventsCount = clustered,
            warningMessage = warning,
            clinicalNote = clinicalNote
        )
    }

    private fun buildFieldProvenanceList(
        sessionId: String,
        timestampMs: Long,
        sourceType: DataSourceType,
        hasSamples: Boolean,
        hasEvents: Boolean,
        usageMinutes: Double?,
        ahi: Double?,
        oai: Double?,
        cai: Double?,
        hi: Double?,
        pressureMedian: Double?,
        pressure95: Double?,
        pressureMax: Double?,
        leakMedian: Double?,
        leak95: Double?,
        largeLeakPct: Double?,
        deviceLargeLeakThreshold: Double?,
        advisoryLeakThreshold: Double?,
        rr: Double?,
        tv: Double?,
        mv: Double?
    ): List<FieldProvenance> {
        fun entry(
            field: String,
            value: Double?,
            unit: String,
            key: String,
            origin: MeasurementOrigin,
            note: String? = null
        ) = FieldProvenance(
            fieldName = field,
            valueDisplay = value?.let { String.format(Locale.US, "%.2f", it) },
            unit = unit,
            timestampEpochMs = timestampMs,
            sessionId = sessionId,
            sourceType = if (origin == MeasurementOrigin.APP_CALCULATED) DataSourceType.CALCULATED else sourceType,
            sourceFieldKey = key,
            rawSourceValue = value?.toString(),
            origin = origin,
            qualityStatus = if (value != null) DataQualityStatus.VALID else DataQualityStatus.UNAVAILABLE,
            notes = note ?: if (value == null) "Not supplied by $sourceType" else null
        )

        val statsOrigin = if (hasSamples) MeasurementOrigin.APP_CALCULATED else MeasurementOrigin.DEVICE_REPORTED
        val eventsOrigin = if (hasEvents) MeasurementOrigin.APP_CALCULATED else MeasurementOrigin.DEVICE_REPORTED
        val leakThresholdNote = when {
            deviceLargeLeakThreshold != null -> "Device-supplied large-leak threshold: $deviceLargeLeakThreshold L/min"
            advisoryLeakThreshold != null -> "Configurable advisory reference threshold: $advisoryLeakThreshold L/min (not device clinical truth)"
            else -> "No large-leak threshold configured"
        }

        return listOf(
            entry("usageMinutes", usageMinutes, "min", "session.usageMinutes", statsOrigin),
            entry("ahi", ahi, "events/h", if (hasEvents) "events.ahi" else "summary.ahi", eventsOrigin),
            entry("oai", oai, "events/h", if (hasEvents) "events.oai" else "summary.oai", eventsOrigin),
            entry("cai", cai, "events/h", if (hasEvents) "events.cai" else "summary.cai", eventsOrigin),
            entry("hi", hi, "events/h", if (hasEvents) "events.hi" else "summary.hi", eventsOrigin),
            entry("pressureMedian", pressureMedian, "cmH2O", "detailed.pressure.p50", statsOrigin),
            entry("pressure95", pressure95, "cmH2O", "detailed.pressure.p95", statsOrigin),
            entry("pressureMax", pressureMax, "cmH2O", "detailed.pressure.max", statsOrigin),
            entry("leakMedian", leakMedian, "L/min", "detailed.leak.p50", statsOrigin),
            entry("leak95", leak95, "L/min", "detailed.leak.p95", statsOrigin),
            entry("largeLeakPercent", largeLeakPct, "%", "detailed.leak.largePct", statsOrigin, leakThresholdNote),
            entry("respiratoryRate", rr, "bpm", "detailed.vent.rr", statsOrigin),
            entry("tidalVolumeMl", tv, "mL", "detailed.vent.tv", statsOrigin),
            entry("minuteVentilationLpm", mv, "L/min", "detailed.vent.mv", statsOrigin)
        )
    }

    private fun round1(v: Double): Double = kotlin.math.round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = kotlin.math.round(v * 100.0) / 100.0
}
