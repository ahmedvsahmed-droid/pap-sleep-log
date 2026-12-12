package com.example.domain.model

enum class MaskType(val displayName: String, val advisoryReferenceLeakLpm: Double) {
    NASAL("Nasal Mask", 24.0),
    NASAL_PILLOWS("Nasal Pillows", 24.0),
    FULL_FACE("Full-Face Mask", 28.0),
    UNSPECIFIED("Unspecified", 24.0)
}

enum class TherapyMode(val displayName: String) {
    APAP("AutoSet (APAP)"),
    APAP_FOR_HER("AutoSet for Her"),
    CPAP("Fixed CPAP"),
    OTHER("Other"),
    UNKNOWN("Unknown")
}

enum class RespiratoryEventType(val code: String, val displayName: String) {
    OBSTRUCTIVE_APNEA("OA", "Obstructive Apnea"),
    CENTRAL_APNEA("CA", "Central / Clear-Airway Apnea"),
    HYPOPNEA("H", "Hypopnea"),
    UNKNOWN_APNEA("UA", "Unclassified Apnea"),
    RERA("RERA", "Respiratory Effort-Related Arousal"),
    CHEYNE_STOKES("CSR", "Periodic Breathing / CSR")
}

enum class AdvisoryCategory(val displayTitle: String, val statusLabel: String) {
    KEEP_CURRENT_SETTINGS("Keep Current Settings", "Therapy Effective"),
    POSSIBLE_MAX_PRESSURE_LIMIT("Maximum Pressure Review", "Pressure Limited"),
    POSSIBLE_MIN_PRESSURE_TOO_LOW("Minimum Pressure Review", "Pressure Limited"),
    CENTRAL_EVENTS_DO_NOT_INCREASE("Central Apnea Flag — Clinician Review Required", "Central Events Elevated"),
    LEAK_MUST_BE_FIXED_FIRST("Mask Leak Must Be Corrected First", "Leak Problem"),
    INSUFFICIENT_DATA("Insufficient Valid Real Data", "Insufficient Data")
}

enum class ConfidenceLevel(val displayLabel: String) {
    LOW("Low"),
    MODERATE("Moderate"),
    HIGH("High")
}

enum class ClinicalFlag(val label: String, val severity: FlagSeverity) {
    CENTRAL_EVENTS_ELEVATED("Central events require clinician/sleep-specialist review", FlagSeverity.CRITICAL),
    CENTRAL_PRESSURE_ASSOCIATED("Central events increased at higher pressure", FlagSeverity.CRITICAL),
    PERIODIC_BREATHING_DETECTED("Periodic breathing / CSR pattern detected", FlagSeverity.CRITICAL),
    EXCESSIVE_LEAK("Excessive mask leak — fix mask/interface leak before pressure optimization", FlagSeverity.WARNING),
    POOR_ADHERENCE("Suboptimal adherence (<4h/night)", FlagSeverity.WARNING),
    INSUFFICIENT_DATA("Insufficient valid real nights", FlagSeverity.INFO),
    PRESSURE_CEILING_CAPPED("Pressure repeatedly reaching configured ceiling", FlagSeverity.WARNING),
    DATA_INCONSISTENT_EXCLUDED("One or more nights marked DATA_INCONSISTENT and excluded from pressure advice", FlagSeverity.WARNING),
    PERSISTENT_SYMPTOMS_DESPITE_LOW_AHI("Patient check-in reports persistent symptoms despite controlled AHI", FlagSeverity.WARNING),
    UNVALIDATED_FIRMWARE("Device firmware not yet validated", FlagSeverity.WARNING),
    INCOMPLETE_SIGNAL("Incomplete BLE packet coverage", FlagSeverity.INFO)
}

enum class FlagSeverity { INFO, WARNING, CRITICAL }

enum class TherapyChangeOutcome(val displayLabel: String) {
    IMPROVED("Therapy improved"),
    UNCHANGED("Therapy unchanged"),
    WORSENED("Therapy worsened"),
    INSUFFICIENT_COMPARISON("Insufficient comparison nights")
}

