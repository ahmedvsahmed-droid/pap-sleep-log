# Privacy Policy — PAP Sleep Log

**Last updated:** December 2026  
**Application ID:** `io.github.ahmedvsahmed.papsleeplog`  
**Maintainer:** Ahmed Raza (`ahmedvsahmed-droid`)

---

## 1. Zero Data Collection (100% Offline)

**PAP Sleep Log** is a completely offline, read-only sleep log viewer.

- **No Internet Permission:** The app explicitly strips `android.permission.INTERNET` from its manifest and cannot make network requests.
- **No Accounts or Telemetry:** The app does not require registration, login, analytics SDKs, crash reporting servers, advertising SDKs, or cloud storage.
- **No Data Shared with Third Parties:** Neither the developer nor any third party ever receives, accesses, collects, or stores your sleep logs, EDF/EDF+/CSV files, PDFs, or personal details.

---

## 2. How Your Data Is Stored and Used Locally

All files you choose to import (such as standard European Data Format `EDF`/`EDF+` or `CSV` sleep logs from an SD card via Android's Storage Access Framework) are processed **entirely on your device**:

- Parsed session summaries, event counts, and optional waveform binaries are stored locally inside the app's private Android storage directory (Room SQLite database and app-private files).
- Optional profile information (such as your name or preferred mask label) is stored only in app-private preferences on your device and is used solely to label PDF summaries that you choose to export.
- Optional **Biometric App Lock** uses Android's system BiometricPrompt API (`USE_BIOMETRIC`). The app never receives or stores your biometric credentials.

---

## 3. Exporting and Deleting Your Data

- **PDF Export:** Generating a PDF summary writes a file only when you explicitly request it and lets you save or share it using standard Android system dialogs. Any subsequent sharing (such as emailing a summary to your clinician) is initiated and controlled solely by you.
- **Full Deletion:** You can delete all imported sessions and local preferences at any time from the **Profile → Reset Local Data** action inside the app, or by uninstalling the app from Android Settings.

---

## 4. Permissions Used

PAP Sleep Log requests minimal permissions:

- `android.permission.USE_BIOMETRIC` — Optional local biometric lock screen protection.
- Android Storage Access Framework (SAF) document picker — Grants temporary, user-selected read access only to the specific EDF/EDF+/CSV files or SD-card folder you pick.

No Bluetooth, Location, Contacts, Camera, Microphone, Background Service, or Internet permissions are requested.

---

## 5. Children's Privacy

PAP Sleep Log does not collect personal information from anyone, including children under 13 (or the applicable age of digital consent in your jurisdiction).

---

## 6. Changes to This Policy

If future versions introduce any change to local-only data handling, this document will be updated in the public repository prior to release.

---

## 7. Contact

For privacy questions or issues, please open an issue on the public GitHub repository:  
https://github.com/ahmedvsahmed-droid/pap-sleep-log/issues
