package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AirSenseDao {

    // --- Devices ---
    @Query("SELECT * FROM devices ORDER BY lastConnectedEpochMs DESC")
    fun observeDevices(): Flow<List<DeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: DeviceEntity)

    @Query("DELETE FROM devices")
    suspend fun deleteAllDevices()

    // --- Immutable Raw Payloads (persisted before parsing/transformation) ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRawPayload(payload: RawPayloadEntity)

    @Query("SELECT * FROM raw_payloads WHERE payloadId = :payloadId LIMIT 1")
    suspend fun getRawPayloadById(payloadId: String): RawPayloadEntity?

    @Query("SELECT * FROM raw_payloads WHERE sha256Hex = :sha256Hex LIMIT 1")
    suspend fun getRawPayloadByHash(sha256Hex: String): RawPayloadEntity?

    @Query("SELECT * FROM raw_payloads ORDER BY receivedAtEpochMs DESC LIMIT 200")
    fun observeRecentRawPayloads(): Flow<List<RawPayloadEntity>>

    @Query("DELETE FROM raw_payloads WHERE sourceType = 'TEST_SYNTHETIC'")
    suspend fun deleteSyntheticRawPayloads(): Int

    @Query("DELETE FROM raw_payloads")
    suspend fun deleteAllRawPayloads()

    // --- Canonical Therapy Sessions ---
    @Query("SELECT * FROM therapy_sessions ORDER BY startTimestamp DESC")
    fun observeAllSessions(): Flow<List<TherapySessionEntity>>

    @Query("SELECT * FROM therapy_sessions WHERE sourceType != 'TEST_SYNTHETIC' ORDER BY startTimestamp DESC")
    fun observeProductionSessions(): Flow<List<TherapySessionEntity>>

    @Query("SELECT * FROM therapy_sessions WHERE sourceType != 'TEST_SYNTHETIC' ORDER BY startTimestamp DESC")
    suspend fun getProductionSessionsList(): List<TherapySessionEntity>

    @Query("SELECT * FROM therapy_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): TherapySessionEntity?

    @Query(
        "SELECT * FROM therapy_sessions WHERE deviceId = :deviceId " +
            "AND sourceType = :sourceType AND ABS(startTimestamp - :startTimestamp) <= :toleranceMs LIMIT 1"
    )
    suspend fun findDuplicateSession(
        deviceId: String,
        sourceType: String,
        startTimestamp: Long,
        toleranceMs: Long = 60_000L
    ): TherapySessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: TherapySessionEntity)

    @Query("UPDATE therapy_sessions SET hasDetailedEventData = :hasDetailedEvents WHERE sessionId = :sessionId")
    suspend fun updateSessionHasDetailedEvents(sessionId: String, hasDetailedEvents: Boolean)

    @Query("DELETE FROM therapy_sessions WHERE sessionId = :sessionId")
    suspend fun deleteSessionById(sessionId: String)

    @Query("DELETE FROM therapy_sessions")
    suspend fun deleteAllSessions()

    // --- Contaminated Record Purge Queries (Section 15) ---
    @Query(
        "SELECT sessionId FROM therapy_sessions WHERE " +
            "sourceType = 'TEST_SYNTHETIC' " +
            "OR sessionId LIKE 'sim_%' " +
            "OR deviceId LIKE 'SIM-%' " +
            "OR startTimestamp > :nowEpochMs " +
            "OR therapyDate > :todayIso " +
            "OR (rawPayloadId IS NULL AND rawPayloadHashSha256 IS NULL AND sourceType NOT IN ('DEVICE_SCREEN_MANUAL', 'USER_ENTERED'))"
    )
    suspend fun findContaminatedSessionIds(nowEpochMs: Long, todayIso: String): List<String>

    @Query("DELETE FROM therapy_sessions WHERE sessionId IN (:sessionIds)")
    suspend fun deleteSessionsByIds(sessionIds: List<String>): Int

    @Query(
        "DELETE FROM settings_changes WHERE " +
            "sourceType = 'TEST_SYNTHETIC' " +
            "OR changeId = 'chg_dec09_max9' " +
            "OR LOWER(COALESCE(actorIdentity, '')) LIKE '%khalid%' " +
            "OR LOWER(COALESCE(reason, '')) LIKE '%khalid%' " +
            "OR changedAtEpochMs > :nowEpochMs " +
            "OR therapyDate > :todayIso " +
            "OR (previousMinPressure = 4.0 AND previousMaxPressure = 8.0 AND newMinPressure = 4.0 AND newMaxPressure = 9.0 AND rawEvidencePayloadId IS NULL)"
    )
    suspend fun purgeContaminatedSettingsChanges(nowEpochMs: Long, todayIso: String): Int

    @Query(
        "DELETE FROM detailed_respiratory_events WHERE " +
            "source = 'TEST_SYNTHETIC' " +
            "OR sessionId LIKE 'sim_%' " +
            "OR startTimestamp > :nowEpochMs"
    )
    suspend fun purgeContaminatedEvents(nowEpochMs: Long): Int

    // --- Field-Level Provenance ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFieldProvenance(entries: List<FieldProvenanceEntity>)

    @Query("SELECT * FROM field_provenance WHERE sessionId = :sessionId")
    suspend fun getFieldProvenanceForSession(sessionId: String): List<FieldProvenanceEntity>

    @Query("DELETE FROM field_provenance WHERE sessionId = :sessionId")
    suspend fun deleteFieldProvenanceForSession(sessionId: String)

    @Query("DELETE FROM field_provenance")
    suspend fun deleteAllFieldProvenance()

    // --- Detailed Respiratory Events ---
    @Query("SELECT * FROM detailed_respiratory_events WHERE sessionId = :sessionId AND source != 'TEST_SYNTHETIC' ORDER BY startTimestamp ASC")
    suspend fun getEventsForSession(sessionId: String): List<DetailedRespiratoryEventEntity>

    @Query("SELECT * FROM detailed_respiratory_events WHERE source != 'TEST_SYNTHETIC' ORDER BY startTimestamp ASC")
    fun observeProductionEvents(): Flow<List<DetailedRespiratoryEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(events: List<DetailedRespiratoryEventEntity>)

    @Query("DELETE FROM detailed_respiratory_events WHERE sessionId = :sessionId")
    suspend fun deleteEventsForSession(sessionId: String)

    @Query("DELETE FROM detailed_respiratory_events")
    suspend fun deleteAllEvents()

    // --- Settings Change History ---
    @Query("SELECT * FROM settings_changes WHERE sourceType != 'TEST_SYNTHETIC' ORDER BY changedAtEpochMs DESC")
    fun observeProductionSettingsChanges(): Flow<List<SettingsChangeEntity>>

    @Query("SELECT * FROM settings_changes WHERE sourceType != 'TEST_SYNTHETIC' ORDER BY changedAtEpochMs DESC")
    suspend fun getProductionSettingsChangesList(): List<SettingsChangeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSettingsChange(change: SettingsChangeEntity)

    @Query("DELETE FROM settings_changes")
    suspend fun deleteAllSettingsChanges()

    // --- Patient-Reported Response Check-Ins ---
    @Query("SELECT * FROM patient_check_ins ORDER BY recordedAtEpochMs DESC")
    fun observePatientCheckIns(): Flow<List<PatientCheckInEntity>>

    @Query("SELECT * FROM patient_check_ins ORDER BY recordedAtEpochMs DESC")
    suspend fun getPatientCheckInsList(): List<PatientCheckInEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPatientCheckIn(checkIn: PatientCheckInEntity)

    @Query("DELETE FROM patient_check_ins")
    suspend fun deleteAllPatientCheckIns()

    // --- Physical AirSense 11 Verification Records ---
    @Query("SELECT * FROM device_verifications ORDER BY verifiedAtEpochMs DESC")
    fun observeDeviceVerifications(): Flow<List<DeviceVerificationEntity>>

    @Query("SELECT * FROM device_verifications WHERE exactMatchConfirmed = 1 ORDER BY verifiedAtEpochMs DESC")
    suspend fun getConfirmedVerificationsList(): List<DeviceVerificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeviceVerification(verification: DeviceVerificationEntity)

    @Query("DELETE FROM device_verifications")
    suspend fun deleteAllDeviceVerifications()

    // --- Advisory Results ---
    @Query("SELECT * FROM advisory_results ORDER BY evaluatedAtEpochMs DESC LIMIT 20")
    fun observeAdvisoryResults(): Flow<List<AdvisoryResultEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAdvisoryResult(result: AdvisoryResultEntity)

    @Query("DELETE FROM advisory_results")
    suspend fun deleteAllAdvisories()

    // --- Raw BLE Debug Packet Log ---
    @Query("SELECT * FROM raw_ble_packets ORDER BY receivedAtEpochMs DESC LIMIT 200")
    fun observeRecentRawPackets(): Flow<List<RawBlePacketEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRawPacket(packet: RawBlePacketEntity)

    @Query("DELETE FROM raw_ble_packets")
    suspend fun deleteAllRawPackets()
}
