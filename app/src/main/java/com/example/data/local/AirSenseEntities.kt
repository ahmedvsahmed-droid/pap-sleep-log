package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val deviceId: String,
    val name: String,
    val model: String,
    val serialNumber: String?,
    val firmwareVersion: String?,
    val protocolVersion: String,
    val isFirmwareValidated: Boolean,
    val firstPairedEpochMs: Long,
    val lastConnectedEpochMs: Long?,
)

@Entity(
    tableName = "raw_payloads",
    indices = [Index("receivedAtEpochMs"), Index("sessionId"), Index("sha256Hex")]
)
data class RawPayloadEntity(
    @PrimaryKey val payloadId: String,
    val receivedAtEpochMs: Long,
    val sourceType: String,
    val deviceId: String?,
    val sessionId: String?,
    val payloadFormat: String,
    val sha256Hex: String,
    val originalFilePath: String?,
    val rawPayloadText: String?,
    val byteLength: Long
)

@Entity(
    tableName = "therapy_sessions",
    indices = [Index("therapyDate"), Index("deviceId"), Index("sourceType"), Index("startTimestamp")]
)
data class TherapySessionEntity(
    @PrimaryKey val sessionId: String,
    val deviceId: String,
    val deviceSerial: String?,
    val deviceModel: String?,
    val firmwareVersion: String?,
    val therapyDate: String,
    val startTimestamp: Long,
    val endTimestamp: Long?,
    val timezoneId: String,
    val utcOffsetMinutes: Int,
    val usageMinutes: Double?,
    val durationSeconds: Long?,
    val maskOffSeconds: Long?,
    val interruptionCount: Int?,
    val isFinalized: Boolean,

    // Provenance & data quality
    val sourceType: String,
    val origin: String,
    val qualityStatus: String,
    val qualityNotes: String?,
    val timestampSource: String,
    val rawPayloadId: String?,
    val rawPayloadHashSha256: String?,
    val hasDetailedEventData: Boolean,
    val hasDetailedWaveformData: Boolean,
    val packetCompletenessPct: Double?,
    val waveformFilePath: String?,

    // Settings snapshot (nullable — never fabricated)
    val mode: String?,
    val minimumPressure: Double?,
    val maximumPressure: Double?,
    val fixedPressure: Double?,
    val eprEnabled: Boolean?,
    val eprLevel: Int?,
    val eprType: String?,
    val rampMode: String?,
    val rampStartPressure: Double?,
    val rampMinutes: Int?,
    val responseMode: String?,
    val humidifierSetting: Int?,
    val tubeTemperatureC: Double?,
    val maskType: String?,
    val maskModel: String?,
    val maskSize: String?,

    // Respiratory summary (nullable)
    val ahi: Double?,
    val totalAi: Double?,
    val oai: Double?,
    val cai: Double?,
    val uai: Double?,
    val hi: Double?,
    val reraIndex: Double?,
    val csrDurationMinutes: Double?,
    val csrPercentage: Double?,
    val snoreMetric: Double?,
    val flowLimitationMetric: Double?,

    // Pressure stats (nullable)
    val pressureMedian: Double?,
    val pressure95: Double?,
    val pressureMax: Double?,
    val singleDevicePressure: Double?,
    val singleDevicePressureFieldKey: String?,
    val pctTimeAtMaxPressure: Double?,
    val pctTimeNearMinPressure: Double?,
    val obstructiveEventsNearMinPct: Double?,

    // Leak stats (nullable)
    val leakMedian: Double?,
    val leak95: Double?,
    val largeLeakMinutes: Double?,
    val largeLeakPercent: Double?,
    val deviceLargeLeakFlag: Boolean?,
    val deviceLargeLeakThresholdLpm: Double?,
    val advisoryLeakThresholdLpm: Double?,

    // Ventilation (nullable — never synthesized)
    val respiratoryRate: Double?,
    val tidalVolumeMl: Double?,
    val minuteVentilationLpm: Double?,

    // Event counts (nullable)
    val totalOaCount: Int?,
    val totalCaCount: Int?,
    val totalHCount: Int?,
    val totalUaCount: Int?
)

