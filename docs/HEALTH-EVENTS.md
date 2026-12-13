# Health events addendum

This is an implementation addendum for a household health event such as a surgery, delivery, C-section, birth, or hospital stay. It supplements `family-health-app-spec.md` without changing that document. The existing optional `episodeId` fields remain the internal link convention for documents, visits, and bills; the user-facing name is **Health event**.

The feature groups a bounded period of care and its records. It does not interpret a diagnosis, recommend treatment, or claim FHIR or regulatory compliance.

## Domain contract

The event record uses the existing `HealthEvent` model and has:

- one owning `personId`;
- a required title and type (`SURGERY`, `DELIVERY`, `BIRTH`, `HOSPITAL_STAY`, or `OTHER`);
- a required ISO start date and optional ISO end date, with `dateApproximate` for uncertain dates;
- optional doctor and facility references, plus editable hospital and doctor display names;
- free notes;
- an optional `relatedEventId` for a related event belonging to the same or another person; and
- the normal audit stamp (`createdAt`, `updatedAt`, `updatedBy`, and display name).

The event owner is the patient whose record the event describes. A relation never gives one event ownership of another person’s clinical records. Related events may belong to the same person or to different people. For a mother and baby, create two events:

1. the mother’s `DELIVERY` event, titled for example “C-section delivery”;
2. the baby’s `BIRTH` event, linked to the mother event through `relatedEventId`.

The C-section can also have a separate `SURGERY` event for the mother when the household wants surgery and delivery represented separately. The app must not silently create that second event.

## Delivered current slice

The current implementation has the domain model, Room table/DAO/mapper, repository upsert and link operations, `HealthState.events`, health-event list/detail/editor UI, related-event selection, event-scoped capture ID propagation, existing-document attachment, and `EventArchive` export plumbing. These are implementation evidence only; root still needs to build and verify them.

`EventArchive.create` currently emits `event.json` with typed scoped documents, visits, bills, prescriptions, lab reports/results, and a document-to-file map; `README.txt`; `bills.csv`; and immutable originals under ordered `originals/NNN-date.ext` entries. It scopes records to the event owner and does not include related-event records owned by another person. It requires every linked document original to exist locally and fails the whole export if any original is missing, so it does not produce a partial manifest. The manifest includes the UTC export timestamp (`exportedAt`). The current implementation makes no FHIR or compliance claim.

## Create and edit acceptance criteria

1. The user can create an event for exactly one existing person from the Health events entry point.
2. Save requires a non-blank title, supported type, valid ISO start date, and an end date that is equal to or later than the start date when supplied. Approximate dates remain visibly approximate.
3. The form can record or leave blank hospital, doctor, doctor reference, facility reference, and notes. It does not invent a provider, date, diagnosis, or procedure detail.
4. The user can edit event metadata later. Editing metadata keeps the event ID and existing attachments and updates its audit fields.
5. The user can archive an event only through explicit detail UI with an acknowledgement checkbox. Archival soft-deletes the event (`deletedAt`), unlinks attached documents/visits/bills without deleting clinical rows, and clears `relatedEventId` on other events that pointed at it. Archived events disappear from lists and reject new links. Review confirmation and backfill never archive events. Hard delete and restore-from-archive remain future scope.
6. A related event must reference an existing event and must not reference itself. Same-person related events are allowed, as are mother/baby events owned by different people. Unknown and self references are rejected. The editor groups candidates into **Same person** and **Other household member** sections; detail cards show the relation scope. **`HealthEventJourney`** verifies acceptance journeys keep each timeline scoped to its owner.

## Timeline and attachment acceptance criteria

1. An event detail view shows a chronological timeline with the event metadata and linked Documents, Visits, and Bills. Items with the same date have a stable secondary order and show their source type.
2. The user can attach an existing document, visit, or bill to an event and detach it later. The attachment operation updates only link metadata and appends an audit/change-log entry.
3. A document, visit, or bill may be attached only when its `personId` equals the event’s `personId`. A related mother/baby event does not bypass this rule.
4. Existing document attachment uses the document’s `episodeId` convention and does not copy or rewrite the original bytes. Document title, type, date, tags, and event link remain editable metadata; `contentHash` and the original local file stay immutable.
5. If an item is already linked to another event through its single `episodeId` field, the user must explicitly replace or detach that link. The app must not silently move it as a side effect of opening an event.
6. Event lists and detail views are scoped to the selected person, with an explicit option to open a related person’s event. A mother’s C-section discharge summary therefore remains on the mother event; a neonatal discharge summary remains on the baby event.

## Event-scoped capture

