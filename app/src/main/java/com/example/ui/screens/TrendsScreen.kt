package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.analytics.TherapyMetricsCalculator
import com.example.domain.model.ClinicalMessages
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DetailedRespiratoryEvent
import com.example.domain.model.NightSummary
import com.example.domain.model.RespiratorySample
import com.example.domain.model.SourceReconciliationRecord
import com.example.BuildConfig
import com.example.ui.AirSenseUiState
import com.example.ui.MyAirScoreBreakdown
import com.example.ui.TrendRange
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.HealthSapphire
import com.example.ui.theme.HealthViolet
import com.example.ui.theme.PulseCoral
import com.example.ui.theme.StatusWarningAmber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Simplified History & Trends screen inspired by Samsung Health & ResMed myAir History tab.
 * Features gap-aware calendar trend charts (missing dates shown as gaps, never zero),
 * provenance-safe real-night medians, tappable nightly history, and 1-tap PDF export.
 */
@Composable
fun TrendsScreen(
    uiState: AirSenseUiState,
    onSelectRange: (TrendRange) -> Unit,
    onSelectNight: (String) -> Unit,
    onImportSdCardClick: () -> Unit,
    onGenerateSummaryPdf: () -> Unit,
    onSharePdf: (File, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val nights = uiState.filteredNights
    val selectedNight = uiState.selectedNightForEvents
    val advisoryLeakLimit = uiState.patientProfile.effectiveAdvisoryLeakThresholdLpm

    val calendarAxis: List<String> = remember(nights) {
        if (nights.isEmpty()) emptyList()
        else buildCalendarDateRange(nights.first().therapyDate, nights.last().therapyDate)
    }
    val nightsByDate = remember(nights) { nights.associateBy { it.therapyDate } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("history_trends_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Range Selector + One-Tap PDF Report & SD Import
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TrendRange.entries.forEach { range ->
                        FilterChip(
                            selected = uiState.selectedTrendRange == range,
                            onClick = { onSelectRange(range) },
                            label = { Text(range.label) },
                            shape = RoundedCornerShape(999.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (nights.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onGenerateSummaryPdf,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            Icon(
                                imageVector = if (uiState.canExportClinicalPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    BuildConfig.IS_PLAY_STORE_EDITION -> "Export Sleep Log PDF"
                                    uiState.canExportClinicalPdf -> "Create Sleep Report"
                                    else -> "Verify ${uiState.verifiedNightCount}/${uiState.requiredVerifiedNights} to Export"
                                }
                            )
                        }
                        uiState.lastGeneratedSummaryPdf?.takeIf { it.exists() }?.let { pdf ->
                            OutlinedButton(
                                onClick = { onSharePdf(pdf, "${BuildConfig.APP_SHORT_NAME} Sleep Report") },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share PDF", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onImportSdCardClick,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = "Import SD Card", modifier = Modifier.size(18.dp))
                        if (nights.isEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Text("Import SD-Card Data")
                        }
                    }
                }
            }
        }

        if (nights.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.extraLarge,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No History Yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (BuildConfig.ENABLE_BLE_SYNC) {
                                "Real synced sessions from your AirSense 11 or imported SD-card EDF+/CSV files appear here automatically."
                            } else {
                                "Imported SD-card EDF+/CSV sleep logs appear here automatically with nightly charts and trends."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            // Period Medians Strip (from valid real nights only — Unavailable when null)
            item {
                val validNights = nights.filter { it.qualityStatus != DataQualityStatus.DATA_INCONSISTENT }
                val medUsage = TherapyMetricsCalculator.medianOrNull(validNights.mapNotNull { it.usageHours })
                val medAhi = TherapyMetricsCalculator.medianOrNull(validNights.mapNotNull { it.ahi })
                val medLeak = TherapyMetricsCalculator.medianOrNull(validNights.mapNotNull { it.leak95 })

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.extraLarge,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp, horizontal = 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        SummaryStatColumn(
                            label = "Med Usage",
                            value = medUsage?.let { String.format(Locale.US, "%.1f h", it) } ?: ClinicalMessages.UNAVAILABLE,
                            accent = HealthViolet
                        )
                        SummaryStatColumn(
                            label = "Med AHI",
                            value = medAhi?.let { String.format(Locale.US, "%.1f", it) } ?: ClinicalMessages.UNAVAILABLE,
                            accent = when {
                                medAhi == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                medAhi < 5.0 -> HealthEmerald
                                else -> StatusWarningAmber
                            }
                        )
                        SummaryStatColumn(
                            label = "Med Leak",
                            value = medLeak?.let { String.format(Locale.US, "%.0f L/m", it) } ?: ClinicalMessages.UNAVAILABLE,
                            accent = when {
                                medLeak == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                medLeak <= advisoryLeakLimit -> HealthSapphire
                                else -> PulseCoral
                            }
                        )
                    }
                }
            }

            // Usage Hours Gap-Aware Bar Chart (Samsung Health Style)
            item {
                CleanBarTrendCard(
                    title = "Usage Hours",
                    subtitle = "${nights.size} real nights • Goal 7h",
                    values = calendarAxis.map { date -> nightsByDate[date]?.usageHours?.toFloat() },
                    barColor = HealthViolet,
                    goalLine = 7f,
                    maxVal = 10f
                )
            }

            // AHI Gap-Aware Line Trend Card (Nixtio Clean Curve — gaps on missing dates)
            item {
                CleanLineTrendCard(
                    title = "Events per Hour (AHI)",
                    subtitle = "Target < 5.0 /hr",
                    values = calendarAxis.map { date -> nightsByDate[date]?.ahi?.toFloat() },
                    lineColor = PulseCoral,
                    thresholdLine = 5f
                )
            }

            // Selected Night Detail Card (Real Waveform + Real Events or Honest Unavailable Notice)
            if (selectedNight != null) {
                item {
                    SelectedNightDetailCard(
                        night = selectedNight,
                        samples = uiState.selectedNightSamples,
                        events = uiState.selectedNightEvents
                    )
                }
            }

            // BLE vs SD-Card Source Reconciliation (shown only when both sources exist)
            if (uiState.reconciliations.isNotEmpty()) {
                item {
                    SourceReconciliationCard(reconciliations = uiState.reconciliations)
                }
            }

            // Nightly Log Header
            item {
                Text(
                    text = "Nightly Sessions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(nights.reversed(), key = { it.primarySessionId }) { night ->
                val isSelected = selectedNight?.primarySessionId == night.primarySessionId
                val score = MyAirScoreBreakdown.compute(night, advisoryLeakLimit)
                val isInconsistent = night.qualityStatus == DataQualityStatus.DATA_INCONSISTENT
                val badgeColor = when {
                    isInconsistent -> StatusWarningAmber
                    score == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    score.totalScore >= 80 -> HealthEmerald
                    else -> StatusWarningAmber
                }

                val usageTxt = night.usageHours?.let { String.format(Locale.US, "%.1f hrs", it) } ?: "Usage Unavail"
                val ahiTxt = night.ahi?.let { String.format(Locale.US, "AHI %.1f", it) } ?: "AHI Unavail"
                val leakTxt = night.leak95?.let { String.format(Locale.US, "Leak %.0f L/m", it) } ?: "Leak Unavail"

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectNight(night.primarySessionId) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = night.therapyDate,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (isInconsistent) {
                                    Text(
                                        text = "Mismatch",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusWarningAmber,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = "$usageTxt • $ahiTxt • $leakTxt",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(badgeColor.copy(alpha = 0.14f))
                        ) {
                            Text(
                                text = score?.totalScore?.toString() ?: "—",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryStatColumn(label: String, value: String, accent: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = value,
            style = if (value == ClinicalMessages.UNAVAILABLE) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CleanBarTrendCard(
    title: String,
    subtitle: String,
    values: List<Float?>,
    barColor: Color,
    goalLine: Float,
    maxVal: Float
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val nonNull = values.filterNotNull()
            if (nonNull.isEmpty()) {
                Text(
                    text = ClinicalMessages.UNAVAILABLE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val refColor = MaterialTheme.colorScheme.outline
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                ) {
                    val ceiling = maxOf(maxVal, (nonNull.maxOrNull() ?: maxVal) * 1.15f)
                    val goalY = size.height * (1f - (goalLine / ceiling).coerceIn(0f, 1f))
                    drawLine(
                        color = refColor,
                        start = Offset(0f, goalY),
                        end = Offset(size.width, goalY),
                        strokeWidth = 1.dp.toPx()
                    )
                    val slotW = size.width / values.size.coerceAtLeast(1)
                    val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 24.dp.toPx())
                    values.forEachIndexed { i, v ->
                        if (v == null) return@forEachIndexed // Missing date = gap, NEVER zero
                        val ratio = (v / ceiling).coerceIn(0.05f, 1f)
                        val barH = size.height * ratio
                        val x = i * slotW + (slotW - barW) / 2f
                        drawRoundRect(
                            color = barColor.copy(alpha = if (v >= goalLine) 0.92f else 0.50f),
                            topLeft = Offset(x, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanLineTrendCard(
    title: String,
    subtitle: String,
    values: List<Float?>,
    lineColor: Color,
    thresholdLine: Float
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val nonNull = values.filterNotNull()
            if (nonNull.isEmpty()) {
                Text(
                    text = ClinicalMessages.UNAVAILABLE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val refColor = MaterialTheme.colorScheme.outline
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                ) {
                    val ceiling = maxOf(thresholdLine * 2f, (nonNull.maxOrNull() ?: 10f) * 1.25f)
                    val refY = size.height * (1f - (thresholdLine / ceiling).coerceIn(0f, 1f))
                    drawLine(refColor, Offset(0f, refY), Offset(size.width, refY), strokeWidth = 1.dp.toPx())

                    val stepX = if (values.size <= 1) 0f else size.width / (values.size - 1)
                    var segmentPath: Path? = null

                    // Break line across null gaps so missing calendar days are never drawn as zero
                    values.forEachIndexed { idx, v ->
                        if (v == null) {
                            segmentPath?.let {
                                drawPath(
                                    it,
                                    lineColor,
                                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                            segmentPath = null
                            return@forEachIndexed
                        }
                        val x = if (values.size == 1) size.width / 2f else idx * stepX
                        val y = size.height * (1f - (v / ceiling).coerceIn(0.04f, 0.96f))
                        if (segmentPath == null) {
                            segmentPath = Path().apply { moveTo(x, y) }
                        } else {
                            segmentPath.lineTo(x, y)
                        }
                    }
                    segmentPath?.let {
                        drawPath(
                            it,
                            lineColor,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    values.forEachIndexed { idx, v ->
                        if (v == null) return@forEachIndexed
                        val x = if (values.size == 1) size.width / 2f else idx * stepX
                        val y = size.height * (1f - (v / ceiling).coerceIn(0.04f, 0.96f))
                        drawCircle(lineColor, radius = 3.5.dp.toPx(), center = Offset(x, y))
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedNightDetailCard(
    night: NightSummary,
    samples: List<RespiratorySample>,
    events: List<DetailedRespiratoryEvent>
) {
    val flowPoints = remember(samples) {
        val valid = samples.mapNotNull { it.flowLpm }
        if (valid.size <= 90) valid
        else {
            val step = (valid.size / 90).coerceAtLeast(1)
            valid.filterIndexed { index, _ -> index % step == 0 }
        }
    }
    val pressurePoints = remember(samples) {
        val valid = samples.mapNotNull { it.maskPressureCmH2O }
        if (valid.size <= 90) valid
        else {
            val step = (valid.size / 90).coerceAtLeast(1)
            valid.filterIndexed { index, _ -> index % step == 0 }
        }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Night Details • ${night.therapyDate}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "OAI ${fmt1(night.oai)} • CAI ${fmt1(night.cai)} • HI ${fmt1(night.hi)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (flowPoints.size >= 2) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                ) {
                    val maxFlow = (flowPoints.maxOfOrNull { kotlin.math.abs(it) } ?: 30f).coerceAtLeast(10f)
                    val stepX = size.width / (flowPoints.size - 1)
                    val midY = size.height / 2f
                    val path = Path()
                    flowPoints.forEachIndexed { idx, flow ->
                        val x = idx * stepX
                        val y = midY - (flow / maxFlow).coerceIn(-1f, 1f) * (size.height * 0.42f)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = PulseCoral,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            } else if (pressurePoints.size >= 2) {
                Text(
                    text = "Nightly Pressure (1-min SD-card waveform)",
                    style = MaterialTheme.typography.labelSmall,
                    color = HealthSapphire
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                ) {
                    val minP = (pressurePoints.minOrNull() ?: 4f).coerceAtMost(4f)
                    val maxP = (pressurePoints.maxOrNull() ?: 20f).coerceAtLeast(minP + 4f)
                    val span = (maxP - minP).coerceAtLeast(1f)
                    val stepX = size.width / (pressurePoints.size - 1)
                    val path = Path()
                    pressurePoints.forEachIndexed { idx, p ->
                        val x = idx * stepX
                        val y = size.height * (1f - ((p - minP) / span).coerceIn(0.08f, 0.92f))
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = HealthSapphire,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (night.hasDetailedEventData && events.isNotEmpty()) {
                Text(
                    text = "Detailed Respiratory Events (${events.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                events.take(6).forEach { ev ->
                    Text(
                        text = "${timeFmt.format(Date(ev.startTimestamp))} • ${ev.eventType.displayName} (${String.format(Locale.US, "%.0fs", ev.durationSeconds)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = ClinicalMessages.DETAILED_EVENTS_UNAVAILABLE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SourceReconciliationCard(reconciliations: List<SourceReconciliationRecord>) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, HealthSapphire.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = HealthSapphire)
                Text(
                    text = "BLE vs SD-Card Reconciliation",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            reconciliations.take(4).forEach { rec ->
                Text(
                    text = "${rec.therapyDate}: BLE AHI ${fmt1(rec.bleAhi)} vs SD AHI ${fmt1(rec.sdAhi)}" +
                        if (rec.hasDiscrepancy) " • Discrepancy" else " • Match",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (rec.hasDiscrepancy) StatusWarningAmber else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun fmt1(value: Double?): String =
    value?.let { String.format(Locale.US, "%.1f", it) } ?: ClinicalMessages.UNAVAILABLE

private fun buildCalendarDateRange(startIso: String, endIso: String): List<String> {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val startDate = runCatching { fmt.parse(startIso) }.getOrNull() ?: return listOf(startIso)
    val endDate = runCatching { fmt.parse(endIso) }.getOrNull() ?: return listOf(endIso)
    if (endDate.before(startDate)) return listOf(startIso)
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = startDate }
    val out = mutableListOf<String>()
    var guard = 0
    while (!cal.time.after(endDate) && guard < 366) {
        out.add(fmt.format(cal.time))
        cal.add(Calendar.DAY_OF_YEAR, 1)
        guard++
    }
    return out
}
