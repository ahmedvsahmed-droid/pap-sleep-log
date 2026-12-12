package com.example.domain.validation

import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.SettingsChangeRecord
import com.example.domain.model.SettingsChangedBy
import com.example.domain.model.TherapySession
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

sealed interface SessionValidationResult {
    /**
     * Accepted for storage; [validatedSession] preserves original raw source values untouched,
     * with [TherapySession.qualityStatus] set to [DataQualityStatus.VALID],
     * [DataQualityStatus.DATA_INCONSISTENT], or [DataQualityStatus.IN_PROGRESS].
     */
    data class Accepted(
        val validatedSession: TherapySession,
        val warnings: List<String> = emptyList()
    ) : SessionValidationResult

    /**
     * Hard-rejected from entering production storage (e.g., synthetic source, future date,
     * zero/negative finalized usage, out-of-range pressure, impossible percentage, duplicate ID).
     */
    data class Rejected(
        val reasons: List<String>,
        val status: DataQualityStatus
    ) : SessionValidationResult
}

/**
 * Authoritative clinical data-integrity validator enforcing Sections 1, 2, 3, 6, and 8.
 *
 * - NEVER silently mutates or "corrects" inconsistent device indices.
 * - Hard-rejects synthetic data in production, future timestamps, impossible percentages,
 *   negative indices, and unsupported AirSense 11 pressures.
 * - Marks internally inconsistent AHI/AI breakdowns as [DataQualityStatus.DATA_INCONSISTENT]
 *   while preserving original source values.
 */