data class DeviceInfo(
    val deviceId: String,
    val name: String,
    val model: String,
    val serialNumber: String?,
    val firmwareVersion: String?,
    val protocolVersion: String,
    val isFirmwareValidated: Boolean,
    val firstPairedEpochMs: Long,
    val lastConnectedEpochMs: Long?,
    val rssiDbm: Int? = null,
)

/**
 * Snapshot of genuinely observed therapy settings.
 * All fields are nullable: missing device fields MUST remain null and never fall back to invented defaults.
 */
data class TherapySettingsSnapshot(
    val capturedAtEpochMs: Long? = null,
    val sourceType: DataSourceType = DataSourceType.BLE_DEVICE,
    val mode: TherapyMode? = null,
    val minPressureCmH2O: Double? = null,
    val maxPressureCmH2O: Double? = null,
    val fixedPressureCmH2O: Double? = null,
    val eprEnabled: Boolean? = null,
    val eprLevel: Int? = null,
    val eprType: String? = null,
    val rampMode: String? = null,
    val rampStartPressureCmH2O: Double? = null,
    val rampMinutes: Int? = null,
    val responseMode: String? = null,
    val humidifierLevel: Int? = null,
    val tubeTemperatureC: Double? = null,
    val maskType: MaskType? = null,
    val maskModel: String? = null,
    val maskSize: String? = null,
)

/**
 * Canonical TherapySession entity representing one genuine therapy session (or nap).
 * Missing/unavailable fields MUST remain null — NEVER invent, interpolate, or coerce to zero.
 */
data class TherapySession(
    // Identity
    val sessionId: String,
    val deviceId: String,
    val deviceSerial: String? = null,
    val deviceModel: String? = null,
    val firmwareVersion: String? = null,
    val therapyDate: String, // YYYY-MM-DD (clinical noon-to-noon therapy day in session timezone)
    val startTimestamp: Long,
    val endTimestamp: Long? = null, // null until therapy genuinely ends
    val timezoneId: String,
    val utcOffsetMinutes: Int,
    val usageMinutes: Double? = null,
    val durationSeconds: Long? = null,
    val maskOffSeconds: Long? = null,
    val interruptionCount: Int? = null,
    val isFinalized: Boolean = true,

    // Provenance & data quality
    val sourceType: DataSourceType,
    val origin: MeasurementOrigin = MeasurementOrigin.DEVICE_REPORTED,
    val qualityStatus: DataQualityStatus = DataQualityStatus.VALID,
    val qualityNotes: String? = null,
    val timestampSource: String = "DEVICE_RTC",
    val rawPayloadId: String? = null,
    val rawPayloadHashSha256: String? = null,
    val hasDetailedEventData: Boolean = false,
    val hasDetailedWaveformData: Boolean = false,
    val packetCompletenessPct: Double? = null,
    val waveformFilePath: String? = null,

    // Therapy settings snapshot (nullable — only populated when genuinely observed)
    val mode: TherapyMode? = null,
    val minimumPressure: Double? = null,
    val maximumPressure: Double? = null,
    val fixedPressure: Double? = null,
    val eprEnabled: Boolean? = null,
    val eprLevel: Int? = null,
    val eprType: String? = null,
    val rampMode: String? = null,
    val rampStartPressure: Double? = null,
    val rampMinutes: Int? = null,
    val responseMode: String? = null,
    val humidifierSetting: Int? = null,
    val tubeTemperatureC: Double? = null,
    val maskType: MaskType? = null,
    val maskModel: String? = null,
    val maskSize: String? = null,

    // Nightly respiratory summary (nullable)
    val ahi: Double? = null,
    val totalAi: Double? = null,
    val oai: Double? = null,
    val cai: Double? = null,
    val uai: Double? = null,
    val hi: Double? = null,
    val reraIndex: Double? = null,
    val csrDurationMinutes: Double? = null,
    val csrPercentage: Double? = null,
    val snoreMetric: Double? = null,
    val flowLimitationMetric: Double? = null,

    // Pressure statistics (ONLY populated if supplied by device specification or calculable from real detailed data)
    val pressureMedian: Double? = null,
    val pressure95: Double? = null,
    val pressureMax: Double? = null,
    val singleDevicePressure: Double? = null,
    val singleDevicePressureFieldKey: String? = null,
    val pctTimeAtMaxPressure: Double? = null,
    val pctTimeNearMinPressure: Double? = null,
    val obstructiveEventsNearMinPct: Double? = null,

    // Leak statistics (preserve device large-leak flag/threshold if supplied; advisory threshold labeled separately)
    val leakMedian: Double? = null,
    val leak95: Double? = null,
    val largeLeakMinutes: Double? = null,
    val largeLeakPercent: Double? = null,
    val deviceLargeLeakFlag: Boolean? = null,
    val deviceLargeLeakThresholdLpm: Double? = null,
    val advisoryLeakThresholdLpm: Double? = null,

    // Ventilation fields (ONLY when genuinely measured; never synthesized)
    val respiratoryRate: Double? = null,
    val tidalVolumeMl: Double? = null,
    val minuteVentilationLpm: Double? = null,

    // Event counts (ONLY when genuinely available)
    val totalOaCount: Int? = null,
    val totalCaCount: Int? = null,
    val totalHCount: Int? = null,
    val totalUaCount: Int? = null,

    // Field-level provenance
    val fieldProvenance: List<FieldProvenance> = emptyList()
) {
    val usageHours: Double?
        get() = usageMinutes?.div(60.0)

    val isSynthetic: Boolean
        get() = sourceType == DataSourceType.TEST_SYNTHETIC
}

