package com.example

import android.app.Application
import android.util.Log
import com.example.data.local.AirSenseDatabase
import com.example.data.local.PreferencesStore
import com.example.data.repository.TherapyRepository
import com.example.data.sdcard.SdCardIngestionService
import com.example.data.waveform.WaveformBinaryStore
import com.example.reporting.ClinicalPdfGenerator
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * PAP Sleep Log — Read-Only, 100% Offline Application Entry Point.
 */
class AirSenseApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var cryptoManager: KeystoreCryptoManager
        private set
    lateinit var database: AirSenseDatabase
        private set
    lateinit var waveformStore: WaveformBinaryStore
        private set
    lateinit var preferencesStore: PreferencesStore
        private set
    lateinit var repository: TherapyRepository
        private set
    lateinit var sdCardIngestionService: SdCardIngestionService
        private set
    lateinit var pdfGenerator: ClinicalPdfGenerator
        private set

    override fun onCreate() {
        super.onCreate()
        cryptoManager = KeystoreCryptoManager()
        database = AirSenseDatabase.getInstance(this)
        waveformStore = WaveformBinaryStore(filesDir, cryptoManager)
        preferencesStore = PreferencesStore(this, cryptoManager)
        repository = TherapyRepository(
            dao = database.airSenseDao(),
            waveformStore = waveformStore,
            preferencesStore = preferencesStore,
            cryptoManager = cryptoManager,
            backupsDir = File(filesDir, "backups"),
        )
        sdCardIngestionService = SdCardIngestionService(
            rawImportsDir = File(filesDir, "sd_imports"),
            repository = repository
        )
        pdfGenerator = ClinicalPdfGenerator(File(filesDir, "reports"))

        // Automatically purge any contaminated, future-dated, or synthetic records on launch
        appScope.launch {
            runCatching {
                val report = repository.purgeContaminatedRecords()
                if (report.totalPurged > 0) {
                    Log.w(
                        "PapSleepLog",
                        "Purged contaminated records on startup: sessions=${report.purgedSessionsCount}, " +
                            "changes=${report.purgedSettingsChangesCount}, events=${report.purgedEventsCount}"
                    )
                }
            }.onFailure { err ->
                Log.w("PapSleepLog", "Startup data integrity check failed: ${err.message}")
            }
        }
    }
}
