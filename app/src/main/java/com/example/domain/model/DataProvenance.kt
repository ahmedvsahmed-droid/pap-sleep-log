package com.example.domain.model

/**
 * Authoritative origin of every stored clinical measurement or record.
 * [TEST_SYNTHETIC] is strictly forbidden in production clinical databases and reports.
 */
enum class DataSourceType(val displayName: String) {
    BLE_DEVICE("PAP Device BLE"),
    DEVICE_SCREEN_MANUAL("Device Screen (Manual Entry)"),
    SD_CARD("PAP SD Card (EDF+ / CSV)"),
    USER_ENTERED("User Entered"),
    IMPORTED_CLINICAL_DOCUMENT("Imported Clinical Document"),
    CALCULATED("App Calculated"),
    TEST_SYNTHETIC("Test / Synthetic Fixture");

    val isProductionAllowed: Boolean
        get() = this != TEST_SYNTHETIC

    val isRealDeviceData: Boolean
        get() = this == BLE_DEVICE || this == SD_CARD || this == DEVICE_SCREEN_MANUAL
}

/**
 * Distinguishes whether a value was directly reported by the PAP device/clinical document
 * or derived mathematically by this application.
 */
enum class MeasurementOrigin(val displayName: String) {
    DEVICE_REPORTED("Device Reported"),
    APP_CALCULATED("App Calculated")
}

/**
 * Data-quality and validation flag attached to every field and therapy session.
 */
enum class DataQualityStatus(val displayName: String) {
    VALID("Valid"),
    UNAVAILABLE("Unavailable"),
    DATA_INCONSISTENT("Data Inconsistent"),
    UNVERIFIED("Unverified"),
    IN_PROGRESS("Session In Progress"),
    REJECTED_FUTURE_DATE("Rejected (Future Timestamp)"),
    BLOCKED_SYNTHETIC("Blocked (Test/Synthetic Source)")
}

/**
 * Attribution enum for therapy settings change history (never fabricates clinician identities).
 */
enum class SettingsChangedBy(val displayName: String) {
    USER("User"),
    DEVICE_PROVIDER("Device / Provider"),
    CLINICIAN("Clinician"),
    UNKNOWN_EXTERNAL("Unknown/External change")
}

/**
 * Field-level provenance metadata stored alongside every clinical value.
 */
data class FieldProvenance(
    val fieldName: String,
    val valueDisplay: String?,
    val unit: String?,
    val timestampEpochMs: Long?,
    val sessionId: String?,
    val sourceType: DataSourceType,
    val sourceFieldKey: String,
    val rawSourceValue: String?,
    val origin: MeasurementOrigin,
    val qualityStatus: DataQualityStatus,
    val notes: String? = null
) {
    val renderedValue: String
        get() = valueDisplay?.takeIf { it.isNotBlank() } ?: UNAVAILABLE_LABEL

    companion object {
        const val UNAVAILABLE_LABEL = "Unavailable"
    }
}

/**
 * Generic typed wrapper carrying a nullable clinical measurement and its full provenance.
 */
data class ProvenancedValue<T>(
    val value: T?,
    val unit: String?,
    val timestampEpochMs: Long?,
    val sessionId: String?,
    val sourceType: DataSourceType,
    val sourceFieldKey: String,
    val rawSourceValue: String?,
    val origin: MeasurementOrigin,
    val qualityStatus: DataQualityStatus = if (value != null) DataQualityStatus.VALID else DataQualityStatus.UNAVAILABLE,
    val unavailableReason: String? = null
) {
    fun displayOrUnavailable(formatter: (T) -> String = { it.toString() }): String {
        val v = value ?: return FieldProvenance.UNAVAILABLE_LABEL
        return formatter(v)
    }

    fun toFieldProvenance(fieldName: String, formatter: (T) -> String = { it.toString() }): FieldProvenance {
        return FieldProvenance(
            fieldName = fieldName,
            valueDisplay = value?.let(formatter),
            unit = unit,
            timestampEpochMs = timestampEpochMs,
            sessionId = sessionId,
            sourceType = sourceType,
            sourceFieldKey = sourceFieldKey,
            rawSourceValue = rawSourceValue,
            origin = origin,
            qualityStatus = if (value != null) qualityStatus else DataQualityStatus.UNAVAILABLE,
            notes = unavailableReason
        )
    }
}

/**
 * Immutable raw payload/file record persisted BEFORE any parsing or clinical transformation.
 */
data class RawPayloadRecord(
    val payloadId: String,
    val receivedAtEpochMs: Long,
    val sourceType: DataSourceType,
    val deviceId: String?,
    val sessionId: String?,
    val payloadFormat: String, // e.g., "BLE_JSON_RPC", "BLE_STREAM_FRAME", "SD_CARD_EDF_STR", "SD_CARD_EDF_EVE"
    val sha256Hex: String,
    val originalFilePath: String?,
    val rawPayloadText: String?,
    val byteLength: Long
)
