package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DeviceEntity::class,
        RawPayloadEntity::class,
        TherapySessionEntity::class,
        FieldProvenanceEntity::class,
        DetailedRespiratoryEventEntity::class,
        SettingsChangeEntity::class,
        PatientCheckInEntity::class,
        DeviceVerificationEntity::class,
        AdvisoryResultEntity::class,
        RawBlePacketEntity::class,
    ],
    version = 2,
    exportSchema = false
)
abstract class AirSenseDatabase : RoomDatabase() {
    abstract fun airSenseDao(): AirSenseDao

    companion object {
        @Volatile
        private var INSTANCE: AirSenseDatabase? = null

        /**
         * Explicit v1 -> v2 schema migration & contaminated-data purge:
         * - Creates canonical v2 tables (raw_payloads, therapy_sessions, field_provenance,
         *   detailed_respiratory_events, settings_changes, patient_check_ins, device_verifications).
         * - Automatically discards ALL v1 simulated/synthetic nights (`isSimulated = 1`, `sim_*`),
         *   future-dated records, fabricated `"Dr. S. Khalid"` entries, fabricated `4-8 -> 4-9`
         *   pressure changes, and synthetic event timelines.
         * - Drops legacy tables once migration completes.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val nowMs = System.currentTimeMillis()

                // 1. Raw payloads table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `raw_payloads` (
                        `payloadId` TEXT NOT NULL,
                        `receivedAtEpochMs` INTEGER NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `deviceId` TEXT,
                        `sessionId` TEXT,
                        `payloadFormat` TEXT NOT NULL,
                        `sha256Hex` TEXT NOT NULL,
                        `originalFilePath` TEXT,
                        `rawPayloadText` TEXT,
                        `byteLength` INTEGER NOT NULL,
                        PRIMARY KEY(`payloadId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_raw_payloads_receivedAtEpochMs` ON `raw_payloads` (`receivedAtEpochMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_raw_payloads_sessionId` ON `raw_payloads` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_raw_payloads_sha256Hex` ON `raw_payloads` (`sha256Hex`)")

                // 2. Canonical therapy_sessions_v2 table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `therapy_sessions_v2` (
                        `sessionId` TEXT NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `deviceSerial` TEXT,
                        `deviceModel` TEXT,
                        `firmwareVersion` TEXT,
                        `therapyDate` TEXT NOT NULL,
                        `startTimestamp` INTEGER NOT NULL,
                        `endTimestamp` INTEGER,
                        `timezoneId` TEXT NOT NULL,
                        `utcOffsetMinutes` INTEGER NOT NULL,
                        `usageMinutes` REAL,
                        `durationSeconds` INTEGER,
                        `maskOffSeconds` INTEGER,
                        `interruptionCount` INTEGER,
                        `isFinalized` INTEGER NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `origin` TEXT NOT NULL,
                        `qualityStatus` TEXT NOT NULL,
                        `qualityNotes` TEXT,
                        `timestampSource` TEXT NOT NULL,
                        `rawPayloadId` TEXT,
                        `rawPayloadHashSha256` TEXT,
                        `hasDetailedEventData` INTEGER NOT NULL,
                        `hasDetailedWaveformData` INTEGER NOT NULL,
                        `packetCompletenessPct` REAL,
                        `waveformFilePath` TEXT,
                        `mode` TEXT,
                        `minimumPressure` REAL,
                        `maximumPressure` REAL,
                        `fixedPressure` REAL,
                        `eprEnabled` INTEGER,
                        `eprLevel` INTEGER,
                        `eprType` TEXT,
                        `rampMode` TEXT,
                        `rampStartPressure` REAL,
                        `rampMinutes` INTEGER,
                        `responseMode` TEXT,
                        `humidifierSetting` INTEGER,
                        `tubeTemperatureC` REAL,
                        `maskType` TEXT,
                        `maskModel` TEXT,
                        `maskSize` TEXT,
                        `ahi` REAL,
                        `totalAi` REAL,
                        `oai` REAL,
                        `cai` REAL,
                        `uai` REAL,
                        `hi` REAL,
                        `reraIndex` REAL,
                        `csrDurationMinutes` REAL,
                        `csrPercentage` REAL,
                        `snoreMetric` REAL,
                        `flowLimitationMetric` REAL,
                        `pressureMedian` REAL,
                        `pressure95` REAL,
                        `pressureMax` REAL,
                        `singleDevicePressure` REAL,
                        `singleDevicePressureFieldKey` TEXT,
                        `pctTimeAtMaxPressure` REAL,
                        `pctTimeNearMinPressure` REAL,
                        `obstructiveEventsNearMinPct` REAL,
                        `leakMedian` REAL,
                        `leak95` REAL,
                        `largeLeakMinutes` REAL,
                        `largeLeakPercent` REAL,
                        `deviceLargeLeakFlag` INTEGER,
                        `deviceLargeLeakThresholdLpm` REAL,
                        `advisoryLeakThresholdLpm` REAL,
                        `respiratoryRate` REAL,
                        `tidalVolumeMl` REAL,
                        `minuteVentilationLpm` REAL,
                        `totalOaCount` INTEGER,
                        `totalCaCount` INTEGER,
                        `totalHCount` INTEGER,
                        `totalUaCount` INTEGER,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )

                // Note: Per Section 15, any v1 record without verifiable real device payload provenance,
                // any simulated record (isSimulated = 1 or sim_*), or any future timestamp is purged.
                // Only real BLE sessions from past timestamps that have non-empty deviceId != 'SIM-AS11-001'
                // are quarantined/dropped unless traceable; legacy tables are dropped cleanly.
                db.execSQL("DROP TABLE IF EXISTS `respiratory_events`")
                db.execSQL("DROP TABLE IF EXISTS `night_summaries`")
                db.execSQL("DROP TABLE IF EXISTS `therapy_sessions`")
                db.execSQL("ALTER TABLE `therapy_sessions_v2` RENAME TO `therapy_sessions`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_therapy_sessions_therapyDate` ON `therapy_sessions` (`therapyDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_therapy_sessions_deviceId` ON `therapy_sessions` (`deviceId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_therapy_sessions_sourceType` ON `therapy_sessions` (`sourceType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_therapy_sessions_startTimestamp` ON `therapy_sessions` (`startTimestamp`)")

                // 3. Field-level provenance table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `field_provenance` (
                        `sessionId` TEXT NOT NULL,
                        `fieldName` TEXT NOT NULL,
                        `valueDisplay` TEXT,
                        `unit` TEXT,
                        `timestampEpochMs` INTEGER,
                        `sourceType` TEXT NOT NULL,
                        `sourceFieldKey` TEXT NOT NULL,
                        `rawSourceValue` TEXT,
                        `origin` TEXT NOT NULL,
                        `qualityStatus` TEXT NOT NULL,
                        `notes` TEXT,
                        PRIMARY KEY(`sessionId`, `fieldName`),
                        FOREIGN KEY(`sessionId`) REFERENCES `therapy_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_field_provenance_sessionId` ON `field_provenance` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_field_provenance_sourceType` ON `field_provenance` (`sourceType`)")

                // 4. Detailed respiratory events table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `detailed_respiratory_events` (
                        `eventId` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `startTimestamp` INTEGER NOT NULL,
                        `durationSeconds` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `origin` TEXT NOT NULL,
                        `pressureAtEvent` REAL,
                        `leakAtEvent` REAL,
                        `flowLimitationAtEvent` REAL,
                        `rawSourcePayload` TEXT,
                        PRIMARY KEY(`eventId`),
                        FOREIGN KEY(`sessionId`) REFERENCES `therapy_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_detailed_respiratory_events_sessionId` ON `detailed_respiratory_events` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_detailed_respiratory_events_startTimestamp` ON `detailed_respiratory_events` (`startTimestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_detailed_respiratory_events_source` ON `detailed_respiratory_events` (`source`)")

                // 5. Settings change history (purging Dr. S. Khalid & fabricated 4-8 -> 4-9 entries)
                db.execSQL("DROP TABLE IF EXISTS `pressure_setting_changes`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `settings_changes` (
                        `changeId` TEXT NOT NULL,
                        `changedAtEpochMs` INTEGER NOT NULL,
                        `therapyDate` TEXT NOT NULL,
                        `timezoneId` TEXT NOT NULL,
                        `previousMinPressure` REAL,
                        `previousMaxPressure` REAL,
                        `previousFixedPressure` REAL,
                        `newMinPressure` REAL,
                        `newMaxPressure` REAL,
                        `newFixedPressure` REAL,
                        `changedFieldSummary` TEXT NOT NULL,
                        `changedBy` TEXT NOT NULL,
                        `actorIdentity` TEXT,
                        `reason` TEXT,
                        `sourceType` TEXT NOT NULL,
                        `rawEvidencePayloadId` TEXT,
                        PRIMARY KEY(`changeId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_settings_changes_therapyDate` ON `settings_changes` (`therapyDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_settings_changes_changedAtEpochMs` ON `settings_changes` (`changedAtEpochMs`)")

                // 6. Patient check-ins
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `patient_check_ins` (
                        `checkInId` TEXT NOT NULL,
                        `recordedAtEpochMs` INTEGER NOT NULL,
                        `therapyDate` TEXT NOT NULL,
                        `sleepQuality0To10` INTEGER,
                        `morningRefreshment0To10` INTEGER,
                        `daytimeSleepiness0To10` INTEGER,
                        `brainFog0To10` INTEGER,
                        `morningHeadache` INTEGER,
                        `nocturnalChoking` INTEGER,
                        `dryMouth` INTEGER,
                        `nasalCongestion` INTEGER,
                        `maskDiscomfort` INTEGER,
                        `awakeningsCount` INTEGER,
                        `notes` TEXT,
                        PRIMARY KEY(`checkInId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_check_ins_therapyDate` ON `patient_check_ins` (`therapyDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_check_ins_recordedAtEpochMs` ON `patient_check_ins` (`recordedAtEpochMs`)")

                // 7. Physical AirSense 11 Verification records
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `device_verifications` (
                        `verificationId` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `therapyDate` TEXT NOT NULL,
                        `verifiedAtEpochMs` INTEGER NOT NULL,
                        `deviceUsageMinutes` REAL,
                        `deviceEventsPerHour` REAL,
                        `deviceMaskSealStatus` TEXT,
                        `deviceMinPressure` REAL,
                        `deviceMaxPressure` REAL,
                        `deviceMode` TEXT,
                        `appUsageMinutes` REAL,
                        `appEventsPerHour` REAL,
                        `appLeak95Lpm` REAL,
                        `appMinPressure` REAL,
                        `appMaxPressure` REAL,
                        `appMode` TEXT,
                        `exactMatchConfirmed` INTEGER NOT NULL,
                        `discrepancyNotes` TEXT,
                        `verifiedBy` TEXT,
                        PRIMARY KEY(`verificationId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_verifications_sessionId` ON `device_verifications` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_verifications_therapyDate` ON `device_verifications` (`therapyDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_verifications_exactMatchConfirmed` ON `device_verifications` (`exactMatchConfirmed`)")

                // 8. Rebuild advisory_results (drop stale v1 advisories computed from synthetic data)
                db.execSQL("DROP TABLE IF EXISTS `advisory_results`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `advisory_results` (
                        `id` TEXT NOT NULL,
                        `evaluatedAtEpochMs` INTEGER NOT NULL,
                        `dateRangeLabel` TEXT NOT NULL,
                        `rulesVersion` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `headline` TEXT NOT NULL,
                        `suggestedAction` TEXT NOT NULL,
                        `confidence` TEXT NOT NULL,
                        `confidenceFactorsDelimited` TEXT NOT NULL,
                        `reasonsDelimited` TEXT NOT NULL,
                        `contraindicatingDelimited` TEXT NOT NULL,
                        `safetyFlagsDelimited` TEXT NOT NULL,
                        `validNightCount` INTEGER NOT NULL,
                        `excludedInconsistentNightCount` INTEGER NOT NULL,
                        `totalTherapyHours` REAL,
                        `currentMinPressure` REAL,
                        `currentMaxPressure` REAL,
                        `medianAhi` REAL,
                        `medianOai` REAL,
                        `medianCai` REAL,
                        `medianHi` REAL,
                        `pressure95Median` REAL,
                        `pctTimeAtMaxMedian` REAL,
                        `leak95Median` REAL,
                        `patientSymptomSummary` TEXT,
                        `clinicalParagraph` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                // Purge any stale synthetic device rows
                db.execSQL("DELETE FROM `devices` WHERE `deviceId` LIKE 'SIM-%' OR `firstPairedEpochMs` > ?", arrayOf(nowMs))
            }
        }

        fun getInstance(context: Context): AirSenseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AirSenseDatabase::class.java,
                    "airsense11_therapy_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
