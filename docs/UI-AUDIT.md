# UI audit: why the app looks "vibe coded"

Date: 2026-11-02. Scope: every Compose screen under `app/src/main/java/com/familyhealth/app/ui/` (25 files, about 9,400 lines), the v2 reference design, and the latest device screenshots. Benchmark: a separate redesign project that the owner considers the "professional" bar. Screenshot filenames in the Evidence columns refer to captures that are not included in this repository.

## Verdict

The app matches its v2 mockups closely, so the problem isn't how well it was implemented. The problem is the system underneath. There are no real design tokens, components or information architecture rules, so every screen improvises. The v2 mockups also share the usual generated-design defaults: warm stone beige, Manrope, pill buttons everywhere and outlined chips on everything. Copying them faithfully gave a faithful copy of a generic look.

MyCar felt professional because it set rules first (principles P-1 to P-7 and testable VIS-01 to VIS-07), froze the tokens, built a clickable prototype, and only then rewrote screens. This app skipped those steps.

## Findings

Severity: **S1** misleads or harms a medical decision · **S2** looks unprofessional on every screen · **S3** polish.

### 1. State and safety

| # | Sev | Finding | Evidence |
|---|---|---|---|
| 1.1 | S1 | **Error, danger and success all render as near-black.** `error = Controls`, `Danger = Controls`, `Success = Controls`. A validation error, an overdue vaccine, an abnormal lab and a taken dose all have the same colour. The only differences are border weight and bold text, which you can't scan at a glance. | `Theme.kt` palette; `StatusChip` in `Components.kt` |
| 1.2 | S1 | **Developer values leak into clinical copy.** "Extracted patient match: true", the placeholder "Frequency: OD, BD, WEEKLY or SOS", and raw `enum.name.lowercase()` labels such as allergy severity. | `ReviewUi.kt:254`, `ClinicalProfileUi.kt:262`, review screenshot |
| 1.3 | S1 | **Mixed 12 h and 24 h times on the same card.** Medicines shows "every Wednesday · 20:00" next to "Next today 8:00 PM". Formatters use both `HH:mm` and `h:mm a`, and ignore the system setting. | `medicines-default.png`; 6× `HH:mm`, 2× `h:mm a` |
| 1.4 | S2 | **Three date formats in user text.** "14 Oct 2026", "Oct 5, 2026 9:00 AM" and ISO "2026-10-14" ("Book tests for 2026-10-14: LFT") all appear on one screen. There are 7 separate `format*` helpers. | `next-visit-final.png`, `today-final.png` |
| 1.5 | S2 | **The disabled primary action looks almost like the enabled one.** "Confirm checked fields" is a pale pill with no reason given for why it's disabled. | `review.png` |
| 1.6 | S2 | **Two amber banners stacked** on the review screen, saying almost the same thing. | `review.png` |

### 2. Visual system

| # | Sev | Finding | Evidence |
|---|---|---|---|
| 2.1 | S2 | **No spacing scale.** 25 different `dp` values are in use; `6.dp` appears 40 times, along with 3.5, 5, 7, 13, 26 and 42 dp. Rhythm differs card to card. | grep across `ui/*.kt` |
| 2.2 | S2 | **No type scale.** About 19 different font sizes, mostly hard-coded `fontSize`, including 10 sp and 11 sp. The Material `Typography` is restyled but barely used. Numbers (doses, lab values, stock) have no tabular figures. | `Components.kt`, grep |
| 2.3 | S2 | **No button hierarchy.** 127 `TextButton`, 7 outlined, 5 filled, plus custom pills. One row often mixes a tonal pill, bare text and an overflow menu ("Log dose / Adjust stock / ⋮"), and sometimes more than one primary-looking action. | `medicines-default.png`, `next-visit-final.png` |
| 2.4 | S2 | **Every surface has a border.** Cards, chips, buttons, fields and avatars are all outlined in 1–1.5 px. With no tonal depth, the page reads flat and busy. | all screenshots |
| 2.5 | S2 | **Chips are overused.** "Weekly", "Approx", "Due", "55%", "3 of 4 ready", stock and next dose are all the same outlined pill, so none stands out. | Today, Medicines, Next visit |
| 2.6 | S2 | **Mostly text with few icons.** 19 icon uses across 25 screens; most rows are two lines of text with no leading icon or visual anchor. | grep `Icons.` |
| 2.7 | S2 | **No dark theme**, and `lightColorScheme` is the only scheme. MyCar treats dark and light as equals. | `Theme.kt` |
| 2.8 | S3 | **Floating "Capture" / "Add medicine" button covers list content** and has no bottom padding. | `today-final.png`, `medicines-default.png` |
| 2.9 | S3 | **Header is inconsistent.** Detail screens use a hand-made back arrow, eyebrow, title and subtitle, with a large empty gap above (the review screen loses about 15% of its height). There is no `TopAppBar`, so scrolling doesn't collapse the header and there's no consistent action slot. | `review.png`, `next-visit-final.png` |
| 2.10 | S3 | **Copy errors:** "1 items still to prepare", "5 tablet · 35 days left". | Today, Medicines |

