# Two-phone sync plan (spec Phase 5, §6.17)

Status: **approved direction; built and emulator-tested, real-phone acceptance pending (see `docs/ACCEPTANCE.md`).** On 2026-12-04 the owner chose **option B: sync through the owner's main Google account on both phones**. The advisor reviewed this plan and its corrections are folded in. It replaces the transport part of spec §6.17, which cannot work as written (see "Why the spec's design fails").

## Goal (spec acceptance)

- A second phone signed in to the family sees all people, documents and plans within one sync cycle, with no manual export or import.
- A dose logged on phone A appears on phone B within 15 minutes when both are online. B's pending reminder for that dose is dismissed.
- Wiping one phone and reinstalling restores all people, plans and results. The only manual steps are signing in and entering the family passphrase.

## What exists today

Evidence: code trace and advisor review, 2026-12-04.

- **Change log.** Every repository write appends a `change_log` row (`RoomHealthRepository.appendChange` ~:2688). The row holds `deviceId`, a local autoincrement `sequence`, `lamport`, `entityType/Id`, and usually the whole entity as JSON.
- **Manual encrypted bundle:**
  - Settings → Export/Import.
  - `ChangeLogSyncCodec` (gzip + `FHVB` envelope with Argon2id/AES-GCM).
  - `ChangeLogMerger` (whole-row last-writer-wins, append-only `DoseEvent`/`InventoryEvent`, soft-delete precedence, dual-edit notice).
  - `ChangeLogApplier` (32 entity types) and `SyncStateStore` (per-device cursors).
- **Drive is upload-only:**
  - `DriveRestClient` uses OkHttp REST with Identity `AuthorizationClient` and the `drive.file` + `drive.appdata` scopes.
  - Nothing downloads, calls `changes.list`, or reads a membership file. `listChildren` ignores pagination.
  - `shareFolderWithWriter` and `restoreSnapshot` have no callers.
  - No request pins a Google account.
- **Snapshots don't travel.** The nightly snapshot is a SQLCipher `VACUUM INTO` copy keyed per device, so no other phone can read it.

## Why the spec's design fails

Sources: Google Drive and Cloud documentation (research notes, 2026-12-04).

1. **`appDataFolder` is private to one app in one account and can't be shared.** Google also deletes it when the user disconnects the app from Drive. `family.json` and the changelogs therefore cannot live there if two different accounts must read them.
2. **`drive.file` grants per-file access.** It covers files that the app's Cloud project created in that account, or files the user picks. When the owner shares a folder with the second adult, the second adult's copy of the app still can't see it, and Google documents no folder-level grant.
3. **The full `drive` scope is restricted.** Production use needs verification plus a yearly security assessment. While a project is in "Testing" status, grants **expire every 7 days**, which breaks unattended sync.
4. **Without a server there is no refresh token.** Background work depends on `authorize()` succeeding silently with a 1-hour access token.

## Decision needed: which Google account does sync use?

| Option | How it works | Pros | Cons |
|---|---|---|---|
| **A. Dedicated family Google account** (recommended) | A new Google account just for the app. Both phones add it and authorize the app with `drive.file` + `drive.appdata`. Sync files and documents live in its Drive. Personal accounts can be given view access to the `Family Health/` folder from the Drive website. | Non-sensitive scopes only: no Google verification and no 7-day expiry once the Cloud project is "In production". Both phones see the same files, because `drive.file` is per Cloud project within one account. Simplest code. | One more account (15 GB free). Its password goes on both phones, though it holds only this app's data. Needs 2-step verification. |
| B. Owner's own account on both phones | Same as A, using the owner's personal account. | No new account. | Puts the owner's whole Google account (Gmail, Photos) on the second adult's phone. Not recommended. |
| C. Each person's own account, full `drive` scope | Owner shares `Family Health/` with the second adult, and both apps use the restricted `drive` scope. | Personal accounts, as the spec intended. | Re-consent every 7 days in Testing, or verification plus a yearly security assessment. Background sync stalls whenever consent lapses. |
| D. Each person's own account, `drive.file` + Picker | Per-file picker grants. | Least access. | Every new file from the other phone needs a manual pick. Unworkable. |

**Decision (owner, 2026-12-04): option B, the owner's main Google account.** Technically it works the same as A, and the rest of this plan applies unchanged with "family account" read as "the owner's account".