class TherapyDataValidator(
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val allowSynthetic: Boolean = false
) {

    fun validateSession(
        session: TherapySession,
        existingSessionIds: Set<String> = emptySet(),
        allowUpdateExistingInProgress: Boolean = false
    ): SessionValidationResult {
        val nowMs = clockMillis()
        val rejectionReasons = mutableListOf<String>()

        // 1. Block synthetic sources in production
        if (!allowSynthetic && session.sourceType == DataSourceType.TEST_SYNTHETIC) {
            return SessionValidationResult.Rejected(
                reasons = listOf("Blocked TEST_SYNTHETIC session '${session.sessionId}' from entering production storage."),
                status = DataQualityStatus.BLOCKED_SYNTHETIC
            )
        }

        // 2. Duplicate session ID check (unless explicitly updating an active IN_PROGRESS session)
        if (!allowUpdateExistingInProgress && existingSessionIds.contains(session.sessionId)) {
            rejectionReasons.add("Duplicate sessionId '${session.sessionId}' already stored.")
        }

        // 3. Future timestamp / future therapyDate guard
        if (session.startTimestamp > nowMs + MAX_CLOCK_SKEW_MS) {
            return SessionValidationResult.Rejected(
                reasons = listOf("Session startTimestamp (${session.startTimestamp}) is in the future relative to current time ($nowMs)."),
                status = DataQualityStatus.REJECTED_FUTURE_DATE
            )
        }
        val endTs = session.endTimestamp
        if (endTs != null) {
            if (endTs > nowMs + MAX_CLOCK_SKEW_MS) {
                return SessionValidationResult.Rejected(
                    reasons = listOf("Session endTimestamp ($endTs) is in the future relative to current time ($nowMs)."),
                    status = DataQualityStatus.REJECTED_FUTURE_DATE
                )
            }
            if (endTs < session.startTimestamp) {
                rejectionReasons.add("Session endTimestamp ($endTs) precedes startTimestamp (${session.startTimestamp}).")
            }
        }
        val tz = runCatching { TimeZone.getTimeZone(session.timezoneId) }.getOrDefault(TimeZone.getDefault())
        val todayCalendarIso = formatCalendarDateIso(nowMs, tz)
        if (session.therapyDate > todayCalendarIso) {
            return SessionValidationResult.Rejected(
                reasons = listOf("Session therapyDate '${session.therapyDate}' is in the future (today is '$todayCalendarIso')."),
                status = DataQualityStatus.REJECTED_FUTURE_DATE
            )
        }

        // 4. Usage duration > 0 for finalized sessions
        if (session.isFinalized) {
            val usage = session.usageMinutes
            if (usage == null || usage <= 0.0) {
                rejectionReasons.add("Finalized therapy session must have usageMinutes > 0 (got $usage).")
            }
            if (endTs == null) {
                rejectionReasons.add("Finalized therapy session must have a non-null endTimestamp.")
            }
        }

        // 5. Pressure inside standard PAP supported range (4.0 - 20.0 cmH2O for therapy settings/stats)
        fun checkTherapyPressure(name: String, v: Double?) {
            if (v != null && (v.isNaN() || v < MIN_SUPPORTED_PRESSURE_CMH2O || v > MAX_SUPPORTED_PRESSURE_CMH2O)) {
                rejectionReasons.add("$name ($v cmH2O) is outside standard PAP supported range ($MIN_SUPPORTED_PRESSURE_CMH2O..$MAX_SUPPORTED_PRESSURE_CMH2O cmH2O).")
            }
        }
        checkTherapyPressure("minimumPressure", session.minimumPressure)
        checkTherapyPressure("maximumPressure", session.maximumPressure)
        checkTherapyPressure("fixedPressure", session.fixedPressure)
        checkTherapyPressure("rampStartPressure", session.rampStartPressure)
        checkTherapyPressure("pressureMedian", session.pressureMedian)
        checkTherapyPressure("pressure95", session.pressure95)
        checkTherapyPressure("pressureMax", session.pressureMax)
        checkTherapyPressure("singleDevicePressure", session.singleDevicePressure)
        if (session.minimumPressure != null && session.maximumPressure != null &&
            session.minimumPressure > session.maximumPressure
        ) {
            rejectionReasons.add("minimumPressure (${session.minimumPressure}) exceeds maximumPressure (${session.maximumPressure}).")
        }

        // 6. Non-negative indices & physical values
        fun checkNonNegative(name: String, v: Double?) {
            if (v != null && (v.isNaN() || v < 0.0)) {
                rejectionReasons.add("$name ($v) cannot be negative.")
            }
        }
        checkNonNegative("ahi", session.ahi)
        checkNonNegative("totalAi", session.totalAi)
        checkNonNegative("oai", session.oai)
        checkNonNegative("cai", session.cai)
        checkNonNegative("uai", session.uai)
        checkNonNegative("hi", session.hi)
        checkNonNegative("reraIndex", session.reraIndex)
        checkNonNegative("csrDurationMinutes", session.csrDurationMinutes)
        checkNonNegative("leakMedian", session.leakMedian)
        checkNonNegative("leak95", session.leak95)
        checkNonNegative("largeLeakMinutes", session.largeLeakMinutes)
        checkNonNegative("respiratoryRate", session.respiratoryRate)
        checkNonNegative("tidalVolumeMl", session.tidalVolumeMl)
        checkNonNegative("minuteVentilationLpm", session.minuteVentilationLpm)

        // 7. No impossible percentages (0..100%)
        fun checkPercentage(name: String, v: Double?) {
            if (v != null && (v.isNaN() || v < 0.0 || v > 100.0)) {
                rejectionReasons.add("$name ($v%) is outside valid 0..100% range.")
            }
        }
        checkPercentage("csrPercentage", session.csrPercentage)
        checkPercentage("pctTimeAtMaxPressure", session.pctTimeAtMaxPressure)
        checkPercentage("pctTimeNearMinPressure", session.pctTimeNearMinPressure)
        checkPercentage("obstructiveEventsNearMinPct", session.obstructiveEventsNearMinPct)
        checkPercentage("largeLeakPercent", session.largeLeakPercent)
        checkPercentage("packetCompletenessPct", session.packetCompletenessPct)

        if (rejectionReasons.isNotEmpty()) {
            return SessionValidationResult.Rejected(
                reasons = rejectionReasons,
                status = DataQualityStatus.DATA_INCONSISTENT
            )
        }

        // If session is still active/in-progress, keep IN_PROGRESS without finalizing
        if (!session.isFinalized) {
            return SessionValidationResult.Accepted(
                validatedSession = session.copy(
                    qualityStatus = DataQualityStatus.IN_PROGRESS,
                    qualityNotes = session.qualityNotes ?: "Therapy session still in progress; not finalized."
                )
            )
        }

        // 8. Internal mathematical consistency checks (retain original source values untouched!)
        val inconsistencies = mutableListOf<String>()

        val totalAi = session.totalAi
        val oai = session.oai
        val cai = session.cai
        val uai = session.uai
        val hi = session.hi
        val ahi = session.ahi

        if (totalAi != null && oai != null && cai != null) {
            val componentSum = oai + cai + (uai ?: 0.0)
            val diff = abs(totalAi - componentSum)
            if (diff > AHI_RECONCILIATION_TOLERANCE) {
                inconsistencies.add(
                    String.format(
                        Locale.US,
                        "Total AI (%.2f/h) does not reconcile with OAI+CAI%s (%.2f/h; delta %.2f > %.2f).",
                        totalAi,
                        if (uai != null) "+UAI" else "",
                        componentSum,
                        diff,
                        AHI_RECONCILIATION_TOLERANCE
                    )
                )
            }
        }

        if (ahi != null && totalAi != null && hi != null) {
            val expectedAhi = totalAi + hi
            val diff = abs(ahi - expectedAhi)
            if (diff > AHI_RECONCILIATION_TOLERANCE) {
                inconsistencies.add(
                    String.format(
                        Locale.US,
                        "AHI (%.2f/h) does not reconcile with Total AI + HI (%.2f + %.2f = %.2f/h; delta %.2f > %.2f).",
                        ahi, totalAi, hi, expectedAhi, diff, AHI_RECONCILIATION_TOLERANCE
                    )
                )
            }
        } else if (ahi != null && oai != null && cai != null && hi != null) {
            val expectedAhi = oai + cai + (uai ?: 0.0) + hi
            val diff = abs(ahi - expectedAhi)
            if (diff > AHI_RECONCILIATION_TOLERANCE) {
                inconsistencies.add(
                    String.format(
                        Locale.US,
                        "AHI (%.2f/h) does not reconcile with OAI+CAI%s+HI (%.2f/h; delta %.2f > %.2f).",
                        ahi,
                        if (uai != null) "+UAI" else "",
                        expectedAhi,
                        diff,
                        AHI_RECONCILIATION_TOLERANCE
                    )
                )
            }
        }

        val finalStatus = if (inconsistencies.isNotEmpty()) {
            DataQualityStatus.DATA_INCONSISTENT
        } else {
            DataQualityStatus.VALID
        }
        val mergedNotes = (listOfNotNull(session.qualityNotes) + inconsistencies)
            .joinToString(" | ")
            .takeIf { it.isNotBlank() }

        return SessionValidationResult.Accepted(
            validatedSession = session.copy(
                qualityStatus = finalStatus,
                qualityNotes = mergedNotes
            ),
            warnings = inconsistencies
        )
    }

    fun validateEvent(event: DetailedRespiratoryEvent): Boolean {
        if (!allowSynthetic && event.source == DataSourceType.TEST_SYNTHETIC) return false
        if (event.startTimestamp > clockMillis() + MAX_CLOCK_SKEW_MS) return false
        if (event.durationSeconds <= 0.0 || event.durationSeconds.isNaN()) return false
        return true
    }

    fun validateSettingsChange(change: SettingsChangeRecord): Result<SettingsChangeRecord> {
        val nowMs = clockMillis()
        if (!allowSynthetic && change.sourceType == DataSourceType.TEST_SYNTHETIC) {
            return Result.failure(IllegalArgumentException("TEST_SYNTHETIC settings change blocked in production."))
        }
        if (change.changedAtEpochMs > nowMs + MAX_CLOCK_SKEW_MS) {
            return Result.failure(IllegalArgumentException("Settings change timestamp cannot be in the future."))
        }
        val tz = runCatching { TimeZone.getTimeZone(change.timezoneId) }.getOrDefault(TimeZone.getDefault())
        if (change.therapyDate > formatCalendarDateIso(nowMs, tz)) {
            return Result.failure(IllegalArgumentException("Settings change date cannot be in the future."))
        }
        val actor = change.actorIdentity?.trim()
        if (actor != null && FORBIDDEN_FABRICATED_CLINICIANS.any { actor.contains(it, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Fabricated clinician attribution '$actor' is blocked."))
        }
        if (change.changedBy == SettingsChangedBy.CLINICIAN && actor.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("SettingsChangedBy.CLINICIAN requires a verified clinician identity."))
        }
        return Result.success(change)
    }

    companion object {
        const val MAX_CLOCK_SKEW_MS = 60_000L
        const val MIN_SUPPORTED_PRESSURE_CMH2O = 4.0
        const val MAX_SUPPORTED_PRESSURE_CMH2O = 20.0
        const val AHI_RECONCILIATION_TOLERANCE = 0.35

        private val FORBIDDEN_FABRICATED_CLINICIANS = listOf("dr. s. khalid", "s. khalid")

        /**
         * ResMed clinical therapy day (noon-to-noon):
         * - Sessions starting at/after 12:00 local time belong to that calendar date.
         * - Sessions starting between 00:00 and 11:59 local time belong to the previous calendar date
         *   (correctly grouping midnight-crossing sleep sessions into one clinical night).
         */
        fun computeClinicalTherapyDate(
            startTimestampMs: Long,
            timezoneId: String = TimeZone.getDefault().id
        ): String {
            val tz = TimeZone.getTimeZone(timezoneId)
            val cal = Calendar.getInstance(tz).apply { timeInMillis = startTimestampMs }
            if (cal.get(Calendar.HOUR_OF_DAY) < 12) {
                cal.add(Calendar.DAY_OF_YEAR, -1)
            }
            return String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }

        fun formatCalendarDateIso(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
            return fmt.format(Date(epochMs))
        }

        fun utcOffsetMinutesAt(epochMs: Long, timezoneId: String = TimeZone.getDefault().id): Int {
            val tz = TimeZone.getTimeZone(timezoneId)
            return tz.getOffset(epochMs) / 60_000
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))
    }
}