### 3. Structure and interaction

| # | Sev | Finding | Evidence |
|---|---|---|---|
| 3.1 | S2 | **"More" is a junk drawer, and routes are duplicated.** Health events, Emergency card and Labs can each be reached from 2–3 places (People hub, People card buttons, More). This breaks MyCar's P-7 "one way to do each thing". | `FamilyHealthApp.kt:470-476, 636-642` |
| 3.2 | S2 | **The person switcher is repeated per screen** as a row of chips under the title, and the same family-wide question gets a different answer on each tab. There is no global "who am I looking at" control. | Medicines, Next visit |
| 3.3 | S2 | **Too many dialogs.** 50 `AlertDialog`s, including multi-field editors. Long forms in dialogs feel cramped and lose state on rotation. | grep |
| 3.4 | S2 | **Navigation is one `mutableStateOf` plus a sealed `DetailScreen`.** There's no back stack beyond one level (`closeDetail` hard-codes parents), no transitions and no deep links. | `FamilyHealthApp.kt:148-175` |
| 3.5 | S3 | **Today doesn't answer "is everyone OK?" first.** It opens on a dose list. There's no family-level summary such as overdue items, pending reviews or upcoming visits at a glance. | `today-final.png` |
| 3.6 | S3 | **Demo and preview labelling is a chip inside the content.** It takes space on every screen instead of being one persistent, unobtrusive app-level marker. | all preview screenshots |

### 4. Added after advisor review (verified in code)

| # | Sev | Finding | Evidence |
|---|---|---|---|
| 4.1 | S1 | **The review screen never names the person.** The checkbox says "belongs to the selected person" with no name or avatar. With three people, filing a record under the wrong person is the worst mistake the app can make. | `ReviewUi.kt:252` |
| 4.2 | S1 | **Weekly methotrexate gets no high-alert treatment.** It gets the same "Weekly" chip as any medicine. Weekly MTX taken daily is a known fatal dosing error; it needs its own icon, the weekday stated, and "once a week, not daily" wording on Today, Medicines, Review and in notifications. | `FamilyHealthApp.kt:442` |
| 4.3 | S1 | **Extraction confidence is a raw "55%" chip.** The user needs "Check this" or "Unreadable". "Reject" is bare text next to "Re-run", so the destructive action carries no weight. | `ReviewUi.kt:739, 780, 847, 896, 919` |
| 4.4 | S2 | **Who a dose is for is unclear.** Rows show a single-letter avatar with no name, and the saturated person colours (orange, teal, purple) will clash with any state palette. Orange already reads as a warning. | `today-final.png` |
| 4.5 | S2 | **Large text can scale twice.** The in-app toggle multiplies `sp`, and `sp` already follows the system font size. System 1.3 plus the toggle gives about 1.69. | `Theme.kt:59, 127` |
| 4.6 | S2 | **Editor input is lost on rotation.** `rememberSaveable` isn't used anywhere in `ui/`, so a half-typed entry disappears on rotation or process death. | grep |
| 4.7 | S3 | **Not yet audited:** empty, error and first-run states (all screenshots use demo data), the Glance widgets and notifications. | — |

### 5. Current build, real (empty) vault: device check on 2026-11-02

Screens were captured from an API 36 emulator on the working tree of the time.

| # | Sev | Finding | Evidence |
|---|---|---|---|
| 5.1 | S1 (functional) | **The sample design preview failed to load.** The cause was the missing `documents_fts` table plus invalid sample fever data. **Fixed 2026-11-02.** | `MainActivity.kt:158` |
| 5.7 | S2 | **Filters fill the whole first screen of Documents.** Search, type chips, From/To date fields labelled "(YYYY-MM-DD)" for typing, a tag field, doctor chips and three action buttons all come before the first document. | `documents-preview.png` |
| 5.8 | S2 | **Today repeats itself and contradicts itself.** "0 of 2 doses logged today" sits above "2 still due". The 7-day card for MTX says "No scheduled doses in the last 7 days" while an MTX dose is due today. | `today-preview.png` |
| 5.9 | S2 | **Still mixing 12 h and 24 h on the current build:** "every Monday · 20:00" next to "Next today 8:00 PM". MTX still has only a generic "Weekly" chip. | `medicines-preview.png` |
| 5.2 | S2 | **"Open" is used as filler subtitle text** on 5 hub rows (Vitals, Bills & claims, Directory, Emergency cards, Doctor summary). | `more.png`, `people-empty.png` |
| 5.3 | S2 | **The "Add person" button uses a camera icon.** | `people-empty.png` |
| 5.4 | S2 | **People cards have three bare text actions** (Edit / Labs / Summary) with large dead space. The starter-profile copy "Child of Me" reads awkwardly, and the "Me" avatar is a new saturated blue. | `people-empty.png` |
| 5.5 | S2 | **The first-run Today screen is two empty cards** with a "Capture prescription" button that repeats the Capture button. There's no guidance to set up the family first, and about 60% of the screen is blank. | `today-empty.png` |
| 5.6 | S3 | **Health events appears in both People and More.** In More, the "View sample design preview" button is clipped behind the bottom navigation. | `more.png` |

