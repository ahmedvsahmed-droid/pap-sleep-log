package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AirSenseApplication
import com.example.data.local.AppSecuritySettings
import com.example.data.local.PreferencesStore
import com.example.data.repository.TherapyRepository
import com.example.data.sdcard.SdCardIngestionService
import com.example.domain.analytics.OscarValidator
import com.example.domain.analytics.TherapyMetricsCalculator
import com.example.domain.model.AdvisoryResult
import com.example.domain.model.CentralApneaAnalysis
import com.example.domain.model.ClinicalBaselineProfile
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.DeviceInfo
import com.example.domain.model.DeviceVerificationRecord
import com.example.domain.model.MaskType
import com.example.domain.model.NightSummary
import com.example.domain.model.PatientCheckIn
import com.example.domain.model.PatientProfile
import com.example.domain.model.PressureChangeComparison
import com.example.domain.model.RespiratorySample
import com.example.domain.model.SettingsChangeRecord
import com.example.domain.model.SettingsChangedBy
import com.example.domain.model.SourceReconciliationRecord
import com.example.domain.model.TherapySession
import com.example.domain.model.TherapySettingsSnapshot
import com.example.domain.validation.TherapyDataValidator
import com.example.reporting.ClinicalPdfGenerator
import com.example.reporting.ClinicalReportPayload
import com.example.reporting.PdfGenerationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt

enum class AppDestination(val label: String) {
    TODAY("Today"),
    HISTORY("History"),
    DEVICE("Import"),
    PROFILE("Profile")
}

enum class TrendRange(val label: String, val days: Int?) {
    DAYS_7("7d", 7),
    DAYS_14("14d", 14),
    DAYS_30("30d", 30),
    DAYS_90("90d", 90),
    ALL("All", null)
}

/**
 * Informational nightly sleep score breakdown calculated ONLY from genuinely imported fields.
 * Returns null if core metrics (usageHours, ahi, leak95) are unavailable — never fabricates a score from nulls.
 */
data class MyAirScoreBreakdown(
    val totalScore: Int,
    val maxPossibleScore: Int,
    val usagePoints: Int,
    val maskSealPoints: Int,
    val eventsPoints: Int,
    val maskOnOffPoints: Int?,
    val summaryLabel: String,
) {
    companion object {
        fun compute(night: NightSummary, advisoryLeakLimitLpm: Double = 24.0): MyAirScoreBreakdown? {
            val usageHours = night.usageHours ?: return null
            val ahi = night.ahi ?: return null
            val leak95 = night.leak95 ?: return null
            if (usageHours <= 0.0) return null

            val usagePts = ((usageHours / 7.0) * 70.0).roundToInt().coerceIn(0, 70)
            val sealPts = when {
                leak95 <= advisoryLeakLimitLpm * 0.5 -> 20
                leak95 <= advisoryLeakLimitLpm * 0.85 -> 17
                leak95 <= advisoryLeakLimitLpm -> 14
                leak95 <= advisoryLeakLimitLpm * 1.35 -> 10
                leak95 <= advisoryLeakLimitLpm * 1.75 -> 5
                else -> 0
            }
            val eventsPts = when {
                ahi < 5.0 -> 5
                ahi < 10.0 -> 4
                ahi < 15.0 -> 3
                ahi < 20.0 -> 2
                ahi < 30.0 -> 1
                else -> 0
            }
            val onOffPts = night.maskOffMinutes?.let { offMin ->
                when {
                    offMin <= 5.0 -> 5
                    offMin <= 15.0 -> 4
                    offMin <= 30.0 -> 3
                    offMin <= 45.0 -> 2
                    else -> 1
                }
            }
            val maxPossible = if (onOffPts != null) 100 else 95
            val total = (usagePts + sealPts + eventsPts + (onOffPts ?: 0)).coerceIn(0, maxPossible)
            val pct = (total.toDouble() / maxPossible.toDouble()) * 100.0
            val label = when {
                pct >= 85.0 -> "Great Sleep"
                pct >= 70.0 -> "Good Night"
                pct >= 50.0 -> "Fair Night"
                else -> "Needs Review"
            }
            return MyAirScoreBreakdown(
                totalScore = total,
                maxPossibleScore = maxPossible,
                usagePoints = usagePts,
                maskSealPoints = sealPts,
                eventsPoints = eventsPts,
                maskOnOffPoints = onOffPts,
                summaryLabel = label
            )
        }
    }
}