/**
 * Sample captured from real-time BLE StreamData or SD-card EDF+ waveform files.
 * Unavailable channels MUST be null (never fabricated as 0f).
 */
data class RespiratorySample(
    val timestampEpochMs: Long,
    val flowLpm: Float? = null,
    val maskPressureCmH2O: Float? = null,
    val therapyPressureCmH2O: Float? = null,
    val leakLpm: Float? = null,
    val respiratoryRateBpm: Float? = null,
    val tidalVolumeMl: Float? = null,
    val minuteVentilationLpm: Float? = null,
    val flowLimitation: Float? = null,
    val snoreIndex: Float? = null,
    val maskOn: Boolean? = null,
    val sourceType: DataSourceType = DataSourceType.BLE_DEVICE
)

/**
 * Detailed event record created ONLY when an actual detailed source (e.g. SD card EVE.edf or real event notification) provides it.
 * NEVER statistically reconstructed or evenly spaced from nightly summary indices.
 */
data class DetailedRespiratoryEvent(
    val eventId: String,
    val sessionId: String,
    val eventType: RespiratoryEventType,
    val startTimestamp: Long,
    val durationSeconds: Double,
    val source: DataSourceType,
    val origin: MeasurementOrigin = MeasurementOrigin.DEVICE_REPORTED,
    val pressureAtEvent: Double? = null,
    val leakAtEvent: Double? = null,
    val flowLimitationAtEvent: Double? = null,
    val rawSourcePayload: String? = null
)

/**
 * Aggregated therapy-day summary derived from one or more finalized [TherapySession] records
 * sharing the same [therapyDate] (supports multiple naps/sessions per therapy day without overwriting).
 * Every unavailable field remains NULL.
 */