1. From an event detail view, “Capture record” opens the existing capture flow with both the owning person and the event preselected. The user can change the document title, type, and date before save. Event-scoped capture exposes an explicit **Date is approximate** checkbox with day/month/year precision chips; month/year values persist as `YYYY-MM-00` / `YYYY-00-00` with `documentDateApproximate` set. Review confirmation never auto-changes capture metadata.
2. A document captured from an event stores the event link only after the original bytes have been durably staged and hashed. Capture failure leaves the staged original recoverable.
3. Capturing an old record from an event sets `isBackfill = true`. Backfill confirmation may create historical documents, visits, lab results, immunizations, prescriptions, bills, and links to the event, but it must not automatically create a MedicationPlan, inventory row, Appointment, Order, or reminder. A current medicine plan still requires the existing explicit promotion action.
4. Capturing a record for one member from a related mother/baby event never changes the document’s owning person. The user must switch to the other person’s event to attach that record.

6. The user can explicitly link, create or clear a follow-up appointment for each visit linked to the event. Links require a planned or booked appointment on or after the visit date for the same person. Review confirmation and backfill never auto-link from this screen.

## Event bundle export and sharing

“Share event bundle” creates a temporary ZIP under the app’s export directory and sends it through the existing non-exported `FileProvider`. The current bundle contract is:

- `event.json` with the event’s editable metadata, related-event reference, audit fields, typed scoped documents/visits/bills/prescriptions/lab reports/results, and its document-to-file map;
- `README.txt` explaining that the bundle is a household record export and contains no medical interpretation;
- `bills.csv` with the linked bill details; and
- `originals/NNN-date.ext` entries for every linked document, ordered by document date, title, and ID.

The exporter preserves original bytes exactly and avoids API keys, OAuth tokens, backup passphrases, or other secrets. If any linked original is unavailable locally, the complete export fails rather than sharing a partial manifest; the user must make the original available before retrying. ZIP document order is deterministic by date, title, and ID. Sharing an event bundle does not upload it to Drive or alter Drive state. The manifest includes the UTC export timestamp. The event export is a household convenience bundle, not a validated FHIR package.

## Example acceptance journeys

### Mother’s C-section and baby’s birth

1. Create an adult’s `DELIVERY` event, “C-section delivery”, with the delivery date and hospital.
2. Create the child’s `BIRTH` event with the birth date and link it to the delivery event.
3. Capture and confirm the mother’s admission note, operative note, discharge summary, prescription, and hospital bill into the mother event. Capture the baby’s birth/discharge papers into the baby event.
4. Open each event and verify that its timeline shows only records owned by that person, while the related-event affordance links the two timelines.
5. Export each event bundle and verify the metadata/manifest plus byte-identical originals. Removing an event link must leave the original documents available.

### Historical surgery backfill

1. Create a person’s `SURGERY` event with an approximate date and a hospital note.
2. Capture old reports and bills from the event with the old-record toggle enabled.
3. Confirm the records and verify their event links, `isBackfill` state, and historical timeline.
4. Verify that no active medicine plan, inventory item, appointment, order, or reminder was created by that confirmation.

### Same-person related surgery follow-up

1. Create a person’s index `SURGERY` event with the operative date.
2. Create a follow-up `SURGERY` or `OTHER` event for the same person and link it to the index event under **Same person**.
3. Capture or attach operative and review records into each event separately.
4. Open each event and verify its timeline shows only that person’s records while the related-event card shows **Same person** scope.
5. Export each bundle and verify scoped metadata plus byte-identical originals.

## Architecture and verification plan

The repository boundary is the source of truth. The current source exposes `HealthEvent`, `CaptureMode.episodeId`, a Room health-events table, repository operations for `upsertHealthEvent`, `linkDocumentToEvent`, `linkVisitToEvent`, and `linkBillToEvent`, the event UI, and `EventArchive`. The remaining work is integration and verification across these layers:

- **Data:** verify owner/date indexes, audit/change-log writes, transactional link validation, same-person relations, and `HealthState.events` filtering for active people.
- **Domain:** verify date, ownership, relation scope (`HealthEventRelationRules`), journey invariants (`HealthEventJourney`), backfill, and link replacement/detach behavior; event timeline ordering and bundle scoping remain acceptance work.
- **UI:** event list/detail/create-edit forms, grouped related-event picker, scope-labelled related-event cards, document attachment, related-event navigation, and event-scoped capture are present. Attach-existing controls for visits/bills and approximate-date capture are implemented. Direct follow-up appointment association is implemented on event detail (**Link existing**, **Schedule new**, **Clear link** per event-linked visit); review confirmation and backfill never auto-link from this screen.
- **Export:** `EventArchive` currently assembles the complete ZIP from immutable local originals and fails if one is missing. The manifest includes an export timestamp; do not change the completeness rule without a product decision.

Verification must include unit or repository tests for invalid dates, ownership mismatch, self-links, replacement/detach behavior, same-person and mother/baby related events, immutable original bytes, backfill suppression, deterministic bundle ordering, complete-export failure when an original is missing, and bundle export without secrets. Root must run the build and the emulator journey before changing this feature from **Implementing** in `docs/ACCEPTANCE.md`.

## Recorded verification

2026-09-16: debug assembly, scoped ZIP unit tests, event repository tests, v1→v3 migration and event form/capture instrumentation passed. We inspected the fictional C-section event UI and generated its actual event ZIP through the app; the original PDF hash matched, and Android sharing opened successfully without sending.
