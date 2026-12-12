package com.example

import android.content.Context
import android.graphics.pdf.PdfDocument
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AirSenseDatabase
import com.example.data.local.PreferencesStore
import com.example.data.repository.TherapyRepository
import com.example.data.sdcard.SdCardIngestionService
import com.example.data.waveform.WaveformBinaryStore
import com.example.domain.analytics.TherapyMetricsCalculator
import com.example.domain.model.DataSourceType
import com.example.domain.model.PatientProfile
import com.example.domain.validation.TherapyDataValidator
import com.example.fixtures.SyntheticScenario
import com.example.fixtures.SyntheticTestFixtures
import com.example.reporting.ClinicalPdfGenerator
import com.example.reporting.ClinicalReportPayload
import com.example.reporting.PdfGenerationResult
import com.example.security.KeystoreCryptoManager
import com.example.shadows.ShadowPdfDocument
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], shadows = [ShadowPdfDocument::class])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class PapSleepLogIntegrityTest {

    private lateinit var context: Context
    private lateinit var db: AirSenseDatabase
    private lateinit var repository: TherapyRepository
    private lateinit var sdIngestion: SdCardIngestionService
    private lateinit var pdfGenerator: ClinicalPdfGenerator

    private val fixedNowMs = 1_796_980_000_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AirSenseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val crypto = KeystoreCryptoManager()
        val waveformStore = WaveformBinaryStore(File(context.cacheDir, "wf_test"), crypto)
        val prefs = PreferencesStore(context, crypto)
        repository = TherapyRepository(
            dao = db.airSenseDao(),
            waveformStore = waveformStore,
            preferencesStore = prefs,
            cryptoManager = crypto,
            backupsDir = File(context.cacheDir, "bk_test"),
            validator = TherapyDataValidator(allowSynthetic = false, clockMillis = { fixedNowMs })
        )
        sdIngestion = SdCardIngestionService(
            rawImportsDir = File(context.cacheDir, "sd_test"),
            repository = repository
        )
        pdfGenerator = ClinicalPdfGenerator(File(context.cacheDir, "pdf_test"))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun playStoreBuildFlags_enforceReadOnlyOfflineViewer() {
        assertTrue(BuildConfig.IS_PLAY_STORE_EDITION)
        assertFalse(BuildConfig.ENABLE_BLE_SYNC)
        assertFalse(BuildConfig.ENABLE_BLE_DEVICE_CONTROL)
        assertFalse(BuildConfig.ENABLE_CLINICAL_PRESSURE_ADVISORY)
        assertEquals("PAP Sleep Log", BuildConfig.APP_SHORT_NAME)
    }

    @Test
    fun sdCardCsvImport_persistsRealNightAndBlocksSyntheticFixtures() = runBlocking {
        val csv = """
            date,usage_hours,ahi,oai,cai,hi,leak_95,pressure_95,min_pressure,max_pressure
            2026-12-09,7.2,1.6,0.7,0.2,0.7,6.4,9.8,6.0,12.0
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val result = sdIngestion.importRawFile("summary_2026_12_09.csv", csv)
        assertEquals(1, result.importedSessionsCount)

        val nights = repository.nightSummariesFlow.first()
        assertEquals(1, nights.size)
        assertEquals("2026-12-09", nights.single().therapyDate)
        assertEquals(1.6, nights.single().ahi!!, 0.05)

        // Synthetic test fixtures remain strictly blocked from production DB
        val synthetic = SyntheticTestFixtures.generateScenario(
            scenario = SyntheticScenario.CONTROLLED_OSA,
            nowEpochMs = fixedNowMs,
            overrideSourceForUnitTesting = DataSourceType.TEST_SYNTHETIC
        ).first()
        val blocked = repository.saveValidatedSession(synthetic.session, synthetic.samples, synthetic.events)
        assertTrue(blocked !is com.example.domain.validation.SessionValidationResult.Accepted)
    }

    @Test
    fun informationalPdf_omitsTrademarksAndClinicalRecommendations() {
        val ds = SyntheticTestFixtures.generateScenario(
            scenario = SyntheticScenario.CONTROLLED_OSA,
            nowEpochMs = fixedNowMs,
            overrideSourceForUnitTesting = DataSourceType.SD_CARD
        )
        val nights = ds.map { it.summary }
        val central = TherapyMetricsCalculator.analyzeCentralApnea(nights, emptyList())

        val res = pdfGenerator.generateQuickSummaryPdf(
            ClinicalReportPayload(
                patient = PatientProfile(fullName = "Sample User", deviceModel = "PAP Device"),
                device = null,
                nights = nights,
                events = emptyList(),
                advisory = null,
                centralAnalysis = central,
                settingComparisons = emptyList(),
                generatedAtEpochMs = fixedNowMs,
                requirePhysicalVerification = false,
                informationalOnlyMode = true
            )
        )
        assertTrue(res is PdfGenerationResult.Success)
        val success = res as PdfGenerationResult.Success
        assertTrue(success.file.exists())
        assertTrue(success.file.name.startsWith("PAP_Sleep_Log_Summary"))
        assertTrue(success.headerTitle.contains("PAP SLEEP LOG"))
        assertTrue(success.headerTitle.contains("NOT A MEDICAL DEVICE"))
        assertFalse(success.plainTextAuditMirror.contains("Automated Decision-Support Assessment"))
        assertFalse(success.plainTextAuditMirror.contains("AirSense 11"))
    }
}