data class NightSummary(
    val therapyDate: String,
    val primarySessionId: String,
    val sessionIds: List<String>,
    val sessionCount: Int,
    val timezoneId: String,
    val utcOffsetMinutes: Int,
    val startTimestamp: Long,
    val endTimestamp: Long?,
    val usageMinutes: Double?,
    val maskOffMinutes: Double?,
    val ahi: Double?,
    val totalAi: Double?,
    val oai: Double?,
    val cai: Double?,
    val uai: Double?,
    val hi: Double?,
    val reraIndex: Double?,
    val csrDurationMinutes: Double?,
    val csrPercent: Double?,
    val mode: TherapyMode?,
    val pressureMinConfigured: Double?,
    val pressureMaxConfigured: Double?,
    val fixedPressureConfigured: Double?,
    val pressureMedian: Double?,
    val pressure95: Double?,
    val pressureMaxObserved: Double?,
    val singleDevicePressure: Double?,
    val pctTimeAtMaxPressure: Double?,
    val pctTimeNearMinPressure: Double?,
    val obstructiveEventsNearMinPct: Double?,
    val leakMedian: Double?,
    val leak95: Double?,
    val largeLeakMinutes: Double?,
    val largeLeakPct: Double?,
    val deviceLargeLeakFlag: Boolean?,
    val deviceLargeLeakThresholdLpm: Double?,
    val advisoryLeakThresholdLpm: Double?,
    val respiratoryRateMedian: Double?,
    val tidalVolumeMedianMl: Double?,
    val minuteVentilationMedianLpm: Double?,
    val flowLimitation95: Double?,
    val snore95: Double?,
    val packetCompletenessPct: Double?,
    val totalOaCount: Int?,
    val totalCaCount: Int?,
    val totalHCount: Int?,
    val totalUaCount: Int?,
    val sourceTypes: Set<DataSourceType>,
    val qualityStatus: DataQualityStatus,
    val qualityNotes: String?,
    val hasDetailedEventData: Boolean,
    val hasDetailedWaveformData: Boolean,
    val isFinalized: Boolean
) {
    val usageHours: Double?
        get() = usageMinutes?.div(60.0)

    val isSynthetic: Boolean
        get() = sourceTypes.contains(DataSourceType.TEST_SYNTHETIC)

    val isValidForClinicalAnalytics: Boolean
        get() = isFinalized &&
            !isSynthetic &&
            qualityStatus == DataQualityStatus.VALID &&
            (usageMinutes ?: 0.0) > 0.0
}

/**
 * Audit record of a genuine therapy setting change.
 * Never fabricates clinician names, credentials, reasons, or dates.
 */
data class SettingsChangeRecord(
    val changeId: String,
    val changedAtEpochMs: Long,
    val therapyDate: String,
    val timezoneId: String,
    val previousMinPressure: Double?,
    val previousMaxPressure: Double?,
    val previousFixedPressure: Double?,
    val newMinPressure: Double?,
    val newMaxPressure: Double?,
    val newFixedPressure: Double?,
    val changedFieldSummary: String,
    val changedBy: SettingsChangedBy,
    val actorIdentity: String? = null,
    val reason: String? = null,
    val sourceType: DataSourceType,
    val rawEvidencePayloadId: String? = null
) {
    val displayChangedBy: String
        get() = when (changedBy) {
            SettingsChangedBy.CLINICIAN ->
                actorIdentity?.takeIf { it.isNotBlank() }?.let { "Clinician: $it" }
                    ?: SettingsChangedBy.UNKNOWN_EXTERNAL.displayName
            SettingsChangedBy.USER ->
                actorIdentity?.takeIf { it.isNotBlank() }?.let { "User ($it)" } ?: "User"
            SettingsChangedBy.DEVICE_PROVIDER ->
                actorIdentity?.takeIf { it.isNotBlank() }?.let { "Device/Provider ($it)" } ?: "Device / Provider"
            SettingsChangedBy.UNKNOWN_EXTERNAL -> SettingsChangedBy.UNKNOWN_EXTERNAL.displayName
        }
}

data class PressureChangeComparison(
    val change: SettingsChangeRecord,
    val beforeNightCount: Int,
    val afterNightCount: Int,
    val beforeAvgAhi: Double?,
    val afterAvgAhi: Double?,
    val beforeAvgOai: Double?,
    val afterAvgOai: Double?,
    val beforeAvgCai: Double?,
    val afterAvgCai: Double?,
    val beforeAvgLeak95: Double?,
    val afterAvgLeak95: Double?,
    val beforeAvgPressure95: Double?,
    val afterAvgPressure95: Double?,
    val outcome: TherapyChangeOutcome
)

data class CentralApneaAnalysis(
    val medianCai: Double?,
    val maxCai: Double?,
    val centralPercentageOfEvents: Double?,
    val caiTrendSlopePerNight: Double?,
    val caiAtLowPressure: Double?,
    val lowPressureThresholdCmH2O: Double,
    val caiAtHighPressure: Double?,
    val highPressureThresholdCmH2O: Double,
    val pressureAssociatedIncrease: Boolean,
    val csrDetected: Boolean,
    val clusteredCentralEventsCount: Int,
    val warningMessage: String?,
    val clinicalNote: String
)