@Entity(
    tableName = "field_provenance",
    primaryKeys = ["sessionId", "fieldName"],
    foreignKeys = [
        ForeignKey(
            entity = TherapySessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId"), Index("sourceType")]
)
data class FieldProvenanceEntity(
    val sessionId: String,
    val fieldName: String,
    val valueDisplay: String?,
    val unit: String?,
    val timestampEpochMs: Long?,
    val sourceType: String,
    val sourceFieldKey: String,
    val rawSourceValue: String?,
    val origin: String,
    val qualityStatus: String,
    val notes: String?
)

@Entity(
    tableName = "detailed_respiratory_events",
    foreignKeys = [
        ForeignKey(
            entity = TherapySessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId"), Index("startTimestamp"), Index("source")]
)
data class DetailedRespiratoryEventEntity(
    @PrimaryKey val eventId: String,
    val sessionId: String,
    val eventType: String,
    val startTimestamp: Long,
    val durationSeconds: Double,
    val source: String,
    val origin: String,
    val pressureAtEvent: Double?,
    val leakAtEvent: Double?,
    val flowLimitationAtEvent: Double?,
    val rawSourcePayload: String?
)

@Entity(
    tableName = "settings_changes",
    indices = [Index("therapyDate"), Index("changedAtEpochMs")]
)
data class SettingsChangeEntity(
    @PrimaryKey val changeId: String,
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
    val changedBy: String,
    val actorIdentity: String?,
    val reason: String?,
    val sourceType: String,
    val rawEvidencePayloadId: String?
)

@Entity(
    tableName = "patient_check_ins",
    indices = [Index("therapyDate"), Index("recordedAtEpochMs")]
)
data class PatientCheckInEntity(
    @PrimaryKey val checkInId: String,
    val recordedAtEpochMs: Long,
    val therapyDate: String,
    val sleepQuality0To10: Int?,
    val morningRefreshment0To10: Int?,
    val daytimeSleepiness0To10: Int?,
    val brainFog0To10: Int?,
    val morningHeadache: Boolean?,
    val nocturnalChoking: Boolean?,
    val dryMouth: Boolean?,
    val nasalCongestion: Boolean?,
    val maskDiscomfort: Boolean?,
    val awakeningsCount: Int?,
    val notes: String?
)

@Entity(
    tableName = "device_verifications",
    indices = [Index("sessionId"), Index("therapyDate"), Index("exactMatchConfirmed")]
)
data class DeviceVerificationEntity(
    @PrimaryKey val verificationId: String,
    val sessionId: String,
    val therapyDate: String,
    val verifiedAtEpochMs: Long,
    val deviceUsageMinutes: Double?,
    val deviceEventsPerHour: Double?,
    val deviceMaskSealStatus: String?,
    val deviceMinPressure: Double?,
    val deviceMaxPressure: Double?,
    val deviceMode: String?,
    val appUsageMinutes: Double?,
    val appEventsPerHour: Double?,
    val appLeak95Lpm: Double?,
    val appMinPressure: Double?,
    val appMaxPressure: Double?,
    val appMode: String?,
    val exactMatchConfirmed: Boolean,
    val discrepancyNotes: String?,
    val verifiedBy: String?
)

@Entity(tableName = "advisory_results")
data class AdvisoryResultEntity(
    @PrimaryKey val id: String,
    val evaluatedAtEpochMs: Long,
    val dateRangeLabel: String,
    val rulesVersion: String,
    val category: String,
    val headline: String,
    val suggestedAction: String,
    val confidence: String,
    val confidenceFactorsDelimited: String,
    val reasonsDelimited: String,
    val contraindicatingDelimited: String,
    val safetyFlagsDelimited: String,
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

@Entity(tableName = "raw_ble_packets")
data class RawBlePacketEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receivedAtEpochMs: Long,
    val deviceId: String,
    val characteristicUuid: String,
    val hexPayload: String,
    val parsedNote: String?
)