data class AirSenseUiState(
    val currentDestination: AppDestination = AppDestination.TODAY,
    val selectedTrendRange: TrendRange = TrendRange.DAYS_14,
    val sessions: List<TherapySession> = emptyList(),
    val nights: List<NightSummary> = emptyList(),
    val filteredNights: List<NightSummary> = emptyList(),
    val latestNight: NightSummary? = null,
    val latestMyAirScore: MyAirScoreBreakdown? = null,
    val selectedNightForEvents: NightSummary? = null,
    val selectedNightSamples: List<RespiratorySample> = emptyList(),
    val selectedNightEvents: List<DetailedRespiratoryEvent> = emptyList(),
    val allEvents: List<DetailedRespiratoryEvent> = emptyList(),
    val advisory: AdvisoryResult? = null,
    val centralAnalysis: CentralApneaAnalysis? = null,
    val settingsChanges: List<SettingsChangeRecord> = emptyList(),
    val settingComparisons: List<PressureChangeComparison> = emptyList(),
    val reconciliations: List<SourceReconciliationRecord> = emptyList(),
    val checkIns: List<PatientCheckIn> = emptyList(),
    val verifications: List<DeviceVerificationRecord> = emptyList(),
    val verifiedNightCount: Int = 0,
    val requiredVerifiedNights: Int = 0,
    val canExportClinicalPdf: Boolean = false,
    val latestSettingsSnapshot: TherapySettingsSnapshot? = null,
    val devices: List<DeviceInfo> = emptyList(),
    val patientProfile: PatientProfile = PatientProfile(),
    val securitySettings: AppSecuritySettings = AppSecuritySettings(),
    val lastGeneratedSummaryPdf: File? = null,
    val lastGeneratedCompletePdf: File? = null,
    val pdfBlockReason: String? = null,
    val oscarValidationReport: OscarValidator.ValidationReport? = null,
    val statusMessage: String? = null,
    val isLoading: Boolean = false,
)

