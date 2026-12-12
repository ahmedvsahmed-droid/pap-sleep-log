package com.example.reporting

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.BuildConfig
import com.example.domain.analytics.TherapyMetricsCalculator
import com.example.domain.model.AdvisoryResult
import com.example.domain.model.CentralApneaAnalysis
import com.example.domain.model.ClinicalMessages
import com.example.domain.model.ClinicianSignatureRecord
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.DeviceInfo
import com.example.domain.model.DeviceVerificationRecord
import com.example.domain.model.NightSummary
import com.example.domain.model.PatientCheckIn
import com.example.domain.model.PatientProfile
import com.example.domain.model.PressureChangeComparison
import com.example.domain.model.SourceReconciliationRecord
import com.example.domain.model.TherapySettingsSnapshot
import com.example.domain.validation.TherapyDataValidator
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ClinicalReportPayload(
    val patient: PatientProfile,
    val device: DeviceInfo?,
    val nights: List<NightSummary>,
    val events: List<DetailedRespiratoryEvent>,
    val advisory: AdvisoryResult? = null,
    val centralAnalysis: CentralApneaAnalysis,
    val settingComparisons: List<PressureChangeComparison>,
    val latestSettingsSnapshot: TherapySettingsSnapshot? = null,
    val checkIns: List<PatientCheckIn> = emptyList(),
    val verifications: List<DeviceVerificationRecord> = emptyList(),
    val sourceReconciliations: List<SourceReconciliationRecord> = emptyList(),
    val clinicianSignature: ClinicianSignatureRecord? = null,
    val generatedAtEpochMs: Long = System.currentTimeMillis(),
    val appVersionLabel: String = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    val requirePhysicalVerification: Boolean = !BuildConfig.IS_PLAY_STORE_EDITION,
    val minRequiredVerifiedNights: Int = DEFAULT_MIN_VERIFIED_NIGHTS,
    val informationalOnlyMode: Boolean = BuildConfig.IS_PLAY_STORE_EDITION,
) {
    companion object {
        const val DEFAULT_MIN_VERIFIED_NIGHTS = 3
    }
}

sealed interface PdfGenerationResult {
    data class Success(
        val file: File,
        val headerTitle: String,
        val dateRangeLabel: String,
        val includedRealNightCount: Int,
        val plainTextAuditMirror: String
    ) : PdfGenerationResult

    data class Blocked(
        val reason: String
    ) : PdfGenerationResult
}

/**
 * Generates standard A4 (595 × 842 pt) offline clinical therapy reports with strict medical data-integrity gates:
 *
 * - Blocks `TEST_SYNTHETIC` sources in production.
 * - Blocks future dates (`therapyDate > today` or `startTimestamp > now`).
 * - Enforces physical AirSense 11 Sleep View verification across multiple real nights before enabling clinical export.
 * - Never prints `"Physician Clinical Summary"` unless a valid electronic [ClinicianSignatureRecord] is attached;
 *   otherwise ALWAYS prints `"AUTOMATED THERAPY SUMMARY — NOT CLINICIAN REVIEWED"`.
 * - Prints `"Unavailable"` for every null field — NEVER substitutes 0.0 or invented defaults.
 * - Trend charts plot actual calendar dates with missing dates rendered as gaps (never zero) and only real setting changes marked.
 * - Includes mandatory Data Quality section, generation timestamp, app version, provenance, and required disclaimer footer.
 */
