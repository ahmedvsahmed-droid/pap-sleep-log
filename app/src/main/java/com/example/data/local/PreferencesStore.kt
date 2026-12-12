package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ClinicalBaselineProfile
import com.example.domain.model.DataSourceType
import com.example.domain.model.MaskType
import com.example.domain.model.PatientProfile
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.airSenseDataStore by preferencesDataStore(name = "airsense11_secure_prefs")

data class AirSenseBleCredentials(
    val deviceAddress: String,
    val deviceName: String,
    val clientId: String,
    val masterPairKeyHex: String,
)

data class AppSecuritySettings(
    val biometricLockEnabled: Boolean = false,
    val darkThemePreference: String = "LIGHT", // LIGHT, DARK, SYSTEM
    val rawPacketDebugLogging: Boolean = false,
    val autoReconnectEnabled: Boolean = true,
    val autoRecordOnTherapyStart: Boolean = true,
    val pairedDeviceAddress: String? = null,
    val pairedDeviceName: String? = null,
)

class PreferencesStore(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
) {
    val patientProfileFlow: Flow<PatientProfile> = context.airSenseDataStore.data.map { prefs ->
        val encrypted = prefs[KEY_PATIENT_PROFILE_ENC]
        if (encrypted.isNullOrBlank()) {
            PatientProfile()
        } else {
            runCatching {
                val json = JSONObject(cryptoManager.decryptString(encrypted))
                val baseJson = json.optJSONObject("clinicalBaseline")
                val baseline = ClinicalBaselineProfile(
                    diagnosticAhi = baseJson?.optDoubleOrNull("diagnosticAhi")
                        ?: json.optDoubleOrNull("diagnosticAhi"),
                    baselineOai = baseJson?.optDoubleOrNull("baselineOai")
                        ?: json.optDoubleOrNull("baselineOai"),
                    baselineCai = baseJson?.optDoubleOrNull("baselineCai")
                        ?: json.optDoubleOrNull("baselineCai"),
                    mixedApneaIndex = baseJson?.optDoubleOrNull("mixedApneaIndex"),
                    mixedApneaCount = baseJson?.optIntOrNull("mixedApneaCount"),
                    hypopneaIndex = baseJson?.optDoubleOrNull("hypopneaIndex"),
                    hypopneaCount = baseJson?.optIntOrNull("hypopneaCount"),
                    oxygenNadirPct = baseJson?.optDoubleOrNull("oxygenNadirPct")
                        ?: json.optDoubleOrNull("oxygenNadirPct"),
                    meanSpO2Pct = baseJson?.optDoubleOrNull("meanSpO2Pct"),
                    supineAhi = baseJson?.optDoubleOrNull("supineAhi"),
                    nonSupineAhi = baseJson?.optDoubleOrNull("nonSupineAhi"),
                    weightKg = baseJson?.optDoubleOrNull("weightKg")
                        ?: json.optDoubleOrNull("weightKg"),
                    heightCm = baseJson?.optDoubleOrNull("heightCm")
                        ?: json.optDoubleOrNull("heightCm"),
                    diagnosticDateIso = baseJson?.optStringOrNull("diagnosticDateIso"),
                    sourceType = baseJson?.optString("sourceType")
                        ?.let { name -> DataSourceType.entries.find { it.name == name } }
                        ?.takeIf { it.isProductionAllowed }
                        ?: DataSourceType.USER_ENTERED,
                    sourceNote = baseJson?.optStringOrNull("sourceNote")
                )
                PatientProfile(
                    fullName = json.optString("fullName", ""),
                    dateOfBirth = json.optString("dateOfBirth", ""),
                    sex = json.optString("sex", ""),
                    includeProfileInReports = json.optBoolean("includeProfileInReports", true),
                    maskType = MaskType.entries.find { it.name == json.optString("maskType") }
                        ?: MaskType.UNSPECIFIED,
                    maskModel = json.optStringOrNull("maskModel"),
                    maskSize = json.optStringOrNull("maskSize"),
                    advisoryLeakThresholdLpm = json.optDoubleOrNull("advisoryLeakThresholdLpm")
                        ?: json.optDoubleOrNull("customLeakThresholdLpm"),
                    minValidNightsForAdvisory = json.optInt("minValidNightsForAdvisory", 5).coerceIn(3, 30),
                    deviceModel = json.optString(
                        "deviceModel",
                        if (com.example.BuildConfig.IS_PLAY_STORE_EDITION) "PAP Device" else "ResMed AirSense 11"
                    ),
                    clinicalBaseline = baseline,
                    hasOsa = json.optBoolean("hasOsa", false),
                    hasCentralApneaHistory = json.optBoolean("hasCentralApneaHistory", false),
                    hasCopd = json.optBoolean("hasCopd", false),
                    hasAsthma = json.optBoolean("hasAsthma", false),
                    hasCardiacDisease = json.optBoolean("hasCardiacDisease", false),
                    hasGerd = json.optBoolean("hasGerd", false)
                )
            }.getOrDefault(PatientProfile())
        }
    }

    val securitySettingsFlow: Flow<AppSecuritySettings> = context.airSenseDataStore.data.map { prefs ->
        val pairedAddr = prefs[KEY_PAIRED_ADDR_ENC]?.let {
            runCatching { cryptoManager.decryptString(it) }.getOrNull()
        }
        AppSecuritySettings(
            biometricLockEnabled = prefs[KEY_BIOMETRIC_LOCK] ?: false,
            darkThemePreference = prefs[KEY_THEME_MODE] ?: "LIGHT",
            rawPacketDebugLogging = prefs[KEY_RAW_PACKET_DEBUG] ?: false,
            autoReconnectEnabled = prefs[KEY_AUTO_RECONNECT] ?: true,
            autoRecordOnTherapyStart = prefs[KEY_AUTO_RECORD] ?: true,
            pairedDeviceAddress = pairedAddr,
            pairedDeviceName = prefs[KEY_PAIRED_NAME]
        )
    }

    suspend fun savePatientProfile(profile: PatientProfile) {
        val b = profile.clinicalBaseline
        val baseJson = JSONObject().apply {
            b.diagnosticAhi?.let { put("diagnosticAhi", it) }
            b.baselineOai?.let { put("baselineOai", it) }
            b.baselineCai?.let { put("baselineCai", it) }
            b.mixedApneaIndex?.let { put("mixedApneaIndex", it) }
            b.mixedApneaCount?.let { put("mixedApneaCount", it) }
            b.hypopneaIndex?.let { put("hypopneaIndex", it) }
            b.hypopneaCount?.let { put("hypopneaCount", it) }
            b.oxygenNadirPct?.let { put("oxygenNadirPct", it) }
            b.meanSpO2Pct?.let { put("meanSpO2Pct", it) }
            b.supineAhi?.let { put("supineAhi", it) }
            b.nonSupineAhi?.let { put("nonSupineAhi", it) }
            b.weightKg?.let { put("weightKg", it) }
            b.heightCm?.let { put("heightCm", it) }
            b.diagnosticDateIso?.let { put("diagnosticDateIso", it) }
            put("sourceType", b.sourceType.takeIf { it.isProductionAllowed }?.name ?: DataSourceType.USER_ENTERED.name)
            b.sourceNote?.let { put("sourceNote", it) }
        }
        val json = JSONObject().apply {
            put("fullName", profile.fullName)
            put("dateOfBirth", profile.dateOfBirth)
            put("sex", profile.sex)
            put("includeProfileInReports", profile.includeProfileInReports)
            put("maskType", profile.maskType.name)
            profile.maskModel?.let { put("maskModel", it) }
            profile.maskSize?.let { put("maskSize", it) }
            profile.advisoryLeakThresholdLpm?.let { put("advisoryLeakThresholdLpm", it) }
            put("minValidNightsForAdvisory", profile.minValidNightsForAdvisory)
            put("deviceModel", profile.deviceModel)
            put("clinicalBaseline", baseJson)
            put("hasOsa", profile.hasOsa)
            put("hasCentralApneaHistory", profile.hasCentralApneaHistory)
            put("hasCopd", profile.hasCopd)
            put("hasAsthma", profile.hasAsthma)
            put("hasCardiacDisease", profile.hasCardiacDisease)
            put("hasGerd", profile.hasGerd)
        }
        val encrypted = cryptoManager.encryptString(json.toString())
        context.airSenseDataStore.edit { prefs ->
            prefs[KEY_PATIENT_PROFILE_ENC] = encrypted
        }
    }

    suspend fun saveBleCredentials(credentials: AirSenseBleCredentials) {
        val encAddr = cryptoManager.encryptString(credentials.deviceAddress)
        val encClientId = cryptoManager.encryptString(credentials.clientId)
        val encMasterKey = cryptoManager.encryptString(credentials.masterPairKeyHex)
        context.airSenseDataStore.edit { prefs ->
            prefs[KEY_PAIRED_ADDR_ENC] = encAddr
            prefs[KEY_PAIRED_NAME] = credentials.deviceName
            prefs[KEY_BLE_CLIENT_ID_ENC] = encClientId
            prefs[KEY_BLE_MASTER_KEY_ENC] = encMasterKey
            prefs.remove(KEY_PAIRING_TOKEN_ENC)
        }
    }

    suspend fun loadSavedBleCredentials(): AirSenseBleCredentials? {
        val prefs = context.airSenseDataStore.data.first()
        val encAddr = prefs[KEY_PAIRED_ADDR_ENC] ?: return null
        val encClientId = prefs[KEY_BLE_CLIENT_ID_ENC] ?: return null
        val encMasterKey = prefs[KEY_BLE_MASTER_KEY_ENC] ?: return null
        val name = prefs[KEY_PAIRED_NAME] ?: "ResMed AirSense 11"
        return runCatching {
            val addr = cryptoManager.decryptString(encAddr)
            val clientId = cryptoManager.decryptString(encClientId)
            val masterKey = cryptoManager.decryptString(encMasterKey)
            if (addr.isBlank() || clientId.isBlank() || (masterKey.length != 64)) {
                null
            } else {
                AirSenseBleCredentials(
                    deviceAddress = addr,
                    deviceName = name,
                    clientId = clientId,
                    masterPairKeyHex = masterKey
                )
            }
        }.getOrNull()
    }

    suspend fun loadBleCredentialsForDevice(deviceAddress: String): AirSenseBleCredentials? {
        val saved = loadSavedBleCredentials() ?: return null
        return if (saved.deviceAddress.equals(deviceAddress, ignoreCase = true)) saved else null
    }

    suspend fun clearPairingCredentials() {
        context.airSenseDataStore.edit { prefs ->
            prefs.remove(KEY_PAIRED_ADDR_ENC)
            prefs.remove(KEY_PAIRED_NAME)
            prefs.remove(KEY_PAIRING_TOKEN_ENC)
            prefs.remove(KEY_BLE_CLIENT_ID_ENC)
            prefs.remove(KEY_BLE_MASTER_KEY_ENC)
        }
    }

    suspend fun setBiometricLock(enabled: Boolean) {
        context.airSenseDataStore.edit { it[KEY_BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setDarkThemePreference(mode: String) {
        context.airSenseDataStore.edit { it[KEY_THEME_MODE] = mode }
    }

    suspend fun setRawPacketDebugLogging(enabled: Boolean) {
        context.airSenseDataStore.edit { it[KEY_RAW_PACKET_DEBUG] = enabled }
    }

    suspend fun setAutoRecordOnTherapyStart(enabled: Boolean) {
        context.airSenseDataStore.edit { it[KEY_AUTO_RECORD] = enabled }
    }

    suspend fun clearAllPreferences() {
        context.airSenseDataStore.edit { it.clear() }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        return if (has(key) && !isNull(key)) {
            val d = optDouble(key, Double.NaN)
            if (d.isNaN()) null else d
        } else null
    }

    private fun JSONObject.optIntOrNull(key: String): Int? {
        return if (has(key) && !isNull(key)) optInt(key) else null
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        return if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null
    }

    companion object {
        private val KEY_PATIENT_PROFILE_ENC = stringPreferencesKey("patient_profile_enc")
        private val KEY_PAIRED_ADDR_ENC = stringPreferencesKey("paired_addr_enc")
        private val KEY_PAIRED_NAME = stringPreferencesKey("paired_name")
        private val KEY_PAIRING_TOKEN_ENC = stringPreferencesKey("pairing_token_enc")
        private val KEY_BLE_CLIENT_ID_ENC = stringPreferencesKey("ble_client_id_enc")
        private val KEY_BLE_MASTER_KEY_ENC = stringPreferencesKey("ble_master_key_enc")
        private val KEY_BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_RAW_PACKET_DEBUG = booleanPreferencesKey("raw_packet_debug")
        private val KEY_AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        private val KEY_AUTO_RECORD = booleanPreferencesKey("auto_record_on_therapy_start")
    }
}
