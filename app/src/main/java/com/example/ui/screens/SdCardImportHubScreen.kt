package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.AirSenseUiState
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.HealthSapphire
import com.example.ui.theme.HealthViolet

/**
 * Play Store & Open-Source Edition: Read-Only SD Card Import Hub.
 *
 * Replaces Bluetooth device control with a strictly offline, read-only EDF/EDF+/CSV
 * SD-card import workflow matching the Nixtio ECG x Samsung Health design system.
 */
@Composable
fun SdCardImportHubScreen(
    uiState: AirSenseUiState,
    onImportSdCardClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val importedNights = uiState.nights.size
    val latestDate = uiState.latestNight?.therapyDate
    val totalEvents = uiState.allEvents.size

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("sdcard_import_hub_screen"),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Primary SD Card Import Hero Card
        item {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(HealthSapphire.copy(alpha = 0.14f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SdStorage,
                                contentDescription = "SD Card",
                                tint = HealthSapphire,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PAP SD Card Import",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (importedNights > 0) {
                                    "$importedNights night(s) stored • Latest ${latestDate ?: "Unavailable"}"
                                } else {
                                    "Read-only EDF / EDF+ & CSV log viewer"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (importedNights > 0) HealthEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Compact library stats row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ImportStatTile(
                            label = "Stored Nights",
                            value = importedNights.toString(),
                            accent = HealthSapphire,
                            modifier = Modifier.weight(1f)
                        )
                        ImportStatTile(
                            label = "Logged Events",
                            value = totalEvents.toString(),
                            accent = HealthViolet,
                            modifier = Modifier.weight(1f)
                        )
                        ImportStatTile(
                            label = "Mode",
                            value = "Read-Only",
                            accent = HealthEmerald,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = onImportSdCardClick,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("import_sd_primary_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Select EDF / CSV File from SD Card",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // 2. Supported Standard File Formats Card
        item {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = HealthSapphire,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "How to Import Your Sleep Logs",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    ImportStepRow(
                        step = "1",
                        title = "Connect your PAP SD card",
                        detail = "Use a USB-C / OTG SD card reader on your phone, or copy your SD card folder into Downloads."
                    )
                    ImportStepRow(
                        step = "2",
                        title = "Choose EDF, EDF+, or CSV files",
                        detail = "Supports standard nightly summary files (STR.edf), detailed event logs (EVE.edf), high-rate airflow waveforms (BRP.edf / PLD.edf), and CSV exports."
                    )
                    ImportStepRow(
                        step = "3",
                        title = "SHA-256 verified local storage",
                        detail = "Every imported file is hashed and validated locally before displaying charts or exporting personal PDF summaries. Unavailable fields stay marked 'Unavailable'."
                    )
                }
            }
        }

        // 3. Offline Privacy & Independent Notice Card
        item {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NoticeRow(
                        icon = Icons.Rounded.Lock,
                        tint = HealthEmerald,
                        title = "100% Offline & Private",
                        body = "Zero internet permission, zero cloud servers, and zero analytics. Your sleep files never leave your Android device."
                    )
                    NoticeRow(
                        icon = Icons.Rounded.VerifiedUser,
                        tint = HealthSapphire,
                        title = "Independent Read-Only Viewer",
                        body = "PAP Sleep Log is an independent open-source viewer for standard EDF/CSV sleep files. It cannot control or alter any PAP machine and is not affiliated with or endorsed by ResMed or any PAP manufacturer."
                    )
                    NoticeRow(
                        icon = Icons.Rounded.Info,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        title = "Not a Medical Device",
                        body = "Informational use only. Does not diagnose, treat, cure, or prevent any medical condition, and does not provide therapy or pressure prescriptions. Always consult a qualified healthcare professional."
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ImportStepRow(step: String, title: String, detail: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(HealthSapphire.copy(alpha = 0.14f))
        ) {
            Text(
                text = step,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = HealthSapphire
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NoticeRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.12f))
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
