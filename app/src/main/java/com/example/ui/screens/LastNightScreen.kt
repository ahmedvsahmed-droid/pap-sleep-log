package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ClinicalMessages
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.domain.model.NightSummary
import com.example.ui.AirSenseUiState
import com.example.ui.AppDestination
import com.example.ui.MyAirScoreBreakdown
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.HealthSapphire
import com.example.ui.theme.HealthViolet
import com.example.ui.theme.PulseCoral
import com.example.ui.theme.StatusWarningAmber
import java.util.Locale
import kotlin.math.roundToInt

/**
 * PAP Sleep Log — Clean Read-Only Today Dashboard.
 * Displays factual nightly sleep log summaries imported from SD-card EDF+/CSV files.
 * Never fabricates missing values ("Unavailable" when null) and never provides therapy prescriptions.
 */
@Composable
fun LastNightScreen(
    uiState: AirSenseUiState,
    onNavigate: (AppDestination) -> Unit,
    onImportSdCardClick: () -> Unit,
    onSaveCheckIn: (
        therapyDate: String,
        sleepQuality: Int?,
        morningRefreshment: Int?,
        daytimeSleepiness: Int?,
        brainFog: Int?,
        morningHeadache: Boolean?,
        nocturnalChoking: Boolean?,
        dryMouth: Boolean?,
        nasalCongestion: Boolean?,
        maskDiscomfort: Boolean?,
        awakenings: Int?,
        notes: String?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val latest = uiState.latestNight
    val score = uiState.latestMyAirScore
    val leakReferenceLimit = uiState.patientProfile.effectiveAdvisoryLeakThresholdLpm
    var showCheckInDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("today_dashboard_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (latest != null) {
            // 1. Nightly Sleep Score Ring Hero Card
            item {
                SleepScoreHeroCard(
                    night = latest,
                    score = score,
                    onOpenHistory = { onNavigate(AppDestination.HISTORY) }
                )
            }

            // 2. 4 Clean Metric Tiles (2x2 Grid — Unavailable when null)
            item {
                EssentialVitalsGrid(
                    night = latest,
                    advisoryLeakLimitLpm = leakReferenceLimit
                )
            }

            // 3. Optional Morning Check-In Trigger
            item {
                val existingCheckIn = uiState.checkIns.firstOrNull { it.therapyDate == latest.therapyDate }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCheckInDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(HealthViolet.copy(alpha = 0.14f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = HealthViolet,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Morning Check-In",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (existingCheckIn != null) {
                                    "Logged • Quality ${existingCheckIn.sleepQuality0To10 ?: "—"}/10 • Refreshment ${existingCheckIn.morningRefreshment0To10 ?: "—"}/10"
                                } else {
                                    "How rested did you feel this morning? Tap to log"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. Compact Non-Medical-Device Informational Footer
            item {
                Text(
                    text = "PAP Sleep Log • Read-only informational sleep log viewer • Not a medical device.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        } else {
            item {
                EmptySleepStateCard(onImportSdCard = onImportSdCardClick)
            }
        }
    }

    if (showCheckInDialog && latest != null) {
        MorningCheckInDialog(
            therapyDate = latest.therapyDate,
            onDismiss = { showCheckInDialog = false },
            onSave = { sq, mr, ds, bf, head, choke, dry, nasal, mask, notes ->
                showCheckInDialog = false
                onSaveCheckIn(
                    latest.therapyDate, sq, mr, ds, bf, head, choke, dry, nasal, mask, null, notes
                )
            }
        )
    }
}

@Composable
private fun SleepScoreHeroCard(
    night: NightSummary,
    score: MyAirScoreBreakdown?,
    onOpenHistory: () -> Unit
) {
    val pct = score?.let { (it.totalScore.toFloat() / it.maxPossibleScore.toFloat()).coerceIn(0f, 1f) } ?: 0f
    val scoreColor = when {
        night.qualityStatus == DataQualityStatus.DATA_INCONSISTENT -> StatusWarningAmber
        score == null -> HealthSapphire
        pct >= 0.85f -> HealthEmerald
        pct >= 0.70f -> HealthSapphire
        pct >= 0.50f -> StatusWarningAmber
        else -> PulseCoral
    }
    val animatedSweep by animateFloatAsState(
        targetValue = pct * 360f,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "sleep_score_sweep"
    )
    val sourceLabel = night.sourceTypes.joinToString(" + ") {
        when (it) {
            DataSourceType.SD_CARD -> "SD Card"
            DataSourceType.DEVICE_SCREEN_MANUAL -> "Device Screen"
            else -> it.displayName
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenHistory)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Last Night's Score",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${night.therapyDate} • $sourceLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = scoreColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = when {
                            night.qualityStatus == DataQualityStatus.DATA_INCONSISTENT -> "Data Mismatch"
                            score != null -> score.summaryLabel
                            else -> "Partial Data"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scoreColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(116.dp)
                ) {
                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeW = 11.dp.toPx()
                        val arcSize = Size(size.width - strokeW, size.height - strokeW)
                        val topLeft = Offset(strokeW / 2f, strokeW / 2f)
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                        if (score != null) {
                            drawArc(
                                color = scoreColor,
                                startAngle = -90f,
                                sweepAngle = animatedSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = score?.totalScore?.toString() ?: "—",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = score?.let { "/ ${it.maxPossibleScore}" } ?: ClinicalMessages.UNAVAILABLE,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ScoreFactorRow("Usage", score?.usagePoints, 70, HealthEmerald)
                    ScoreFactorRow("Mask Seal", score?.maskSealPoints, 20, HealthSapphire)
                    ScoreFactorRow("Events", score?.eventsPoints, 5, HealthViolet)
                    ScoreFactorRow("Mask On/Off", score?.maskOnOffPoints, 5, StatusWarningAmber)
                }
            }
        }
    }
}

@Composable
private fun ScoreFactorRow(
    label: String,
    points: Int?,
    maxPoints: Int,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = points?.let { "$it/$maxPoints" } ?: ClinicalMessages.UNAVAILABLE,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (points != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { if (points != null) (points.toFloat() / maxPoints.toFloat()).coerceIn(0f, 1f) else 0f },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
        )
    }
}

@Composable
private fun EssentialVitalsGrid(
    night: NightSummary,
    advisoryLeakLimitLpm: Double
) {
    val usageHours = night.usageHours
    val ahi = night.ahi
    val leak95 = night.leak95
    val leakThreshold = night.deviceLargeLeakThresholdLpm ?: advisoryLeakLimitLpm

    val ahiColor = when {
        ahi == null -> MaterialTheme.colorScheme.onSurfaceVariant
        ahi < 5.0 -> HealthEmerald
        ahi < 15.0 -> StatusWarningAmber
        else -> PulseCoral
    }
    val leakColor = when {
        night.deviceLargeLeakFlag == true -> PulseCoral
        leak95 == null -> MaterialTheme.colorScheme.onSurfaceVariant
        leak95 <= leakThreshold -> HealthEmerald
        leak95 <= leakThreshold * 1.45 -> StatusWarningAmber
        else -> PulseCoral
    }

    val pressurePair = when {
        night.pressure95 != null -> String.format(Locale.US, "%.1f", night.pressure95) to "95th percentile"
        night.pressureMedian != null -> String.format(Locale.US, "%.1f", night.pressureMedian) to "Median pressure"
        night.singleDevicePressure != null -> String.format(Locale.US, "%.1f", night.singleDevicePressure) to "Device value"
        else -> ClinicalMessages.UNAVAILABLE to "Not measured"
    }
    val pressureValue = pressurePair.first
    val pressureSubtitle = pressurePair.second

    val leakSubtitle = when {
        night.deviceLargeLeakFlag == true -> "Device large-leak flag"
        leak95 == null -> "Not measured"
        night.deviceLargeLeakThresholdLpm != null -> {
            if (leak95 <= night.deviceLargeLeakThresholdLpm) "Within device limit" else "Above device limit"
        }
        else -> if (leak95 <= advisoryLeakLimitLpm) {
            "Low (ref ≤${advisoryLeakLimitLpm.toInt()})"
        } else {
            "Elevated (ref ≤${advisoryLeakLimitLpm.toInt()})"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SamsungMetricTile(
                icon = Icons.Rounded.Bedtime,
                iconTint = HealthViolet,
                label = "Usage",
                value = usageHours?.let { String.format(Locale.US, "%.1f", it) } ?: ClinicalMessages.UNAVAILABLE,
                unit = if (usageHours != null) "hrs" else "",
                subtitle = when {
                    usageHours == null -> "Not measured"
                    usageHours >= 7.0 -> "Goal reached"
                    else -> "Goal: 7.0 hrs"
                },
                modifier = Modifier.weight(1f)
            )
            SamsungMetricTile(
                icon = Icons.Rounded.Air,
                iconTint = ahiColor,
                label = "Events / hr",
                value = ahi?.let { String.format(Locale.US, "%.1f", it) } ?: ClinicalMessages.UNAVAILABLE,
                unit = if (ahi != null) "AHI" else "",
                subtitle = when {
                    ahi == null -> "Not measured"
                    ahi < 5.0 -> "Normal (<5)"
                    else -> "Elevated"
                },
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SamsungMetricTile(
                icon = Icons.Rounded.WaterDrop,
                iconTint = leakColor,
                label = "Mask Seal",
                value = leak95?.let { String.format(Locale.US, "%.0f", it) } ?: ClinicalMessages.UNAVAILABLE,
                unit = if (leak95 != null) "L/min" else "",
                subtitle = leakSubtitle,
                modifier = Modifier.weight(1f)
            )
            SamsungMetricTile(
                icon = Icons.Rounded.Speed,
                iconTint = HealthSapphire,
                label = "Pressure",
                value = pressureValue,
                unit = if (pressureValue != ClinicalMessages.UNAVAILABLE) "cmH₂O" else "",
                subtitle = pressureSubtitle,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SamsungMetricTile(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    unit: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val isUnavailable = value == ClinicalMessages.UNAVAILABLE
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(iconTint.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = value,
                    style = if (isUnavailable) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isUnavailable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                if (unit.isNotEmpty()) {
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = iconTint,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun EmptySleepStateCard(
    onImportSdCard: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = "Your Sleep Log Awaits",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Import EDF, EDF+, or CSV files from your PAP SD card to view factual nightly sleep metrics and charts. Not a medical device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onImportSdCard,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import SD-Card Data (EDF+/CSV)")
            }
        }
    }
}

@Composable
private fun MorningCheckInDialog(
    therapyDate: String,
    onDismiss: () -> Unit,
    onSave: (
        sleepQuality: Int?,
        morningRefreshment: Int?,
        daytimeSleepiness: Int?,
        brainFog: Int?,
        morningHeadache: Boolean?,
        nocturnalChoking: Boolean?,
        dryMouth: Boolean?,
        nasalCongestion: Boolean?,
        maskDiscomfort: Boolean?,
        notes: String?
    ) -> Unit
) {
    var sleepQuality by remember { mutableFloatStateOf(7f) }
    var morningRefresh by remember { mutableFloatStateOf(7f) }
    var daytimeSleepiness by remember { mutableFloatStateOf(3f) }
    var dryMouth by remember { mutableStateOf(false) }
    var maskDiscomfort by remember { mutableStateOf(false) }
    var morningHeadache by remember { mutableStateOf(false) }
    var nasalCongestion by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Morning Check-In ($therapyDate)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Sleep Quality: ${sleepQuality.roundToInt()}/10", style = MaterialTheme.typography.labelLarge)
                Slider(value = sleepQuality, onValueChange = { sleepQuality = it }, valueRange = 0f..10f, steps = 9)

                Text("Morning Refreshment: ${morningRefresh.roundToInt()}/10", style = MaterialTheme.typography.labelLarge)
                Slider(value = morningRefresh, onValueChange = { morningRefresh = it }, valueRange = 0f..10f, steps = 9)

                Text("Daytime Sleepiness: ${daytimeSleepiness.roundToInt()}/10", style = MaterialTheme.typography.labelLarge)
                Slider(value = daytimeSleepiness, onValueChange = { daytimeSleepiness = it }, valueRange = 0f..10f, steps = 9)

                Text("Symptoms", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = dryMouth, onClick = { dryMouth = !dryMouth }, label = { Text("Dry Mouth") })
                    FilterChip(selected = maskDiscomfort, onClick = { maskDiscomfort = !maskDiscomfort }, label = { Text("Mask Fit") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = morningHeadache, onClick = { morningHeadache = !morningHeadache }, label = { Text("Headache") })
                    FilterChip(selected = nasalCongestion, onClick = { nasalCongestion = !nasalCongestion }, label = { Text("Congestion") })
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        sleepQuality.roundToInt(),
                        morningRefresh.roundToInt(),
                        daytimeSleepiness.roundToInt(),
                        null,
                        morningHeadache,
                        null,
                        dryMouth,
                        nasalCongestion,
                        maskDiscomfort,
                        notes.trim().ifBlank { null }
                    )
                },
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
