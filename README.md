# Family Health Record

[![CI](https://github.com/manideeps/family-health-record/actions/workflows/ci.yml/badge.svg)](https://github.com/manideeps/family-health-record/actions/workflows/ci.yml) [![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

An offline-first Android app that keeps a family's health records in one private vault on the phone: scanned documents, medicines and reminders, lab results, vaccines, growth charts, visits and hospital episodes. It is written in Kotlin with Jetpack Compose and Room, and everything works without an account, a server or an internet connection. AI document reading and Google Drive sync are optional and use your own keys.

<p align="center"><img src="docs/screenshots/demo.gif" width="280" alt="A 45-second demo: Today, Medicines, a lab trend, the Family screen and an emergency card, then adding a prescription and opening the saved original"></p>

<table>
  <tr>
    <td><img src="docs/screenshots/today.png" width="250" alt="Today screen"></td>
    <td><img src="docs/screenshots/medicines.png" width="250" alt="Medicines screen"></td>
    <td><img src="docs/screenshots/records.png" width="250" alt="Records screen"></td>
  </tr>
</table>

*The demo and screenshots use the built-in fictional sample data (Settings → Sample preview) and a made-up sample prescription, not real people.*

## Features

- **Records**: scan or import documents (camera scanner, share sheet, file picker, Drive folder) with originals kept unchanged, OCR, search, exact and near-duplicate warnings, and a review step before anything becomes a record.
- **Medicines**: plans with explicit activation, exact reminder alarms with dose actions, stock tracking, adherence, a medicine catalog and home-screen widgets.
- **Health data**: lab trends and comparison, vitals, symptom diary with RAPID3, fever episodes, and an emergency card.
- **Children**: WHO growth charts and an IAP immunization schedule with a vaccination card PDF.
- **Visits and events**: visits, orders checklist, doctor and facility directory, visit-preparation PDF, and events (surgery, delivery, birth, hospital stay) that group related records.
- **Bills and claims**: bill review, claim status and an insurance claim PDF.
- **Export**: a local ZIP with structured JSON, CSVs and the original files, plus per-person CSVs.
- **Audit trail**: every change is logged and viewable, with soft deletes.

Per-feature test status is in the [acceptance ledger](docs/ACCEPTANCE.md); the design is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Works without any setup

Local records, reminders, widgets, manual entry and exports need no cloud credentials and work offline. To look around first, open **Settings → Sample preview**, which loads a clearly labelled fictional family in a temporary in-memory database. It never touches your real records and disables capture and AI requests.

## Getting started

There are no prebuilt downloads yet, so you build the app yourself. The first build takes a while, mostly downloads.

### 1. Get the tools

Install [Android Studio](https://developer.android.com/studio). It includes the JDK and the Android SDK; when it asks, install **Android SDK Platform 36**. The app runs on Android 10 (API 29) or newer.

### 2. Get the code

Clone this repository, or download it as a ZIP from the green **Code** button and unzip it.

### 3. Run it

**With Android Studio (easiest)**

1. **File → Open**, choose the project folder, and wait for Gradle sync to finish. Android Studio creates `local.properties` for you.
2. Choose where to run it:
   - **Your phone:** turn on [USB debugging](https://developer.android.com/studio/debug/dev-options) and connect it by USB.
   - **An emulator:** **Device Manager → Create device**, using a recent system image.
3. Press **Run ▶**. The app installs and opens as **Family Health**.

**From the command line**

Create `local.properties` with `sdk.dir=<path to your Android SDK>`, connect a phone or start an emulator, then:

```sh
./gradlew :app:installDebug   # builds and installs on the connected device
```

The APK is also written to `app/build/outputs/apk/debug/app-debug.apk` if you want to copy it to a phone and install it from there.

### 4. First steps in the app

1. **Look around first (optional):** Settings (the gear at the top) → **Sample preview** loads a fictional family in a temporary in-memory database. Leave it from the same place; nothing is saved.
2. **Set up your family:** a fresh install starts with three placeholder people, *Me*, *Family member* and *Child*. Rename them or add people on the **Family** tab. The checklist on **Today** shows what is left to set up.
3. **Add records:** tap the capture button at the top to scan or import a document, or add medicines, labs, vaccines and visits by hand. Everything stays on the phone.
4. **Allow reminders:** grant notification permission, and exact-alarm access on Android 12+, so medicine reminders arrive on time.
5. **Optional:** add an AI key for document reading, or connect Google Drive for backup and two-phone sync. See [docs/SETUP.md](docs/SETUP.md).

> **Keep your data safe.** A debug build is signed with your computer's debug key. Installing a build signed with a different key (another computer, or a future official release) requires uninstalling, which deletes the app's data. Before switching, use the local export or set up Drive family sync so you can restore.

### For developers: tests

```sh
./gradlew :app:testDebugUnitTest          # JVM unit tests
./gradlew :app:connectedDebugAndroidTest  # instrumented tests, needs a running emulator
```

Run the instrumented tests on an emulator rather than a phone that holds real data; they install test builds and create test records.

## Optional integrations, bring your own

Nothing is bundled: no API keys, OAuth client IDs or secrets are in this repository.

- **AI document reading.** Claude is the default reader (your own Anthropic API key, entered in Settings). Gemini can be selected instead (your own Google AI Studio key, paid tier). Either way the result is a draft that you review before it is saved.
- **Google Drive backup, upload and two-phone sync.** You need your own Google Cloud project with the Drive API enabled, an OAuth consent screen, and an Android OAuth client for package `com.familyhealth.app` plus the SHA-1 of the key that signs your build (debug and release keys differ, so register each one you use). If you fork and change `applicationId`, register that package instead. Two-phone sync currently assumes both phones use the same Google account.

Step-by-step instructions are in [docs/SETUP.md](docs/SETUP.md) and [docs/integrations.md](docs/integrations.md).

## Privacy and security

- Your data stays on the device. There is no analytics and no server of ours; the app only talks to Anthropic, Google AI Studio or Google Drive if you configure them.
- The local database is encrypted with SQLCipher. API keys and secrets are stored using the Android Keystore.
- Exported sync bundles and Drive sync files are encrypted with a key derived from your family passphrase (Argon2id, AES-256-GCM). If you lose the passphrase, those files cannot be recovered.
- Android device backup is disabled (`allowBackup=false`) and cleartext traffic is off. An app lock (biometric or screen lock) is available.
- Never commit real medical records, keys or passphrases. Use only the labelled sample data for development and screenshots.

## Status

This is a work in progress. [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md) lists what is verified and the known gaps, including that two-phone sync is emulator-tested but not yet accepted on real phones. The original requirements are in [family-health-app-spec.md](family-health-app-spec.md).

## Disclaimer

This app is not a medical device and gives no medical advice. AI extractions can be wrong and always need human review. Growth charts and vaccination schedules are reference aids: check them with your doctor.

## Contributing

Issues and pull requests are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md). Never include real health information in an issue, pull request or screenshot. Report security problems privately as described in [SECURITY.md](SECURITY.md).

## Licence

The code is licensed under the [Apache License 2.0](LICENSE). Bundled third-party data and fonts, including the WHO growth tables (non-commercial use with attribution, under WHO's terms), keep their own terms; see [NOTICE](NOTICE).