data class AdvisoryResult(
    val id: String,
    val evaluatedAtEpochMs: Long,
    val dateRangeLabel: String,
    val rulesVersion: String,
    val category: AdvisoryCategory,
    val headline: String,
    val suggestedAction: String,
    val confidence: ConfidenceLevel,
    val confidenceFactors: List<String>,
    val reasons: List<String>,
    val contraindicatingFactors: List<String>,
    val safetyFlags: List<ClinicalFlag>,
    val validNightCount: Int,
    val excludedInconsistentNightCount: Int,
    val totalTherapyHours: Double?,
    val currentMinPressure: Double?,
    val currentMaxPressure: Double?,
    val medianAhi: Double?,
    val medianOai: Double?,
    val medianCai: Double?,
    val medianHi: Double?,
    val pressure95Median: Double?,
    val pctTimeAtMaxMedian: Double?,
    val leak95Median: Double?,
    val patientSymptomSummary: String?,
    val clinicalParagraph: String
)

/**
 * Independent diagnostic baseline sleep-study profile (PSG / HSAT).
 * MUST NEVER be blended with nightly PAP therapy metrics.
 */
data class ClinicalBaselineProfile(
    val diagnosticAhi: Double? = null,
    val baselineOai: Double? = null,
    val baselineCai: Double? = null,
    val mixedApneaIndex: Double? = null,
    val mixedApneaCount: Int? = null,
    val hypopneaIndex: Double? = null,
    val hypopneaCount: Int? = null,
    val oxygenNadirPct: Double? = null,
    val meanSpO2Pct: Double? = null,
    val supineAhi: Double? = null,
    val nonSupineAhi: Double? = null,
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    val diagnosticDateIso: String? = null,
    val sourceType: DataSourceType = DataSourceType.USER_ENTERED,
    val sourceNote: String? = null
) {
    val bmi: Double?
        get() {
            val h = heightCm ?: return null
            val w = weightKg ?: return null
            if ((h <= 0.0) || (w <= 0.0)) return null
            val m = h / 100.0
            return w / (m * m)
        }
}

/**
 * Patient profile and configurable advisory preferences.
 * Notice: No fabricated default pressures (currentMinPressure/currentMaxPressure are nullable).
 */
data class PatientProfile(
    val fullName: String = "",
    val dateOfBirth: String = "",
    val sex: String = "",
    val includeProfileInReports: Boolean = true,
    val maskType: MaskType = MaskType.UNSPECIFIED,
    val maskModel: String? = null,
    val maskSize: String? = null,
    val advisoryLeakThresholdLpm: Double? = null,
    val minValidNightsForAdvisory: Int = 5,
    val deviceModel: String = if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "PAP Device" else "ResMed AirSense 11",
    val clinicalBaseline: ClinicalBaselineProfile = ClinicalBaselineProfile(),
    val hasOsa: Boolean = false,
    val hasCentralApneaHistory: Boolean = false,
    val hasCopd: Boolean = false,
    val hasAsthma: Boolean = false,
    val hasCardiacDisease: Boolean = false,
    val hasGerd: Boolean = false
) {
    val bmi: Double? get() = clinicalBaseline.bmi

    /**
     * Configurable advisory reference leak threshold — NEVER treated as universal clinical truth.
     */
    val effectiveAdvisoryLeakThresholdLpm: Double
        get() = advisoryLeakThresholdLpm ?: maskType.advisoryReferenceLeakLpm
}

/**
 * Optional daily/weekly patient-reported response check-in.
 */
data class PatientCheckIn(
    val checkInId: String,
    val recordedAtEpochMs: Long,
    val therapyDate: String,
    val sleepQuality0To10: Int? = null,
    val morningRefreshment0To10: Int? = null,
    val daytimeSleepiness0To10: Int? = null,
    val brainFog0To10: Int? = null,
    val morningHeadache: Boolean? = null,
    val nocturnalChoking: Boolean? = null,
    val dryMouth: Boolean? = null,
    val nasalCongestion: Boolean? = null,
    val maskDiscomfort: Boolean? = null,
    val awakeningsCount: Int? = null,
    val notes: String? = null
)

