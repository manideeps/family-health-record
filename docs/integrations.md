# Android integrations

The integration layer performs real local encryption, HTTPS calls, Drive uploads, background extraction, alarms, notification actions, and PDF sharing. It does not create successful sample responses. External calls remain disconnected until the owner supplies a billed Gemini key and completes Google OAuth registration.

## Application setup

`HealthApplication.onCreate` must construct the Room repository, then install both runtimes:

```kotlin
val integrationRepository = repository as IntegrationRepository
val geminiSettings = GeminiSettings(this)
ExtractionRuntime.install(
    integrationRepository,
    ExtractionEngine(geminiSettings, GeminiApiClient()),
    DocumentInputPreparer(this),
)
ReminderRuntime.install(
    integrationRepository,
    ReminderAlarmScheduler(this),
    loggedByUser = { currentFamilyMemberName() },
)
ReminderNotifications.createChannels(this)
SearchablePdfRuntime.install(integrationRepository, SearchablePdfGenerator(this))
```

After capture has durably copied and hashed the original, enqueue extraction with:

```kotlin
PostCapturePipeline.enqueue(context, document.id, document.isBackfill, requestExtraction = userRequestedExtraction)
```

The pipeline first builds/search-indexes a PDF, then uploads it to Drive Inbox, while extraction runs independently. OCR gets three attempts; if it still fails, the chain uploads the immutable original rather than sacrificing remote durability. The extraction worker saves only `ExtractionStatus.DRAFT` and moves the document to `NEEDS_REVIEW`. It has no API that can confirm an extraction or activate a medication, order, inventory row, appointment, or reminder. A transient Gemini failure is retried through WorkManager at most three worker runs; HTTP 400 and authentication/configuration failures do not retry.

The manifest needs these receivers:

```xml
<receiver android:name=".integration.reminder.ReminderAlarmReceiver" android:exported="false" />
<receiver android:name=".integration.reminder.ReminderActionReceiver" android:exported="false" />
<receiver android:name=".integration.reminder.ReminderRescheduleReceiver" android:exported="false">
    <intent-filter>
        <action android:name="android.intent.action.BOOT_COMPLETED" />
        <action android:name="android.intent.action.TIME_SET" />
        <action android:name="android.intent.action.TIMEZONE_CHANGED" />
        <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
        <action android:name="android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" />
    </intent-filter>
</receiver>
```

The current manifest already declares Internet, notification, boot, and `SCHEDULE_EXACT_ALARM` permissions and a non-exported `FileProvider`. The provider must expose only `files/documents/` and `cache/exports/`; never expose a root path. Call `ReminderNotifications.createChannels` on startup. The scheduler uses one-shot alarms only, so a weekly medicine cannot accidentally become a repeating daily alarm. The domain materializer must create one occurrence per weekly date and include “once a week” in its message. Alarm delivery re-reads the reminder and suppresses terminal or missing reminders. Dose actions use the repository's idempotent reminder transaction.

## Gemini

`GeminiSettings` encrypts the API key with an AES-256-GCM key held in Android Keystore. Only ciphertext, IV, and non-secret configuration are stored in preferences. The caller should pass a disposable `CharArray`; it is cleared after storage.

Extraction stays disabled until the user explicitly attests that billing is enabled for the key. The Gemini Developer API does not expose a reliable endpoint that says whether an arbitrary API key is on the paid tier, so a successful tiny request validates the key but cannot replace this attestation. Settings should explain that paid-tier content is not used for product improvement, while free-tier content may be. No key or medical content is logged.

Model IDs are editable local configuration and must be explicit stable IDs. The verified defaults on 16 September 2026 are `gemini-3.5-flash-lite` for printed/text documents and `gemini-2.5-pro` for handwriting. `preview`, `experimental`, and `latest` IDs are rejected. The request uses `responseMimeType=application/json` with the current `responseJsonSchema` field. Schemas are supplied for lab reports, prescriptions, visit sheets, growth sheets, vaccine cards, bills, imaging reports, discharge summaries, and other documents.

The client sends `x-goog-api-key` directly to `generativelanguage.googleapis.com` over HTTPS with 60-second read/write limits. It retries only rate limits and server failures. HTTP 400 is terminal. Raw model JSON, model/version, prompt version, and token counts are retained for review.

## Google Drive

Google authentication and Drive authorization are separate flows. Request authorization only after the user chooses a Drive action. Use `Identity.getAuthorizationClient(activity)` for these scopes:

- `https://www.googleapis.com/auth/drive.file`
- `https://www.googleapis.com/auth/drive.appdata`