class ClinicalPdfGenerator(private val reportsDir: File) {

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 41, 54)
        textSize = 13.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 41, 54)
        textSize = 10.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(30, 35, 40)
        textSize = 8.8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val bodyBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 25, 30)
        textSize = 8.8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(25, 30, 35)
        textSize = 8.0f
        typeface = Typeface.MONOSPACE
    }
    private val smallMutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(90, 98, 105)
        textSize = 7.4f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(185, 195, 202)
        style = Paint.Style.STROKE
        strokeWidth = 0.8f
    }
    private val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(236, 241, 244)
        style = Paint.Style.FILL
    }
    private val boxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(248, 250, 251)
        style = Paint.Style.FILL
    }

    fun generateQuickSummaryPdf(
        payload: ClinicalReportPayload,
        fileName: String? = null
    ): PdfGenerationResult = generateReport(payload, complete = false, fileName = fileName)

    fun generateCompleteClinicalPdf(
        payload: ClinicalReportPayload,
        fileName: String? = null
    ): PdfGenerationResult = generateReport(payload, complete = true, fileName = fileName)

    private fun generateReport(
        payload: ClinicalReportPayload,
        complete: Boolean,
        fileName: String?
    ): PdfGenerationResult {
        val nowMs = payload.generatedAtEpochMs
        val todayIso = TherapyDataValidator.formatCalendarDateIso(nowMs, TimeZone.getDefault())

        // GATE 1: Hard-block synthetic data in production clinical reports
        if (payload.nights.any { it.isSynthetic } ||
            payload.events.any { !it.source.isProductionAllowed } ||
            payload.settingComparisons.any { !it.change.sourceType.isProductionAllowed }
        ) {
            return PdfGenerationResult.Blocked(
                "Clinical report blocked: TEST_SYNTHETIC data cannot enter production reports."
            )
        }

        // GATE 2: Hard-block any future dates
        if (payload.nights.any { it.therapyDate > todayIso || it.startTimestamp > nowMs + TherapyDataValidator.MAX_CLOCK_SKEW_MS }) {
            return PdfGenerationResult.Blocked(
                "Clinical report blocked: future therapy timestamps/dates detected."
            )
        }

        // GATE 3: Require at least one real finalized therapy session
        val realNights = payload.nights
            .filter { it.isFinalized && !it.isSynthetic && it.therapyDate <= todayIso }
            .sortedBy { it.therapyDate }

        if (realNights.isEmpty()) {
            return PdfGenerationResult.Blocked(
                if (payload.informationalOnlyMode) {
                    "PDF export unavailable: no finalized real PAP sleep logs are stored yet."
                } else {
                    "Clinical report blocked: no finalized real AirSense 11 therapy sessions are stored."
                }
            )
        }

        // GATE 4: Physical Device Verification gate (Section 14)
        val confirmedVerifications = payload.verifications
            .filter { it.exactMatchConfirmed }
            .distinctBy { it.therapyDate }
        if (payload.requirePhysicalVerification && confirmedVerifications.size < payload.minRequiredVerifiedNights) {
            return PdfGenerationResult.Blocked(
                "Clinical report export locked until physical AirSense 11 verification is confirmed across at least " +
                    "${payload.minRequiredVerifiedNights} real nights (currently ${confirmedVerifications.size}/${payload.minRequiredVerifiedNights} verified)."
            )
        }

        val validRealNights = realNights.filter { it.qualityStatus == DataQualityStatus.VALID }
        val inconsistentNights = realNights.filter { it.qualityStatus == DataQualityStatus.DATA_INCONSISTENT }
        val dateRangeLabel = "${realNights.first().therapyDate} to ${realNights.last().therapyDate}"

        // Section 7: NEVER use "Physician Clinical Summary" without valid electronic signature
        val signed = payload.clinicianSignature?.takeIf { it.isValidSignature }
        val reportHeaderTitle = when {
            payload.informationalOnlyMode ->
                "PAP SLEEP LOG — PERSONAL INFORMATIONAL SUMMARY (NOT A MEDICAL DEVICE)"
            signed != null -> ClinicalMessages.PHYSICIAN_SIGNED_HEADER
            else -> ClinicalMessages.AUTOMATED_REPORT_HEADER
        }

        val sourcesUsed = realNights.flatMap { it.sourceTypes }
            .filter { it.isProductionAllowed }
            .distinct()
            .joinToString(", ") { it.displayName }
            .ifBlank { ClinicalMessages.UNAVAILABLE }

        val auditLog = StringBuilder()
        fun logLine(text: String) {
            auditLog.appendLine(text)
        }

        logLine("TITLE: $reportHeaderTitle")
        logLine("GENERATED_AT: ${formatTimestampIso(nowMs)}")
        logLine("APP_VERSION: ${payload.appVersionLabel}")
        logLine("DATE_RANGE: $dateRangeLabel")
        logLine("SOURCES_USED: $sourcesUsed")
        logLine("CLINICIAN_REVIEWED: ${if (signed != null) "YES (${signed.clinicianName})" else "NO"}")
        logLine("VERIFIED_NIGHTS: ${confirmedVerifications.size}")

        reportsDir.mkdirs()
        val prefix = if (payload.informationalOnlyMode) {
            if (complete) "PAP_Sleep_Log_Detailed" else "PAP_Sleep_Log_Summary"
        } else {
            if (complete) "AirSense11_Complete_Report" else "AirSense11_Summary_Report"
        }
        val outFile = File(reportsDir, fileName ?: "${prefix}_${dateStamp(nowMs)}.pdf")

        val doc = PdfDocument()
        try {
            val tableRowsPerPage = 24
            val tablePageCount = if (!complete) 0 else ((realNights.size + tableRowsPerPage - 1) / tableRowsPerPage).coerceAtLeast(1)
            val totalPages = if (complete) 3 + tablePageCount else 2

            // ===== PAGE 1: Header, Compliance, Therapy Effectiveness, Pressure/Leak, Baseline =====
            run {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create())
                val c = page.canvas
                var y = drawHeader(
                    canvas = c,
                    yStart = MARGIN,
                    title = reportHeaderTitle,
                    dateRangeLabel = dateRangeLabel,
                    sourcesUsed = sourcesUsed,
                    payload = payload,
                    signed = signed,
                    audit = ::logLine
                )

                val colW = (CONTENT_WIDTH - 12f) / 2f

                // Compliance metrics from REAL nights
                val usageHoursList = validRealNights.mapNotNull { it.usageHours }
                val avgUsage = usageHoursList.takeIf { it.isNotEmpty() }?.average()
                val medUsage = TherapyMetricsCalculator.medianOrNull(usageHoursList)
                val compliantCount = validRealNights.count { (it.usageHours ?: 0.0) >= 4.0 }
                val pct4h = if (validRealNights.isEmpty()) null else compliantCount * 100.0 / validRealNights.size
                val totalValidHours = usageHoursList.takeIf { it.isNotEmpty() }?.sum()

                val complianceLines = listOf(
                    "Nights with Real Data: ${realNights.size} (${validRealNights.size} valid)",
                    "Nights ≥ 4 Hours: $compliantCount (${pct4h?.let { fmt("%.0f%%", it) } ?: ClinicalMessages.UNAVAILABLE})",
                    "Average Usage: ${avgUsage?.let(::formatHoursMin) ?: ClinicalMessages.UNAVAILABLE}",
                    "Median Usage: ${medUsage?.let(::formatHoursMin) ?: ClinicalMessages.UNAVAILABLE}",
                    "Total Valid Therapy Hours: ${totalValidHours?.let { fmt("%.1f hrs", it) } ?: ClinicalMessages.UNAVAILABLE}"
                )
                complianceLines.forEach(::logLine)

                val medAhi = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.ahi })
                val medOai = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.oai })
                val medCai = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.cai })
                val medHi = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.hi })
                val medRr = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.respiratoryRateMedian })
                val medTv = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.tidalVolumeMedianMl })
                val medMv = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.minuteVentilationMedianLpm })

                val therapyLines = listOf(
                    "Median AHI: ${fmtOrUnavailable(medAhi, "%.2f /h")}",
                    "Median OAI: ${fmtOrUnavailable(medOai, "%.2f /h")}   |   CAI: ${fmtOrUnavailable(medCai, "%.2f /h")}",
                    "Median HI: ${fmtOrUnavailable(medHi, "%.2f /h")}",
                    "Resp. Rate: ${fmtOrUnavailable(medRr, "%.1f bpm")}   |   TV: ${fmtOrUnavailable(medTv, "%.0f mL")}",
                    "Minute Vent: ${fmtOrUnavailable(medMv, "%.2f L/min")}"
                )
                therapyLines.forEach(::logLine)

                drawInfoBox(c, MARGIN, y, colW, 108f, "Compliance (Real Sessions)", complianceLines)
                drawInfoBox(c, MARGIN + colW + 12f, y, colW, 108f, "Therapy Effectiveness (Medians)", therapyLines)
                y += 120f

                // Pressure & Leak cards (provenance-aware, NEVER renames single device pressure)
                val pMed = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.pressureMedian })
                val p95 = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.pressure95 })
                val pMax = validRealNights.mapNotNull { it.pressureMaxObserved }.maxOrNull()
                val singleP = validRealNights.lastOrNull()?.singleDevicePressure
                val latestNight = realNights.last()

                val rangeStr = if (latestNight.pressureMinConfigured != null && latestNight.pressureMaxConfigured != null) {
                    fmt("%.1f – %.1f cmH₂O", latestNight.pressureMinConfigured, latestNight.pressureMaxConfigured)
                } else if (latestNight.fixedPressureConfigured != null) {
                    fmt("Fixed %.1f cmH₂O", latestNight.fixedPressureConfigured)
                } else {
                    ClinicalMessages.UNAVAILABLE
                }

                val pressureLines = listOf(
                    "Configured Range: $rangeStr",
                    "Median Pressure: ${fmtOrUnavailable(pMed, "%.1f cmH₂O")}",
                    "95th Percentile: ${fmtOrUnavailable(p95, "%.1f cmH₂O")}",
                    "Max Observed: ${fmtOrUnavailable(pMax, "%.1f cmH₂O")}",
                    "Single Device Value: ${fmtOrUnavailable(singleP, "%.1f cmH₂O")}"
                )
                pressureLines.forEach(::logLine)

                val leakMed = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.leakMedian })
                val leak95 = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.leak95 })
                val largeLeakPct = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.largeLeakPct })
                val largeLeakMin = TherapyMetricsCalculator.medianOrNull(validRealNights.mapNotNull { it.largeLeakMinutes })
                val devLeakThresh = validRealNights.mapNotNull { it.deviceLargeLeakThresholdLpm }.lastOrNull()
                val leakThreshLabel = if (devLeakThresh != null) {
                    "Device Large-Leak Limit: ${fmt("%.0f L/min (device-reported)", devLeakThresh)}"
                } else {
                    "Advisory Ref Limit: ${fmt("%.0f L/min (configurable/advisory)", payload.patient.effectiveAdvisoryLeakThresholdLpm)}"
                }

                val leakLines = listOf(
                    "Median Leak: ${fmtOrUnavailable(leakMed, "%.1f L/min")}",
                    "95th Percentile Leak: ${fmtOrUnavailable(leak95, "%.1f L/min")}",
                    "Large Leak: ${fmtOrUnavailable(largeLeakPct, "%.1f%%")} (${fmtOrUnavailable(largeLeakMin, "%.0f min")})",
                    leakThreshLabel,
                    "Central Review Flag: ${if (payload.centralAnalysis.warningMessage != null) "YES — Specialist Review" else "No"}"
                )
                leakLines.forEach(::logLine)

                drawInfoBox(c, MARGIN, y, colW, 108f, "Pressure Delivery (Provenanced)", pressureLines)
                drawInfoBox(c, MARGIN + colW + 12f, y, colW, 108f, "Mask Leak Statistics", leakLines)
                y += 120f

                // Pre-Treatment Diagnostic Baseline (Strictly Separate from PAP Therapy)
                val b = payload.patient.clinicalBaseline
                y = drawSectionHeading(c, y, "Pre-Treatment Diagnostic Sleep Study Baseline (Separate from PAP Data)")
                val baselineLines = listOf(
                    "Diagnostic Date: ${b.diagnosticDateIso ?: ClinicalMessages.UNAVAILABLE}   |   Diagnostic AHI: ${fmtOrUnavailable(b.diagnosticAhi, "%.1f /h")}   |   Supine AHI: ${fmtOrUnavailable(b.supineAhi, "%.1f /h")}   |   Non-Supine AHI: ${fmtOrUnavailable(b.nonSupineAhi, "%.1f /h")}",
                    "O₂ Nadir: ${fmtOrUnavailable(b.oxygenNadirPct, "%.0f%%")}   |   Mean SpO₂: ${fmtOrUnavailable(b.meanSpO2Pct, "%.1f%%")}   |   Baseline OAI/CAI: ${fmtOrUnavailable(b.baselineOai, "%.1f")} / ${fmtOrUnavailable(b.baselineCai, "%.1f")}   |   BMI: ${fmtOrUnavailable(b.bmi, "%.1f kg/m²")}",
                    "Mixed Apnea: ${fmtOrUnavailable(b.mixedApneaIndex, "%.1f/h")} (${b.mixedApneaCount?.toString() ?: ClinicalMessages.UNAVAILABLE})   |   Hypopnea: ${fmtOrUnavailable(b.hypopneaIndex, "%.1f/h")} (${b.hypopneaCount?.toString() ?: ClinicalMessages.UNAVAILABLE})"
                )
                baselineLines.forEach(::logLine)
                y = drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, baselineLines)
                y += 12f

                // Automated Advisory (personal edition only) OR Factual User Notes (Play Store informational edition)
                val adv = payload.advisory
                if (!payload.informationalOnlyMode && adv != null) {
                    y = drawSectionHeading(c, y, "Automated Decision-Support Assessment (${adv.rulesVersion})")
                    val advLines = mutableListOf(
                        "Assessment: ${adv.headline}",
                        "Guidance: ${adv.suggestedAction}",
                        "Confidence: ${adv.confidence.displayLabel} (${adv.validNightCount} valid real nights; ${adv.excludedInconsistentNightCount} inconsistent excluded)"
                    )
                    adv.reasons.take(4).forEach { advLines.add("• $it") }
                    if (payload.checkIns.isNotEmpty()) {
                        advLines.add("Patient Check-Ins (${payload.checkIns.size} logged): ${adv.patientSymptomSummary ?: ClinicalMessages.UNAVAILABLE}")
                    }
                    advLines.forEach(::logLine)
                    drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, advLines)
                } else {
                    y = drawSectionHeading(c, y, "Personal Sleep Log Notice & Self-Logged Check-Ins")
                    val infoLines = mutableListOf(
                        "Informational Summary Only: This document summarizes raw metrics imported from your PAP SD card.",
                        "Not a Medical Device: No diagnosis, therapy prescription, or pressure change advice is generated. Share with your healthcare professional for clinical interpretation."
                    )
                    if (payload.checkIns.isNotEmpty()) {
                        val latestCi = payload.checkIns.maxByOrNull { it.therapyDate }
                        infoLines.add(
                            "User Check-Ins Logged: ${payload.checkIns.size} (Latest ${latestCi?.therapyDate ?: ClinicalMessages.UNAVAILABLE}: " +
                                "Sleep Quality ${latestCi?.sleepQuality0To10?.let { "$it/10" } ?: ClinicalMessages.UNAVAILABLE}, " +
                                "Refreshment ${latestCi?.morningRefreshment0To10?.let { "$it/10" } ?: ClinicalMessages.UNAVAILABLE})"
                        )
                    }
                    infoLines.forEach(::logLine)
                    drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, infoLines)
                }

                drawFooter(c, 1, totalPages, payload.appVersionLabel, payload.informationalOnlyMode)
                doc.finishPage(page)
            }

            // ===== PAGE 2: Data Quality, Provenance, Reconciliation & Settings Change History =====
            run {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 2).create())
                val c = page.canvas
                var y = MARGIN

                // Mandatory Data Quality & Provenance Section (Section 11)
                y = drawSectionHeading(c, y, "Data Quality, Provenance & Audit Summary")
                logLine("DATA QUALITY, PROVENANCE & AUDIT SUMMARY")
                val hasDetailedEvents = realNights.any { it.hasDetailedEventData } && payload.events.isNotEmpty()
                val avgCompleteness = realNights.mapNotNull { it.packetCompletenessPct }.takeIf { it.isNotEmpty() }?.average()
                val missingFields = collectMissingFieldsSummary(validRealNights)
                val verificationLabel = if (payload.informationalOnlyMode) {
                    "Device Screen Cross-Check: ${confirmedVerifications.size} real night(s) logged"
                } else {
                    "Physical AirSense 11 Sleep View Verification: ${confirmedVerifications.size} real night(s) confirmed"
                }
                val dqLines = mutableListOf(
                    "Data Sources Used: $sourcesUsed",
                    "Source Completeness: ${avgCompleteness?.let { fmt("%.1f%%", it) } ?: ClinicalMessages.UNAVAILABLE}",
                    "Missing / Unavailable Fields: ${if (missingFields.isEmpty()) "None" else missingFields.joinToString(", ")}",
                    "Inconsistent Records (DATA_INCONSISTENT): ${inconsistentNights.size}${if (inconsistentNights.isNotEmpty()) " (${inconsistentNights.joinToString { it.therapyDate }})" else ""}",
                    "Synthetic / Test Data Status: NONE (Production Real Data Only — TEST_SYNTHETIC Blocked)",
                    "Detailed Event Data Available: ${if (hasDetailedEvents) "Yes (${payload.events.size} real events)" else "No (Nightly summary only)"}",
                    verificationLabel,
                    "Clinician Reviewed & Signed: ${if (signed != null) "Yes — ${signed.clinicianName}${signed.credentials?.let { ", $it" } ?: ""} on ${formatTimestampIso(signed.reviewedAtEpochMs)}" else "No — Informational / Automated Report Not Clinician Reviewed"}"
                )
                inconsistentNights.forEach { inc ->
                    dqLines.add("  Discrepancy (${inc.therapyDate}): ${inc.qualityNotes ?: "AHI/AI internal reconciliation mismatch"}")
                }
                dqLines.forEach(::logLine)
                y = drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, dqLines)
                y += 12f

                // BLE vs SD-Card Source Reconciliation (Section 13)
                if (payload.sourceReconciliations.isNotEmpty()) {
                    y = drawSectionHeading(c, y, "BLE vs SD-Card Source Reconciliation (Both Sources Preserved)")
                    val recLines = payload.sourceReconciliations.take(6).flatMap { r ->
                        val base = "${r.therapyDate}: BLE [Usage=${fmtOrUnavailable(r.bleUsageMinutes, "%.0fm")}, AHI=${fmtOrUnavailable(r.bleAhi, "%.2f")}, P95=${fmtOrUnavailable(r.blePressure95, "%.1f")}, Leak95=${fmtOrUnavailable(r.bleLeak95, "%.1f")}] vs " +
                            "SD Card [Usage=${fmtOrUnavailable(r.sdUsageMinutes, "%.0fm")}, AHI=${fmtOrUnavailable(r.sdAhi, "%.2f")}, P95=${fmtOrUnavailable(r.sdPressure95, "%.1f")}, Leak95=${fmtOrUnavailable(r.sdLeak95, "%.1f")}]"
                        if (r.hasDiscrepancy) listOf(base, "  Discrepancy: ${r.discrepancies.joinToString("; ")}") else listOf(base, "  Status: Sources agree within tolerance")
                    }
                    recLines.forEach(::logLine)
                    y = drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, recLines)
                    y += 12f
                }

                // Real Therapy Settings Change History (Section 6)
                y = drawSectionHeading(c, y, "Verified Therapy Settings Change History")
                val histLines = if (payload.settingComparisons.isEmpty()) {
                    listOf("No verified therapy setting changes recorded from device snapshots, user actions, or imported prescriptions.")
                } else {
                    payload.settingComparisons.take(8).flatMap { comp ->
                        val chg = comp.change
                        listOf(
                            "${chg.therapyDate} (${chg.changedFieldSummary}) — Changed by: ${chg.displayChangedBy} [${chg.sourceType.displayName}]",
                            "  Reason: ${chg.reason ?: ClinicalMessages.UNAVAILABLE}  |  Before (${comp.beforeNightCount}n) AHI ${fmtOrUnavailable(comp.beforeAvgAhi, "%.2f")} → After (${comp.afterNightCount}n) AHI ${fmtOrUnavailable(comp.afterAvgAhi, "%.2f")} [${comp.outcome.displayLabel}]"
                        )
                    }
                }
                histLines.forEach(::logLine)
                y = drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, histLines)
                y += 12f

                // Detailed Event Timeline notice (if Quick Summary page 2)
                if (!complete) {
                    y = drawSectionHeading(c, y, "Detailed Respiratory Event Timeline")
                    val evMsg = if (hasDetailedEvents) {
                        "Detailed respiratory events available (${payload.events.size} events). Generate Complete Report for full event table."
                    } else {
                        ClinicalMessages.DETAILED_EVENTS_UNAVAILABLE
                    }
                    logLine(evMsg)
                    drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, listOf(evMsg))
                }

                drawFooter(c, 2, totalPages, payload.appVersionLabel, payload.informationalOnlyMode)
                doc.finishPage(page)
            }

            if (complete) {
                // ===== PAGE 3: Real-Date Trend Charts (Missing Dates = Gaps, Not Zero) & Event Timeline =====
                run {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 3).create())
                    val c = page.canvas
                    var y = MARGIN

                    val fullDateAxis = buildRealCalendarDateAxis(realNights.first().therapyDate, realNights.last().therapyDate)
                    val byDate = realNights.associateBy { it.therapyDate }
                    val realChangeDates = payload.settingComparisons
                        .map { it.change.therapyDate }
                        .filter { it in fullDateAxis }
                        .toSet()

                    y = drawSectionHeading(c, y, "Longitudinal Trends (Actual Dates Only — Gaps Shown as Missing, Never Zero)")
                    val chartW = (CONTENT_WIDTH - 12f) / 2f
                    val chartH = 126f

                    drawGapAwareTrendChart(
                        canvas = c,
                        rect = RectF(MARGIN, y, MARGIN + chartW, y + chartH),
                        title = "AHI / OAI / CAI (events/h)",
                        dateAxis = fullDateAxis,
                        primarySeries = fullDateAxis.map { byDate[it]?.ahi },
                        primaryLabel = "AHI",
                        secondarySeries = fullDateAxis.map { byDate[it]?.oai },
                        secondaryLabel = "OAI",
                        tertiarySeries = fullDateAxis.map { byDate[it]?.cai },
                        tertiaryLabel = "CAI",
                        settingChangeDates = realChangeDates,
                        thresholdLine = 5.0
                    )
                    drawGapAwareTrendChart(
                        canvas = c,
                        rect = RectF(MARGIN + chartW + 12f, y, MARGIN + CONTENT_WIDTH, y + chartH),
                        title = "Pressure 95% & Max (cmH₂O)",
                        dateAxis = fullDateAxis,
                        primarySeries = fullDateAxis.map { byDate[it]?.pressure95 },
                        primaryLabel = "P95",
                        secondarySeries = fullDateAxis.map { byDate[it]?.pressureMaxConfigured },
                        secondaryLabel = "MaxCfg",
                        tertiarySeries = null,
                        tertiaryLabel = null,
                        settingChangeDates = realChangeDates,
                        thresholdLine = null
                    )
                    y += chartH + 14f

                    drawGapAwareTrendChart(
                        canvas = c,
                        rect = RectF(MARGIN, y, MARGIN + chartW, y + chartH),
                        title = "95th% Mask Leak (L/min)",
                        dateAxis = fullDateAxis,
                        primarySeries = fullDateAxis.map { byDate[it]?.leak95 },
                        primaryLabel = "Leak95",
                        secondarySeries = fullDateAxis.map { byDate[it]?.leakMedian },
                        secondaryLabel = "Med",
                        tertiarySeries = null,
                        tertiaryLabel = null,
                        settingChangeDates = realChangeDates,
                        thresholdLine = payload.patient.effectiveAdvisoryLeakThresholdLpm
                    )
                    drawGapAwareTrendChart(
                        canvas = c,
                        rect = RectF(MARGIN + chartW + 12f, y, MARGIN + CONTENT_WIDTH, y + chartH),
                        title = "Nightly Usage (hours)",
                        dateAxis = fullDateAxis,
                        primarySeries = fullDateAxis.map { byDate[it]?.usageHours },
                        primaryLabel = "Hours",
                        secondarySeries = null,
                        secondaryLabel = null,
                        tertiarySeries = null,
                        tertiaryLabel = null,
                        settingChangeDates = realChangeDates,
                        thresholdLine = 4.0
                    )
                    y += chartH + 20f

                    // Detailed Event Timeline (Section 5)
                    y = drawSectionHeading(c, y, "Detailed Respiratory Event Timeline")
                    val latestSessionIds = realNights.last().sessionIds.toSet()
                    val latestEvents = payload.events
                        .filter { it.source.isProductionAllowed && it.sessionId in latestSessionIds }
                        .take(18)

                    if (!realNights.last().hasDetailedEventData || latestEvents.isEmpty()) {
                        logLine(ClinicalMessages.DETAILED_EVENTS_UNAVAILABLE)
                        drawWrappedParagraphBox(c, MARGIN, y, CONTENT_WIDTH, listOf(ClinicalMessages.DETAILED_EVENTS_UNAVAILABLE))
                    } else {
                        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                        c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 18f, headerBgPaint)
                        c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 18f, borderPaint)
                        c.drawText("Time", MARGIN + 6f, y + 12f, bodyBoldPaint)
                        c.drawText("Type", MARGIN + 70f, y + 12f, bodyBoldPaint)
                        c.drawText("Duration", MARGIN + 175f, y + 12f, bodyBoldPaint)
                        c.drawText("Pressure", MARGIN + 245f, y + 12f, bodyBoldPaint)
                        c.drawText("Leak", MARGIN + 330f, y + 12f, bodyBoldPaint)
                        c.drawText("Source", MARGIN + 410f, y + 12f, bodyBoldPaint)
                        y += 18f
                        for (ev in latestEvents) {
                            if (y > A4_HEIGHT - 80f) break
                            c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 16f, borderPaint)
                            c.drawText(timeFmt.format(Date(ev.startTimestamp)), MARGIN + 6f, y + 11.5f, monoPaint)
                            c.drawText(ev.eventType.code, MARGIN + 70f, y + 11.5f, bodyPaint)
                            c.drawText(fmt("%.1f s", ev.durationSeconds), MARGIN + 175f, y + 11.5f, monoPaint)
                            c.drawText(fmtOrUnavailable(ev.pressureAtEvent, "%.1f"), MARGIN + 245f, y + 11.5f, monoPaint)
                            c.drawText(fmtOrUnavailable(ev.leakAtEvent, "%.1f"), MARGIN + 330f, y + 11.5f, monoPaint)
                            c.drawText(ev.source.name, MARGIN + 410f, y + 11.5f, monoPaint)
                            y += 16f
                        }
                    }

                    drawFooter(c, 3, totalPages, payload.appVersionLabel, payload.informationalOnlyMode)
                    doc.finishPage(page)
                }

                // ===== PAGE 4+: Night-by-Night Real Therapy Table =====
                val chunks = realNights.chunked(tableRowsPerPage)
                chunks.forEachIndexed { chunkIdx, rows ->
                    val pageNum = 4 + chunkIdx
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNum).create())
                    val c = page.canvas
                    var y = MARGIN

                    y = drawSectionHeading(c, y, "Night-by-Night Real Therapy Table${if (chunks.size > 1) " (${chunkIdx + 1}/${chunks.size})" else ""}")

                    val cols = listOf(
                        "Date" to 0f,
                        "Usage" to 64f,
                        "AHI" to 112f,
                        "OAI" to 154f,
                        "CAI" to 196f,
                        "HI" to 238f,
                        "P.Med" to 278f,
                        "P.95" to 326f,
                        "Leak95" to 374f,
                        "Source/Status" to 424f
                    )

                    c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 20f, headerBgPaint)
                    c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 20f, borderPaint)
                    cols.forEach { (label, xOff) ->
                        c.drawText(label, MARGIN + xOff + 3f, y + 13.5f, bodyBoldPaint)
                    }
                    y += 20f

                    rows.forEachIndexed { idx, n ->
                        if (idx % 2 == 1) {
                            c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 18f, boxFillPaint)
                        }
                        c.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + 18f, borderPaint)
                        val srcShort = n.sourceTypes.joinToString("+") {
                            when (it) {
                                DataSourceType.BLE_DEVICE -> "BLE"
                                DataSourceType.SD_CARD -> "SD"
                                DataSourceType.DEVICE_SCREEN_MANUAL -> "MAN"
                                else -> it.name.take(3)
                            }
                        }
                        val statusTag = if (n.qualityStatus == DataQualityStatus.DATA_INCONSISTENT) "$srcShort!" else srcShort
                        val vals = listOf(
                            n.therapyDate,
                            n.usageHours?.let(::formatHoursMin) ?: "Unavail",
                            n.ahi?.let { fmt("%.1f", it) } ?: "Unavail",
                            n.oai?.let { fmt("%.1f", it) } ?: "Unavail",
                            n.cai?.let { fmt("%.1f", it) } ?: "Unavail",
                            n.hi?.let { fmt("%.1f", it) } ?: "Unavail",
                            n.pressureMedian?.let { fmt("%.1f", it) } ?: "Unavail",
                            n.pressure95?.let { fmt("%.1f", it) } ?: "Unavail",
                            n.leak95?.let { fmt("%.1f", it) } ?: "Unavail",
                            statusTag
                        )
                        logLine("ROW ${n.therapyDate}: ${vals.joinToString(" | ")}")
                        vals.forEachIndexed { i, text ->
                            c.drawText(text, MARGIN + cols[i].second + 3f, y + 12.5f, monoPaint)
                        }
                        y += 18f
                    }

                    drawFooter(c, pageNum, totalPages, payload.appVersionLabel, payload.informationalOnlyMode)
                    doc.finishPage(page)
                }
            }

            FileOutputStream(outFile).use { doc.writeTo(it) }
            logLine("FOOTER: ${ClinicalMessages.REPORT_FOOTER}")

            return PdfGenerationResult.Success(
                file = outFile,
                headerTitle = reportHeaderTitle,
                dateRangeLabel = dateRangeLabel,
                includedRealNightCount = realNights.size,
                plainTextAuditMirror = auditLog.toString()
            )
        } finally {
            doc.close()
        }
    }

    private fun drawHeader(
        canvas: Canvas,
        yStart: Float,
        title: String,
        dateRangeLabel: String,
        sourcesUsed: String,
        payload: ClinicalReportPayload,
        signed: ClinicianSignatureRecord?,
        audit: (String) -> Unit
    ): Float {
        var y = yStart
        val boxH = 88f
        canvas.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + boxH, headerBgPaint)
        canvas.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + boxH, borderPaint)

        canvas.drawText(title, MARGIN + 10f, y + 18f, titlePaint)
        val genLine = "Generated: ${formatTimestampIso(payload.generatedAtEpochMs)}   |   App Version: ${payload.appVersionLabel}"
        canvas.drawText(genLine, MARGIN + 10f, y + 31f, smallMutedPaint)

        val patientStr = if (payload.patient.includeProfileInReports) {
            payload.patient.fullName.ifBlank { ClinicalMessages.UNAVAILABLE }
        } else {
            "Withheld by user preference"
        }
        val deviceModel = payload.device?.model ?: payload.patient.deviceModel.ifBlank { ClinicalMessages.UNAVAILABLE }
        val serial = payload.device?.serialNumber?.takeIf { it.isNotBlank() } ?: ClinicalMessages.UNAVAILABLE
        val row1 = "Patient: $patientStr   |   Device: $deviceModel   |   Serial: $serial"
        canvas.drawText(row1, MARGIN + 10f, y + 45f, bodyBoldPaint)

        val snap = payload.latestSettingsSnapshot
        val settingsAsOf = snap?.capturedAtEpochMs?.let(::formatTimestampIso) ?: ClinicalMessages.UNAVAILABLE
        val settingsRange = when {
            snap?.minPressureCmH2O != null && snap.maxPressureCmH2O != null ->
                fmt("%s %.1f–%.1f cmH₂O", snap.mode?.displayName ?: "APAP", snap.minPressureCmH2O, snap.maxPressureCmH2O)
            snap?.fixedPressureCmH2O != null ->
                fmt("CPAP %.1f cmH₂O", snap.fixedPressureCmH2O)
            else -> ClinicalMessages.UNAVAILABLE
        }
        val row2 = "Real Data Period: $dateRangeLabel   |   Sources: $sourcesUsed"
        val row3 = "Current Settings: $settingsRange (as of $settingsAsOf)"
        canvas.drawText(row2, MARGIN + 10f, y + 59f, bodyPaint)
        canvas.drawText(row3, MARGIN + 10f, y + 72f, bodyPaint)
        if (signed != null) {
            canvas.drawText("Signed by: ${signed.clinicianName} (${signed.signatureHashSha256.take(12)}…)", MARGIN + 10f, y + 83f, smallMutedPaint)
        }

        audit(genLine)
        audit(row1)
        audit(row2)
        audit(row3)
        y += boxH + 12f
        return y
    }

    private fun drawSectionHeading(canvas: Canvas, y: Float, text: String): Float {
        canvas.drawText(text, MARGIN, y + 11f, sectionPaint)
        canvas.drawLine(MARGIN, y + 15f, MARGIN + CONTENT_WIDTH, y + 15f, borderPaint)
        return y + 21f
    }

    private fun drawInfoBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        title: String,
        lines: List<String>
    ) {
        canvas.drawRect(left, top, left + width, top + height, boxFillPaint)
        canvas.drawRect(left, top, left + width, top + height, borderPaint)
        canvas.drawRect(left, top, left + width, top + 18f, headerBgPaint)
        canvas.drawLine(left, top + 18f, left + width, top + 18f, borderPaint)
        canvas.drawText(title, left + 7f, top + 12.5f, bodyBoldPaint)

        var lineY = top + 31f
        for (line in lines) {
            if (lineY > top + height - 5f) break
            canvas.drawText(line, left + 7f, lineY, bodyPaint)
            lineY += 14.5f
        }
    }

    private fun drawWrappedParagraphBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        paragraphs: List<String>
    ): Float {
        val wrappedLines = mutableListOf<String>()
        val maxTextW = width - 16f
        for (p in paragraphs) {
            wrappedLines.addAll(wrapText(p, bodyPaint, maxTextW))
        }
        val boxHeight = (wrappedLines.size * 12.4f + 14f).coerceAtLeast(28f)
        canvas.drawRect(left, top, left + width, top + boxHeight, boxFillPaint)
        canvas.drawRect(left, top, left + width, top + boxHeight, borderPaint)

        var y = top + 14f
        for (line in wrappedLines) {
            canvas.drawText(line, left + 8f, y, bodyPaint)
            y += 12.4f
        }
        return top + boxHeight
    }

    /**
     * Plots actual calendar dates from earliest to latest real session.
     * Null entries (missing dates) break the line path so missing dates are visually shown as gaps, NEVER zero!
     * Real settings changes are rendered as vertical dashed markers ONLY when present in [settingChangeDates].
     */
    private fun drawGapAwareTrendChart(
        canvas: Canvas,
        rect: RectF,
        title: String,
        dateAxis: List<String>,
        primarySeries: List<Double?>,
        primaryLabel: String,
        secondarySeries: List<Double?>?,
        secondaryLabel: String?,
        tertiarySeries: List<Double?>?,
        tertiaryLabel: String?,
        settingChangeDates: Set<String>,
        thresholdLine: Double?
    ) {
        canvas.drawRect(rect, boxFillPaint)
        canvas.drawRect(rect, borderPaint)
        canvas.drawText(title, rect.left + 8f, rect.top + 14f, bodyBoldPaint)

        val allNonNull = buildList {
            addAll(primarySeries.filterNotNull())
            secondarySeries?.let { addAll(it.filterNotNull()) }
            tertiarySeries?.let { addAll(it.filterNotNull()) }
            thresholdLine?.let { add(it) }
        }
        if (allNonNull.isEmpty() || dateAxis.isEmpty()) {
            canvas.drawText(ClinicalMessages.UNAVAILABLE, rect.left + 12f, rect.centerY(), smallMutedPaint)
            return
        }

        val plotLeft = rect.left + 30f
        val plotRight = rect.right - 10f
        val plotTop = rect.top + 24f
        val plotBottom = rect.bottom - 20f
        val plotW = plotRight - plotLeft
        val plotH = plotBottom - plotTop
        val maxVal = (allNonNull.max() * 1.15).coerceAtLeast(1.0)

        canvas.drawLine(plotLeft, plotTop, plotLeft, plotBottom, borderPaint)
        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, borderPaint)
        canvas.drawText(fmt("%.0f", maxVal), rect.left + 4f, plotTop + 6f, smallMutedPaint)
        canvas.drawText("0", rect.left + 14f, plotBottom, smallMutedPaint)

        fun xForIndex(idx: Int): Float = if (dateAxis.size == 1) {
            plotLeft + plotW / 2f
        } else {
            plotLeft + (idx.toFloat() / (dateAxis.size - 1).toFloat()) * plotW
        }

        // Real settings change vertical markers
        if (settingChangeDates.isNotEmpty()) {
            val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 100, 160)
                style = Paint.Style.STROKE
                strokeWidth = 0.9f
                pathEffect = DashPathEffect(floatArrayOf(2f, 2f), 0f)
            }
            dateAxis.forEachIndexed { idx, d ->
                if (d in settingChangeDates) {
                    val x = xForIndex(idx)
                    canvas.drawLine(x, plotTop, x, plotBottom, markerPaint)
                }
            }
        }

        if (thresholdLine != null && thresholdLine <= maxVal) {
            val ty = plotBottom - (thresholdLine / maxVal).toFloat() * plotH
            val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(120, 120, 120)
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
                pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
            }
            canvas.drawLine(plotLeft, ty, plotRight, ty, dashPaint)
        }

        fun drawNullableSeries(values: List<Double?>, color: Int, strokeW: Float, dashed: Boolean) {
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = strokeW
                if (dashed) pathEffect = DashPathEffect(floatArrayOf(5f, 3f), 0f)
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            val path = Path()
            var penDown = false
            values.forEachIndexed { idx, v ->
                if (v == null) {
                    penDown = false // Gap — NEVER draw zero!
                } else {
                    val x = xForIndex(idx)
                    val y = plotBottom - (v.coerceIn(0.0, maxVal) / maxVal).toFloat() * plotH
                    if (!penDown) {
                        path.moveTo(x, y)
                        penDown = true
                    } else {
                        path.lineTo(x, y)
                    }
                    canvas.drawCircle(x, y, 1.8f, dotPaint)
                }
            }
            canvas.drawPath(path, linePaint)
        }

        drawNullableSeries(primarySeries, Color.rgb(15, 41, 54), 1.7f, false)
        secondarySeries?.let { drawNullableSeries(it, Color.rgb(80, 105, 120), 1.1f, true) }
        tertiarySeries?.let { drawNullableSeries(it, Color.rgb(150, 60, 60), 1.1f, false) }

        canvas.drawText(dateAxis.first().takeLast(5), plotLeft, rect.bottom - 6f, smallMutedPaint)
        canvas.drawText(dateAxis.last().takeLast(5), plotRight - 28f, rect.bottom - 6f, smallMutedPaint)

        val legend = buildString {
            append(primaryLabel)
            if (secondaryLabel != null) append(" --$secondaryLabel")
            if (tertiaryLabel != null) append(" •$tertiaryLabel")
        }
        canvas.drawText(legend, rect.right - 102f, rect.top + 14f, smallMutedPaint)
    }

    private fun drawFooter(
        canvas: Canvas,
        pageNumber: Int,
        totalPages: Int,
        appVersionLabel: String,
        informationalOnlyMode: Boolean = BuildConfig.IS_PLAY_STORE_EDITION
    ) {
        val footerTop = A4_HEIGHT - 44f
        canvas.drawLine(MARGIN, footerTop, MARGIN + CONTENT_WIDTH, footerTop, borderPaint)

        val footerText = if (informationalOnlyMode) {
            "PAP Sleep Log — Read-only informational summary. Not a medical device; does not diagnose, treat, cure, or prevent any medical condition. Consult a qualified healthcare professional."
        } else {
            ClinicalMessages.REPORT_FOOTER
        }
        val lines = wrapText(footerText, smallMutedPaint, CONTENT_WIDTH)
        var y = footerTop + 10f
        for (line in lines.take(2)) {
            canvas.drawText(line, MARGIN, y, smallMutedPaint)
            y += 9.5f
        }
        val footerBrand = if (informationalOnlyMode) {
            "PAP Sleep Log $appVersionLabel  [LOCAL READ-ONLY LOG]"
        } else {
            "AirSense 11 Companion $appVersionLabel  [LOCAL REAL-DATA REPORT]"
        }
        canvas.drawText(footerBrand, MARGIN, A4_HEIGHT - 10f, smallMutedPaint)
        canvas.drawText("Page $pageNumber of $totalPages", MARGIN + CONTENT_WIDTH - 55f, A4_HEIGHT - 10f, smallMutedPaint)
    }

    private fun collectMissingFieldsSummary(nights: List<NightSummary>): List<String> {
        if (nights.isEmpty()) return listOf("All metrics unavailable")
        val missing = mutableListOf<String>()
        if (nights.all { it.ahi == null }) missing.add("AHI")
        if (nights.all { it.oai == null }) missing.add("OAI")
        if (nights.all { it.cai == null }) missing.add("CAI")
        if (nights.all { it.hi == null }) missing.add("HI")
        if (nights.all { it.pressureMedian == null && it.pressure95 == null }) missing.add("Detailed Pressure Stats")
        if (nights.all { it.leakMedian == null && it.leak95 == null }) missing.add("Leak Stats")
        if (nights.all { it.respiratoryRateMedian == null && it.tidalVolumeMedianMl == null && it.minuteVentilationMedianLpm == null }) {
            missing.add("Ventilation (RR/TV/MV)")
        }
        return missing
    }

    private fun buildRealCalendarDateAxis(startIso: String, endIso: String): List<String> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val start = runCatching { fmt.parse(startIso) }.getOrNull() ?: return listOf(startIso)
        val end = runCatching { fmt.parse(endIso) }.getOrNull() ?: return listOf(startIso)
        if (end.before(start)) return listOf(startIso)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = start }
        val dates = mutableListOf<String>()
        var guard = 0
        while (!cal.time.after(end) && guard < 366) {
            dates.add(fmt.format(cal.time))
            cal.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return dates
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    private fun formatHoursMin(hours: Double): String {
        val totalMin = (hours * 60.0).toInt().coerceAtLeast(0)
        return "${totalMin / 60}h ${totalMin % 60}m"
    }

    private fun fmtOrUnavailable(value: Double?, pattern: String): String =
        value?.let { fmt(pattern, it) } ?: ClinicalMessages.UNAVAILABLE

    private fun formatTimestampIso(epochMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US).format(Date(epochMs))

    private fun dateStamp(epochMs: Long): String =
        SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(epochMs))

    private fun fmt(pattern: String, vararg args: Any): String = String.format(Locale.US, pattern, *args)

    companion object {
        const val A4_WIDTH = 595
        const val A4_HEIGHT = 842
        private const val MARGIN = 36f
        private const val CONTENT_WIDTH = A4_WIDTH - 2 * MARGIN
    }
}
