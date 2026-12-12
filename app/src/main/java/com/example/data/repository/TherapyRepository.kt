package com.example.data.repository

import com.example.data.local.AdvisoryResultEntity
import com.example.data.local.AirSenseDao
import com.example.data.local.DetailedRespiratoryEventEntity
import com.example.data.local.DeviceEntity
import com.example.data.local.DeviceVerificationEntity
import com.example.data.local.FieldProvenanceEntity
import com.example.data.local.PatientCheckInEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.RawBlePacketEntity
import com.example.data.local.RawPayloadEntity
import com.example.data.local.SettingsChangeEntity
import com.example.data.local.TherapySessionEntity
import com.example.data.waveform.WaveformBinaryStore
import com.example.domain.analytics.TherapyMetricsCalculator
import com.example.domain.model.AdvisoryCategory
import com.example.domain.model.AdvisoryResult
import com.example.domain.model.ClinicalFlag
import com.example.domain.model.ConfidenceLevel
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.DeviceInfo
import com.example.domain.model.DeviceVerificationRecord
import com.example.domain.model.FieldProvenance
import com.example.domain.model.MaskType
import com.example.domain.model.MeasurementOrigin
import com.example.domain.model.NightSummary
import com.example.domain.model.PatientCheckIn
import com.example.domain.model.RawPayloadRecord
import com.example.domain.model.RespiratoryEventType
import com.example.domain.model.RespiratorySample
import com.example.domain.model.SettingsChangeRecord
import com.example.domain.model.SettingsChangedBy
import com.example.domain.model.SourceReconciliationRecord
import com.example.domain.model.TherapyMode
import com.example.domain.model.TherapySession
import com.example.domain.validation.SessionValidationResult
import com.example.domain.validation.TherapyDataValidator
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone

data class ContaminationPurgeReport(
    val purgedSessionsCount: Int,
    val purgedSettingsChangesCount: Int,
    val purgedEventsCount: Int,
    val purgedRawPayloadsCount: Int,
    val purgedSessionIds: List<String>
) {
    val totalPurged: Int
        get() = purgedSessionsCount + purgedSettingsChangesCount + purgedEventsCount + purgedRawPayloadsCount
}

