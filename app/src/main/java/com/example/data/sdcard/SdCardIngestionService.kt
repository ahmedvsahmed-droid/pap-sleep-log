package com.example.data.sdcard

import com.example.data.repository.TherapyRepository
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.FieldProvenance
import com.example.domain.model.MeasurementOrigin
import com.example.domain.model.RawPayloadRecord
import com.example.domain.model.RespiratoryEventType
import com.example.domain.model.TherapyMode
import com.example.domain.model.TherapySession
import com.example.domain.validation.SessionValidationResult
import com.example.domain.validation.TherapyDataValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

data class SdCardImportResult(
    val fileName: String,
    val savedOriginalFile: File,
    val sha256Hex: String,
    val importedSessionsCount: Int,
    val importedEventsCount: Int,
    val rejectedCount: Int,
    val inconsistentCount: Int,
    val notes: List<String>
)

/**
 * Dedicated SD-Card / Detailed Data Ingestion Path (Section 13).
 *
 * Architectural guarantees:
 * 1. Always retains the original imported file bytes UNCHANGED on disk and logs a
 *    [RawPayloadRecord] with SHA-256 hash BEFORE parsing.
 * 2. Strictly tags all imported records with [DataSourceType.SD_CARD] and
 *    [MeasurementOrigin.DEVICE_REPORTED], keeping them separate from `BLE_DEVICE` records so
 *    both sources can be reconciled side-by-side without silent overwriting.
 * 3. Supports:
 *    - ResMed AirSense 11 EDF+ summary files (`STR.edf`)
 *    - ResMed AirSense 11 EDF+ event annotation files (`EVE.edf`, TAL format)
 *    - Exported SD-card / OSCAR CSV summary files
 * 4. Leaves every unavailable field NULL (never invents missing values or synthetic events).
 */