/**
 * Side-by-side verification record comparing physical AirSense 11 Sleep View screen against App values.
 * Required across multiple real nights before enabling clinical PDF report export.
 */
data class DeviceVerificationRecord(
    val verificationId: String,
    val sessionId: String,
    val therapyDate: String,
    val verifiedAtEpochMs: Long,
    // Physical AirSense 11 Sleep View fields
    val deviceUsageMinutes: Double?,
    val deviceEventsPerHour: Double?,
    val deviceMaskSealStatus: String?,
    val deviceMinPressure: Double?,
    val deviceMaxPressure: Double?,
    val deviceMode: String?,
    // App stored values at verification time
    val appUsageMinutes: Double?,
    val appEventsPerHour: Double?,
    val appLeak95Lpm: Double?,
    val appMinPressure: Double?,
    val appMaxPressure: Double?,
    val appMode: String?,
    // Confirmation status
    val exactMatchConfirmed: Boolean,
    val discrepancyNotes: String? = null,
    val verifiedBy: String? = null
)

/**
 * Side-by-side reconciliation of BLE summary vs SD-Card summary for the same therapy date.
 * Preserves both sources with provenance — NEVER silently overwrites.
 */
data class SourceReconciliationRecord(
    val therapyDate: String,
    val bleSessionId: String?,
    val sdCardSessionId: String?,
    val bleUsageMinutes: Double?,
    val sdUsageMinutes: Double?,
    val bleAhi: Double?,
    val sdAhi: Double?,
    val blePressure95: Double?,
    val sdPressure95: Double?,
    val bleLeak95: Double?,
    val sdLeak95: Double?,
    val discrepancies: List<String>
) {
    val hasDiscrepancy: Boolean get() = discrepancies.isNotEmpty()
}

data class OscarValidationMetric(
    val name: String,
    val bleValue: Double?,
    val referenceValue: Double,
    val unit: String,
    val tolerance: Double
) {
    val delta: Double? get() = bleValue?.let { it - referenceValue }
    val withinTolerance: Boolean get() = delta?.let { kotlin.math.abs(it) <= tolerance } ?: false
}

/**
 * Explicit electronic physician signature record.
 * ONLY when this is non-null with a valid signature hash may a report be titled "Physician Clinical Summary".
 */
data class ClinicianSignatureRecord(
    val reportId: String,
    val clinicianName: String,
    val credentials: String?,
    val reviewedAtEpochMs: Long,
    val signatureHashSha256: String,
    val comments: String? = null
) {
    val isValidSignature: Boolean
        get() = clinicianName.isNotBlank() && signatureHashSha256.length >= 32
}

object ClinicalMessages {
    const val UNAVAILABLE = "Unavailable"
    const val DETAILED_EVENTS_UNAVAILABLE =
        "Detailed event timeline unavailable from the current data source. Import SD-card/detailed device data for event-level analysis."
    const val AUTOMATED_REPORT_HEADER = "AUTOMATED THERAPY SUMMARY — NOT CLINICIAN REVIEWED"
    const val PHYSICIAN_SIGNED_HEADER = "Physician Clinical Summary"
    const val REPORT_FOOTER =
        "Automated decision-support report. Not a diagnosis and not clinician-reviewed unless explicitly signed."
    const val ADVISORY_EFFECTIVE =
        "Therapy appears effective; no pressure increase indicated from current data."
    const val ADVISORY_MAX_PRESSURE_REVIEW =
        "Maximum pressure may warrant clinician review."
    const val ADVISORY_CENTRAL_REVIEW =
        "Central events require clinician/sleep-specialist review."
    const val ADVISORY_LEAK_FIRST =
        "Fix mask/interface leak before pressure optimization."
    const val UNKNOWN_EXTERNAL_CHANGE = "Unknown/External change"
}
