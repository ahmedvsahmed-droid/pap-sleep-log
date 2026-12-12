# PAP Sleep Log

An offline, strictly read-only, open-source Android viewer for personal PAP/CPAP sleep logs stored on SD cards (`EDF`, `EDF+`, and `CSV`).

> **Important:** PAP Sleep Log is an independent personal record-keeping and visualization tool. It is **not a medical device**, does **not** connect to or control any PAP/CPAP hardware, and does **not** provide medical advice or pressure prescriptions. See [DISCLAIMER.md](DISCLAIMER.md).

---

## Highlights

- **100% Offline & Private:** Explicitly strips `android.permission.INTERNET` from the merged manifest. Zero telemetry, zero accounts, zero cloud uploads. See [PRIVACY_POLICY.md](PRIVACY_POLICY.md).
- **Strictly Read-Only SD-Card Import:** Imports standard European Data Format (`EDF`/`EDF+`) — including `STR.edf`, `BRP`, `EVE`, `PLD`, and `SAD` logs — as well as generic CSV exports via Android's Storage Access Framework (SAF).
- **Zero Synthetic Data Integrity:** Production builds never fabricate, backfill, or interpolate missing metrics. Missing fields are stored as `null` and rendered explicitly as **Unavailable**, and future-dated sessions are rejected.
- **Clean Material 3 / Jetpack Compose UI:**
  - **Today:** Daily sleep summary card, usage ring, AHI/events breakdown, leak & pressure stats, and interactive waveform inspection when high-resolution EDF channels are imported.
  - **History:** 7 / 30 / 90-day longitudinal trends for AHI, usage hours, mask leak, and pressure percentiles.
  - **Import:** Guided SD-card folder and single-file EDF/EDF+/CSV importer with live parse status and provenance badges.
  - **Profile:** Local patient/equipment labels, optional Biometric App Lock, informational PDF summary export, and one-tap local data reset.
- **Informational PDF Summary Export:** Generates a clean, multi-night informational PDF summary locally on-device with explicit data provenance and non-medical-device disclaimers.

---

## Architecture & Tech Stack

- **Language:** Kotlin + Coroutines / Flow
- **UI:** Jetpack Compose + Material 3
- **Persistence:** Room SQLite (`AirSenseDatabase`) + binary on-disk waveform storage (`WaveformBinaryStore`)
- **Parsers:** Pure-Kotlin EDF/EDF+ binary parser (`SdCardIngestionService`) and CSV importer with strict validation (`TherapyDataValidator`)
- **Security:** Optional `androidx.biometric` lock screen, zero network/Bluetooth/location permissions

---

## Building & Testing

### Prerequisites
- Android Studio (Koala / Ladybug / Meerkat or newer) or JDK 17+
- Android SDK Platform 36 (`compileSdk = 36`, `minSdk = 24`)

### Run Unit Tests
```bash
./gradlew :app:testDebugUnitTest
```

### Build Debug APK
```bash
./gradlew :app:assembleDebug
```

### Build Signed Release Bundle (Play Store)
Signing credentials are never committed to this repository. Supply your own keystore via environment variables or Gradle properties:

```bash
export PAP_STORE_FILE=/path/to/upload-key.jks
export PAP_STORE_PASSWORD=...
export PAP_KEY_ALIAS=upload
export PAP_KEY_PASSWORD=...
./gradlew :app:bundleRelease
```

---

## Data-Integrity Rules

1. **No synthetic fallback in production:** Synthetic fixtures live only in unit tests (`src/test/`) and are blocked from production persistence and PDF reports.
2. **Explicit provenance:** Every session records its import source (`SD_CARD_EDF`, `MANUAL_CSV_IMPORT`, etc.) and flags missing metrics as `Unavailable`.
3. **Timestamp validation:** Sessions with timestamps in the future are rejected during ingestion.

---

## License

Licensed under the **Apache License, Version 2.0**. See [LICENSE](LICENSE) for full terms.

## Legal & Privacy

- [Medical & Legal Disclaimer](DISCLAIMER.md)
- [Privacy Policy](PRIVACY_POLICY.md)