What B means in practice:
- The `Family Health/` folder that the app already created in the owner's Drive, with every document uploaded so far, becomes the sync home. No migration is needed.
- The second adult's phone must have the owner's Google account added to it. That gives the phone access to the owner's whole account (Gmail, Photos and the rest), not just this app. The owner accepted this.
- Make sure 2-step verification is on.
- On the second adult's phone, turn off sync for that account's other Google apps where possible.
- Pinning the account (`setAccount` plus the `about.get` email check) matters even more here, because the second adult's own account will be on the same phone.

## Target design (option A)

- **Drive is a transport, not the source of truth.** Each phone's Room DB stays authoritative (offline-first).
- **What lives under the visible `Family Health/_Sync/` folder:**
  - **`family.json`** holds the family id and **family salt**, which stay in plain text, plus the encrypted member list (device id, display name, joined at) and the minimum schema version.
  - **`changes/<originDeviceId>/<originSeqStart>-<originSeqEnd>.fhsync`** holds **immutable** encrypted chunks.
    - Each device writes **only its own rows** into its own folder and never edits a file after upload.
    - Each chunk header carries `schemaVersion`.
    - Names are deterministic, so a re-upload of the same range is detected and skipped.
  - **`checkpoints/<deviceId>/<yyyyMMdd-HHmm>.fhsnap`** holds an encrypted **logical** snapshot: a JSON export of all entities, the per-origin sequence vector it covers, and `schemaVersion`. 14 are kept per device. This replaces the SQLCipher copy.
- **Documents** keep today's visible layout (`Inbox/`, `<Person>/<Year>/<Category>/`), stored as plain files so Drive search works; the spec accepts this. Other phones download a document by `driveFileId` when it is opened.
- **Encryption:**
  - The family key is derived **once per phone**: Argon2id over the passphrase and the family salt from `family.json`.
  - The **key**, not the passphrase, is kept in the Keystore.
  - Each chunk and checkpoint uses AES-256-GCM with a random nonce. Its Drive path (`deviceId/range`) is the AAD, so a chunk can't be replayed under another path.
  - The per-file Argon2id `FHVB` format stays only for manual bundles and old backups.
- **Pinned account.** The email of the account granted at setup is stored. Every `AuthorizationRequest` passes `setAccount(...)`. Before writing, a push checks the `about.get` email against the account recorded at setup, so a phone holding two accounts can never write to the wrong Drive.
- **Push:**
  - A WorkManager job runs every 15 minutes on network, plus an expedited push after a confirm or a dose log.
  - It uploads the device's own unsent rows as a chunk.
  - The push cursor advances **only after Drive confirms the upload**.
- **Pull:**
  - Runs on app foreground, every 15 minutes, and after a push.
  - Lists `changes/*/` with pagination (or uses `changes.list` with a saved page token). Downloads and decrypts chunks above each origin's applied cursor, then applies them in `(hlc, deviceId, originSequence)` order inside a transaction that also stores the cursor.
  - A chunk with a newer `schemaVersion` is not applied; the phone shows "Update the app to keep syncing".
  - Rows that can't be applied yet go to a **parked** table and are retried, for example a delete or patch that arrives before its create from another phone. The cursor never skips over a lost change.
- **Auth failure:** if silent `authorize()` needs the user, the worker stops. A quiet "Reconnect Drive" notification and a Settings banner appear, and changes queue locally.

## Stages

Each stage is worker-sized and carries its own tests. Stages that can run in parallel are marked ∥.

**S0a. Fix the sync engine's data-loss paths (no network).** This lands before anything runs automatically.

1. **Own rows only.** Export or push only rows where `deviceId = self`. Store each row's `originSequence` separately from the local primary key, or keep applied remote rows out of `change_log`. Never apply a row whose `deviceId == self`.
   - Today's export relays other phones' rows under local sequence numbers, which corrupts a peer's cursor. With a third device, rows below the cursor can be skipped silently.
   - Own rows echo back, get re-applied and re-logged, and the log grows on every round trip.
2. **The cursor never skips.** `Unsupported` and `MissingLocal` results are parked rather than counted as applied. Add a `schemaVersion` gate.
3. **Applier coverage:**
   - Fix symptoms, which are logged as `SymptomEntry` while the applier expects `Symptom`, so they never sync.
   - Add `DocumentPage`.
   - Cover all 12 DELETE sites in the repository; today only 9 types can be soft-deleted.
   - Partial patches update the audit stamp.