class AirSenseViewModel(
    private val repository: TherapyRepository,
    private val sdCardIngestionService: SdCardIngestionService,
    private val preferencesStore: PreferencesStore,
    private val pdfGenerator: ClinicalPdfGenerator,
) : ViewModel() {

    private val _destination = MutableStateFlow(AppDestination.TODAY)
    private val _trendRange = MutableStateFlow(TrendRange.DAYS_14)
    private val _selectedSessionId = MutableStateFlow<String?>(null)
    private val _selectedSamples = MutableStateFlow<List<RespiratorySample>>(emptyList())
    private val _selectedEvents = MutableStateFlow<List<DetailedRespiratoryEvent>>(emptyList())
    private val _summaryPdf = MutableStateFlow<File?>(null)
    private val _completePdf = MutableStateFlow<File?>(null)
    private val _pdfBlockReason = MutableStateFlow<String?>(null)
    private val _oscarReport = MutableStateFlow<OscarValidator.ValidationReport?>(null)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _isLoading = MutableStateFlow(value = false)

    private data class CoreDataBundle(
        val sessions: List<TherapySession>,
        val nights: List<NightSummary>,
        val events: List<DetailedRespiratoryEvent>,
        val changes: List<SettingsChangeRecord>,
        val devices: List<DeviceInfo>,
    )

    private val coreDataFlow = combine(
        repository.sessionsFlow,
        repository.nightSummariesFlow,
        repository.allEventsFlow,
        repository.settingsChangesFlow,
        repository.devicesFlow,
    ) { sessions, nights, events, changes, devices ->
        CoreDataBundle(sessions, nights, events, changes, devices)
    }

    private data class ClinicalSupportBundle(
        val profile: PatientProfile,
        val reconciliations: List<SourceReconciliationRecord>,
        val checkIns: List<PatientCheckIn>,
        val verifications: List<DeviceVerificationRecord>,
    )

    private val clinicalSupportFlow = combine(
        preferencesStore.patientProfileFlow,
        repository.sourceReconciliationsFlow,
        repository.patientCheckInsFlow,
        repository.deviceVerificationsFlow,
    ) { profile, reconciliations, checkIns, verifications ->
        ClinicalSupportBundle(profile, reconciliations, checkIns, verifications)
    }

    private data class UiMetaBundle(
        val destination: AppDestination,
        val trendRange: TrendRange,
        val selectedSessionId: String?,
        val selectedSamples: List<RespiratorySample>,
        val selectedEvents: List<DetailedRespiratoryEvent>
    )

    private val uiMetaFlow = combine(
        _destination,
        _trendRange,
        _selectedSessionId,
        _selectedSamples,
        _selectedEvents
    ) { dest, range, selId, samples, events ->
        UiMetaBundle(dest, range, selId, samples, events)
    }

    private data class AuxBundle(
        val security: AppSecuritySettings,
        val statusMessage: String?,
        val pdfBlockReason: String?
    )

    private val auxFlow = combine(
        preferencesStore.securitySettingsFlow,
        _statusMessage,
        _pdfBlockReason
    ) { sec, msg, pdfBlock ->
        AuxBundle(sec, msg, pdfBlock)
    }

    private data class ReportExtras(
        val summaryPdf: File?,
        val completePdf: File?,
        val oscarReport: OscarValidator.ValidationReport?,
        val isLoading: Boolean
    )

    private val reportExtrasFlow = combine(
        _summaryPdf,
        _completePdf,
        _oscarReport,
        _isLoading
    ) { s, c, o, l ->
        ReportExtras(s, c, o, l)
    }

    val uiState: StateFlow<AirSenseUiState> = combine(
        coreDataFlow,
        clinicalSupportFlow,
        uiMetaFlow,
        auxFlow,
        reportExtrasFlow
    ) { core, clinical, meta, aux, extras ->
        val chronological = core.nights.sortedBy { it.therapyDate }
        val filtered = meta.trendRange.days?.let { d -> chronological.takeLast(d) } ?: chronological
        val latest = chronological.lastOrNull()
        val selectedNight = chronological.find { it.primarySessionId == meta.selectedSessionId } ?: latest

        val centralAnalysis = TherapyMetricsCalculator.analyzeCentralApnea(filtered, core.events)
        val comparisons = core.changes.map { chg ->
            TherapyMetricsCalculator.compareSettingsChange(chg, chronological)
        }

        val realDates = chronological
            .filter { !it.isSynthetic && it.isFinalized }
            .map { it.therapyDate }
            .toSet()
        val verifiedCount = clinical.verifications
            .filter { it.exactMatchConfirmed && it.therapyDate in realDates }
            .map { it.therapyDate }
            .distinct()
            .size

        val latestSnapshot = buildLatestSettingsSnapshot(
            sessions = core.sessions,
            profile = clinical.profile
        )

        AirSenseUiState(
            currentDestination = meta.destination,
            selectedTrendRange = meta.trendRange,
            sessions = core.sessions,
            nights = chronological,
            filteredNights = filtered,
            latestNight = latest,
            latestMyAirScore = latest?.let {
                MyAirScoreBreakdown.compute(it, clinical.profile.effectiveAdvisoryLeakThresholdLpm)
            },
            selectedNightForEvents = selectedNight,
            selectedNightSamples = meta.selectedSamples,
            selectedNightEvents = meta.selectedEvents,
            allEvents = core.events,
            advisory = null,
            centralAnalysis = centralAnalysis,
            settingsChanges = core.changes,
            settingComparisons = comparisons,
            reconciliations = clinical.reconciliations,
            checkIns = clinical.checkIns,
            verifications = clinical.verifications,
            verifiedNightCount = verifiedCount,
            requiredVerifiedNights = 0,
            canExportClinicalPdf = realDates.isNotEmpty(),
            latestSettingsSnapshot = latestSnapshot,
            devices = core.devices,
            patientProfile = clinical.profile,
            securitySettings = aux.security,
            lastGeneratedSummaryPdf = extras.summaryPdf,
            lastGeneratedCompletePdf = extras.completePdf,
            pdfBlockReason = aux.pdfBlockReason,
            oscarValidationReport = extras.oscarReport,
            statusMessage = aux.statusMessage,
            isLoading = extras.isLoading
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AirSenseUiState()
    )

    init {
        viewModelScope.launch {
            repository.nightSummariesFlow.collect { nights ->
                val latest = nights.maxByOrNull { it.therapyDate }
                if ((latest != null) && (_selectedSessionId.value == null)) {
                    selectNightForEvents(latest.primarySessionId)
                }
            }
        }
    }

    fun navigateTo(destination: AppDestination) {
        _destination.value = destination
    }

    fun setTrendRange(range: TrendRange) {
        _trendRange.value = range
    }

    fun selectNightForEvents(sessionId: String) {
        _selectedSessionId.value = sessionId
        viewModelScope.launch {
            val samples = repository.loadWaveformsForSession(sessionId)
            val events = repository.getEventsForSession(sessionId)
            _selectedSamples.value = samples
            _selectedEvents.value = events
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    // --- SD-Card / EDF / CSV File Ingestion (Read-Only) ---
    fun importSdCardFile(fileName: String, rawBytes: ByteArray) {
        viewModelScope.launch {
            _isLoading.value = true
            val result = withContext(Dispatchers.IO) {
                sdCardIngestionService.importRawFile(
                    fileName = fileName,
                    rawBytes = rawBytes,
                    deviceSerialOverride = uiState.value.devices.firstOrNull()?.serialNumber
                )
            }
            _isLoading.value = false
            _statusMessage.value = buildString {
                append("SD import '${result.fileName}': ")
                append("${result.importedSessionsCount} sessions, ${result.importedEventsCount} events")
                if (result.rejectedCount > 0) append(", ${result.rejectedCount} rejected")
                if (result.inconsistentCount > 0) append(", ${result.inconsistentCount} flagged DATA_INCONSISTENT")
            }
        }
    }

    // --- Optional Side-by-Side Device Screen Cross-Check ---
    fun saveDeviceVerification(
        sessionId: String,
        therapyDate: String,
        deviceUsageMinutes: Double?,
        deviceEventsPerHour: Double?,
        deviceMaskSealStatus: String?,
        deviceMinPressure: Double?,
        deviceMaxPressure: Double?,
        deviceMode: String?,
        appUsageMinutes: Double?,
        appEventsPerHour: Double?,
        appLeak95Lpm: Double?,
        appMinPressure: Double?,
        appMaxPressure: Double?,
        appMode: String?,
        exactMatchConfirmed: Boolean,
        discrepancyNotes: String?,
    ) {
        viewModelScope.launch {
            val record = DeviceVerificationRecord(
                verificationId = "ver_${therapyDate}_${UUID.randomUUID().toString().take(6)}",
                sessionId = sessionId,
                therapyDate = therapyDate,
                verifiedAtEpochMs = System.currentTimeMillis(),
                deviceUsageMinutes = deviceUsageMinutes,
                deviceEventsPerHour = deviceEventsPerHour,
                deviceMaskSealStatus = deviceMaskSealStatus?.takeIf { it.isNotBlank() },
                deviceMinPressure = deviceMinPressure,
                deviceMaxPressure = deviceMaxPressure,
                deviceMode = deviceMode?.takeIf { it.isNotBlank() },
                appUsageMinutes = appUsageMinutes,
                appEventsPerHour = appEventsPerHour,
                appLeak95Lpm = appLeak95Lpm,
                appMinPressure = appMinPressure,
                appMaxPressure = appMaxPressure,
                appMode = appMode?.takeIf { it.isNotBlank() },
                exactMatchConfirmed = exactMatchConfirmed,
                discrepancyNotes = discrepancyNotes?.takeIf { it.isNotBlank() },
                verifiedBy = uiState.value.patientProfile.fullName.takeIf { it.isNotBlank() } ?: "Patient"
            )
            repository.saveDeviceVerification(record)
            _pdfBlockReason.value = null
            _statusMessage.value = if (exactMatchConfirmed) {
                "Verified $therapyDate against PAP device display."
            } else {
                "Logged device display discrepancy for $therapyDate."
            }
        }
    }

    // --- Patient-Reported Symptom Check-In ---
    fun savePatientCheckIn(
        therapyDate: String,
        sleepQuality0To10: Int?,
        morningRefreshment0To10: Int?,
        daytimeSleepiness0To10: Int?,
        brainFog0To10: Int?,
        morningHeadache: Boolean?,
        nocturnalChoking: Boolean?,
        dryMouth: Boolean?,
        nasalCongestion: Boolean?,
        maskDiscomfort: Boolean?,
        awakeningsCount: Int?,
        notes: String?
    ) {
        viewModelScope.launch {
            val checkIn = PatientCheckIn(
                checkInId = "chk_${therapyDate}_${UUID.randomUUID().toString().take(6)}",
                recordedAtEpochMs = System.currentTimeMillis(),
                therapyDate = therapyDate,
                sleepQuality0To10 = sleepQuality0To10,
                morningRefreshment0To10 = morningRefreshment0To10,
                daytimeSleepiness0To10 = daytimeSleepiness0To10,
                brainFog0To10 = brainFog0To10,
                morningHeadache = morningHeadache,
                nocturnalChoking = nocturnalChoking,
                dryMouth = dryMouth,
                nasalCongestion = nasalCongestion,
                maskDiscomfort = maskDiscomfort,
                awakeningsCount = awakeningsCount,
                notes = notes?.takeIf { it.isNotBlank() }
            )
            repository.savePatientCheckIn(checkIn)
            _statusMessage.value = "Saved symptom check-in for $therapyDate."
        }
    }

    fun saveClinicalBaseline(baseline: ClinicalBaselineProfile) {
        viewModelScope.launch {
            val updated = uiState.value.patientProfile.copy(clinicalBaseline = baseline)
            preferencesStore.savePatientProfile(updated)
            _statusMessage.value = "Saved diagnostic sleep-study baseline locally."
        }
    }

    fun setAutoRecordOnTherapyStart(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setAutoRecordOnTherapyStart(enabled)
        }
    }

    fun logVerifiedSettingsChange(
        previousMin: Double?,
        previousMax: Double?,
        newMin: Double?,
        newMax: Double?,
        reason: String?,
        changedBy: SettingsChangedBy,
        actorIdentity: String?
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val tz = TimeZone.getDefault()
            val dateIso = TherapyDataValidator.computeClinicalTherapyDate(now, tz.id)
            val change = SettingsChangeRecord(
                changeId = "chg_${UUID.randomUUID().toString().take(8)}",
                changedAtEpochMs = now,
                therapyDate = dateIso,
                timezoneId = tz.id,
                previousMinPressure = previousMin,
                previousMaxPressure = previousMax,
                previousFixedPressure = null,
                newMinPressure = newMin,
                newMaxPressure = newMax,
                newFixedPressure = null,
                changedFieldSummary = "Pressure ${previousMin ?: "?"}–${previousMax ?: "?"} → ${newMin ?: "?"}–${newMax ?: "?"} cmH₂O",
                changedBy = changedBy,
                actorIdentity = actorIdentity?.takeIf { it.isNotBlank() },
                reason = reason?.takeIf { it.isNotBlank() },
                sourceType = DataSourceType.USER_ENTERED
            )
            repository.recordSettingsChange(change)
                .onSuccess { _statusMessage.value = "Recorded settings change note (${it.displayChangedBy})." }
                .onFailure { err -> _statusMessage.value = err.message ?: "Settings change rejected." }
        }
    }

    // --- Informational PDF Summary Export ---
    fun generateSummaryPdf() = generatePdfInternal(complete = false)
    fun generateCompleteClinicalPdf() = generatePdfInternal(complete = true)

    private fun generatePdfInternal(complete: Boolean) {
        viewModelScope.launch {
            val state = uiState.value
            val central = state.centralAnalysis ?: return@launch
            _isLoading.value = true
            _pdfBlockReason.value = null
            val payload = ClinicalReportPayload(
                patient = state.patientProfile,
                device = state.devices.firstOrNull(),
                nights = state.filteredNights,
                events = state.allEvents,
                advisory = null,
                centralAnalysis = central,
                settingComparisons = state.settingComparisons,
                latestSettingsSnapshot = state.latestSettingsSnapshot,
                checkIns = state.checkIns,
                verifications = state.verifications,
                sourceReconciliations = state.reconciliations,
                clinicianSignature = null,
                requirePhysicalVerification = false,
                minRequiredVerifiedNights = 0,
                informationalOnlyMode = true
            )
            val result = withContext(Dispatchers.IO) {
                if (complete) pdfGenerator.generateCompleteClinicalPdf(payload)
                else pdfGenerator.generateQuickSummaryPdf(payload)
            }
            _isLoading.value = false
            when (result) {
                is PdfGenerationResult.Success -> {
                    if (complete) _completePdf.value = result.file else _summaryPdf.value = result.file
                    _pdfBlockReason.value = null
                    _statusMessage.value = "Generated informational A4 PDF (${result.includedRealNightCount} nights): ${result.file.name}"
                }
                is PdfGenerationResult.Blocked -> {
                    _pdfBlockReason.value = result.reason
                    _statusMessage.value = result.reason
                }
            }
        }
    }

    // --- Contaminated Data Audit & Purge ---
    fun runContaminationAuditAndPurge() {
        viewModelScope.launch {
            _isLoading.value = true
            val report = withContext(Dispatchers.IO) {
                repository.purgeContaminatedRecords()
            }
            _isLoading.value = false
            _statusMessage.value = if (report.totalPurged == 0) {
                "Data integrity audit passed: 0 synthetic, future-dated, or contaminated records found."
            } else {
                "Purged ${report.totalPurged} contaminated records (${report.purgedSessionsCount} sessions, " +
                    "${report.purgedSettingsChangesCount} settings changes, ${report.purgedEventsCount} events)."
            }
        }
    }

    // --- Profile, Privacy & Backup ---
    fun savePatientProfile(profile: PatientProfile) {
        viewModelScope.launch {
            preferencesStore.savePatientProfile(profile)
            _statusMessage.value = "Profile encrypted and saved locally."
        }
    }

    fun setBiometricLock(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setBiometricLock(enabled)
        }
    }

    fun setThemePreference(mode: String) {
        viewModelScope.launch {
            preferencesStore.setDarkThemePreference(mode)
        }
    }

    fun exportEncryptedBackup() {
        viewModelScope.launch {
            val file = repository.exportEncryptedBackupFile()
            _statusMessage.value = "Encrypted AES-256-GCM backup saved: ${file.name}"
        }
    }

    fun wipeAllLocalData() {
        viewModelScope.launch {
            repository.wipeAllLocalData()
            _selectedSessionId.value = null
            _selectedSamples.value = emptyList()
            _selectedEvents.value = emptyList()
            _summaryPdf.value = null
            _completePdf.value = null
            _pdfBlockReason.value = null
            _oscarReport.value = null
            _statusMessage.value = "All local sleep logs and waveforms permanently deleted."
        }
    }

    private fun buildLatestSettingsSnapshot(
        sessions: List<TherapySession>,
        profile: PatientProfile
    ): TherapySettingsSnapshot? {
        val latestWithSettings = sessions
            .filter { !it.isSynthetic && (it.minimumPressure != null || it.maximumPressure != null || it.fixedPressure != null) }
            .maxByOrNull { it.endTimestamp ?: it.startTimestamp }
            ?: return null

        return TherapySettingsSnapshot(
            capturedAtEpochMs = latestWithSettings.endTimestamp ?: latestWithSettings.startTimestamp,
            sourceType = latestWithSettings.sourceType,
            mode = latestWithSettings.mode,
            minPressureCmH2O = latestWithSettings.minimumPressure,
            maxPressureCmH2O = latestWithSettings.maximumPressure,
            fixedPressureCmH2O = latestWithSettings.fixedPressure,
            eprEnabled = latestWithSettings.eprEnabled,
            eprLevel = latestWithSettings.eprLevel,
            eprType = latestWithSettings.eprType,
            rampMode = latestWithSettings.rampMode,
            rampStartPressureCmH2O = latestWithSettings.rampStartPressure,
            rampMinutes = latestWithSettings.rampMinutes,
            responseMode = latestWithSettings.responseMode,
            humidifierLevel = latestWithSettings.humidifierSetting,
            tubeTemperatureC = latestWithSettings.tubeTemperatureC,
            maskType = latestWithSettings.maskType ?: profile.maskType.takeIf { it != MaskType.UNSPECIFIED },
            maskModel = latestWithSettings.maskModel ?: profile.maskModel,
            maskSize = latestWithSettings.maskSize ?: profile.maskSize
        )
    }

    class Factory(private val app: AirSenseApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AirSenseViewModel(
                repository = app.repository,
                sdCardIngestionService = app.sdCardIngestionService,
                preferencesStore = app.preferencesStore,
                pdfGenerator = app.pdfGenerator
            ) as T
        }
    }
}