## What is already good (keep it)

- Safety logic is strong: human review before records, original documents kept, demo data kept separate. A redesign must not touch these flows' guarantees.
- Text scaling is considered (`LocalLargeTextScale`, checks at 130%).
- Each person has one avatar colour throughout. This is a good identity cue; keep it.
- Amber is reserved for warnings. That restraint is right; it just needs a full set of state colours around it.

## Proposed structure (advisor recommendation, needs owner sign-off)

- **One global person switcher** in the top app bar: avatar plus name, with **Family** as the default. The per-screen chip rows go. In Family view every row shows avatar plus name, never an initial alone.
- **Four tabs: Today · Medicines · Records · Family.**
  - **Today:** family-level, "is everyone OK?" first: overdue, needs review, low stock, then doses grouped by time.
  - **Records:** Documents, with Review as a pinned inbox at the top, plus Labs, Vaccines, Growth, Vitals and Events.
  - **Family:** person profiles, each with Emergency card, Summary, Allergies/conditions and Bills.
- **Settings, Directories and Lab aliases** move behind a gear in the top bar, and "More" goes away. Emergency card has one route, also reachable from the widget.

## Visual direction (two options for the prototype)

Both options keep MyCar's "colour for state only" rule. Person colours stay as identity but are muted, and only ever appear inside the avatar.

- **A, "Clinical Paper":** cool near-white surfaces, ink text, one deep-teal accent, Inter or IBM Plex Sans with tabular figures, and tonal depth with no borders.
- **B, "Night Ward":** a dark-first relative of MyCar's Night Cluster, with slate surfaces and Atkinson Hyperlegible. A light theme exists as an equal option.
- **State roles in both:** critical (abnormal, overdue, error) · warn (low stock, due soon) · attention (needs review; a distinct hue, not amber) · ok · info.
- **Never colour alone:** each state also carries an icon, a text label (for example "High ▲ 2.1× ULN" or "Overdue 3 d") and a content description. Abnormal lab values are also shown by their position on a range bar.

## Recommended redesign process (mirrors MyCar)

1. **Requirements:** principles and testable visual requirements (contrast, type scale, one card, one row, one header, button hierarchy, colour for state only, dark and light). Write the **safety encoding rules first**: person identity, high-alert medicines and review states.
2. **Two visual directions** as a clickable prototype of Today, Medicines, Review and Labs, plus one widget and one notification. Use realistic edge cases: long drug names, font scale 1.3 and 2.0, three people, and empty states. The owner picks one, then the tokens are frozen.
3. **Foundation PR:** tokens (colour, type, spacing, shape), `HealthTheme` dark and light, a component kit (AppBar, Card, ListRow, SectionHeader, StatusBadge, Button set, BottomSheet editor, EmptyState), a date/time formatter that follows the system 12/24 h setting, and navigation with a real back stack.
4. **Screen slices** in order of use: Today → Medicines → Review → Next visit → Labs/Growth/Vaccines → Documents/Backfill → the rest. Each slice ships with screenshots at 1.0 and 1.3 font scale in dark and light.
5. **Retire** the v2 reference design as the visual authority once the new tokens are frozen. Keep it as history, like v1.

### Containing regression risk

- **Navigation rewrite first, alone, with no visual change.** It must cover the widget deep links (`FamilyHealthApp.kt:158-173`) and the hard-coded parents in `closeDetail` (`:175`).
- **Treat the 233 `testTag`s as a contract.** Keep a list and fail the build when a tag disappears. Update visible-text matchers in the same slice that changes the copy.
- **Move the Review flow last among the core screens.** `ReviewFlowUiTest`, `ReviewLifecycleTest` and `ReviewResumeTest` must stay green, plus a manual test that a record can't be filed under the wrong person.
- **Move dialogs to bottom sheets one editor at a time**, using `rememberSaveable`.
- **Run a TalkBack pass on the foundation PR**, not at the end.

## Owner decisions needed

1. A global person switcher with a family-level Today.
2. Four tabs (Today · Medicines · Records · Family), with Review inside Records.
3. Visual direction A or B, chosen after seeing the prototype.
4. Person colours become muted identity only.
5. High-alert medicine treatment (weekly MTX) is a hard requirement of the redesign.