4. **Tests:** an applier test per entity type, an A→B→A echo test, and a three-device relay test.

**S0a, status (2026-12-04): built, uncommitted; fixes 1–3 below applied (unit 668/668), device run still owed.** Origin sequences, own-rows-only export, parked changes, a schema gate and full applier coverage are in. The advisor's follow-ups (S0a-fix):

1. **Reset old applied cursors once at v21 (must-fix).** Older imports set them from relayed sequence numbers, which can be inflated and would drop real rows.
2. **DELETE merges must see soft-deleted rows.** Drop the `deleteLogged` shortcut. Use last-writer-wins on the real audit, so an out-of-order delete can't resurrect a record.
3. **Indexed `DocumentPage` lookup by id.**

Rules recorded from the review:
- **Bump the Room version whenever any synced `@Serializable` model changes,** even without a schema change. The sync gate keys on the Room version, and a peer on an older build would otherwise silently drop the new field family-wide.
- **Device-local fields are never truth on another phone:** `DocumentPage.localPath`, `Document.originalLocalPath` and `searchablePdfPath`. S5 must stop a remote UPSERT from overwriting a working local path.
- **Rebuild the search index on apply:** the receiver's `documents_fts` isn't updated when documents are applied. S5 should do this, or S0a-fix if cheap.
- **Bundles grow until S2:** manual export now re-sends the whole own history every time, because the acknowledged cursor moves only after a Drive-confirmed push.

**S0b. Make merges order-correct.**

1. **Persisted hybrid logical clock.** It replaces the wall-clock-seeded, unpersisted lamport and merges with `max(local, remote)` on receive.
2. **Winning version per row.** Each row's winning `(hlc, deviceId)` is stored as two new columns in the embedded `AuditStamp`. This was chosen over a side table because the applier already holds the entity, so no 32-way switch is needed. Merges compare clock to clock, not lamport to `updatedAt`.
3. **Stock counts are computed, not copied.** `InventoryItem.quantityOnHand` is recomputed from the append-only `InventoryEvent`s on apply, so two offline dose logs never lose a decrement.
4. **Reminder schedules are derived state.** Each phone regenerates schedules locally, and only state transitions (done, snoozed, dismissed) sync, by deterministic reminder id. This removes the unlogged `deleteScheduledReminders` hard deletes that would leave ghost notifications. It also delivers most of S6.
5. **Convergence property test.** Two or three in-memory repositories perform random operations, exchange chunks in random order with duplicates, echoes and skewed clocks, and must end identical.

**S0b design (advisor-reviewed 2026-12-04).** Room and sync schema v22 for all of it. No intermediate B1–B3 build goes on the phone, because the gate can't tell them apart.

- **B1. Clock and row version.**
  - `SyncClock`:
    - `tick() = max(prev+1, wall)`; `observe(remote) = max(prev, remote)`, run for every processed remote change, whatever its outcome.
    - The last tick is persisted in `app_meta` inside `appendChange`'s transaction.
    - The seed is `max(wall, persisted, MAX(change_log.lamport), MAX(sync_parked.lamport), MAX(hlc) over audited tables)`. Without this, a restored or joining phone, whose log starts empty, would start behind.
  - `AuditStamp` gains `hlc` and `hlcDevice`.
    - A local write uses one tick for both the row's `hlc` and the change's `lamport`.
    - `appendChange` takes an explicit lamport parameter with no default.
  - The applier stamps `hlc`/`hlcDevice` from the change (not from the patch JSON) on every apply.
  - The merger compares `(lamport, deviceId)` against `(hlc, hlcDevice)`, deletes included.
  - `dualEditNotice` compares lamport with hlc.
  - Migration backfill:
    - `hlc` and `hlcDevice` come from the newest `change_log` row for the entity. Losers are never logged, so that row is the winner.
    - Rows with no log row fall back to `updatedAt`/`updatedBy`.
  - Document partial patches (status, errorCode, searchablePdfPath, driveState) become full-row upserts. Otherwise edits to different fields diverge under whole-row last-writer-wins.
  - The applier keeps the local values of device-local path fields: `DocumentPage.localPath`, `Document.originalLocalPath` and `searchablePdfPath`.
