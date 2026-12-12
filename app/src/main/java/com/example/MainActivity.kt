package com.example

import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.reporting.PdfPrintAndShareHelper
import com.example.ui.AirSenseViewModel
import com.example.ui.AppDestination
import com.example.ui.screens.LastNightScreen
import com.example.ui.screens.SdCardImportHubScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TrendsScreen
import com.example.ui.theme.AirSenseTheme
import com.example.ui.theme.HealthEmerald
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AirSenseApplication
        setContent {
            val vm: AirSenseViewModel = viewModel(factory = AirSenseViewModel.Factory(app))
            val uiState by vm.uiState.collectAsStateWithLifecycle()

            var isUnlocked by remember { mutableStateOf(value = false) }

            AirSenseTheme(themePreference = uiState.securitySettings.darkThemePreference) {
                if (uiState.securitySettings.biometricLockEnabled && !isUnlocked) {
                    BiometricLockGateScreen {
                        launchBiometricPrompt { isUnlocked = true }
                    }
                } else {
                    PapSleepLogShell(viewModel = vm)
                }
            }
        }
    }

    private fun launchBiometricPrompt(onSuccess: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val builder = BiometricPrompt.Builder(this)
                .setTitle("Unlock ${BuildConfig.APP_SHORT_NAME}")
                .setSubtitle("Private local sleep log data")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                    android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                )
            } else {
                builder.setNegativeButton("Cancel", mainExecutor) { _, _ -> }
            }
            val prompt = builder.build()
            prompt.authenticate(
                CancellationSignal(),
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }
                },
            )
        } else {
            onSuccess()
        }
    }
}