class SdCardIngestionService(
    private val rawImportsDir: File,
    private val repository: TherapyRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun importRawFile(
        fileName: String,
        rawBytes: ByteArray,
        deviceSerialOverride: String? = null,
        timezoneId: String = TimeZone.getDefault().id
    ): SdCardImportResult = withContext(Dispatchers.IO) {
        rawImportsDir.mkdirs()
        val sha256 = TherapyDataValidator.sha256Hex(rawBytes)
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val immutableFile = File(rawImportsDir, "${sha256.take(12)}_$safeName")
        if (!immutableFile.exists()) {
            immutableFile.writeBytes(rawBytes)
        }

        val payloadId = "raw_sd_${sha256.take(16)}"
        val payloadFormat = when {
            fileName.endsWith(".edf", ignoreCase = true) -> "SD_CARD_EDF"
            fileName.endsWith(".csv", ignoreCase = true) -> "SD_CARD_CSV"
            else -> "SD_CARD_RAW"
        }

        repository.persistRawPayload(
            RawPayloadRecord(
                payloadId = payloadId,
                receivedAtEpochMs = clockMillis(),
                sourceType = DataSourceType.SD_CARD,
                deviceId = deviceSerialOverride ?: "SD_CARD_IMPORT",
                sessionId = null,
                payloadFormat = payloadFormat,
                sha256Hex = sha256,
                originalFilePath = immutableFile.absolutePath,
                rawPayloadText = if (payloadFormat == "SD_CARD_CSV") String(rawBytes, Charsets.UTF_8).take(16_384) else null,
                byteLength = rawBytes.size.toLong()
            )
        )

        val notes = mutableListOf<String>()
        var importedSessions = 0
        var importedEvents = 0
        var rejected = 0
        var inconsistent = 0

        when {
            fileName.endsWith(".edf", ignoreCase = true) -> {
                val parsed = parseEdfBytes(
                    rawBytes = rawBytes,
                    fileName = fileName,
                    payloadId = payloadId,
                    sha256 = sha256,
                    deviceSerial = deviceSerialOverride,
                    timezoneId = timezoneId
                )
                notes.addAll(parsed.notes)
                for ((session, events) in parsed.sessionsWithEvents) {
                    when (val res = repository.saveValidatedSession(session = session, events = events)) {
                        is SessionValidationResult.Accepted -> {
                            importedSessions += 1
                            importedEvents += events.size
                            if (res.validatedSession.qualityStatus == DataQualityStatus.DATA_INCONSISTENT) {
                                inconsistent += 1
                                notes.add("Session ${session.therapyDate} marked DATA_INCONSISTENT: ${res.warnings.joinToString("; ")}")
                            }
                        }
                        is SessionValidationResult.Rejected -> {
                            rejected += 1
                            notes.add("Rejected ${session.therapyDate}: ${res.reasons.joinToString("; ")}")
                        }
                    }
                }
            }

            fileName.endsWith(".csv", ignoreCase = true) -> {
                val sessions = parseSummaryCsv(
                    csvText = String(rawBytes, Charsets.UTF_8),
                    payloadId = payloadId,
                    sha256 = sha256,
                    deviceSerial = deviceSerialOverride,
                    timezoneId = timezoneId
                )
                for (session in sessions) {
                    when (val res = repository.saveValidatedSession(session = session)) {
                        is SessionValidationResult.Accepted -> {
                            importedSessions += 1
                            if (res.validatedSession.qualityStatus == DataQualityStatus.DATA_INCONSISTENT) {
                                inconsistent += 1
                                notes.add("CSV row ${session.therapyDate} marked DATA_INCONSISTENT: ${res.warnings.joinToString("; ")}")
                            }
                        }
                        is SessionValidationResult.Rejected -> {
                            rejected += 1
                            notes.add("Rejected CSV row ${session.therapyDate}: ${res.reasons.joinToString("; ")}")
                        }
                    }
                }
            }

            else -> {
                notes.add("Unsupported file extension for '$fileName'. Original file retained unchanged for audit.")
            }
        }

        SdCardImportResult(
            fileName = fileName,
            savedOriginalFile = immutableFile,
            sha256Hex = sha256,
            importedSessionsCount = importedSessions,
            importedEventsCount = importedEvents,
            rejectedCount = rejected,
            inconsistentCount = inconsistent,
            notes = notes
        )
    }

    internal data class EdfParseBundle(
        val sessionsWithEvents: List<Pair<TherapySession, List<DetailedRespiratoryEvent>>>,
        val notes: List<String>
    )

    /**
     * Parses standard EDF / EDF+ files from a ResMed AirSense 11 SD card:
     * - `EVE.edf` (EDF Annotations TAL records) -> real [DetailedRespiratoryEvent] list
     * - `STR.edf` (nightly summary channels) -> canonical [TherapySession] per valid record
     */
    internal fun parseEdfBytes(
        rawBytes: ByteArray,
        fileName: String,
        payloadId: String,
        sha256: String,
        deviceSerial: String?,
        timezoneId: String
    ): EdfParseBundle {
        if (rawBytes.size < 256) {
            return EdfParseBundle(emptyList(), listOf("File '$fileName' is smaller than 256-byte EDF header."))
        }
        val headerStr = String(rawBytes, 0, 256, Charsets.US_ASCII)
        val recordingId = headerStr.substring(88, 168).trim()
        val startDateStr = headerStr.substring(168, 176).trim() // dd.MM.yy
        val startTimeStr = headerStr.substring(176, 184).trim() // HH.mm.ss
        val headerBytes = headerStr.substring(184, 192).trim().toIntOrNull() ?: return EdfParseBundle(emptyList(), listOf("Invalid EDF header byte count."))
        val numRecords = headerStr.substring(236, 244).trim().toIntOrNull() ?: 0
        val recordDurationSec = headerStr.substring(244, 252).trim().toDoubleOrNull() ?: 0.0
        val numSignals = headerStr.substring(252, 256).trim().toIntOrNull() ?: 0

        if (numSignals <= 0 || rawBytes.size < headerBytes) {
            return EdfParseBundle(emptyList(), listOf("Malformed EDF header (signals=$numSignals, headerBytes=$headerBytes)."))
        }

        val tz = TimeZone.getTimeZone(timezoneId)
        val fileStartEpochMs = parseEdfStartTimestamp(startDateStr, startTimeStr, tz)
            ?: return EdfParseBundle(emptyList(), listOf("Unable to parse EDF start date/time '$startDateStr $startTimeStr'."))

        // Read per-signal headers (each field is numSignals * fieldWidth bytes starting at offset 256)
        fun readSignalStrings(offset: Int, width: Int): List<String> =
            (0 until numSignals).map { i ->
                val s = offset + i * width
                String(rawBytes, s, width, Charsets.US_ASCII).trim()
            }

        var cursor = 256
        val labels = readSignalStrings(cursor, 16); cursor += 16 * numSignals
        cursor += 80 * numSignals // transducer
        val physUnits = readSignalStrings(cursor, 8); cursor += 8 * numSignals
        val physMin = readSignalStrings(cursor, 8).map { it.toDoubleOrNull() ?: 0.0 }; cursor += 8 * numSignals
        val physMax = readSignalStrings(cursor, 8).map { it.toDoubleOrNull() ?: 1.0 }; cursor += 8 * numSignals
        val digMin = readSignalStrings(cursor, 8).map { it.toDoubleOrNull() ?: -32768.0 }; cursor += 8 * numSignals
        val digMax = readSignalStrings(cursor, 8).map { it.toDoubleOrNull() ?: 32767.0 }; cursor += 8 * numSignals
        cursor += 80 * numSignals // prefiltering
        val samplesPerRecord = readSignalStrings(cursor, 8).map { it.toIntOrNull() ?: 0 }

        val serialFromHeader = deviceSerial ?: Regex("SRN=([A-Za-z0-9-]+)").find(recordingId)?.groupValues?.getOrNull(1)
        val isAnnotationsOnly = labels.any { it.equals("EDF Annotations", ignoreCase = true) } &&
            (fileName.contains("EVE", ignoreCase = true) || labels.size == 1)

        if (isAnnotationsOnly) {
            val events = parseEdfTalAnnotations(
                rawBytes = rawBytes,
                headerBytes = headerBytes,
                numRecords = numRecords,
                labels = labels,
                samplesPerRecord = samplesPerRecord,
                fileStartEpochMs = fileStartEpochMs,
                sessionId = "sd_eve_${TherapyDataValidator.computeClinicalTherapyDate(fileStartEpochMs, timezoneId)}_${sha256.take(6)}"
            )
            if (events.isEmpty()) {
                return EdfParseBundle(emptyList(), listOf("Parsed EDF+ annotations file '$fileName': 0 respiratory events found."))
            }
            val therapyDate = TherapyDataValidator.computeClinicalTherapyDate(fileStartEpochMs, timezoneId)
            val totalDurSec = (numRecords * recordDurationSec).toLong().coerceAtLeast(
                ((events.maxOf { it.startTimestamp + (it.durationSeconds * 1000).toLong() } - fileStartEpochMs) / 1000L).coerceAtLeast(60L)
            )
            val sessionId = events.first().sessionId
            val baseSession = TherapySession(
                sessionId = sessionId,
                deviceId = serialFromHeader ?: "SD_CARD_AS11",
                deviceSerial = serialFromHeader,
                deviceModel = if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "PAP Device (SD Card)" else "ResMed AirSense 11",
                therapyDate = therapyDate,
                startTimestamp = fileStartEpochMs,
                endTimestamp = fileStartEpochMs + totalDurSec * 1000L,
                timezoneId = timezoneId,
                utcOffsetMinutes = TherapyDataValidator.utcOffsetMinutesAt(fileStartEpochMs, timezoneId),
                usageMinutes = totalDurSec / 60.0,
                durationSeconds = totalDurSec,
                isFinalized = true,
                sourceType = DataSourceType.SD_CARD,
                origin = MeasurementOrigin.DEVICE_REPORTED,
                qualityStatus = DataQualityStatus.VALID,
                timestampSource = "SD_CARD_EDF_EVE",
                rawPayloadId = payloadId,
                rawPayloadHashSha256 = sha256,
                hasDetailedEventData = true
            )
            val populated = com.example.domain.analytics.TherapyMetricsCalculator.populateSessionMetricsFromDetailedData(
                baseSession = baseSession,
                samples = emptyList(),
                events = events
            )
            return EdfParseBundle(
                sessionsWithEvents = listOf(populated to events),
                notes = listOf("Imported ${events.size} real detailed respiratory events from '$fileName'.")
            )
        }

        // Otherwise parse STR.edf nightly summary records (1 data record = 1 clinical day)
        val recordByteLength = samplesPerRecord.sum() * 2
        if (recordByteLength <= 0) {
            return EdfParseBundle(emptyList(), listOf("EDF file '$fileName' contains 0 samples per record."))
        }

        val buf = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        val results = mutableListOf<Pair<TherapySession, List<DetailedRespiratoryEvent>>>()

        for (recIdx in 0 until numRecords) {
            val recOffset = headerBytes + recIdx * recordByteLength
            if (recOffset + recordByteLength > rawBytes.size) break

            val channelValues = HashMap<String, Double>(numSignals)
            var sigOffset = recOffset
            for (sigIdx in 0 until numSignals) {
                val nSamples = samplesPerRecord[sigIdx]
                if (nSamples > 0) {
                    val digital = buf.getShort(sigOffset).toDouble()
                    val dSpan = digMax[sigIdx] - digMin[sigIdx]
                    val phys = if (dSpan != 0.0) {
                        physMin[sigIdx] + ((digital - digMin[sigIdx]) * (physMax[sigIdx] - physMin[sigIdx]) / dSpan)
                    } else {
                        digital
                    }
                    // ResMed uses -1 or sentinel values when channel has no data for that day
                    if (phys.isFinite() && phys > -0.5) {
                        channelValues[labels[sigIdx]] = phys
                    }
                }
                sigOffset += nSamples * 2
            }

            val durationMin = channelValues["Duration"] ?: continue
            if (durationMin <= 0.0) continue

            // Each STR record advances 1 calendar day from fileStartEpochMs (noon-to-noon clinical day)
            val dayStartMs = fileStartEpochMs + recIdx.toLong() * 86_400_000L
            val therapyDate = TherapyDataValidator.formatCalendarDateIso(dayStartMs, tz)
            val endMs = dayStartMs + (durationMin * 60_000.0).toLong()
            val sessionId = "sd_str_${therapyDate}_${sha256.take(6)}"

            val prov = mutableListOf<FieldProvenance>()
            fun strVal(vararg keys: String, fieldName: String, unit: String): Double? {
                for (k in keys) {
                    val v = channelValues[k]
                    if (v != null) {
                        prov.add(
                            FieldProvenance(
                                fieldName = fieldName,
                                valueDisplay = String.format(Locale.US, "%.2f", v),
                                unit = unit,
                                timestampEpochMs = dayStartMs,
                                sessionId = sessionId,
                                sourceType = DataSourceType.SD_CARD,
                                sourceFieldKey = "STR.edf:$k",
                                rawSourceValue = v.toString(),
                                origin = MeasurementOrigin.DEVICE_REPORTED,
                                qualityStatus = DataQualityStatus.VALID
                            )
                        )
                        return v
                    }
                }
                return null
            }

            // ResMed Leak channels in STR.edf are often stored in L/s -> convert to L/min if unit is L/s
            fun convertLeak(raw: Double?, key: String): Double? {
                if (raw == null) return null
                val idx = labels.indexOf(key)
                val unit = if (idx >= 0) physUnits[idx] else ""
                return if (unit.contains("/s", ignoreCase = true)) raw * 60.0 else raw
            }

            val leakMedRaw = strVal("Leak.50", fieldName = "leakMedian", unit = "L/min")
            val leak95Raw = strVal("Leak.95", fieldName = "leak95", unit = "L/min")

            val modeVal = channelValues["Mode"]?.roundToInt()
            val mode = when (modeVal) {
                0 -> TherapyMode.CPAP
                1 -> TherapyMode.APAP
                2 -> TherapyMode.APAP_FOR_HER
                null -> null
                else -> TherapyMode.OTHER
            }

            val session = TherapySession(
                sessionId = sessionId,
                deviceId = serialFromHeader ?: "SD_CARD_AS11",
                deviceSerial = serialFromHeader,
                deviceModel = if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "PAP Device (SD Card)" else "ResMed AirSense 11",
                therapyDate = therapyDate,
                startTimestamp = dayStartMs,
                endTimestamp = endMs,
                timezoneId = timezoneId,
                utcOffsetMinutes = TherapyDataValidator.utcOffsetMinutesAt(dayStartMs, timezoneId),
                usageMinutes = durationMin,
                durationSeconds = (durationMin * 60.0).toLong(),
                isFinalized = true,
                sourceType = DataSourceType.SD_CARD,
                origin = MeasurementOrigin.DEVICE_REPORTED,
                qualityStatus = DataQualityStatus.VALID,
                timestampSource = "SD_CARD_EDF_STR",
                rawPayloadId = payloadId,
                rawPayloadHashSha256 = sha256,
                hasDetailedEventData = false,
                hasDetailedWaveformData = false,
                mode = mode,
                minimumPressure = strVal("S.AS.MinPress", "MinPress", fieldName = "minimumPressure", unit = "cmH2O"),
                maximumPressure = strVal("S.AS.MaxPress", "MaxPress", fieldName = "maximumPressure", unit = "cmH2O"),
                fixedPressure = strVal("S.C.Press", fieldName = "fixedPressure", unit = "cmH2O"),
                eprLevel = channelValues["S.EPR.Level"]?.roundToInt(),
                ahi = strVal("AHI", fieldName = "ahi", unit = "events/h"),
                totalAi = strVal("AI", fieldName = "totalAi", unit = "events/h"),
                oai = strVal("OAI", fieldName = "oai", unit = "events/h"),
                cai = strVal("CAI", fieldName = "cai", unit = "events/h"),
                uai = strVal("UAI", fieldName = "uai", unit = "events/h"),
                hi = strVal("HI", fieldName = "hi", unit = "events/h"),
                reraIndex = strVal("RIN", "RERA", fieldName = "reraIndex", unit = "events/h"),
                csrDurationMinutes = strVal("CSR", fieldName = "csrDurationMinutes", unit = "min"),
                pressureMedian = strVal("MaskPress.50", "Press.50", fieldName = "pressureMedian", unit = "cmH2O"),
                pressure95 = strVal("MaskPress.95", "Press.95", fieldName = "pressure95", unit = "cmH2O"),
                pressureMax = strVal("MaskPress.Max", "Press.Max", fieldName = "pressureMax", unit = "cmH2O"),
                leakMedian = convertLeak(leakMedRaw, "Leak.50"),
                leak95 = convertLeak(leak95Raw, "Leak.95"),
                respiratoryRate = strVal("RespRate.50", fieldName = "respiratoryRate", unit = "bpm"),
                tidalVolumeMl = strVal("TidVol.50", fieldName = "tidalVolumeMl", unit = "mL"),
                minuteVentilationLpm = strVal("MinVent.50", fieldName = "minuteVentilationLpm", unit = "L/min"),
                fieldProvenance = prov
            )
            results.add(session to emptyList())
        }

        return EdfParseBundle(
            sessionsWithEvents = results,
            notes = listOf("Parsed ${results.size} real nightly summary records from '$fileName'.")
        )
    }

    private fun parseEdfTalAnnotations(
        rawBytes: ByteArray,
        headerBytes: Int,
        numRecords: Int,
        labels: List<String>,
        samplesPerRecord: List<Int>,
        fileStartEpochMs: Long,
        sessionId: String
    ): List<DetailedRespiratoryEvent> {
        val events = mutableListOf<DetailedRespiratoryEvent>()
        val recordByteLen = samplesPerRecord.sum() * 2
        if (recordByteLen <= 0) return emptyList()

        var eventCounter = 0
        for (recIdx in 0 until numRecords) {
            val recOffset = headerBytes + recIdx * recordByteLen
            if (recOffset + recordByteLen > rawBytes.size) break
            var sigOffset = recOffset
            for (sigIdx in labels.indices) {
                val byteLen = samplesPerRecord[sigIdx] * 2
                if (labels[sigIdx].equals("EDF Annotations", ignoreCase = true)) {
                    val talBytes = rawBytes.copyOfRange(sigOffset, (sigOffset + byteLen).coerceAtMost(rawBytes.size))
                    val talText = String(talBytes, Charsets.UTF_8)
                    // TAL entries are separated by 0x00; fields inside each TAL by 0x14 (DC4) and duration by 0x15 (NAK)
                    val entries = talText.split('\u0000').filter { it.isNotBlank() }
                    for (entry in entries) {
                        val parts = entry.split('\u0014').filter { it.isNotEmpty() }
                        if (parts.size < 2) continue
                        val timing = parts[0]
                        val onsetAndDur = timing.split('\u0015')
                        val onsetSec = onsetAndDur[0].toDoubleOrNull() ?: continue
                        val durSec = onsetAndDur.getOrNull(1)?.toDoubleOrNull() ?: continue
                        if (durSec <= 0.0) continue

                        for (label in parts.drop(1)) {
                            val evType = mapResMedEventLabel(label) ?: continue
                            events.add(
                                DetailedRespiratoryEvent(
                                    eventId = "${sessionId}_ev_${eventCounter++}",
                                    sessionId = sessionId,
                                    eventType = evType,
                                    startTimestamp = fileStartEpochMs + (onsetSec * 1000.0).toLong(),
                                    durationSeconds = durSec,
                                    source = DataSourceType.SD_CARD,
                                    origin = MeasurementOrigin.DEVICE_REPORTED,
                                    pressureAtEvent = null,
                                    leakAtEvent = null,
                                    flowLimitationAtEvent = null,
                                    rawSourcePayload = entry.take(120)
                                )
                            )
                        }
                    }
                }
                sigOffset += byteLen
            }
        }
        return events.sortedBy { it.startTimestamp }
    }

    private fun parseSummaryCsv(
        csvText: String,
        payloadId: String,
        sha256: String,
        deviceSerial: String?,
        timezoneId: String
    ): List<TherapySession> {
        val lines = csvText.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.size < 2) return emptyList()
        val headers = lines.first().split(',').map { it.trim().lowercase(Locale.US) }
        val tz = TimeZone.getTimeZone(timezoneId)
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }

        return lines.drop(1).mapIndexedNotNull { idx, line ->
            val cols = line.split(',').map { it.trim() }
            fun col(vararg names: String): String? {
                for (n in names) {
                    val i = headers.indexOf(n.lowercase(Locale.US))
                    if (i in cols.indices && cols[i].isNotBlank()) return cols[i]
                }
                return null
            }
            fun colDouble(vararg names: String): Double? = col(*names)?.toDoubleOrNull()

            val dateStr = col("date", "therapy_date", "therapydate") ?: return@mapIndexedNotNull null
            val startMs = runCatching { dateFmt.parse(dateStr)?.time }.getOrNull() ?: return@mapIndexedNotNull null
            val usageMin = colDouble("usage_minutes", "duration_min")
                ?: colDouble("usage_hours", "hours")?.times(60.0)
                ?: return@mapIndexedNotNull null

            val sessionId = "sd_csv_${dateStr}_${idx}_${sha256.take(6)}"
            TherapySession(
                sessionId = sessionId,
                deviceId = deviceSerial ?: "SD_CARD_CSV",
                deviceSerial = deviceSerial,
                deviceModel = if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "PAP Device (SD Card)" else "ResMed AirSense 11",
                therapyDate = dateStr,
                startTimestamp = startMs,
                endTimestamp = startMs + (usageMin * 60_000.0).toLong(),
                timezoneId = timezoneId,
                utcOffsetMinutes = TherapyDataValidator.utcOffsetMinutesAt(startMs, timezoneId),
                usageMinutes = usageMin,
                durationSeconds = (usageMin * 60.0).toLong(),
                isFinalized = true,
                sourceType = DataSourceType.SD_CARD,
                origin = MeasurementOrigin.DEVICE_REPORTED,
                qualityStatus = DataQualityStatus.VALID,
                timestampSource = "SD_CARD_CSV",
                rawPayloadId = payloadId,
                rawPayloadHashSha256 = sha256,
                minimumPressure = colDouble("min_pressure", "pressure_min"),
                maximumPressure = colDouble("max_pressure", "pressure_max"),
                ahi = colDouble("ahi"),
                totalAi = colDouble("total_ai", "ai"),
                oai = colDouble("oai"),
                cai = colDouble("cai"),
                uai = colDouble("uai"),
                hi = colDouble("hi"),
                pressureMedian = colDouble("pressure_median", "p_med"),
                pressure95 = colDouble("pressure_95", "p95"),
                pressureMax = colDouble("pressure_max_obs", "p_max"),
                leakMedian = colDouble("leak_median"),
                leak95 = colDouble("leak_95", "leak95"),
                largeLeakPercent = colDouble("large_leak_pct"),
                respiratoryRate = colDouble("rr", "respiratory_rate"),
                tidalVolumeMl = colDouble("tv", "tidal_volume"),
                minuteVentilationLpm = colDouble("mv", "minute_ventilation")
            )
        }
    }

    private fun parseEdfStartTimestamp(dateStr: String, timeStr: String, tz: TimeZone): Long? {
        val dParts = dateStr.split('.').mapNotNull { it.toIntOrNull() }
        val tParts = timeStr.split('.').mapNotNull { it.toIntOrNull() }
        if (dParts.size != 3 || tParts.size != 3) return null
        val year = if (dParts[2] >= 85) 1900 + dParts[2] else 2000 + dParts[2]
        val cal = Calendar.getInstance(tz).apply {
            set(year, dParts[1] - 1, dParts[0], tParts[0], tParts[1], tParts[2])
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun mapResMedEventLabel(label: String): RespiratoryEventType? {
        val norm = label.trim().lowercase(Locale.US)
        return when {
            norm.contains("obstructive") -> RespiratoryEventType.OBSTRUCTIVE_APNEA
            norm.contains("central") || norm.contains("clear airway") -> RespiratoryEventType.CENTRAL_APNEA
            norm.contains("hypopnea") -> RespiratoryEventType.HYPOPNEA
            norm.contains("rera") || norm.contains("arousal") -> RespiratoryEventType.RERA
            norm.contains("csr") || norm.contains("cheyne") -> RespiratoryEventType.CHEYNE_STOKES
            norm == "apnea" || norm.contains("unclassified") -> RespiratoryEventType.UNKNOWN_APNEA
            else -> null
        }
    }
}