- **B2. Stock = `openingBalance` + sum of events.**
  - `InventoryItem.openingBalance` is a last-writer-wins field. Absolute sets (stock editor, inhaler counter sync) rewrite it as `target - sum(events)`; deltas stay as events.
  - `quantityOnHand` is the raw sum, recomputed after every write and apply. The UI clamps it at 0 for display.
  - Migration: `openingBalance = quantityOnHand - sum(events)`. A one-time full item upsert in `initialize()` makes the phones converge on one opening value.
  - The event patch carries `doseEventId`.
- **B3. Derived reminders.**
  - SCHEDULED rows are derived locally on each phone: create, regenerate and `deleteScheduledReminders` are never logged.
  - Every state transition, including an undo that reopens a reminder, logs the full Reminder row.
  - The applier inserts a missing row and applies last-writer-wins to an existing one.
  - A full upsert with state SCHEDULED from schema 21 or older is dropped as derived.
  - `reconcileImportedDose` stamps the reminder with the DoseEvent change's `(lamport, deviceId)`.
  - The duplicate state patch in `recordDoseAction` is removed.
- **B4. Convergence property test (androidTest).**
  - Three repositories, each with its own `SyncStateStore` context, and skewed clocks.
  - Seeded random operations and deliveries, including duplicates and out-of-order bundles.
  - The canonical dump of synced tables must be identical on all three. SCHEDULED reminders and device-local fields are excluded, nothing may be left parked, and the stock invariant must hold.

**S2c–S6 design (advisor-reviewed 2026-12-05).**

- **Ledger (W1):**
  - `RepositorySyncLedger` over the repository: `ownChangesAfter` gets a LIMIT, and `importSyncBundle(bundle)` is split out of the file-based import.
  - Import and the checkpoint build run one at a time behind a process mutex.
  - Applied cursors only move forward, via `max(existing, new)`.
  - A restore bumps the data revision, so the UI and the reminder reconciler see it.
- **Checkpoint (W2, W4):**
  - Contents:
    - one synthetic versioned UPSERT per synced row, soft-deleted rows included;
    - all DoseEvent and InventoryEvent rows, plus the DoseEvent DELETE tombstones (otherwise an undone dose can come back on a restored phone);
    - the parked rows;
    - the per-origin vector.
  - The JSON is streamed into gzip, so a large vault doesn't need one big string.
  - It is written after `createFamily` (before reporting Done), and after a sync when the newest one is more than 24 h old. 14 are kept per device.
- **Join and restore are the same path (W4):**
  - Pick the newest compatible checkpoint and apply it without logging rows, then set the cursors to `max(existing, vector)`.
  - A `restorePending` flag blocks the worker until the restore finishes, and the restore can resume after the app is killed.
  - If no checkpoint exists, ask the user to open Family sync on the first phone and tap Sync now.
  - Retiring the old device id is best effort.
- **Triggers (W3):**
  - `syncSoon` uses KEEP with a 20 s debounce, plus a "dirty since run started" flag that re-enqueues once. REPLACE would cancel running syncs under a stream of writes.
  - Sync also runs when the app comes to the foreground, and does a short pull when a reminder alarm fires (W7).
- **Fresh joiner (W5):** don't seed the placeholder people ("Me", "Family") on a phone that joins, or soft-delete untouched ones on join.
- **Documents (W6):**
  - A path is local only if `File.isFile`; path strings are the same on every phone.
  - Download by `driveFileId` and check the hash.
  - If the other phone hasn't uploaded the file yet, show "Waiting for the other phone".
  - Page files are never uploaded, so re-render pages from the original or block page editing while a page file is missing.
  - `documents_fts` is updated on apply.
- **Compaction** of old chunks is deferred.

**Status 2026-12-05 (overnight).** W1a, W1b, W2, W3, W4, W6 and B4 are built and committed; W5 is folded into W1b (untouched starter people are dropped after a restore, never before). B4's property test found four divergences, fixed under schema 25 after an advisor review:
- removals log the whole row, so a removed row has the same content everywhere;
- stock events log the whole event (note and time);
- the logging phone creates the DONE reminder row for a slot it never materialized; an undo of an earlier-day slot reopens it as DISMISSED;
- two phones logging one slot keep both dose events everywhere; the one first by `(loggedAt, id)` holds the unique keys (`DoseSlotKeys`), and an undo reopens the reminder only when no taken or skipped dose is left.