@Composable
private fun BiometricLockGateScreen(onRequestBiometricUnlock: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Locked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = "Sleep Data Locked",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Unlock with biometrics or screen lock to view your ${BuildConfig.APP_SHORT_NAME} data.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = onRequestBiometricUnlock,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .height(52.dp)
                    .widthIn(min = 200.dp)
                    .testTag("unlock_biometric_button")
            ) {
                Text("Unlock", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private data class PrimaryNavItem(
    val destination: AppDestination,
    val label: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PapSleepLogShell(viewModel: AirSenseViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingSafExportFile by remember { mutableStateOf<File?>(null) }

    val safPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val src = pendingSafExportFile
        if ((uri != null) && (src != null) && src.exists()) {
            PdfPrintAndShareHelper.copyPdfToSafUri(context, src, uri)
        }
        pendingSafExportFile = null
    }

    val sdCardFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = queryDisplayName(context, uri) ?: "sd_import.edf"
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                viewModel.importSdCardFile(fileName, bytes)
            }
        }
    }

    val triggerSdCardPicker = {
        sdCardFileLauncher.launch(arrayOf("*/*"))
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    BackHandler(enabled = uiState.currentDestination != AppDestination.TODAY) {
        viewModel.navigateTo(AppDestination.TODAY)
    }

    val primaryTabs = remember {
        listOf(
            PrimaryNavItem(AppDestination.TODAY, "Today", Icons.Rounded.Favorite),
            PrimaryNavItem(AppDestination.HISTORY, "History", Icons.Rounded.BarChart),
            PrimaryNavItem(AppDestination.DEVICE, "Import", Icons.Rounded.SdStorage),
            PrimaryNavItem(AppDestination.PROFILE, "Profile", Icons.Rounded.Person)
        )
    }

    val pillColor = if (uiState.nights.isNotEmpty()) HealthEmerald else MaterialTheme.colorScheme.primary
    val pillLabel = if (uiState.nights.isNotEmpty()) "${uiState.nights.size} Nights" else "Import EDF"

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = this.maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (useNavigationRail) {
                WindowInsets.safeDrawing
            } else {
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
            },
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (!useNavigationRail) 84.dp else 0.dp)
                )
            },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = uiState.currentDestination.label,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background
                    ),
                    actions = {
                        Surface(
                            onClick = { viewModel.navigateTo(AppDestination.DEVICE) },
                            shape = RoundedCornerShape(999.dp),
                            color = pillColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, pillColor.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .padding(end = 14.dp)
                                .testTag("nav_device_status_pill")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(pillColor)
                                )
                                Text(
                                    text = pillLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pillColor
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(12.dp))
                        primaryTabs.forEach { item ->
                            NavigationRailItem(
                                selected = uiState.currentDestination == item.destination,
                                onClick = { viewModel.navigateTo(item.destination) },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("nav_tab_${item.destination.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(modifier = Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                        when (uiState.currentDestination) {
                            AppDestination.TODAY -> LastNightScreen(
                                uiState = uiState,
                                onNavigate = { viewModel.navigateTo(it) },
                                onImportSdCardClick = triggerSdCardPicker,
                                onSaveCheckIn = { date, sq, mr, ds, bf, head, choke, dry, nasal, mask, awake, notes ->
                                    viewModel.savePatientCheckIn(
                                        therapyDate = date,
                                        sleepQuality0To10 = sq,
                                        morningRefreshment0To10 = mr,
                                        daytimeSleepiness0To10 = ds,
                                        brainFog0To10 = bf,
                                        morningHeadache = head,
                                        nocturnalChoking = choke,
                                        dryMouth = dry,
                                        nasalCongestion = nasal,
                                        maskDiscomfort = mask,
                                        awakeningsCount = awake,
                                        notes = notes
                                    )
                                }
                            )

                            AppDestination.HISTORY -> TrendsScreen(
                                uiState = uiState,
                                onSelectRange = { viewModel.setTrendRange(it) },
                                onSelectNight = { viewModel.selectNightForEvents(it) },
                                onImportSdCardClick = triggerSdCardPicker,
                                onGenerateSummaryPdf = { viewModel.generateSummaryPdf() },
                                onSharePdf = { file, subj ->
                                    PdfPrintAndShareHelper.sharePdfFile(context, file, subj)
                                }
                            )

                            AppDestination.DEVICE -> SdCardImportHubScreen(
                                uiState = uiState,
                                onImportSdCardClick = triggerSdCardPicker
                            )

                            AppDestination.PROFILE -> SettingsScreen(
                                uiState = uiState,
                                onSaveProfile = { viewModel.savePatientProfile(it) },
                                onSaveBaseline = { viewModel.saveClinicalBaseline(it) },
                                onSaveDeviceVerification = { sId, date, dUse, dEv, dSeal, dMin, dMax, dMode, aUse, aEv, aLeak, aMin, aMax, aMode, match, notes ->
                                    viewModel.saveDeviceVerification(
                                        sessionId = sId,
                                        therapyDate = date,
                                        deviceUsageMinutes = dUse,
                                        deviceEventsPerHour = dEv,
                                        deviceMaskSealStatus = dSeal,
                                        deviceMinPressure = dMin,
                                        deviceMaxPressure = dMax,
                                        deviceMode = dMode,
                                        appUsageMinutes = aUse,
                                        appEventsPerHour = aEv,
                                        appLeak95Lpm = aLeak,
                                        appMinPressure = aMin,
                                        appMaxPressure = aMax,
                                        appMode = aMode,
                                        exactMatchConfirmed = match,
                                        discrepancyNotes = notes
                                    )
                                },
                                onImportSdCardClick = triggerSdCardPicker,
                                onSetBiometricLock = { viewModel.setBiometricLock(it) },
                                onSetThemeMode = { viewModel.setThemePreference(it) },
                                onSetAutoRecord = { viewModel.setAutoRecordOnTherapyStart(it) },
                                onGenerateSummaryPdf = { viewModel.generateSummaryPdf() },
                                onGenerateCompletePdf = { viewModel.generateCompleteClinicalPdf() },
                                onPrintPdf = { file, job ->
                                    PdfPrintAndShareHelper.printPdfFile(context, file, job)
                                },
                                onSharePdf = { file, subj ->
                                    PdfPrintAndShareHelper.sharePdfFile(context, file, subj)
                                },
                                onExportPdfSaf = { file ->
                                    pendingSafExportFile = file
                                    safPdfLauncher.launch(file.name)
                                },
                                onRunContaminationAudit = { viewModel.runContaminationAuditAndPurge() },
                                onExportEncryptedBackup = { viewModel.exportEncryptedBackup() },
                                onWipeAllData = { viewModel.wipeAllLocalData() }
                            )
                        }
                    }
                }
            }
        }

        if (!useNavigationRail) {
            CleanBottomNavigationDock(
                items = primaryTabs,
                currentDestination = uiState.currentDestination,
                onNavigate = { viewModel.navigateTo(it) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

@Composable
private fun CleanBottomNavigationDock(
    items: List<PrimaryNavItem>,
    currentDestination: AppDestination,
    onNavigate: (AppDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        shadowElevation = 10.dp,
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val selected = currentDestination == item.destination
                val scale by animateFloatAsState(
                    targetValue = if (selected) 1.05f else 1.0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "dock_scale_${item.destination.name}"
                )
                val pillBg by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                    } else {
                        Color.Transparent
                    },
                    label = "dock_bg_${item.destination.name}"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "dock_fg_${item.destination.name}"
                )

                val interactionSource = remember { MutableInteractionSource() }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onNavigate(item.destination) }
                        )
                        .testTag("nav_tab_${item.destination.name.lowercase()}")
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.scale(scale)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
