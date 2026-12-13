# Local and owner setup

This is a native Android Kotlin/Compose project. The source currently targets Android SDK 36, supports API 29+, and requires Java/Kotlin 17.

## Build and test locally

Install JDK 17, Android Studio, Android SDK Platform 36, and the SDK 36 build tools. From the repository root:

```sh
java -version
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

The instrumentation command needs a running emulator or USB device. Use an API 36 emulator where available, unlock it, and check that it is visible before running the command:

```sh
adb devices
adb shell getprop ro.build.version.sdk
```

The acceptance ledger (`docs/ACCEPTANCE.md`) records the remaining product gaps.

For the debug OAuth fingerprint, either use the Gradle report:

```sh
./gradlew signingReport
```

or print the standard debug keystore directly:

```sh
keytool -list -v -alias androiddebugkey -keystore "$HOME/.android/debug.keystore" -storepass android -keypass android | rg 'SHA1:'
```

Register the SHA-1 from the debug variant together with package/application ID `com.familyhealth.app`. A release build will have a different signing certificate and must be registered separately before release testing.

## Gemini extraction setup

Create the Gemini API key in the owner’s Google AI Studio project (Generative Language API) and enable paid billing for that project. Do not paste Agent Platform or Vertex AI keys; those are rejected by `generativelanguage.googleapis.com`. In the app, open Settings (the gear at the top) → AI document reading, paste the key, keep the paid-billing attestation checked only when it is true, and choose Verify and save. The app makes a small validation request via `GeminiKeyVerifier` (a plain ping, not a JSON schema probe), stores the key in Android Keystore-backed encrypted preferences, and clears the in-memory character array.

The current source defaults are:

- printed/text documents: `gemini-3.5-flash-lite`
- handwritten documents: `gemini-2.5-pro`

The model IDs are editable, but the app rejects preview, experimental, latest, and otherwise non-explicit IDs. The Gemini Developer API does not provide a reliable billing-status endpoint for an arbitrary key, so the paid-tier checkbox is an owner attestation in addition to the small key-validation request. No key or medical content belongs in source control or logs.

## Google Drive setup

In Google Cloud, enable the Drive API, configure the OAuth consent screen, and create an Android OAuth client for package `com.familyhealth.app` with the appropriate debug or release SHA-1. The app requests only:

- `https://www.googleapis.com/auth/drive.file`
- `https://www.googleapis.com/auth/drive.appdata`

Use Settings (the gear at the top) → Backup & Drive → Connect Google Drive on a real device. The app creates or reuses a visible `Family Health` folder and uploads captured originals/searchable PDFs to `Inbox` before filing confirmed documents. OAuth consent, network access, and Drive account permissions are external prerequisites; a local “Connected” label is not proof of a successful upload until a real file appears in Drive.

Family sync and restore use an encrypted `_Sync` folder inside `Family Health/`: both phones sign in with the same Google account, exchange encrypted change chunks, and restore from encrypted checkpoints after a reinstall. This is built and emulator-tested; real-phone acceptance is pending, see `docs/ACCEPTANCE.md`.

## Backups and reminders

After Drive is connected, set up family sync in Settings → Backup & Drive → Family sync and choose a family passphrase. Sync data is encrypted with a key derived from it; losing the passphrase means the sync data and checkpoints cannot be decrypted. (The older nightly database snapshot was retired.)

On Android 13+, grant notification permission. On Android 12+, grant exact-alarm special access if precise reminders are required. Battery-optimization/autostart guidance for device-specific Android variants and a full emulator reminder journey are still setup/verification work.

## Data handling

Use synthetic, explicitly labeled demo records for development. Keep real medical records, API keys, OAuth client secrets, family passphrases, and access tokens out of source control and logs. The app’s local originals and structured data remain available offline while Gemini or Drive is disconnected.