Remaining: S1 and S7 (Cloud console setup, sign-in and a run on real phones), and compaction.

**S1. Account and Drive experiment (owner involved, about 1 hour of their time).** ∥ with S0a/S0b. Start it now.

1. **Account setup.** The owner confirms that 2-step verification is on for the main account. They set the Cloud project's OAuth consent to **In production** with only `drive.file` and `drive.appdata`; if it is in Testing, grants expire every 7 days. The owner does every sign-in; passwords are never entered by automation. Check that the existing `Family Health/` folder and its `drive/root_id` are reused, not duplicated.
2. **Signing key.** Record the SHA-1 of the keystore that signs the APK, confirm it matches the registered Android OAuth client, and back that keystore up outside the repo. A lost key means installed copies can no longer be updated.
3. **Checks on the emulator with two accounts present:**
   - Two app instances on the family account read each other's `_Sync` files.
   - `setAccount` pinning picks the right account.
   - A tiny logging worker gets a token silently, and still does after 8 days.
   - Time the Argon2id cost once on the emulator.

**S2. Transport and checkpoints.** The interface and fake are ∥ with S0b, which touches different files.

- A `SyncTransport` interface with a Drive implementation and an in-memory fake.
- `DriveRestClient`: download (`alt=media`), pagination, `about.get`, and account pinning.
- Family key derivation and the new chunk/checkpoint format.
- Push and pull workers with retries and backoff, and the "Reconnect Drive" path.
- **Checkpoint writer** (nightly, logical JSON).
- **Chunk compaction:** trash chunks older than 14 days once a checkpoint from every member covers them.
- The manual bundle stays as an offline fallback.

**S3. Family setup and join.**

- **Owner:** set the passphrase, which creates the salt and `family.json`, then follow the "add the second phone" steps.
- **Second phone:**
  1. Add the family account and enter the passphrase.
  2. Pick the **single newest** checkpoint and seed the per-origin cursors from its sequence vector.
  3. Apply every device's chunks above those cursors, with progress shown.
- **Settings → Family devices:** name, last sync, remove device.

**S4. Restore after reinstall.**

- Same path as join. The reinstalled phone gets a new device id, and its old id is marked retired.
- Acceptance test: wipe the app's data on the **test emulator only**, reinstall, restore, and compare entity counts and hashes.

**S5. Documents on the other phone.**

- Opening a document whose file isn't local downloads it by `driveFileId`, checks `contentHash`, caches it, and shows a thumbnail first.
- `originalLocalPath` becomes device-local and is never synced as truth.

**S6. Cross-phone dose dismissal within 15 minutes.**

- An expedited push after a dose log. The peer's pull applies the reminder state transition, and the reconciler cancels the notification.
- End-to-end test with two app instances on the fake transport.

**S7. Acceptance and hardening.**

- Two-device acceptance on the emulator plus a real phone, measuring dismissal time.
- A sync status line, last synced time, and a "Pause sync" switch in Settings.
- Update spec §6.17 and `ACCEPTANCE.md` to match this document.

## Risks and mitigations

| Risk | Mitigation |
|---|---|
| A divergent merge corrupts family records | Fixes in S0a and S0b, plus the convergence property test (echo and three-device cases). Checkpoints are kept 14 deep. Sync never hard-deletes. "Pause sync" switch. |
| The phones run different app versions | `schemaVersion` gate, parked rows, and an "Update the app" prompt. Nothing is silently dropped. |
| Clock skew between phones | Hybrid logical clock. The wall clock is used only for display. |
| Wrong Google account written | Pinned account plus an `about.get` email check before every write. |
| Passphrase lost | Structured sync history is unrecoverable, but documents and CSVs in the visible folder stay plain (spec). The setup screen says so. |
| Silent auth stops working | "Reconnect Drive" prompt and last-synced time. Changes queue locally. |
| Signing key lost | Back up the keystore in S1, outside the repo. |
| Family account compromise | 2-step verification. Payloads are encrypted with the family key, and the passphrase is never in Drive. |

## Out of scope

Live collaborative editing. A merge UI (the spec uses a history note instead). More than three devices. iOS. Any server.