Pass `AuthorizationResult.accessToken` and its known expiry to `KeystoreDriveTokenProvider.update`. An expired token produces `DriveFailure.AuthorizationRequired`; UI should re-run the Google authorization flow. Configure the Google Cloud OAuth consent screen, Android client with package name and signing SHA-1, and Drive API. `play-services-auth` 22.0.0 is the version in the current Android authorization documentation; if the project remains on 21.5.0, verify `AuthorizationClient` on the target device before release.

Construct `DriveRestClient(tokenProvider)`, discover or create the visible `Family Health` root, then construct `DriveDocumentService(client, repository, rootFolderId)`. `uploadToInbox` streams the durable local file to `Inbox`, tags it with `documentId` and `contentHash`, and updates local Drive state only after Drive returns a file ID. It is idempotent: after a crash between remote upload and local state persistence, it searches the Inbox app property and reuses the remote file. `fileFromInbox` creates the person/year/category hierarchy, moves and renames the object, and records the final path.

Install `DriveUploadRuntime` with the repository, `RootDriveDocumentServiceProvider(client, repository)`, and `GoogleIdentityDriveAuthorizationRefresher(context, tokenProvider)`. The provider resolves the app-created root lazily after authorization, so it survives process recreation without holding an Activity. The refresher accepts an `AuthorizationClient.authorize` result only when it has no resolution; a worker never launches consent UI. Run `DriveUploadWorker.enqueue(context, id, replace = true)` after confirmation to move an Inbox object to its final folder. `PendingDriveUploadWorker.enqueue` recovers older pending rows and should run after interactive connection succeeds.

The product spec's original shared `appDataFolder/family.json` design cannot work. Google states that app-data files cannot be shared and the space is per user/app. Use it only for a device/account's private encrypted snapshots. Multi-account family membership, changelogs, and restore data must live as encrypted files in a visible app-created `_Sync` folder under the root folder explicitly shared with the other account. Plain medical documents remain visible for human access and Drive search, as specified.

`PassphraseBackupCipher` encrypts offline sync bundles using a versioned AES-256-GCM envelope with a passphrase-derived key. New envelopes use version 2, whose key comes from Argon2id (3 iterations, 64 MiB, parallelism 1, 32-byte key) computed with BouncyCastle's pure-Java `Argon2BytesGenerator`, so it runs on Android without native code. Version 1 envelopes (PBKDF2-HMAC-SHA256, 600,000 rounds) still decrypt. Until 2026-11-03 version 2 used argon2-jvm, whose JNA natives do not load on Android; envelopes written by it remain byte-compatible (fixtures in `app/src/test/resources/backup/`).

The nightly encrypted DB-snapshot backup (`BackupWorker`, `EncryptedBackupService`) was retired on 2026-12-06: nothing could restore its snapshots, and two-phone sync checkpoints (`integration/sync/checkpoint`) now cover restore. `HealthApplication` cancels the old `nightly-encrypted-backup` periodic work at every start. Snapshot files that older builds uploaded to `appDataFolder` or `_Sync` are left in Drive.

Deleting a document soft-deletes it (`softDeleteDocument`); `DriveTrashWorker` then sweeps deleted documents and moves each Drive file, keeping its name, into `Family Health/_Trash/` (never Drive's own trash). A `drivePath` starting with `Family Health/_Trash/` marks a document as done, so there is no new `DriveState`. Either phone can do the move; the sweep runs on Drive connect, at app start, after an in-app delete, and when a document leaves the list while the app runs.

## PDF export and sharing

`VisitSummaryPdf.create` writes an A4 PDF under `cache/exports`. `shareIntent` uses the app's non-exported `FileProvider`, a content URI, `ClipData`, and temporary read permission. It rejects files outside that export directory. QR labels encode only person name, DOB and prepared date; explicit Save to Drive uploads to Person/Year/Summaries when Drive is connected.

`VaccineCardBuilder` selects by explicit person ID and includes only confirmed `GIVEN` immunizations with a recorded date; due, skipped and pending review drafts are excluded. `VaccineCardPdf` paginates long histories, labels sample preview exports, and shares through the same export directory and `FileProvider` path as visit summaries.

## Current boundaries

- Google OAuth consent, SHA-1 registration, paid Gemini billing, exact-alarm special access, and notification permission require owner/user action on a real device.
- `DriveRestClient` uploads content with streaming request bodies but does not yet implement Drive resumable-session checkpoints for very large files.
- Image OCR uses ML Kit Latin recognition and embeds an invisible Helvetica text layer. Non-Latin scripts remain in `ocrText` when ML Kit recognizes them, but glyphs unsupported by the built-in PDF font are omitted from the PDF text layer until a Unicode font is bundled.
- Snapshot retention (keep 14), changelog merge, conflict history, and download/restore orchestration remain repository/sync work. The encrypted upload and restore primitives are present.
- PDF output is a concise one-page text summary; trend mini-charts and QR rendering remain UI/export enhancements.