class TherapyRepository(
    private val dao: AirSenseDao,
    private val waveformStore: WaveformBinaryStore,
    private val preferencesStore: PreferencesStore,
    private val cryptoManager: KeystoreCryptoManager,
    private val backupsDir: File,
    private val validator: TherapyDataValidator = TherapyDataValidator(allowSynthetic = false)
) {
    val devicesFlow: Flow<List<DeviceInfo>> = dao.observeDevices().map { list ->
        list.map { it.toDomain() }
    }

    /**
     * Production sessions stream — strictly excludes [DataSourceType.TEST_SYNTHETIC].
     */
    val sessionsFlow: Flow<List<TherapySession>> = dao.observeProductionSessions().map { list ->
        list.map { it.toDomain() }
    }

    /**
     * Derived nightly summaries grouped by clinical therapyDate (noon-to-noon).
     * Properly aggregates multiple sessions/naps on the same therapy day without overwriting,
     * and excludes in-progress/unfinalized sessions from clinical nightly totals.
     */
    val nightSummariesFlow: Flow<List<NightSummary>> = sessionsFlow.map { sessions ->
        TherapyMetricsCalculator.aggregateSessionsToNightSummaries(sessions)
    }

    /**
     * Side-by-side BLE vs SD-Card reconciliation records for therapy dates present in both sources.
     */
    val sourceReconciliationsFlow: Flow<List<SourceReconciliationRecord>> = sessionsFlow.map { sessions ->
        TherapyMetricsCalculator.reconcileBleAndSdCard(sessions)
    }

    val allEventsFlow: Flow<List<DetailedRespiratoryEvent>> = dao.observeProductionEvents().map { list ->
        list.map { it.toDomain() }
    }

    val advisoryHistoryFlow: Flow<List<AdvisoryResult>> = dao.observeAdvisoryResults().map { list ->
        list.map { it.toDomain() }
    }

    val settingsChangesFlow: Flow<List<SettingsChangeRecord>> = dao.observeProductionSettingsChanges().map { list ->
        list.map { it.toDomain() }
    }

    val patientCheckInsFlow: Flow<List<PatientCheckIn>> = dao.observePatientCheckIns().map { list ->
        list.map { it.toDomain() }
    }

    val deviceVerificationsFlow: Flow<List<DeviceVerificationRecord>> = dao.observeDeviceVerifications().map { list ->
        list.map { it.toDomain() }
    }

    val recentRawPacketsFlow: Flow<List<RawBlePacketEntity>> = dao.observeRecentRawPackets()

    suspend fun upsertDevice(device: DeviceInfo) = dao.upsertDevice(device.toEntity())

    /**
     * Persists an immutable raw payload/file BEFORE transforming or saving clinical values.
     * Blocks TEST_SYNTHETIC payloads in production.
     */
    suspend fun persistRawPayload(record: RawPayloadRecord): Result<RawPayloadRecord> = withContext(Dispatchers.IO) {
        if (!record.sourceType.isProductionAllowed) {
            return@withContext Result.failure(
                IllegalArgumentException("TEST_SYNTHETIC raw payload blocked from production database.")
            )
        }
        dao.insertRawPayload(record.toEntity())
        Result.success(record)
    }

    /**
     * Validates and persists a [TherapySession], its field-level provenance, optional real waveform
     * samples, and optional real [DetailedRespiratoryEvent] records.
     *
     * Guarantees:
     * - Blocks TEST_SYNTHETIC in production.
     * - Blocks future timestamps & future therapy dates.
     * - Deduplicates re-synced sessions (matching deviceId + sourceType + startTimestamp within 60s).
     * - Preserves original values untouched if DATA_INCONSISTENT.
     */
    suspend fun saveValidatedSession(
        session: TherapySession,
        samples: List<RespiratorySample> = emptyList(),
        events: List<DetailedRespiratoryEvent> = emptyList(),
        allowUpdateExistingInProgress: Boolean = false,
        allowEnrichExistingBleSummary: Boolean = false,
    ): SessionValidationResult = withContext(Dispatchers.IO) {
        val existingById = dao.getSessionById(session.sessionId)
        val duplicateByWindow = dao.findDuplicateSession(
            deviceId = session.deviceId,
            sourceType = session.sourceType.name,
            startTimestamp = session.startTimestamp
        )

        // Deduplicate re-synced sessions: if an already-finalized session exists for the same
        // device + sourceType + startTimestamp (±60s) under a different ID:
        // - If the incoming call carries genuine detailed events (e.g. EVE.edf paired with STR.edf)
        //   and the existing session did not yet have detailed events, attach those events to the
        //   existing session without creating a duplicate session row!
        // - Otherwise reject as duplicate re-sync.
        if (duplicateByWindow != null &&
            duplicateByWindow.sessionId != session.sessionId &&
            duplicateByWindow.isFinalized
        ) {
            val validIncomingEvents = events.filter { validator.validateEvent(it) }
            if (validIncomingEvents.isNotEmpty() && !duplicateByWindow.hasDetailedEventData) {
                val reboundEvents = validIncomingEvents.map { it.copy(sessionId = duplicateByWindow.sessionId) }
                dao.insertEvents(reboundEvents.map { it.toEntity() })
                dao.updateSessionHasDetailedEvents(duplicateByWindow.sessionId, true)
                val updatedExisting = duplicateByWindow.copy(hasDetailedEventData = true)
                return@withContext SessionValidationResult.Accepted(
                    validatedSession = updatedExisting.toDomain(),
                    warnings = listOf("Attached ${reboundEvents.size} detailed events to existing session '${duplicateByWindow.sessionId}'.")
                )
            }
            return@withContext SessionValidationResult.Rejected(
                reasons = listOf("Duplicate re-synced session matching existing '${duplicateByWindow.sessionId}'."),
                status = DataQualityStatus.VALID
            )
        }

        // If re-syncing a BLE Summary spool for the exact same sessionId (ble_summary_<dev>_<date>),
        // only allow update when the newly synced summary carries additional usage, newly available
        // events, or newly available 1-minute waveforms; otherwise treat as an up-to-date duplicate.
        val isBleSummaryEnrichment = allowEnrichExistingBleSummary &&
            existingById != null &&
            session.sessionId.startsWith("ble_summary_") &&
            session.sourceType == DataSourceType.BLE_DEVICE &&
            (
                ((session.usageMinutes ?: 0.0) > (existingById.usageMinutes ?: 0.0) + 0.5) ||
                    (events.isNotEmpty() && !existingById.hasDetailedEventData) ||
                    (samples.isNotEmpty() && !existingById.hasDetailedWaveformData)
                )

        val existingIds = if (existingById != null && !isBleSummaryEnrichment) {
            setOf(existingById.sessionId)
        } else {
            emptySet()
        }
        val canUpdate = isBleSummaryEnrichment ||
            (allowUpdateExistingInProgress && (existingById == null || !existingById.isFinalized))

        val validation = validator.validateSession(
            session = session,
            existingSessionIds = existingIds,
            allowUpdateExistingInProgress = canUpdate
        )

        if (validation is SessionValidationResult.Rejected) {
            return@withContext validation
        }

        val validated = (validation as SessionValidationResult.Accepted).validatedSession
        val validEvents = events.filter { validator.validateEvent(it) }

        val wfFile = if (samples.isNotEmpty()) {
            waveformStore.writeSessionSamples(validated.sessionId, samples)
        } else {
            validated.waveformFilePath?.let { File(it) }
        }

        val finalSession = validated.copy(
            waveformFilePath = wfFile?.absolutePath,
            hasDetailedWaveformData = samples.isNotEmpty() || validated.hasDetailedWaveformData,
            hasDetailedEventData = validEvents.isNotEmpty() || validated.hasDetailedEventData
        )

        dao.upsertSession(finalSession.toEntity())
        if (finalSession.fieldProvenance.isNotEmpty()) {
            dao.upsertFieldProvenance(finalSession.fieldProvenance.map { it.toEntity(finalSession.sessionId) })
        }
        if (validEvents.isNotEmpty()) {
            dao.deleteEventsForSession(finalSession.sessionId)
            dao.insertEvents(validEvents.map { it.toEntity() })
        }

        SessionValidationResult.Accepted(finalSession, validation.warnings)
    }

    suspend fun getFieldProvenanceForSession(sessionId: String): List<FieldProvenance> =
        dao.getFieldProvenanceForSession(sessionId).map { it.toDomain() }

    suspend fun loadWaveformsForSession(sessionId: String): List<RespiratorySample> =
        withContext(Dispatchers.IO) {
            waveformStore.readSessionSamples(sessionId)
        }

    suspend fun getEventsForSession(sessionId: String): List<DetailedRespiratoryEvent> =
        dao.getEventsForSession(sessionId).map { it.toDomain() }

    suspend fun saveAdvisoryResult(result: AdvisoryResult) {
        dao.insertAdvisoryResult(result.toEntity())
    }

    suspend fun recordSettingsChange(change: SettingsChangeRecord): Result<SettingsChangeRecord> {
        val validated = validator.validateSettingsChange(change)
        validated.onSuccess { dao.insertSettingsChange(it.toEntity()) }
        return validated
    }

    suspend fun savePatientCheckIn(checkIn: PatientCheckIn) {
        dao.upsertPatientCheckIn(checkIn.toEntity())
    }

    suspend fun saveDeviceVerification(verification: DeviceVerificationRecord) {
        dao.upsertDeviceVerification(verification.toEntity())
    }

    suspend fun logRawBlePacket(
        deviceId: String,
        characteristicUuid: String,
        hexPayload: String,
        note: String?
    ) {
        dao.insertRawPacket(
            RawBlePacketEntity(
                receivedAtEpochMs = System.currentTimeMillis(),
                deviceId = deviceId,
                characteristicUuid = characteristicUuid,
                hexPayload = hexPayload,
                parsedNote = note
            )
        )
    }

    /**
     * Section 15 Contaminated Data Purge:
     * Invalidates/deletes any stored records with future dates, synthetic origin,
     * fabricated "Dr. S. Khalid" attribution, fabricated 4–8 -> 4–9 changes without evidence,
     * synthetic event timelines, or untraceable payload provenance.
     */
    suspend fun purgeContaminatedRecords(
        nowEpochMs: Long = System.currentTimeMillis()
    ): ContaminationPurgeReport = withContext(Dispatchers.IO) {
        val todayIso = TherapyDataValidator.formatCalendarDateIso(nowEpochMs, TimeZone.getDefault())
        val badSessionIds = dao.findContaminatedSessionIds(nowEpochMs, todayIso)
        // Purge contaminated events BEFORE deleting sessions so FK cascade doesn't hide event count
        val purgedEvents = dao.purgeContaminatedEvents(nowEpochMs)
        val purgedSessions = if (badSessionIds.isNotEmpty()) {
            badSessionIds.forEach { waveformStore.deleteSessionWaveform(it) }
            dao.deleteSessionsByIds(badSessionIds)
        } else 0
        val purgedChanges = dao.purgeContaminatedSettingsChanges(nowEpochMs, todayIso)
        val purgedPayloads = dao.deleteSyntheticRawPayloads()

        ContaminationPurgeReport(
            purgedSessionsCount = purgedSessions,
            purgedSettingsChangesCount = purgedChanges,
            purgedEventsCount = purgedEvents,
            purgedRawPayloadsCount = purgedPayloads,
            purgedSessionIds = badSessionIds
        )
    }

    suspend fun clearAllTherapyData() = withContext(Dispatchers.IO) {
        dao.deleteAllEvents()
        dao.deleteAllFieldProvenance()
        dao.deleteAllSessions()
        dao.deleteAllAdvisories()
        dao.deleteAllSettingsChanges()
        dao.deleteAllPatientCheckIns()
        dao.deleteAllDeviceVerifications()
        dao.deleteAllRawPayloads()
        dao.deleteAllRawPackets()
        waveformStore.deleteAllWaveforms()
    }

    suspend fun wipeAllLocalData() = withContext(Dispatchers.IO) {
        clearAllTherapyData()
        dao.deleteAllDevices()
        preferencesStore.clearAllPreferences()
    }

    /**
     * Exports an AES-256-GCM encrypted local backup bundle containing ONLY production real sessions.
     */
    suspend fun exportEncryptedBackupFile(): File = withContext(Dispatchers.IO) {
        backupsDir.mkdirs()
        val sessions = dao.getProductionSessionsList().map { it.toDomain() }
        val root = JSONObject().apply {
            put("schemaVersion", 2)
            put("exportedAtEpochMs", System.currentTimeMillis())
            put("sessionCount", sessions.size)
            val arr = JSONArray()
            sessions.forEach { s ->
                arr.put(JSONObject().apply {
                    put("sessionId", s.sessionId)
                    put("therapyDate", s.therapyDate)
                    put("startTimestamp", s.startTimestamp)
                    s.endTimestamp?.let { put("endTimestamp", it) }
                    put("timezoneId", s.timezoneId)
                    put("utcOffsetMinutes", s.utcOffsetMinutes)
                    s.usageMinutes?.let { put("usageMinutes", it) }
                    put("sourceType", s.sourceType.name)
                    put("qualityStatus", s.qualityStatus.name)
                    s.ahi?.let { put("ahi", it) }
                    s.oai?.let { put("oai", it) }
                    s.cai?.let { put("cai", it) }
                    s.hi?.let { put("hi", it) }
                    s.pressureMedian?.let { put("pressureMedian", it) }
                    s.pressure95?.let { put("pressure95", it) }
                    s.pressureMax?.let { put("pressureMax", it) }
                    s.leak95?.let { put("leak95", it) }
                })
            }
            put("sessions", arr)
        }
        val encrypted = cryptoManager.encrypt(root.toString(2).toByteArray(Charsets.UTF_8))
        val backupPrefix = if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "pap_sleep_log_backup" else "airsense11_backup"
        val backupExt = if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "pslbak" else "as11bak"
        val outFile = File(backupsDir, "${backupPrefix}_${System.currentTimeMillis()}.$backupExt")
        outFile.writeBytes(encrypted)
        outFile
    }

    // --- Entity <-> Domain Mappers ---

    private fun DeviceEntity.toDomain() = DeviceInfo(
        deviceId = deviceId,
        name = name,
        model = model,
        serialNumber = serialNumber,
        firmwareVersion = firmwareVersion,
        protocolVersion = protocolVersion,
        isFirmwareValidated = isFirmwareValidated,
        firstPairedEpochMs = firstPairedEpochMs,
        lastConnectedEpochMs = lastConnectedEpochMs
    )

    private fun DeviceInfo.toEntity() = DeviceEntity(
        deviceId = deviceId,
        name = name,
        model = model,
        serialNumber = serialNumber,
        firmwareVersion = firmwareVersion,
        protocolVersion = protocolVersion,
        isFirmwareValidated = isFirmwareValidated,
        firstPairedEpochMs = firstPairedEpochMs,
        lastConnectedEpochMs = lastConnectedEpochMs
    )

    private fun RawPayloadRecord.toEntity() = RawPayloadEntity(
        payloadId = payloadId,
        receivedAtEpochMs = receivedAtEpochMs,
        sourceType = sourceType.name,
        deviceId = deviceId,
        sessionId = sessionId,
        payloadFormat = payloadFormat,
        sha256Hex = sha256Hex,
        originalFilePath = originalFilePath,
        rawPayloadText = rawPayloadText,
        byteLength = byteLength
    )

    private fun TherapySessionEntity.toDomain() = TherapySession(
        sessionId = sessionId,
        deviceId = deviceId,
        deviceSerial = deviceSerial,
        deviceModel = deviceModel,
        firmwareVersion = firmwareVersion,
        therapyDate = therapyDate,
        startTimestamp = startTimestamp,
        endTimestamp = endTimestamp,
        timezoneId = timezoneId,
        utcOffsetMinutes = utcOffsetMinutes,
        usageMinutes = usageMinutes,
        durationSeconds = durationSeconds,
        maskOffSeconds = maskOffSeconds,
        interruptionCount = interruptionCount,
        isFinalized = isFinalized,
        sourceType = DataSourceType.entries.find { it.name == sourceType } ?: DataSourceType.BLE_DEVICE,
        origin = MeasurementOrigin.entries.find { it.name == origin } ?: MeasurementOrigin.DEVICE_REPORTED,
        qualityStatus = DataQualityStatus.entries.find { it.name == qualityStatus } ?: DataQualityStatus.UNVERIFIED,
        qualityNotes = qualityNotes,
        timestampSource = timestampSource,
        rawPayloadId = rawPayloadId,
        rawPayloadHashSha256 = rawPayloadHashSha256,
        hasDetailedEventData = hasDetailedEventData,
        hasDetailedWaveformData = hasDetailedWaveformData,
        packetCompletenessPct = packetCompletenessPct,
        waveformFilePath = waveformFilePath,
        mode = mode?.let { name -> TherapyMode.entries.find { it.name == name } },
        minimumPressure = minimumPressure,
        maximumPressure = maximumPressure,
        fixedPressure = fixedPressure,
        eprEnabled = eprEnabled,
        eprLevel = eprLevel,
        eprType = eprType,
        rampMode = rampMode,
        rampStartPressure = rampStartPressure,
        rampMinutes = rampMinutes,
        responseMode = responseMode,
        humidifierSetting = humidifierSetting,
        tubeTemperatureC = tubeTemperatureC,
        maskType = maskType?.let { name -> MaskType.entries.find { it.name == name } },
        maskModel = maskModel,
        maskSize = maskSize,
        ahi = ahi,
        totalAi = totalAi,
        oai = oai,
        cai = cai,
        uai = uai,
        hi = hi,
        reraIndex = reraIndex,
        csrDurationMinutes = csrDurationMinutes,
        csrPercentage = csrPercentage,
        snoreMetric = snoreMetric,
        flowLimitationMetric = flowLimitationMetric,
        pressureMedian = pressureMedian,
        pressure95 = pressure95,
        pressureMax = pressureMax,
        singleDevicePressure = singleDevicePressure,
        singleDevicePressureFieldKey = singleDevicePressureFieldKey,
        pctTimeAtMaxPressure = pctTimeAtMaxPressure,
        pctTimeNearMinPressure = pctTimeNearMinPressure,
        obstructiveEventsNearMinPct = obstructiveEventsNearMinPct,
        leakMedian = leakMedian,
        leak95 = leak95,
        largeLeakMinutes = largeLeakMinutes,
        largeLeakPercent = largeLeakPercent,
        deviceLargeLeakFlag = deviceLargeLeakFlag,
        deviceLargeLeakThresholdLpm = deviceLargeLeakThresholdLpm,
        advisoryLeakThresholdLpm = advisoryLeakThresholdLpm,
        respiratoryRate = respiratoryRate,
        tidalVolumeMl = tidalVolumeMl,
        minuteVentilationLpm = minuteVentilationLpm,
        totalOaCount = totalOaCount,
        totalCaCount = totalCaCount,
        totalHCount = totalHCount,
        totalUaCount = totalUaCount
    )

    private fun TherapySession.toEntity() = TherapySessionEntity(
        sessionId = sessionId,
        deviceId = deviceId,
        deviceSerial = deviceSerial,
        deviceModel = deviceModel,
        firmwareVersion = firmwareVersion,
        therapyDate = therapyDate,
        startTimestamp = startTimestamp,
        endTimestamp = endTimestamp,
        timezoneId = timezoneId,
        utcOffsetMinutes = utcOffsetMinutes,
        usageMinutes = usageMinutes,
        durationSeconds = durationSeconds,
        maskOffSeconds = maskOffSeconds,
        interruptionCount = interruptionCount,
        isFinalized = isFinalized,
        sourceType = sourceType.name,
        origin = origin.name,
        qualityStatus = qualityStatus.name,
        qualityNotes = qualityNotes,
        timestampSource = timestampSource,
        rawPayloadId = rawPayloadId,
        rawPayloadHashSha256 = rawPayloadHashSha256,
        hasDetailedEventData = hasDetailedEventData,
        hasDetailedWaveformData = hasDetailedWaveformData,
        packetCompletenessPct = packetCompletenessPct,
        waveformFilePath = waveformFilePath,
        mode = mode?.name,
        minimumPressure = minimumPressure,
        maximumPressure = maximumPressure,
        fixedPressure = fixedPressure,
        eprEnabled = eprEnabled,
        eprLevel = eprLevel,
        eprType = eprType,
        rampMode = rampMode,
        rampStartPressure = rampStartPressure,
        rampMinutes = rampMinutes,
        responseMode = responseMode,
        humidifierSetting = humidifierSetting,
        tubeTemperatureC = tubeTemperatureC,
        maskType = maskType?.name,
        maskModel = maskModel,
        maskSize = maskSize,
        ahi = ahi,
        totalAi = totalAi,
        oai = oai,
        cai = cai,
        uai = uai,
        hi = hi,
        reraIndex = reraIndex,
        csrDurationMinutes = csrDurationMinutes,
        csrPercentage = csrPercentage,
        snoreMetric = snoreMetric,
        flowLimitationMetric = flowLimitationMetric,
        pressureMedian = pressureMedian,
        pressure95 = pressure95,
        pressureMax = pressureMax,
        singleDevicePressure = singleDevicePressure,
        singleDevicePressureFieldKey = singleDevicePressureFieldKey,
        pctTimeAtMaxPressure = pctTimeAtMaxPressure,
        pctTimeNearMinPressure = pctTimeNearMinPressure,
        obstructiveEventsNearMinPct = obstructiveEventsNearMinPct,
        leakMedian = leakMedian,
        leak95 = leak95,
        largeLeakMinutes = largeLeakMinutes,
        largeLeakPercent = largeLeakPercent,
        deviceLargeLeakFlag = deviceLargeLeakFlag,
        deviceLargeLeakThresholdLpm = deviceLargeLeakThresholdLpm,
        advisoryLeakThresholdLpm = advisoryLeakThresholdLpm,
        respiratoryRate = respiratoryRate,
        tidalVolumeMl = tidalVolumeMl,
        minuteVentilationLpm = minuteVentilationLpm,
        totalOaCount = totalOaCount,
        totalCaCount = totalCaCount,
        totalHCount = totalHCount,
        totalUaCount = totalUaCount
    )

    private fun FieldProvenanceEntity.toDomain() = FieldProvenance(
        fieldName = fieldName,
        valueDisplay = valueDisplay,
        unit = unit,
        timestampEpochMs = timestampEpochMs,
        sessionId = sessionId,
        sourceType = DataSourceType.entries.find { it.name == sourceType } ?: DataSourceType.BLE_DEVICE,
        sourceFieldKey = sourceFieldKey,
        rawSourceValue = rawSourceValue,
        origin = MeasurementOrigin.entries.find { it.name == origin } ?: MeasurementOrigin.DEVICE_REPORTED,
        qualityStatus = DataQualityStatus.entries.find { it.name == qualityStatus } ?: DataQualityStatus.UNAVAILABLE,
        notes = notes
    )

    private fun FieldProvenance.toEntity(sessionIdOverride: String) = FieldProvenanceEntity(
        sessionId = sessionId ?: sessionIdOverride,
        fieldName = fieldName,
        valueDisplay = valueDisplay,
        unit = unit,
        timestampEpochMs = timestampEpochMs,
        sourceType = sourceType.name,
        sourceFieldKey = sourceFieldKey,
        rawSourceValue = rawSourceValue,
        origin = origin.name,
        qualityStatus = qualityStatus.name,
        notes = notes
    )

    private fun DetailedRespiratoryEventEntity.toDomain() = DetailedRespiratoryEvent(
        eventId = eventId,
        sessionId = sessionId,
        eventType = RespiratoryEventType.entries.find { it.name == eventType }
            ?: RespiratoryEventType.UNKNOWN_APNEA,
        startTimestamp = startTimestamp,
        durationSeconds = durationSeconds,
        source = DataSourceType.entries.find { it.name == source } ?: DataSourceType.BLE_DEVICE,
        origin = MeasurementOrigin.entries.find { it.name == origin } ?: MeasurementOrigin.DEVICE_REPORTED,
        pressureAtEvent = pressureAtEvent,
        leakAtEvent = leakAtEvent,
        flowLimitationAtEvent = flowLimitationAtEvent,
        rawSourcePayload = rawSourcePayload
    )

    private fun DetailedRespiratoryEvent.toEntity() = DetailedRespiratoryEventEntity(
        eventId = eventId,
        sessionId = sessionId,
        eventType = eventType.name,
        startTimestamp = startTimestamp,
        durationSeconds = durationSeconds,
        source = source.name,
        origin = origin.name,
        pressureAtEvent = pressureAtEvent,
        leakAtEvent = leakAtEvent,
        flowLimitationAtEvent = flowLimitationAtEvent,
        rawSourcePayload = rawSourcePayload
    )

    private fun SettingsChangeEntity.toDomain() = SettingsChangeRecord(
        changeId = changeId,
        changedAtEpochMs = changedAtEpochMs,
        therapyDate = therapyDate,
        timezoneId = timezoneId,
        previousMinPressure = previousMinPressure,
        previousMaxPressure = previousMaxPressure,
        previousFixedPressure = previousFixedPressure,
        newMinPressure = newMinPressure,
        newMaxPressure = newMaxPressure,
        newFixedPressure = newFixedPressure,
        changedFieldSummary = changedFieldSummary,
        changedBy = SettingsChangedBy.entries.find { it.name == changedBy } ?: SettingsChangedBy.UNKNOWN_EXTERNAL,
        actorIdentity = actorIdentity,
        reason = reason,
        sourceType = DataSourceType.entries.find { it.name == sourceType } ?: DataSourceType.USER_ENTERED,
        rawEvidencePayloadId = rawEvidencePayloadId
    )

    private fun SettingsChangeRecord.toEntity() = SettingsChangeEntity(
        changeId = changeId,
        changedAtEpochMs = changedAtEpochMs,
        therapyDate = therapyDate,
        timezoneId = timezoneId,
        previousMinPressure = previousMinPressure,
        previousMaxPressure = previousMaxPressure,
        previousFixedPressure = previousFixedPressure,
        newMinPressure = newMinPressure,
        newMaxPressure = newMaxPressure,
        newFixedPressure = newFixedPressure,
        changedFieldSummary = changedFieldSummary,
        changedBy = changedBy.name,
        actorIdentity = actorIdentity,
        reason = reason,
        sourceType = sourceType.name,
        rawEvidencePayloadId = rawEvidencePayloadId
    )

    private fun PatientCheckInEntity.toDomain() = PatientCheckIn(
        checkInId = checkInId,
        recordedAtEpochMs = recordedAtEpochMs,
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
        notes = notes
    )

    private fun PatientCheckIn.toEntity() = PatientCheckInEntity(
        checkInId = checkInId,
        recordedAtEpochMs = recordedAtEpochMs,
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
        notes = notes
    )

    private fun DeviceVerificationEntity.toDomain() = DeviceVerificationRecord(
        verificationId = verificationId,
        sessionId = sessionId,
        therapyDate = therapyDate,
        verifiedAtEpochMs = verifiedAtEpochMs,
        deviceUsageMinutes = deviceUsageMinutes,
        deviceEventsPerHour = deviceEventsPerHour,
        deviceMaskSealStatus = deviceMaskSealStatus,
        deviceMinPressure = deviceMinPressure,
        deviceMaxPressure = deviceMaxPressure,
        deviceMode = deviceMode,
        appUsageMinutes = appUsageMinutes,
        appEventsPerHour = appEventsPerHour,
        appLeak95Lpm = appLeak95Lpm,
        appMinPressure = appMinPressure,
        appMaxPressure = appMaxPressure,
        appMode = appMode,
        exactMatchConfirmed = exactMatchConfirmed,
        discrepancyNotes = discrepancyNotes,
        verifiedBy = verifiedBy
    )

    private fun DeviceVerificationRecord.toEntity() = DeviceVerificationEntity(
        verificationId = verificationId,
        sessionId = sessionId,
        therapyDate = therapyDate,
        verifiedAtEpochMs = verifiedAtEpochMs,
        deviceUsageMinutes = deviceUsageMinutes,
        deviceEventsPerHour = deviceEventsPerHour,
        deviceMaskSealStatus = deviceMaskSealStatus,
        deviceMinPressure = deviceMinPressure,
        deviceMaxPressure = deviceMaxPressure,
        deviceMode = deviceMode,
        appUsageMinutes = appUsageMinutes,
        appEventsPerHour = appEventsPerHour,
        appLeak95Lpm = appLeak95Lpm,
        appMinPressure = appMinPressure,
        appMaxPressure = appMaxPressure,
        appMode = appMode,
        exactMatchConfirmed = exactMatchConfirmed,
        discrepancyNotes = discrepancyNotes,
        verifiedBy = verifiedBy
    )

    private fun AdvisoryResultEntity.toDomain() = AdvisoryResult(
        id = id,
        evaluatedAtEpochMs = evaluatedAtEpochMs,
        dateRangeLabel = dateRangeLabel,
        rulesVersion = rulesVersion,
        category = AdvisoryCategory.entries.find { it.name == category }
            ?: AdvisoryCategory.INSUFFICIENT_DATA,
        headline = headline,
        suggestedAction = suggestedAction,
        confidence = ConfidenceLevel.entries.find { it.name == confidence } ?: ConfidenceLevel.LOW,
        confidenceFactors = confidenceFactorsDelimited.split("||").filter { it.isNotBlank() },
        reasons = reasonsDelimited.split("||").filter { it.isNotBlank() },
        contraindicatingFactors = contraindicatingDelimited.split("||").filter { it.isNotBlank() },
        safetyFlags = safetyFlagsDelimited.split("||")
            .mapNotNull { name -> ClinicalFlag.entries.find { it.name == name } },
        validNightCount = validNightCount,
        excludedInconsistentNightCount = excludedInconsistentNightCount,
        totalTherapyHours = totalTherapyHours,
        currentMinPressure = currentMinPressure,
        currentMaxPressure = currentMaxPressure,
        medianAhi = medianAhi,
        medianOai = medianOai,
        medianCai = medianCai,
        medianHi = medianHi,
        pressure95Median = pressure95Median,
        pctTimeAtMaxMedian = pctTimeAtMaxMedian,
        leak95Median = leak95Median,
        patientSymptomSummary = patientSymptomSummary,
        clinicalParagraph = clinicalParagraph
    )

    private fun AdvisoryResult.toEntity() = AdvisoryResultEntity(
        id = id,
        evaluatedAtEpochMs = evaluatedAtEpochMs,
        dateRangeLabel = dateRangeLabel,
        rulesVersion = rulesVersion,
        category = category.name,
        headline = headline,
        suggestedAction = suggestedAction,
        confidence = confidence.name,
        confidenceFactorsDelimited = confidenceFactors.joinToString("||"),
        reasonsDelimited = reasons.joinToString("||"),
        contraindicatingDelimited = contraindicatingFactors.joinToString("||"),
        safetyFlagsDelimited = safetyFlags.joinToString("||") { it.name },
        validNightCount = validNightCount,
        excludedInconsistentNightCount = excludedInconsistentNightCount,
        totalTherapyHours = totalTherapyHours,
        currentMinPressure = currentMinPressure,
        currentMaxPressure = currentMaxPressure,
        medianAhi = medianAhi,
        medianOai = medianOai,
        medianCai = medianCai,
        medianHi = medianHi,
        pressure95Median = pressure95Median,
        pctTimeAtMaxMedian = pctTimeAtMaxMedian,
        leak95Median = leak95Median,
        patientSymptomSummary = patientSymptomSummary,
        clinicalParagraph = clinicalParagraph
    )
}
