# Family Health Record — Product & Technical Spec

Working name: **Family Health Record** (final name to be decided).
Version: 1.0 draft, 16 Sep 2026.
Platform: Android native (Kotlin, Jetpack Compose). AI extraction: Google Gemini API (paid tier).
Audience of this document: contributors. It is the original product specification; later decisions are noted inline.

---

## 1. What this app is

A private, family-only health record app for one household. It replaces the plastic folder of prescriptions, lab reports and vaccine cards with a phone app that:

1. Stores every medical document (photo, PDF) safely, backed up to the family's own Google Drive in a folder structure a human can browse and search.
2. Reads those documents with Gemini and turns them into structured data (lab values, medicines, vitals, growth numbers, vaccine entries, doctor's TODOs) after a human confirms the extraction.
3. Reminds the family about medicines, supplements, tests to do before a doctor visit, vaccines due, and medicines running out.
4. Shows trends (lab values against medicine changes and symptoms; a child's growth on WHO percentile curves).
5. Produces a one-page summary to show or send to a doctor.

It is designed for a household where two adults share care, for example one adult on a weekly high-alert medicine and a young child, but nothing in the design is limited to that.

### 1.1 Goals

- Zero data loss. Every captured page is durable before anything else happens to it.
- AI drafts, human confirms. No extracted value becomes a reminder, a chart point or a "current medicine" without a person tapping confirm.
- Useful without the app. The Drive folder and the exported CSV/JSON must make sense on their own if the app is ever abandoned.
- Works offline. Capture, view, log doses and get reminders with no network. Extraction and sync catch up later.
- Works for a multi-week backfill of old paper without nagging or confusion.

### 1.2 Non-goals (v1)

- No multi-family / multi-tenant server. No accounts other than the family's Google accounts.
- No iOS.
- No medical advice, dose calculation beyond what a doctor wrote, or drug interaction checking.
- No ABHA/ABDM integration (data is shaped so it can be added later).
- No live collaborative editing; sync is eventual.

---

## 2. Users and devices

| User | Role | Devices | What they do most |
|---|---|---|---|
| Owner | Admin, main data entry | Android phone | Capture documents, confirm extractions, backfill, set up reminders |
| Second adult | Full member | Android phone | Get reminders, log their own doses and symptoms, log child's doses, capture documents |
| Young child | Person record only | — | — |

Both adult phones are full peers: either can capture, confirm, log and edit. Any person record can be viewed and edited from either phone.

---

## 3. Platform and stack

| Layer | Choice | Notes |
|---|---|---|
| App | Kotlin, Jetpack Compose, Material 3 | minSdk 29, target latest stable |
| Local DB | Room over SQLite | Source of truth on each phone |
| Background work | WorkManager (extraction, sync, backup) + AlarmManager exact alarms (reminders) | See §6.18 |
| Camera / scanning | ML Kit Document Scanner (crop, deskew, multi-page, PDF out) | Free, on-device |
| On-device OCR | ML Kit Text Recognition v2 | Used only for text-layer fallback and pre-classification; not for handwriting |
| AI extraction | Gemini API, paid tier, user's own API key | §7 |
| PDF | PdfRenderer (render pages), PDFBox-Android (text layer extraction, searchable PDF output) | |
| Cloud | Google Drive REST API via Google Sign-In | Scopes: `drive.file` (files the app creates) + `drive.appdata` (hidden DB backups). No broad Drive scope. |
| Charts | Compose Canvas (custom) or Vico | Growth curves need custom drawing anyway |
| DI / arch | Hilt, MVVM + use-cases, unidirectional state | |
| Secrets | Android Keystore + EncryptedSharedPreferences for API key and Drive tokens | |

Architecture is offline-first: UI reads Room via Flows; every write goes to Room and to an append-only change log; sync and backup consume the change log (§6.17).

---

## 4. Core concepts (glossary)

- **Person** — a family member with their own timeline. Everything belongs to exactly one Person.
- **Document** — one captured file (one or more pages): a prescription sheet, a lab report PDF, a growth sheet, a vaccine card, an X-ray report, a bill. Immutable once confirmed. Always kept as the original.
- **Extraction** — the structured JSON Gemini produced for a Document, plus the human-corrected version. Many Extractions may exist per Document (re-runs); one is "accepted".
- **Visit** — one consultation with a doctor on a date. Holds findings, vitals, the doctor's notes, the prescription and the plan for the next visit.
- **Appointment** — a planned future visit (date may be approximate).
- **Order** — one thing the doctor asked to have ready for an Appointment: a lab test, an imaging study, a document to bring, or a note. Has a status and, when done, a link to the fulfilling Document.
- **Lab Report / Lab Result** — a Document of type lab report and the individual analyte values in it, normalized against the **Lab Test Catalog**.
- **Prescription / Prescription Item** — what a doctor wrote; one row per medicine. Historical record.
- **Medication Plan** — the *active* schedule derived from a Prescription Item after confirmation: what to take, how much, when, until when. Drives reminders and inventory.
- **Dose Event** — one taken / skipped / snoozed record, with who logged it.
- **Inventory Item** — stock of one medicine (tablets, ml, puffs, drops) with expiry.
- **Backfill mode** — capture state for historical paper: history only, never creates reminders, orders or inventory.
- **Episode** — an optional grouping (e.g. "Nov 2025 fever", "Insurance claim Q1") tying documents, visits and bills together.

---

## 5. Data model

Room entities. All tables have `id` (UUID string), `createdAt`, `updatedAt`, `updatedBy` (deviceId), `deletedAt` (soft delete). Timestamps are epoch millis UTC; dates that are calendar dates (visit date, sample date) are stored as ISO `yyyy-MM-dd` strings with an `approx` flag where noted.

### 5.1 People and contacts

```
Person
  id, name, nickname, dateOfBirth, sex (F/M/other), bloodGroup?, photo?,
  isChild (derived from DOB, but overridable), notes
  heightUnit = cm, weightUnit = kg, tempUnit = F (per-person display prefs)

Allergy
  id, personId, substance, reaction?, severity (mild/moderate/severe), source (stated/doctor), notes

Condition
  id, personId, name (e.g. "Rheumatoid arthritis"), sinceDate?, status (active/resolved), notes

Doctor
  id, name, specialty, phone?, facilityId?, notes, defaultLeadDaysForTests = 7

Facility
  id, name, type (hospital/clinic/lab/pharmacy/imaging), address?, phone?, mapsUrl?

EmergencyCard (one per person, derived + editable)
  personId, showBloodGroup, insuranceProvider?, insuranceNumber?, emergencyContacts[], extraNotes
```

### 5.2 Documents and extraction

```
Document
  id, personId, type (PRESCRIPTION | LAB_REPORT | VISIT_SHEET | GROWTH_SHEET | VACCINE_CARD |
       IMAGING_REPORT | DISCHARGE_SUMMARY | BILL | OTHER),
  title, docDate (yyyy-MM-dd), docDateApprox (bool), docDatePrecision (DAY|MONTH|YEAR),
  doctorId?, facilityId?, visitId?, episodeId?,
  source (CAMERA | SHARE_SHEET | FILE_PICKER | DRIVE_IMPORT), isBackfill (bool),
  status (CAPTURED | EXTRACTING | NEEDS_REVIEW | CONFIRMED | FAILED),
  contentHash (sha256 of original bytes), pageCount, originalMime,
  localPath (original), searchablePdfPath?, ocrText? (for search),
  driveFileId?, drivePath?, driveState (PENDING | UPLOADED | INBOX | FILED)
  tags[]

DocumentPage
  id, documentId, index, localPath, width, height, rotation

Extraction
  id, documentId, model (e.g. "gemini-3.1-pro-preview"), modelVersion?, promptVersion,
  runAt, inputTokens, outputTokens, costMicros?,
  rawJson (exactly what the model returned), correctedJson (after human edits),
  fieldConfidence (map path -> 0..1), status (DRAFT | ACCEPTED | REJECTED),
  secondOpinionJson? (optional second model), disagreements[] (field paths)
```

### 5.3 Visits, appointments, orders

```
Visit
  id, personId, doctorId?, facilityId?, date, reason?, complaint?, doctorNotes?,
  findings (free text), vitalsSnapshot? (link to Vital rows recorded at visit),
  prescriptionId?, nextAppointmentId?, documentIds[], episodeId?

Appointment
  id, personId, doctorId?, date (yyyy-MM-dd), dateApprox (bool), status (PLANNED | BOOKED | DONE | CANCELLED),
  sourceVisitId? (the visit at which it was planned), leadDaysForTests (default from doctor),
  notes, reminderIds[]

Order
  id, appointmentId, personId, kind (LAB_TEST | IMAGING | BRING_DOCUMENT | NOTE),
  labTestCode? (catalog code or panel code), freeText, fasting (bool), turnaroundDays (from catalog),
  status (PENDING | BOOKED | DONE | SKIPPED), fulfilledByDocumentId?, fulfilledAt?, sourceDocumentId?

StandingOrder
  id, personId, doctorId?, labTestCode, everyDays (e.g. 90), lastDoneAt?, active
```

### 5.4 Labs

```
LabTestCatalog  (bundled seed + user additions)
  code (e.g. "CRP", "ESR", "HB", "ALT"), loinc?, displayName, category (Inflammation/Haematology/Liver/Kidney/…),
  canonicalUnit (e.g. "mg/L"), altUnits[{unit, factorToCanonical}], valueType (NUMBER | TEXT | RATIO),
  isPanel (bool), panelMembers[] (codes), defaultTurnaroundDays, fastingRequired (bool),
  chartable (bool)

LabTestAlias
  id, facilityId? (null = global), aliasText (as printed by lab), code, unitAsPrinted?

LabReport
  id, personId, documentId, facilityId?, sampleDate, reportDate?, orderedBy?, labRefNo?

LabResult
  id, labReportId, personId, code, valueNumber?, valueText?, unitAsPrinted, valueCanonical?, unitCanonical,
  refLow?, refHigh?, refText? (as printed), flag (LOW | NORMAL | HIGH | ABNORMAL_TEXT | UNKNOWN),
  sampleDate (denormalized), confidence, verified (bool)
```

### 5.5 Medicines

```
MedicineCatalog  (bundled seed of common Indian brands/salts + user additions; grows from confirmed prescriptions)
  id, brandName?, salt (generic), strength (e.g. "10 mg"), form (TABLET | CAPSULE | SYRUP | DROPS | INHALER |
     INJECTION | CREAM | SACHET | OTHER), unitPerDose (tablet | ml | puff | drop | sachet), notes

Prescription
  id, personId, visitId?, documentId, doctorId?, date

PrescriptionItem
  id, prescriptionId, medicineId?, nameAsWritten, salt?, strength?, form?,
  doseAmount (number), doseUnit, frequencyCode (OD|BD|TDS|QID|HS|SOS|WEEKLY|CUSTOM), timesOfDay[] (HH:mm),
  daysOfWeek[]?, everyNDays?, timingRelativeToFood (BEFORE|AFTER|WITH|ANY),
  durationDays?, taperSteps[]? [{fromDate, doseAmount, days}], instructions,
  isLongTerm (bool), confidence

MedicationPlan  (the active schedule; created only on explicit "make current")
  id, personId, prescriptionItemId?, medicineId, label,
  doseAmount, doseUnit, scheduleType (DAILY | WEEKLY | EVERY_N_DAYS | TAPER | COURSE | AS_NEEDED),
  times[] (HH:mm), daysOfWeek[]?, everyNDays?, startDate, endDate?, taperSteps[]?,
  timingRelativeToFood, instructions, active (bool), replacedByPlanId?, inventoryItemId?

DoseEvent  (append-only)
  id, planId, personId, scheduledAt?, loggedAt, action (TAKEN | SKIPPED | SNOOZED), amount?, loggedByDeviceId,
  loggedByUser (name), note?

InventoryItem
  id, personId, medicineId, planId?, unit (TABLET|ML|PUFF|DROP|SACHET), quantityOnHand, packSize,
  expiryDate?, lowStockDays = 7, lastRefillAt?

InventoryEvent (append-only)
  id, inventoryItemId, at, delta, reason (REFILL | DOSE | ADJUST | EXPIRED | DISCARD), note?
```

### 5.6 Vitals, growth, immunization, diaries

```
Vital
  id, personId, at, type (BP | WEIGHT | HEIGHT | TEMP | SPO2 | PULSE | GLUCOSE | HEAD_CIRC | MUAC),
  value1, value2? (BP diastolic), unit, source (MANUAL | VISIT_SHEET | DEVICE), visitId?, documentId?

GrowthMeasurement (view over Vital for children: WEIGHT, HEIGHT/LENGTH, HEAD_CIRC)
  computed: ageDays, zScore, percentile (WHO 0–5 LMS tables bundled)

VaccineSchedule  (bundled reference, IAP; editable)
  code, name, doseNumber, dueAgeDays (min), dueAgeDaysMax?, notes

Immunization
  id, personId, code, doseNumber, dateGiven?, dueDate (computed), status (DUE | GIVEN | SKIPPED | OVERDUE),
  brand?, batchNo?, site?, facilityId?, documentId?, reactionNotes?

SymptomEntry  (RA diary; one per day max)
  id, personId, date, painScore (0-10), morningStiffnessMin, fatigue (0-10), patientGlobal (0-10),
  mdhaqFunction? (0-30 raw), rapid3? (computed), tenderJointCount?, swollenJointCount?, flare (bool), notes,
  sideEffects[] [{planId, text}]

FeverEpisode / FeverReading  (child)
  episodeId, personId, startedAt, endedAt?; readings: at, tempValue, unit, medicineGiven? (planId or free text),
  doseGiven?, notes

Milestone (optional)
  id, personId, name, expectedAgeMonths, achievedDate?
```

### 5.7 Money, grouping, system

```
Bill
  id, personId, documentId, date, facilityId?, amount, currency = INR, category (CONSULT | LAB | PHARMACY | IMAGING | HOSPITAL | OTHER),
  episodeId?, insuranceClaimStatus? (NONE | TO_CLAIM | SUBMITTED | SETTLED)

Episode
  id, personId, name, startDate, endDate?, kind (ILLNESS | CLAIM | HOSPITALIZATION | OTHER), notes

Reminder  (materialized schedule; regenerated from plans/orders/immunizations)
  id, personId, kind (DOSE | ORDER_BOOK | ORDER_FASTING | ORDER_PENDING | VISIT_TOMORROW | VACCINE_DUE |
       STOCK_LOW | EXPIRY | TEST_DUE_STANDING), refId, fireAt, state (SCHEDULED | FIRED | DONE | SNOOZED | DISMISSED)

ChangeLog  (append-only; the sync unit)
  seq (local autoincrement), deviceId, entity, entityId, op (UPSERT | DELETE), fieldPatch (JSON), at, lamport

SyncState
  deviceId, lastPushedSeq, perRemoteDevice: lastAppliedSeq

AuditEntry  (edit history shown in UI; derived from ChangeLog for user-facing entities)
```

---

## 6. Modules and requirements

Each module lists requirements (R) and acceptance criteria (AC). "Must" items are v1.

### 6.1 Family profiles and sharing

R1. The app supports any number of Persons; v1 seeds three. A Person has a colour and initial used everywhere in the UI.
R2. Two or more phones sign in with Google accounts that belong to the same "family". Family membership is a simple list of allowed Google account emails stored in the family's Drive app data (the owner's phone creates it; a second phone joins by signing in with an allowed account and reading it).
R3. Every write records `updatedBy` (deviceId) and a display name so the UI can show "given by Arjun, 8:05 pm".
R4. There is no per-person permission model in v1. Anyone in the family sees everything.

AC: A second phone signed in with an allowed account sees all people, documents and plans within one sync cycle after first login, with no manual export/import.

### 6.2 Document capture and vault

R1. Capture paths: (a) in-app camera via ML Kit Document Scanner (multi-page, auto-crop, deskew, produces JPEG pages and a PDF); (b) Android share-sheet target for PDF/JPEG/PNG from WhatsApp, Gmail, Files; (c) file picker; (d) "Import from Drive folder" for bulk PDFs.
R2. On capture the user sets Person and rough Type; both may be changed at review. Type auto-suggestion from a cheap classifier call is allowed but never required.
R3. The original bytes are written to app storage and hashed *before* the capture screen is dismissed. `Document.status = CAPTURED`. This is the durability point.
R4. Exact duplicate check by `contentHash` on capture; near-duplicate check after extraction (same person, same lab/doctor, same date, ≥80% overlapping test codes or medicine names). Both offer merge/keep-both.
R5. Pages can be added to a draft Document later, reordered, and a multi-page capture can be split into separate Documents at review.
R6. A searchable PDF (image + invisible OCR text layer) is produced for every image-based document so Google Drive full-text search finds it. Native PDFs are kept as-is.
R7. The Document list supports filters by person, type, date range, doctor, tag, and full-text search over `ocrText` and extracted fields.
R8. Documents are never hard-deleted from the UI; "delete" soft-deletes and moves the Drive file to `_Trash/`.

AC: Killing the app immediately after the camera screen closes must not lose the capture. Sharing a PDF from WhatsApp opens the app on the capture screen with the file attached in under 2 s.

### 6.3 Scanning and extraction pipeline

Pipeline per Document (runs in WorkManager; retries with backoff; survives reboot):

1. **Prepare input.** If native PDF with a text layer → extract text with PDFBox (per page). Else → render pages to JPEG at long edge 2,000 px (handwritten: 2,600 px), JPEG quality 85.
2. **Route.**
   - Native text present and type ∈ {LAB_REPORT, BILL, IMAGING_REPORT, DISCHARGE_SUMMARY} → **text-only** call to the cheap model (`gemini-flash-lite` tier) with the type's JSON schema.
   - Printed image (type LAB_REPORT/BILL/IMAGING_REPORT/VACCINE_CARD printed) → **vision** call to the cheap model.
   - Handwritten (PRESCRIPTION, VISIT_SHEET, GROWTH_SHEET, or user flagged handwritten) → **vision** call to the strong model (`gemini-pro` tier) with `media_resolution = high`. Optional **second opinion**: also call the cheap model; fields that disagree are marked in `disagreements[]` and highlighted at review.
   - Model ids are configuration, not code. Defaults at time of writing: printed → `gemini-3.5-flash-lite`; handwritten → `gemini-3.1-pro-preview`. Update as Google renames models.
3. **Prompting.** Use Gemini structured output (`responseMimeType: application/json` + `responseSchema`) with one schema per document type (Appendix A). The prompt always includes: the Person's name and DOB (to sanity-check "patient name" and age), the Person's known medicine list (brand + salt + strength) and the doctor's previously confirmed medicines, the Lab Test Catalog display names and aliases seen for that lab, and today's date for relative dates like "review after 3 months". The prompt asks for (a) verbatim transcription per field, (b) interpreted value, (c) confidence 0–1 per field, (d) `unreadable: true` rather than a guess when a token cannot be read.
4. **Store** `Extraction.rawJson` verbatim with model id, prompt version, token counts.
5. **Post-process** deterministically (not by the model): normalize lab codes via catalog + aliases, convert units, compute flags from the printed reference range, map frequency codes to times of day using per-person defaults (OD → 08:00; BD → 08:00/20:00; TDS → 08:00/14:00/20:00; HS → 21:00; SOS → no schedule), resolve relative dates.
6. **Status → NEEDS_REVIEW.** Nothing downstream happens until review.

**Review screen** (the most important screen in the app):

- Split view: original page (zoom/pan, tap a field to jump to its location if the model returned a bounding hint; otherwise just the page) and the extracted fields.
- Fields with confidence < 0.8, `unreadable`, or a second-opinion disagreement are highlighted and listed first.
- Each medicine row shows "as written" beside "interpreted (brand → salt strength)". Unknown medicines offer "add to catalog".
- Each lab row shows printed name → catalog test, value, unit → canonical, ref range, flag. Unmapped names go to an "Unmapped" section with a one-tap alias creation that is remembered for that lab.
- For a prescription: a per-row toggle "Make this a current medicine" (default ON for new scans, OFF in backfill mode). Confirming creates MedicationPlans only for rows with the toggle ON and asks whether to replace an existing plan for the same salt.
- For a visit sheet: the "Next visit" block (date, tests) becomes an Appointment + Orders on confirm (skipped in backfill mode or if the date is in the past → recorded as history only).
- If the person has pending Orders, the review screen proposes which ones this document fulfils (§6.5).
- "Confirm" writes `correctedJson`, sets `Extraction.status = ACCEPTED`, `Document.status = CONFIRMED`, and creates the downstream rows in one transaction.
- "Re-run with strong model" and "Re-run later" are always available. A rejected extraction keeps the document; the user can enter data by hand.

AC: A printed lab PDF from a common lab (Thyrocare/Lal PathLabs/Metropolis style) with 20 analytes extracts with every value, unit and range mapped, and review takes under 60 seconds of human time. A handwritten prescription with 5 medicines never auto-creates a plan for a row the human did not look at (every row must be scrolled into view or explicitly "accept all").

### 6.4 Lab results, catalog and trends

R1. Bundled catalog covers at minimum: CBC members (Hb, RBC, WBC, platelets, differential), ESR, CRP (quantitative), RF, anti-CCP, LFT (bilirubin total/direct, ALT/SGPT, AST/SGOT, ALP, albumin, total protein), RFT (urea, creatinine, uric acid, eGFR), electrolytes, fasting/PP glucose, HbA1c, lipid profile, TSH/T3/T4, vitamin D (25-OH), vitamin B12, ferritin, iron, calcium, urine routine (text), HLA-B27 (text). Panels: CBC, LFT, RFT, LIPID, THYROID, RA_PROFILE.
R2. Units: each result stores the printed unit and the canonical value. Conversions in the catalog (e.g. CRP mg/dL × 10 → mg/L; Hb g/L ÷ 10 → g/dL). Unknown unit → stored as printed, flagged, not charted until mapped.
R3. Reference range is per result as printed by that lab. Flag computed from it; if none printed, `UNKNOWN` (never invent a range).
R4. Trend chart per test: value over time, lab's range band per point (shaded), medication change markers (from MedicationPlan start/end/dose changes) and flare markers (SymptomEntry.flare) as vertical ticks; tap a point to open the source document.
R5. A "Compare" view: any two or three tests on aligned time axes (e.g. CRP + ESR + pain score).
R6. Out-of-range results on confirm raise a non-nagging in-app banner on the person's page ("2 results outside the lab's range") — never a push notification.
R7. Export: `labs_<person>.csv` (one row per result: date, test, value, unit, range, flag, lab, document) regenerated to Drive on every confirm.

AC: The same analyte from two different labs with different naming and units plots on one line after one-time alias mapping per lab.

### 6.5 Visits, appointments and orders (the "tests before the visit" loop)

R1. A Visit is created from a confirmed VISIT_SHEET/PRESCRIPTION document or by hand. It links the prescription, vitals recorded that day, and documents.
R2. The doctor's "next visit" block creates an Appointment (date or approx "after N months" → date + `dateApprox = true`) and one Order per listed item. Orders inherit `fasting` and `turnaroundDays` from the catalog.
R3. Reminders for an Appointment are computed backwards from its date (`D`), using the doctor's `leadDaysForTests` (`L`, default 7):
   - `D − L − max(turnaroundDays of pending orders)`: ORDER_BOOK "Book tests for <date>: CBC, ESR, CRP, LFT".
   - Night before any fasting test the user marked as booked (or, if not booked, at `D − L − 1`): ORDER_FASTING.
   - `D − 2`: ORDER_PENDING if any order still pending, listing only the missing ones.
   - `D − 1`: VISIT_TOMORROW with "Carry: <done reports>; Summary ready".
   Rescheduling the Appointment recomputes all of these.
R4. **Fulfilment matching.** When a LAB_REPORT is confirmed for a person with pending Orders: match by catalog code, expanding panels to members (an Order "CBC" is fulfilled when a report contains ≥ 70% of CBC members; partial coverage shows "CBC: 8 of 11"). Sample date must be after the source visit date. Suggestions are shown at review; the user confirms. Upload after the visit works the same: matching looks at Appointments within ±45 days of the sample date, including DONE ones.
R5. Orders can be marked BOOKED (with a date), DONE by hand (no document), or SKIPPED with a reason.
R6. "Same as last time" creates Orders from the previous Appointment's list.
R7. StandingOrder ("CBC + LFT every 90 days") generates a TEST_DUE_STANDING reminder when `today − lastDoneAt ≥ everyDays − L`, and its Orders attach to the next Appointment if one exists.
R8. The Appointment card shows a checklist: each order with status, and "3 of 4 ready". When all are DONE the card turns to "Ready for visit".

AC: Given a visit sheet that says "Next visit 14 Oct: CBC, ESR, CRP, LFT (fasting)", confirming it yields 4 pending orders, a book-tests reminder on 5 Oct (L = 7, turnaround 2 for LFT → D − 9 = 5 Oct), a fasting reminder the night before the booked date, and the appointment card updates to "3 of 4" when a CBC/ESR/CRP report is confirmed.

### 6.6 Medicines, plans and reminders

R1. A MedicationPlan is created only by explicit action (review toggle or "Add medicine" by hand). Backfill never creates plans.
R2. Schedule types: DAILY (times[]), WEEKLY (daysOfWeek + time; e.g. methotrexate Sunday 20:00), EVERY_N_DAYS, TAPER (list of steps: dose × days), COURSE (daily with endDate), AS_NEEDED (no reminders; quick-log button only).
R3. Reminder generation: materialize DOSE reminders 48 hours ahead per plan; regenerate on any plan change, at midnight, and on boot. Fire with an exact alarm; show a notification with actions Taken / Skip / Snooze 30 min. Taken logs a DoseEvent with the logging device's user.
R4. Both phones receive dose reminders for every person (configurable per person per phone: "remind me for: second adult, young child"). When one phone logs TAKEN, the other phone's pending reminder for that dose is dismissed on next sync (best effort within minutes, not instant).
R5. Plan list shows: name, dose, schedule in words ("1 tablet, every Sunday 8 pm"), next due, stock left in days, and a history sparkline of adherence for 30 days.
R6. Changing dose/schedule ends the current plan (`endDate`, `replacedByPlanId`) and starts a new one, so the medication timeline is exact.
R7. A weekly-schedule medicine shows a prominent "WEEKLY" badge and the reminder text always includes "once a week" to prevent daily dosing errors.
R8. Adherence report per person: taken / skipped / missed per plan for 7/30/90 days, exportable.

AC: A plan "Methotrexate 15 mg, weekly Sunday 20:00" fires exactly once a week; logging it on the second adult's phone dismisses the pending notification on the owner's phone after sync; the medication timeline shows a dose change on the date the doctor changed it.

### 6.7 Inventory

R1. InventoryItem per medicine (optionally per plan). Units: TABLET, ML, PUFF, DROP, SACHET. Pack size for quick refill ("+1 strip of 10", "+1 inhaler 200 puffs", "+1 bottle 60 ml").
R2. Each TAKEN DoseEvent decrements `quantityOnHand` by `doseAmount` (in the item's unit). Manual adjust allowed.
R3. Days-left = quantityOnHand ÷ daily consumption computed from the active plan(s). STOCK_LOW reminder fires at `lowStockDays` before running out; only for LONG-TERM plans (schedule without endDate, or endDate more than 30 days away).
R4. EXPIRY reminder 30 days before `expiryDate`.
R5. Inhalers: item unit PUFF, pack = device puff count; the UI shows "puffs left" beside the device's counter for manual reconciliation.
R6. Refill log (InventoryEvent REFILL) with optional bill link.

AC: With a 10-tablet strip and a BD plan, days-left shows 5 and the low-stock reminder fires when 7 days' stock is left (i.e. immediately in this example, once).

### 6.8 Vitals

R1. Manual entry for BP (sys/dia + pulse), weight, height, temperature, SpO2, glucose (fasting/PP/random), head circumference and MUAC (children). Each entry has a time, optional note, and optional link to a visit or document.
R2. Vitals extracted from a visit sheet / growth sheet at review become Vital rows with `source = VISIT_SHEET`.
R3. Per-type trend charts with the same style as labs. BP chart shows systolic and diastolic as a range bar per reading.
R4. Units: kg, cm, °F default (°C switchable), mmHg, %, mg/dL.

### 6.9 RA module (adult long-term condition)

R1. **Symptom diary** (one entry per day, 30-second flow): pain 0–10, morning stiffness minutes, fatigue 0–10, patient global 0–10, flare yes/no, free note, side-effect quick picks per active plan. Optional MDHAQ 10-item function score.
R2. **RAPID3** computed when function, pain and global are present: function raw 0–30 → ÷3 → 0–10; RAPID3 = function(0–10) + pain(0–10) + global(0–10), range 0–30; bands ≤ 3 near remission, 3.1–6 low, 6.1–12 moderate, > 12 high. Shown as a trend with bands.
R3. **DAS28** (optional; needs tender/swollen joint counts recorded from the doctor's sheet): DAS28-CRP = 0.56·√TJC + 0.28·√SJC + 0.36·ln(CRP+1) + 0.014·GH + 0.96; DAS28-ESR = 0.56·√TJC + 0.28·√SJC + 0.70·ln(ESR) + 0.014·GH (GH = patient global 0–100). Formulas must be verified against the rheumatologist's practice before enabling; feature-flag it.
R4. **Medication timeline**: horizontal bars per salt over time with dose labels; drawn from MedicationPlan history. Overlaid on CRP/ESR/RAPID3 charts as markers.
R5. **Monitoring tests due**: StandingOrders seeded when a plan for a salt in a bundled "needs monitoring" list is created (e.g. methotrexate → CBC + LFT + creatinine every 90 days; hydroxychloroquine → eye exam every 365 days). The app *suggests* the standing order; the user confirms the interval the doctor gave. No medical claims in UI copy beyond "your doctor may want this checked regularly".
R6. **Side-effects log** per plan; visible on the visit prep summary.
R7. **Flare log**: a flare day is any SymptomEntry with `flare = true`; consecutive days group into one flare with start/end; shown on charts and the visit summary.

AC: With 6 months of diary and 3 lab reports, the CRP chart shows the range band, 3 points, the methotrexate dose change marker and 2 flare periods, and tapping a point opens the source PDF.

### 6.10 Child module

R1. **Growth**: WHO Child Growth Standards 0–5 y (LMS tables bundled for weight-for-age, length/height-for-age, head-circumference-for-age, weight-for-length/height, BMI-for-age, by sex). z = ((X/M)^L − 1) / (L·S); percentile = Φ(z). Charts draw the 3rd/15th/50th/85th/97th percentile curves and the child's points; the latest point shows "Weight 9.4 kg — 41st percentile". Age in months and days is computed from DOB and measurement date. Length vs height: use length below 24 months, height after (per WHO), with a manual override.
R2. **Immunization**: VaccineSchedule seeded from the IAP (ACVIP) schedule (Appendix C) with due dates computed from DOB; the user reconciles against the vaccination card once (mark given with date, brand, batch, site). Statuses DUE (within 30 days), OVERDUE (past max age or > 30 days past due), GIVEN, SKIPPED (with reason, e.g. doctor advised). VACCINE_DUE reminder 7 days before due and on the due date. A "vaccine card" view lists everything given, exportable as PDF for school/travel.
R3. **Growth/visit sheet extraction** (GROWTH_SHEET schema): date, age, weight, length/height, head circumference, vaccines given today, next vaccine/visit, advice, medicines/supplements. Confirm creates Vitals, Immunizations (GIVEN), an Appointment and, if new supplements are listed, Plans (toggle per row).
R4. **Fever diary**: start an episode; add readings (temp, time) and "medicine given" (from the child's AS_NEEDED plans or free text) with dose; end the episode. The episode summary (max temp, duration, doses given) appears on the visit prep summary.
R5. **Weight-based dose helper**: an AS_NEEDED plan for a child may store `doseMgPerKg` and `concentrationMgPerMl` *as written by the doctor*; the app shows the computed ml for the latest weight with the label "based on Dr <name>'s note of <date>; confirm with your doctor when weight changes". If either value is missing nothing is computed.
R6. **Milestones** (optional, v2): checklist by expected age; no scoring.

AC: Entering DOB and three weight measurements draws the correct WHO percentile lines and points (validate against WHO reference tables for 3 known values). The IAP schedule for a child born on a given date lists MMR-2 and varicella-1 due at 15 months.

### 6.11 Backfill mode (historical records over many days)

R1. Backfill is a toggle on the capture screen ("This is an old record") and the default for "Import from Drive folder". It sets `Document.isBackfill = true`.
R2. Rules for backfill documents: never create MedicationPlans, Orders, Appointments, Reminders or Inventory. They create Documents, Visits (historical), Prescriptions (history), LabReports/Results, Vitals, Immunizations (GIVEN, with date), and Bills. A prescription row can still be promoted to a current plan with an explicit per-row action.
R3. Capture-first: every page is durable and uploaded to Drive `Inbox/` immediately; extraction runs when on Wi-Fi and charging (both constraints user-adjustable), in date-descending order (newest first).
R4. The review queue is a flat list, each item independent; there is no batch that must be finished. Draft multi-page documents persist across days.
R5. Ordering-independence: all "previous value", "current medicine", timeline and flag computations derive from document/sample dates, never from insertion order, and are recomputed on each confirm.
R6. **Coverage view**: per person, a year × month grid with document counts by type; tap a cell to see or capture for that month. Approximate-date documents render in their month; year-only ones in a separate "year" row.
R7. Near-duplicate warning at *capture* time against documents confirmed in the last 90 days of the same type and person ("you captured a similar report on 3 Sep").
R8. Home screen shows a quiet "12 to review" chip; no notifications about backlog.
R9. A home-screen shortcut / widget "Quick capture" opens the scanner with the last used person and backfill state.

AC: After capturing 40 mixed pages across three evenings, the review queue shows 40 independent items; confirming a 2023 prescription creates no reminders; the coverage grid shows counts in the right months; killing the app mid-capture loses nothing already shot.

### 6.12 Visit prep summary and export

R1. For an Appointment (or ad hoc for a person + doctor), generate a one-page summary: current medicines (with start dates and dose changes since last visit), the orders and their results (new value vs previous, with flag), lab trend mini-charts for the doctor's usual tests, symptom summary since last visit (flares, RAPID3 trend, side effects), vitals since last visit, and free-text questions the user typed.
R2. Export as PDF (A4) with a small QR/short-id of nothing sensitive — just the person's name, DOB and date. Share via Android share sheet (WhatsApp, email) and save to Drive under `<Person>/<Year>/Summaries/`.
R3. The summary is also viewable in-app in a doctor-friendly large-text mode.

### 6.13 Emergency card

R1. Per person: blood group, allergies (bold), conditions, current medicines (salt + dose), doctors with phone numbers, insurance provider + policy number, emergency contacts.
R2. Available as a home-screen widget and a lock-screen-safe share image. Values are derived from the record and refreshed automatically; free-text extras are editable.

### 6.14 Doctors and facilities directory

R1. CRUD for Doctor and Facility; each Visit, Appointment, Document and LabReport can reference them. Tap-to-call and tap-to-map.
R2. Per-doctor defaults: `leadDaysForTests`, usual tests (learned from past orders), visiting notes.

### 6.15 Bills, episodes and insurance

R1. BILL documents extract amount, date, facility and category. Episodes group documents, visits and bills.
R2. "Claim bundle" for an episode: one PDF merging all bills, prescriptions and reports in date order, plus a CSV of amounts. Status per bill (TO_CLAIM / SUBMITTED / SETTLED).
R3. Simple spend view per person per year by category.

### 6.16 Search

R1. Global search over: document titles and OCR text, extracted field values (medicine names, test names, doctor names), notes. Backed by SQLite FTS5.
R2. Filters: person, type, date range, doctor, tag, flag (abnormal only).

### 6.17 Backup, Drive layout and sync

**Drive layout (visible, human-first).** Root folder `Family Health/` created by the app in the owner's Drive. Both phones use the owner's main Google account (decided 2026-12-05), so no sharing step is needed; sharing with a second account remains possible later but is not built:

```
Family Health/
  README.txt                       (what this folder is, how it is organised)
  Inbox/                           (raw captures not yet confirmed; one file per document id)
  <Person>/
    <YYYY>/
      Lab Reports/    2026-09-10_Lab-Report_Thyrocare_CRP-ESR-CBC.pdf
      Prescriptions/  2026-09-14_Prescription_Dr-Kumar.pdf
      Visit Sheets/   2026-09-14_Visit-Sheet_Dr-Kumar.pdf
      Imaging/        2026-03-02_Imaging_X-ray-Hands.pdf
      Bills/          2026-09-14_Bill_Apollo-Pharmacy.pdf
      Summaries/      2026-10-14_Visit-Summary_Dr-Kumar.pdf
    Vaccination/      2026-01-20_Vaccine-Card.pdf
    labs_<person>.csv               (regenerated on each confirm)
    medicines_<person>.csv          (plan history)
    vitals_<person>.csv
  _Exports/                        (full JSON export on demand)
  _Trash/
```

File naming: `YYYY-MM-DD_<Type>_<DoctorOrLab>_<short-detail>.<ext>`; approximate dates use `YYYY-MM-00` / `YYYY-00-00`. Sanitize to ASCII, max 120 chars. Every image document is uploaded as a searchable PDF. Files are uploaded with `drive.file` scope, so the app can only see files it created; renames/moves done by the user in Drive are tolerated (the app tracks by `driveFileId`).

**Sync data (revised 2026-12-05, owner's option B).** Both phones sign in to Drive with the owner's main Google account, so they share one Drive and one `Family Health/` folder. `appDataFolder` is per app install and is not shared between phones, so the sync files live in a visible subfolder instead. Every file in it is encrypted; the folder name tells people not to touch it.

```
Family Health/_Sync/
  family.json                                        (salt, passphrase check, encrypted member list: deviceIds, names, schema)
  changes/<deviceId>/<12-digit start>-<end>.fhsync   (immutable, encrypted change-log chunk; path is the AAD)
  checkpoints/<deviceId>/<yyyyMMdd-HHmmss>.fhsnap    (encrypted logical snapshot; keep 14 per device)
```

**Sync model.**
- Each device appends every local write to `ChangeLog` (entity, id, full row or field patch, a hybrid logical clock, deviceId, origin sequence). Every synced row carries its version (`hlc`, `hlcDevice`).
- Push: about 20 s after local changes, when the app comes to the foreground (at most every 2 min), and periodically on network. Un-pushed ChangeLog rows are batched into an encrypted chunk under `changes/<deviceId>/`; a row counts as pushed only after the upload succeeds.
- Pull: list other devices' chunks above the applied cursor for that origin and apply them in order, never skipping one. Merge rule: whole-row last-writer-wins by (hlc, deviceId); append-only tables (DoseEvent, InventoryEvent) never conflict, and an undone dose stays undone (DELETE tombstone); soft-deletes are versioned like any other write. A change that cannot apply yet (its parent has not arrived) is parked and retried. Stock is an opening balance plus the sum of stock events, so concurrent dose logs on two phones both count.
- Reminders: scheduled reminders are derived on each phone from plans, stock, vaccines and standing orders and are never synced; only state changes (done, snoozed, dismissed) sync, so a dose logged on one phone closes the reminder on the other.
- Documents: the file itself is uploaded once by the capturing device; other devices download it by `driveFileId` on open, check its hash and cache it. Until it is uploaded the other phone shows "Waiting for the other phone".
- Checkpoints: a logical JSON snapshot of every synced row (soft-deleted ones included), events, undo tombstones, parked changes and the per-origin cursor vector, written after the family is created and after a sync when the newest is more than 24 h old.
- Join and restore are one path: sign in → enter the family passphrase → pick the newest compatible checkpoint → apply it without re-logging → pull every chunk above its vector → download files lazily. A restore interrupted by the app being killed resumes on the next start.
- Conflicts on the same field within the same minute are rare in this household; show an "edited on both phones" note in the audit history rather than a merge UI.

**Encryption.** Documents in the visible folders are plain (so Drive search works — accepted trade-off). Checkpoints and change chunks are encrypted with a family passphrase-derived key (Argon2id → AES-GCM); the passphrase is entered once per device and kept in Keystore. Losing the passphrase loses structured history but not the documents; the CSV exports in the visible folders are the plain safety net.

AC: Wiping one phone and reinstalling restores all people, plans, results and the last 14 days of changes with no manual step other than sign-in and passphrase. A dose logged on phone A appears on phone B within 15 minutes when both are online.

### 6.18 Notifications and Android specifics

R1. Channels: Medicines (high, sound), Tests & visits (default), Vaccines (default), Stock & expiry (low), Sync (min, silent).
R2. Exact alarms via `AlarmManager.setExactAndAllowWhileIdle`; request `SCHEDULE_EXACT_ALARM` on Android 12–13 and use `USE_EXACT_ALARM` where allowed on 14+; on first run, guide the user to disable battery optimisation for the app and, on Xiaomi/Oppo/Vivo/Realme, to enable autostart. Reschedule all reminders on `BOOT_COMPLETED`, `TIME_SET`, `TIMEZONE_CHANGED` and app update.
R3. Notification actions: Taken / Skip / Snooze (dose); Booked / Done (order); Given (vaccine). Actions work without opening the app.
R4. Extraction and sync via WorkManager with constraints (network; Wi-Fi + charging in backfill by default); foreground service for long bulk imports.
R5. Home-screen widgets: Today's doses (per person), Quick capture, Emergency card.

### 6.19 Export, audit and data ownership

R1. Full export on demand: `_Exports/<date>/` with JSON per entity (FHIR-like shapes: Patient, Observation, MedicationRequest, MedicationStatement, Immunization, DocumentReference, Appointment, ServiceRequest) plus the CSVs. This is also the ABDM-readiness path.
R2. Every user-facing entity shows an "History" sheet: who changed what, when (from ChangeLog). Extractions keep raw and corrected JSON forever.
R3. Delete-everything: wipes local data and, optionally, the Drive folders after typing the family name.

### 6.20 Security and privacy

- All medical images sent to Gemini go through the paid tier (billing enabled) so that inputs are not used for product improvement; the app refuses to run extraction while the key is on the free tier (detect via a one-time check that billing is enabled, or a user attestation checkbox with a warning).
- API key entered by the user in Settings, stored in EncryptedSharedPreferences; never logged; never in Drive.
- App lock: biometric / PIN on open (configurable timeout); screenshots blocked on the emergency card editor only (the card itself is meant to be shared).
- Local DB uses SQLCipher (passphrase-derived key from Keystore) — optional but recommended.
- No analytics SDKs, no crash reporting that uploads screenshots. Logs redact names.
- Least-scope Drive access (`drive.file`, `drive.appdata`).

---

## 7. Gemini integration

### 7.1 Setup

- User creates an API key in Google AI Studio, enables billing on the project (paid tier), pastes the key in Settings → AI. The app validates with a tiny text call and stores the key in EncryptedSharedPreferences.
- Calls go directly from the phone to `generativelanguage.googleapis.com` over HTTPS (no middle server). Timeouts 60 s; retry 3× with exponential backoff on 429/5xx; never retry on 400.
- All model ids live in `RemoteConfig`-like local settings with sensible defaults, editable in a hidden developer screen.

### 7.2 Request shape

```
POST /v1beta/models/{model}:generateContent
{
  "contents": [{
    "role": "user",
    "parts": [
      { "text": "<system-style instructions + context block>" },
      { "inline_data": { "mime_type": "image/jpeg", "data": "<base64 page 1>" } },
      { "inline_data": { "mime_type": "image/jpeg", "data": "<base64 page 2>" } }
    ]
  }],
  "generationConfig": {
    "responseMimeType": "application/json",
    "responseSchema": { ...schema for the document type... },
    "temperature": 0.1,
    "mediaResolution": "MEDIA_RESOLUTION_HIGH"   // handwritten only
  }
}
```

Text-only variant replaces `inline_data` parts with the PDF's extracted text, page-separated.

### 7.3 Context block (sent with every request)

- Document type and what the app will do with the result.
- Person: name, sex, DOB, age today. Ask the model to set `patientNameMatches` (true/false/unknown).
- Known medicines for this person and doctor: `[{brand, salt, strength, form}]` (cap 60).
- Lab catalog display names and this lab's known aliases (cap 200 entries; text only).
- Today's date and the visit date if known (for "review after 3 months").
- Rules: transcribe verbatim first; never invent a value; use `unreadable` for unclear tokens; give confidence per field; keep units exactly as printed; do not convert units; do not add fields not on the page.

### 7.4 Cost expectations (Sep 2026 list prices)

A page image is ~1.5–3k input tokens plus ~0.5–1k output tokens. Printed page on Flash-Lite ≈ $0.003; handwritten page on Pro ≈ $0.02–0.03 (double with second opinion). A 500-page backfill costs a few hundred rupees; ongoing use is tens of rupees a month. The app shows a running month-to-date estimate in Settings from token counts.

### 7.5 Re-extraction

Any document can be re-run (single or bulk "re-run all handwritten with model X"). New Extraction rows are added; the accepted one changes only if the user reviews again. This is how the family benefits from better models later without redoing the paperwork.

---

## 8. Screens and navigation

Bottom navigation (DESIGN-V3 slice 2b): **Today · Medicines · Records · Family**. There is no More tab. A top bar on every tab screen holds the global person switcher on the left ("Everyone" or one person), then **Capture** and **Settings** (S21). Records holds the clinical areas, one route each: an Inbox (Review queue, Backfill) and Browse rows for Documents, Labs, Visits and Next visit, Vaccines, Growth (children), Vitals, Health events and Bills. Family holds the people and what belongs to a person: allergies and conditions, Diary, Fever diary, Emergency cards, Doctor summary and the Doctors & facilities directory. Lab name aliases live in Settings. Detail screens open over their tab and return to it.

| # | Screen | Purpose | Key elements |
|---|---|---|---|
| S1 | Today | The daily view | Doses due now/next per person with Taken/Skip; upcoming: next visit checklist state, tests to book, vaccine due, stock low; "N to review" chip; Capture in the top bar |
| S2 | Capture | Scanner / import | Person selector, type chips, "old record" toggle, multi-page thumbnails, add page, done |
| S3 | Review extraction | Confirm AI output | Page viewer + field list; low-confidence first; per-row "make current" toggle; order-fulfilment suggestions; Confirm / Re-run / Reject |
| S4 | Review queue | Backfill work list | Independent items, newest first, filters, coverage grid entry |
| S5 | Coverage grid | Backfill progress | Person tabs; year × month cells with counts by type |
| S6 | Person hub | One person's own items (Family tab) | Header (age, conditions, allergies); Emergency card, Allergies and conditions, Summary for the doctor, Diary (adult) or Fever diary (child). Labs, Vitals, Visits, Vaccines, Growth and Documents are not repeated here: they are reached from Records so each has one route |
| S7 | Lab trends | Chart per test | Range band, points, medication/flare markers; compare mode; tap → document |
| S8 | Medicines & inventory | Active plans | Plan rows with schedule words, next due, stock days; refill; history; add by hand |
| S9 | Next visit | Appointment + orders | Date (approx flag), doctor, checklist with statuses, "book tests" action, "same as last time", summary button |
| S10 | Visit detail | A past consultation | Vitals, notes, prescription rows, linked documents, next-visit block |
| S11 | Growth | WHO charts | Weight / length / head circ tabs; percentile curves; latest reading callout; add measurement |
| S12 | Vaccines | Schedule + card | Grouped by age; statuses; mark given (brand/batch/site); export card |
| S13 | Symptom diary (RA) | Daily entry + trends | Sliders; flare toggle; side-effect picks; RAPID3 trend |
| S14 | Fever episode (child) | Readings + doses | Timeline of temps and medicines; end episode |
| S15 | Documents | Vault | Filters, search, list/grid, open viewer, share, move to person/type |
| S16 | Document viewer | Original + data | Pages; extracted data panel; history; re-run |
| S17 | Visit prep summary | Doctor one-pager | Preview; questions field; Share PDF / Save to Drive |
| S18 | Emergency card | Per person | Large text; share as image; widget |
| S19 | Doctors & facilities | Directory | List; detail with defaults |
| S20 | Bills & episodes | Money view | Per year by category; episode bundles; claim status |
| S21 | Settings | Family, AI, Drive, reminders, security | Members; API key; Drive status; lead days; channels; app lock; export; delete all |

The UI mockups accompanying this spec cover S1, S3, S5, S7, S8, S9, S11, S12 (see the design canvas).

---

## 9. Bundled reference data

| Data | Source / note |
|---|---|
| WHO Child Growth Standards LMS tables (0–5 y, by sex, by day/month): weight-for-age, length/height-for-age, head-circ-for-age, weight-for-length/height, BMI-for-age | Public WHO tables; ship as CSV in assets; unit tests against 3 known WHO percentile points per table |
| IAP (ACVIP) immunization schedule | Appendix C; ship as JSON; show "verify with your paediatrician" once; editable |
| Lab test catalog + common lab aliases + unit conversions | Appendix B seed; grows from use |
| Medicine catalog seed (common Indian brands for RA, paediatric supplements, analgesics, antibiotics) | Small hand-made seed; grows from confirmed prescriptions; no third-party drug DB in v1 |
| Monitoring suggestions per salt | Small table; suggestions only |
| Frequency code → default times | OD 08:00; BD 08:00, 20:00; TDS 08:00, 14:00, 20:00; QID 08:00, 12:00, 16:00, 20:00; HS 21:00; per-person editable |

---

## 10. Build phases

**Phase 1 — Vault + extraction + Drive (4–6 weeks of agent work).** People, capture (camera, share sheet), Document store, Gemini pipeline with review screen for LAB_REPORT and PRESCRIPTION, lab catalog + aliases, Drive upload with the folder layout, nightly DB snapshot. Backfill mode and coverage grid. Basic Person hub, Documents list, search. Single phone.

**Phase 2 — Reminders + inventory.** MedicationPlans, dose reminders with actions, adherence log, inventory and stock/expiry reminders, Today screen, widgets. Android alarm hardening.

**Phase 3 — Visits and orders loop.** VISIT_SHEET/GROWTH_SHEET extraction, Visits, Appointments, Orders, backwards reminders, fulfilment matching, standing orders, doctors directory, visit prep summary PDF.

**Phase 4 — Charts and modules.** Lab trends with markers, vitals, RA diary + RAPID3 + medication timeline, WHO growth charts, IAP vaccine schedule + card, fever diary.

**Phase 5 — Two phones.** Family membership, changelog sync, cross-phone reminder dismissal, restore-from-snapshot, encryption of app data.

**Phase 6 — Extras.** Bills/episodes/claim bundles, emergency card + widget, FHIR-like export, milestones, DAS28 (flagged).

Start Phase 1 by backfilling the real paper on hand; it will surface catalog and alias gaps early.

---

## 11. Open decisions

1. App name and icon.
2. Family passphrase for encrypted app data: required in v1, or defer to Phase 5?
3. SQLCipher for the local DB: yes/no (adds build complexity).
4. Second-opinion model on handwritten sheets: on by default, or opt-in per document?
5. Whether the second adult's phone should get *all* reminders or only their own and the child's (default proposal: all, per-person toggles).
6. Lead days before a visit: one global default (7) or per doctor (spec assumes per doctor with a global default).
7. Temperature unit default (°F assumed).

---

## Appendix A — Extraction JSON schemas (abridged)

All schemas share:

```json
{
  "documentType": "PRESCRIPTION | LAB_REPORT | VISIT_SHEET | GROWTH_SHEET | VACCINE_CARD | IMAGING_REPORT | BILL | OTHER",
  "patientNameAsPrinted": "string|null",
  "patientNameMatches": "true|false|unknown",
  "documentDate": { "value": "YYYY-MM-DD|null", "precision": "DAY|MONTH|YEAR|UNKNOWN", "verbatim": "string", "confidence": 0.0 },
  "doctor": { "name": "string|null", "specialty": "string|null", "confidence": 0.0 },
  "facility": { "name": "string|null", "confidence": 0.0 },
  "handwritten": true,
  "overallLegibility": "good|fair|poor",
  "warnings": ["string"]
}
```

**PRESCRIPTION**

```json
{
  "medicines": [{
    "nameVerbatim": "Tab. Folitrax 15",
    "brand": "Folitrax", "salt": "Methotrexate", "strength": "15 mg", "form": "TABLET",
    "doseAmount": 1, "doseUnit": "tablet",
    "frequencyVerbatim": "1 weekly (Sun)", "frequencyCode": "WEEKLY", "daysOfWeek": ["SUN"], "timesOfDay": [],
    "timingRelativeToFood": "AFTER|BEFORE|WITH|ANY|UNKNOWN",
    "durationVerbatim": "3 months", "durationDays": 90,
    "taper": [{ "doseAmount": 2, "days": 7 }, { "doseAmount": 1, "days": 7 }],
    "instructions": "string", "isLongTerm": true, "unreadable": false, "confidence": 0.0
  }],
  "diagnosisOrNotes": "string|null",
  "vitals": [{ "type": "BP|WEIGHT|HEIGHT|TEMP|SPO2|PULSE", "value1": 0, "value2": 0, "unit": "string", "confidence": 0.0 }],
  "nextVisit": {
    "dateVerbatim": "string|null", "date": "YYYY-MM-DD|null", "approx": true,
    "orders": [{ "kindGuess": "LAB_TEST|IMAGING|BRING_DOCUMENT|NOTE", "textVerbatim": "CBC, ESR, CRP, LFT", "items": ["CBC","ESR","CRP","LFT"], "fasting": false, "confidence": 0.0 }]
  }
}
```

**LAB_REPORT**

```json
{
  "lab": { "name": "string", "refNo": "string|null" },
  "sampleDate": { "value": "YYYY-MM-DD|null", "verbatim": "string", "confidence": 0.0 },
  "reportDate": { "value": "YYYY-MM-DD|null" },
  "referredBy": "string|null",
  "results": [{
    "testNameVerbatim": "C-Reactive Protein (Quantitative)",
    "panelVerbatim": "string|null",
    "valueVerbatim": "12.4", "valueNumber": 12.4, "valueText": null,
    "unitVerbatim": "mg/L",
    "refRangeVerbatim": "< 6", "refLow": null, "refHigh": 6,
    "flagVerbatim": "H|L|null", "method": "string|null",
    "confidence": 0.0, "unreadable": false
  }]
}
```

**VISIT_SHEET** = PRESCRIPTION schema + `complaint`, `findings`, `jointCounts { tender, swollen }`, `advice`.

**GROWTH_SHEET** (paediatric visit)

```json
{
  "visitDate": {...}, "ageVerbatim": "14 m",
  "measurements": { "weightKg": 9.4, "lengthCm": 76.0, "headCircCm": 45.5, "confidence": 0.0 },
  "vaccinesGivenToday": [{ "nameVerbatim": "MMR", "brand": "string|null", "batch": "string|null", "site": "string|null" }],
  "nextVaccines": [{ "nameVerbatim": "Varicella", "dueVerbatim": "15 m", "dueDate": "YYYY-MM-DD|null" }],
  "medicines": [ ...PRESCRIPTION.medicines... ],
  "advice": "string|null",
  "nextVisit": {...}
}
```

**VACCINE_CARD**: `entries: [{ nameVerbatim, doseNumber, dateGiven, brand, batch, site, confidence }]`.

**BILL**: `{ facility, date, items: [{ description, amount }], total, paymentMode, invoiceNo }`.

**IMAGING_REPORT**: `{ modality, bodyPart, date, findings, impression, radiologist }`.

## Appendix B — Lab catalog seed (excerpt)

| code | displayName | canonicalUnit | altUnits | category | panel |
|---|---|---|---|---|---|
| HB | Haemoglobin | g/dL | g/L ×0.1 | Haematology | CBC |
| WBC | Total leucocyte count | ×10³/µL | /µL ×0.001; ×10⁹/L ×1 | Haematology | CBC |
| PLT | Platelet count | ×10³/µL | lakh/µL ×100; ×10⁹/L ×1 | Haematology | CBC |
| ESR | ESR | mm/hr | — | Inflammation | — |
| CRP | CRP (quantitative) | mg/L | mg/dL ×10 | Inflammation | — |
| RF | Rheumatoid factor | IU/mL | — | Immunology | RA_PROFILE |
| ACCP | Anti-CCP | U/mL | — | Immunology | RA_PROFILE |
| ALT | ALT (SGPT) | U/L | — | Liver | LFT |
| AST | AST (SGOT) | U/L | — | Liver | LFT |
| ALP | Alkaline phosphatase | U/L | — | Liver | LFT |
| BILT | Bilirubin total | mg/dL | µmol/L ×0.0585 | Liver | LFT |
| ALB | Albumin | g/dL | g/L ×0.1 | Liver | LFT |
| CREA | Creatinine | mg/dL | µmol/L ×0.0113 | Kidney | RFT |
| UREA | Urea | mg/dL | mmol/L ×6.006 | Kidney | RFT |
| UA | Uric acid | mg/dL | µmol/L ×0.0168 | Kidney | RFT |
| VITD | Vitamin D (25-OH) | ng/mL | nmol/L ×0.4 | Vitamins | — |
| B12 | Vitamin B12 | pg/mL | pmol/L ×1.355 | Vitamins | — |
| TSH | TSH | µIU/mL | mIU/L ×1 | Thyroid | THYROID |
| GLUF | Glucose fasting | mg/dL | mmol/L ×18 | Metabolic | — |
| HBA1C | HbA1c | % | mmol/mol → (x/10.929)+2.15 | Metabolic | — |

Aliases are learned per lab ("C-Reactive Protein, Quantitative" → CRP; "SGPT" → ALT; "Platelets" → PLT).

## Appendix C — IAP (ACVIP) immunization schedule seed

To be verified against the current IAP ACVIP table and the child's card before first use; the app treats this as editable reference data.

| Age | Vaccines |
|---|---|
| Birth | BCG, OPV-0, Hepatitis B-1 |
| 6 weeks | DTwP/DTaP-1, IPV-1, Hib-1, Hep B-2, Rotavirus-1, PCV-1 |
| 10 weeks | DTwP/DTaP-2, IPV-2, Hib-2, Rotavirus-2, PCV-2 |
| 14 weeks | DTwP/DTaP-3, IPV-3, Hib-3, Rotavirus-3, PCV-3 |
| 6 months | Hep B-3, Influenza-1 (then Influenza-2 a month later; yearly after) |
| 6–9 months | Typhoid conjugate vaccine (TCV) |
| 9 months | MMR-1, Meningococcal (optional) |
| 12 months | Hepatitis A-1 |
| 12–15 months | PCV booster |
| 15 months | MMR-2, Varicella-1 |
| 16–18 months | DTwP/DTaP booster-1, IPV booster-1, Hib booster-1 |
| 18–19 months | Hepatitis A-2 (if inactivated vaccine) |
| 2 years | TCV booster |
| 4–6 years | DTwP/DTaP booster-2, IPV/OPV booster-2, MMR-3, Varicella-2 |
| 10–12 years | Tdap, HPV |

## Appendix D — Reminder computation example

Visit sheet on 14 Sep: "Next visit 14 Oct — CBC, ESR, CRP, LFT (fasting)". Doctor lead days L = 7. Turnaround: CBC/ESR/CRP 1 day, LFT 2 days → max 2.

| Reminder | Date | Text |
|---|---|---|
| ORDER_BOOK | 5 Oct (14 − 7 − 2) | Book tests for 14 Oct: CBC, ESR, CRP, LFT (fasting) |
| ORDER_FASTING | night before booked date (or 4 Oct if not booked) | Fasting from 10 pm for tomorrow's LFT |
| ORDER_PENDING | 12 Oct | Still pending for 14 Oct: LFT |
| VISIT_TOMORROW | 13 Oct | Visit Dr Kumar tomorrow. Carry: CBC, ESR, CRP reports. Summary ready. |

A CBC/ESR/CRP report confirmed on 7 Oct marks three orders DONE (panel CBC matched at 9/11 members), and the appointment card shows "3 of 4 ready".

## Appendix E — Prompt skeleton (handwritten prescription)

```
You are reading ONE handwritten medical prescription from India for a family health record app.
Patient on record: <name>, <sex>, born <DOB> (age <x>). Today is <date>. Visit date if known: <date>.
Known medicines for this patient and doctor (brand → salt strength form): <list>.
Rules:
1. For every field give the text exactly as written (verbatim) before interpreting it.
2. Never guess a medicine name. If a token is unclear, set unreadable=true and leave interpretation null.
3. Do not convert units or doses. Do not add medicines that are not on the page.
4. Frequency codes: OD once daily, BD twice, TDS thrice, QID four times, HS bedtime, SOS as needed, "weekly"/"1/wk" weekly.
5. Give a confidence 0..1 per medicine and per date.
6. Return only JSON matching the schema.
```

