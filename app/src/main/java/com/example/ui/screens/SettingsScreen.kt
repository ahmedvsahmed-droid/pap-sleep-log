package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MedicalInformation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ClinicalBaselineProfile
import com.example.domain.model.ClinicalMessages
import com.example.domain.model.MaskType
import com.example.domain.model.NightSummary
import com.example.domain.model.PatientProfile
import com.example.BuildConfig
import com.example.ui.AirSenseUiState
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.HealthSapphire
import com.example.ui.theme.PulseCoral
import com.example.ui.theme.StatusWarningAmber
import java.io.File
import java.util.Locale

/**
 * Clean Samsung Health / myAir Profile & Preferences screen.
 * Keeps everyday settings effortless in 4 airy rounded cards, while providing clean modal dialogs
 * for Physical AirSense 11 Verification, Pre-Treatment Diagnostic Baseline, SD-Card Import, and Audit Purge.
 */
@Composable
fun SettingsScreen(
    uiState: AirSenseUiState,
    onSaveProfile: (PatientProfile) -> Unit,
    onSaveBaseline: (ClinicalBaselineProfile) -> Unit,
    onSaveDeviceVerification: (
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
        discrepancyNotes: String?
    ) -> Unit,
    onImportSdCardClick: () -> Unit,
    onSetBiometricLock: (Boolean) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onSetAutoRecord: (Boolean) -> Unit,
    onGenerateSummaryPdf: () -> Unit,
    onGenerateCompletePdf: () -> Unit,
    onPrintPdf: (File, String) -> Unit,
    onSharePdf: (File, String) -> Unit,
    onExportPdfSaf: (File) -> Unit,
    onRunContaminationAudit: () -> Unit,
    onExportEncryptedBackup: () -> Unit,
    onWipeAllData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = uiState.patientProfile
    val security = uiState.securitySettings
    val latestSnap = uiState.latestSettingsSnapshot

    var showEditProfile by remember { mutableStateOf(false) }
    var showVerificationDialog by remember { mutableStateOf(false) }
    var showBaselineDialog by remember { mutableStateOf(false) }
    var showDataTools by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }

    val pressureSubtitle = when {
        latestSnap?.minPressureCmH2O != null && latestSnap.maxPressureCmH2O != null ->
            String.format(Locale.US, "%.1f–%.1f cmH₂O", latestSnap.minPressureCmH2O, latestSnap.maxPressureCmH2O)
        latestSnap?.fixedPressureCmH2O != null ->
            String.format(Locale.US, "%.1f cmH₂O", latestSnap.fixedPressureCmH2O)
        else -> if (BuildConfig.ENABLE_BLE_SYNC) "Sync AirSense for pressure" else "Import SD card for pressure"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("profile_settings_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Clean Profile Summary Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = profile.fullName.ifBlank { "Sleep Profile" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${profile.maskType.displayName} • $pressureSubtitle",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { showEditProfile = true },
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("Edit")
                    }
                }
            }
        }

        // 2. Sleep Reports (PDF) with Clean Verification Pill
        item {
            val verifiedColor = if (uiState.canExportClinicalPdf) HealthEmerald else StatusWarningAmber
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = PulseCoral)
                            Text(
                                text = "Sleep Reports",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (!BuildConfig.IS_PLAY_STORE_EDITION) {
                            Surface(
                                onClick = { showVerificationDialog = true },
                                color = verifiedColor.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "${uiState.verifiedNightCount}/${uiState.requiredVerifiedNights} Verified",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = verifiedColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = when {
                            BuildConfig.IS_PLAY_STORE_EDITION ->
                                "Export read-only A4 personal sleep log PDFs locally from your imported SD-card nights. Informational only — not a medical device."
                            uiState.canExportClinicalPdf ->
                                "Generate A4 automated decision-support PDF reports locally for your sleep doctor."
                            else ->
                                "Verify ${uiState.requiredVerifiedNights} real nights against your AirSense 11 screen to unlock PDF export."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = if (uiState.canExportClinicalPdf) onGenerateSummaryPdf else ({ showVerificationDialog = true }),
                            enabled = !uiState.isLoading && (uiState.nights.isNotEmpty() || !uiState.canExportClinicalPdf),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            if (!uiState.canExportClinicalPdf) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Verify Nights")
                            } else {
                                Text("Summary PDF")
                            }
                        }
                        OutlinedButton(
                            onClick = onGenerateCompletePdf,
                            enabled = uiState.canExportClinicalPdf && uiState.nights.isNotEmpty() && !uiState.isLoading,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("Full Report")
                        }
                    }

                    val activePdf = uiState.lastGeneratedCompletePdf?.takeIf { it.exists() }
                        ?: uiState.lastGeneratedSummaryPdf?.takeIf { it.exists() }
                    if (activePdf != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = activePdf.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSharePdf(activePdf, "${BuildConfig.APP_SHORT_NAME} Sleep Report") },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share")
                            }
                            OutlinedButton(
                                onClick = { onPrintPdf(activePdf, "${BuildConfig.APP_SHORT_NAME} Report") },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Print")
                            }
                            OutlinedButton(
                                onClick = { onExportPdfSaf(activePdf) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save")
                            }
                        }
                    }
                }
            }
        }

        // 3. App Preferences (Theme, Auto-Record, Biometric Lock)
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Preferences",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Appearance",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("LIGHT" to "Light", "DARK" to "Dark", "SYSTEM" to "System").forEach { (mode, label) ->
                                FilterChip(
                                    selected = security.darkThemePreference == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = { Text(label) },
                                    shape = RoundedCornerShape(999.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (BuildConfig.ENABLE_BLE_SYNC) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-Record Therapy", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Automatically record when AirSense 11 starts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = security.autoRecordOnTherapyStart,
                                onCheckedChange = onSetAutoRecord
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Lock", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Require biometric or screen lock to open",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = security.biometricLockEnabled,
                            onCheckedChange = onSetBiometricLock
                        )
                    }
                }
            }
        }

        // 4. Clean Collapsible Clinical Data, Verification & Privacy Card (zero synthetic/demo buttons)
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDataTools = !showDataTools },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = HealthSapphire)
                            Text(
                                text = "Clinical Data & Verification",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = if (showDataTools) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null
                        )
                    }

                    if (showDataTools) {
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CleanToolRow(
                                icon = Icons.Rounded.VerifiedUser,
                                title = if (BuildConfig.IS_PLAY_STORE_EDITION) {
                                    "Device Screen Cross-Check"
                                } else {
                                    "Physical AirSense 11 Verification"
                                },
                                subtitle = if (BuildConfig.IS_PLAY_STORE_EDITION) {
                                    "${uiState.verifiedNightCount} night(s) cross-checked (optional)"
                                } else {
                                    "${uiState.verifiedNightCount}/${uiState.requiredVerifiedNights} real nights matched"
                                },
                                onClick = { showVerificationDialog = true }
                            )
                            CleanToolRow(
                                icon = Icons.Rounded.MedicalInformation,
                                title = "Diagnostic Sleep Study Baseline",
                                subtitle = profile.clinicalBaseline.diagnosticAhi?.let {
                                    String.format(Locale.US, "Pre-treatment AHI %.1f /h", it)
                                } ?: "Optional • Kept separate from PAP data",
                                onClick = { showBaselineDialog = true }
                            )
                            CleanToolRow(
                                icon = Icons.Rounded.FolderOpen,
                                title = "Import SD-Card Data (EDF+ / CSV)",
                                subtitle = "STR.edf, EVE.edf, or summary CSV",
                                onClick = onImportSdCardClick
                            )
                            CleanToolRow(
                                icon = Icons.Rounded.CleaningServices,
                                title = "Audit & Purge Contaminated Data",
                                subtitle = "Remove legacy synthetic or future-dated rows",
                                onClick = onRunContaminationAudit
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            OutlinedButton(
                                onClick = onExportEncryptedBackup,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Export Encrypted Backup")
                            }
                            TextButton(
                                onClick = { showWipeConfirm = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(6.dp))
                                Text("Delete All Local Data", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (BuildConfig.IS_PLAY_STORE_EDITION) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.extraLarge,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "About PAP Sleep Log",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Independent, open-source (Apache-2.0) read-only PAP sleep log viewer. 100% offline — all sleep files stay strictly on your device with zero network permissions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Not a medical device: does not diagnose, treat, cure, or prevent any medical condition and does not control any PAP device. Always consult a qualified healthcare professional. Not affiliated with or endorsed by ResMed or any PAP manufacturer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) {
                            Text(
                                text = "Privacy Policy: ${BuildConfig.PRIVACY_POLICY_URL}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditProfile) {
        EditProfileDialog(
            profile = profile,
            onDismiss = { showEditProfile = false },
            onSave = { updated ->
                showEditProfile = false
                onSaveProfile(updated)
            }
        )
    }

    if (showVerificationDialog) {
        PhysicalVerificationDialog(
            nights = uiState.nights,
            verifiedCount = uiState.verifiedNightCount,
            requiredCount = uiState.requiredVerifiedNights,
            onDismiss = { showVerificationDialog = false },
            onSave = { sessionId, date, dUse, dEv, dSeal, dMin, dMax, dMode, aUse, aEv, aLeak, aMin, aMax, aMode, match, notes ->
                showVerificationDialog = false
                onSaveDeviceVerification(
                    sessionId, date, dUse, dEv, dSeal, dMin, dMax, dMode,
                    aUse, aEv, aLeak, aMin, aMax, aMode, match, notes
                )
            }
        )
    }

    if (showBaselineDialog) {
        DiagnosticBaselineDialog(
            baseline = profile.clinicalBaseline,
            onDismiss = { showBaselineDialog = false },
            onSave = { updated ->
                showBaselineDialog = false
                onSaveBaseline(updated)
            }
        )
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text("Delete All Data?") },
            text = { Text("This permanently deletes all saved sleep nights, waveforms, and pairing credentials on this phone.") },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeConfirm = false
                        onWipeAllData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CleanToolRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EditProfileDialog(
    profile: PatientProfile,
    onDismiss: () -> Unit,
    onSave: (PatientProfile) -> Unit
) {
    var name by remember { mutableStateOf(profile.fullName) }
    var mask by remember { mutableStateOf(profile.maskType) }
    var maskModel by remember { mutableStateOf(profile.maskModel.orEmpty()) }
    var maskSize by remember { mutableStateOf(profile.maskSize.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Profile") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Your Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Mask Type", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(MaskType.NASAL, MaskType.NASAL_PILLOWS, MaskType.FULL_FACE).forEach { m ->
                        FilterChip(
                            selected = mask == m,
                            onClick = { mask = m },
                            label = { Text(m.displayName.removeSuffix(" Mask")) }
                        )
                    }
                }
                OutlinedTextField(
                    value = maskModel,
                    onValueChange = { maskModel = it },
                    label = { Text("Mask Model (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = maskSize,
                    onValueChange = { maskSize = it },
                    label = { Text("Mask Size (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        profile.copy(
                            fullName = name.trim(),
                            maskType = mask,
                            maskModel = maskModel.trim().ifBlank { null },
                            maskSize = maskSize.trim().ifBlank { null }
                        )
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

@Composable
private fun PhysicalVerificationDialog(
    nights: List<NightSummary>,
    verifiedCount: Int,
    requiredCount: Int,
    onDismiss: () -> Unit,
    onSave: (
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
        discrepancyNotes: String?
    ) -> Unit
) {
    val latest = nights.lastOrNull()
    var selectedNight by remember { mutableStateOf(latest) }
    var deviceUsageHours by remember { mutableStateOf(latest?.usageHours?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()) }
    var deviceEvents by remember { mutableStateOf(latest?.ahi?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()) }
    var deviceSeal by remember { mutableStateOf("Good") }
    var exactMatch by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }

    val deviceLabel = if (BuildConfig.IS_PLAY_STORE_EDITION) "PAP Device" else "AirSense 11"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$deviceLabel Screen Verification") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (BuildConfig.IS_PLAY_STORE_EDITION) {
                        "Optional cross-check: compare your PAP machine's Sleep View screen with your imported SD-card values."
                    } else {
                        "Confirmed $verifiedCount of $requiredCount required real nights. Compare your AirSense 11 Sleep View screen with app values."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (nights.isEmpty()) {
                    Text(
                        text = if (BuildConfig.ENABLE_BLE_SYNC) {
                            "No real therapy nights stored yet. Sync your AirSense 11 or import SD-card data first."
                        } else {
                            "No sleep logs stored yet. Import SD-card EDF+/CSV data first."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusWarningAmber
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        nights.takeLast(3).forEach { n ->
                            FilterChip(
                                selected = selectedNight?.primarySessionId == n.primarySessionId,
                                onClick = { selectedNight = n },
                                label = { Text(n.therapyDate.takeLast(5)) }
                            )
                        }
                    }
                    selectedNight?.let { n ->
                        Text(
                            text = "App values: Usage ${n.usageHours?.let { String.format(Locale.US, "%.1fh", it) } ?: ClinicalMessages.UNAVAILABLE} • AHI ${n.ahi?.let { String.format(Locale.US, "%.1f", it) } ?: ClinicalMessages.UNAVAILABLE}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedTextField(
                        value = deviceUsageHours,
                        onValueChange = { deviceUsageHours = it },
                        label = { Text("$deviceLabel Screen Usage (hours)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = deviceEvents,
                        onValueChange = { deviceEvents = it },
                        label = { Text("$deviceLabel Screen Events/hr") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = deviceSeal,
                        onValueChange = { deviceSeal = it },
                        label = { Text("$deviceLabel Mask Seal (Good / Adjust)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = exactMatch, onCheckedChange = { exactMatch = it })
                        Text(
                            text = "I confirm app values match my $deviceLabel screen",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Discrepancy Notes (optional)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedNight != null,
                onClick = {
                    val n = selectedNight ?: return@Button
                    onSave(
                        n.primarySessionId,
                        n.therapyDate,
                        deviceUsageHours.toDoubleOrNull()?.times(60.0),
                        deviceEvents.toDoubleOrNull(),
                        deviceSeal.trim().ifBlank { null },
                        n.pressureMinConfigured,
                        n.pressureMaxConfigured,
                        n.mode?.displayName,
                        n.usageMinutes,
                        n.ahi,
                        n.leak95,
                        n.pressureMinConfigured,
                        n.pressureMaxConfigured,
                        n.mode?.displayName,
                        exactMatch,
                        notes.trim().ifBlank { null }
                    )
                },
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("Save Verification")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun DiagnosticBaselineDialog(
    baseline: ClinicalBaselineProfile,
    onDismiss: () -> Unit,
    onSave: (ClinicalBaselineProfile) -> Unit
) {
    var diagAhi by remember { mutableStateOf(baseline.diagnosticAhi?.toString().orEmpty()) }
    var supineAhi by remember { mutableStateOf(baseline.supineAhi?.toString().orEmpty()) }
    var nonSupineAhi by remember { mutableStateOf(baseline.nonSupineAhi?.toString().orEmpty()) }
    var o2Nadir by remember { mutableStateOf(baseline.oxygenNadirPct?.toString().orEmpty()) }
    var studyDate by remember { mutableStateOf(baseline.diagnosticDateIso.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diagnostic Sleep Study Baseline") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Pre-treatment sleep study values are stored strictly separately from your PAP therapy metrics.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = diagAhi,
                    onValueChange = { diagAhi = it },
                    label = { Text("Diagnostic AHI (/h)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = supineAhi,
                    onValueChange = { supineAhi = it },
                    label = { Text("Supine AHI (/h)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = nonSupineAhi,
                    onValueChange = { nonSupineAhi = it },
                    label = { Text("Non-Supine AHI (/h)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = o2Nadir,
                    onValueChange = { o2Nadir = it },
                    label = { Text("O₂ Saturation Nadir (%)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = studyDate,
                    onValueChange = { studyDate = it },
                    label = { Text("Study Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        baseline.copy(
                            diagnosticAhi = diagAhi.toDoubleOrNull(),
                            supineAhi = supineAhi.toDoubleOrNull(),
                            nonSupineAhi = nonSupineAhi.toDoubleOrNull(),
                            oxygenNadirPct = o2Nadir.toDoubleOrNull(),
                            diagnosticDateIso = studyDate.trim().ifBlank { null }
                        )
                    )
                },
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("Save Baseline")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
