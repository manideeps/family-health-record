# Design v3: "Clinical Paper"

Status: **direction A chosen by the owner on 2026-11-02. Tokens frozen.** This document supersedes the earlier v1 and v2 designs as the visual authority.

- **Mockups:** design canvas "Family Health redesign" (not published). Row A2 is the current target: iteration 2 after the advisor's UI/UX review, adding Today states, the off-day guard, the Records hub, and the notification and widget. Row B, Night Ward, was not chosen and is kept as a dark reference.
- **Why:** `docs/UI-AUDIT.md`.
- **Advisor review:** an independent review on 2026-11-02 has been applied: field contrast, selection cues, person scope, splitting the navigation slice, deep-link safety, missing slices.

The structural choices below are drawn in the mockups the owner picked: four tabs, a global person switcher, muted person colours and high-alert medicine treatment. They are recorded as **accepted with the direction; owner to confirm any change**. They also change spec §8 (`family-health-app-spec.md`: tabs Today·People·Documents·Medicines·More plus a FAB, and the S6 person hub). Slice 2b amends that section of the spec.

## 1. Principles

| ID | Principle |
|---|---|
| P-1 | **Everyone OK first.** Today answers "does anyone need something now?" before anything else. The backfill backlog never counts as needing something (spec R8: no nagging). |
| P-2 | **Never fake data.** Unknown shows as "Not recorded" or "—", never as 0, a raw enum name, a boolean or an ISO date. |
| P-3 | **Name the person.** Every clinical row, dose, record and review shows the person's avatar *and* name. Initials never appear alone. |
| P-4 | **Colour only for state, never colour alone.** Every state also carries an icon and words. Selection is never shown by tone alone either. |
| P-5 | **High-alert medicines are unmistakable** (definition in §6). The weekly schedule and its weekday are spelled out everywhere the medicine appears, including notifications. |
| P-6 | **One way to do each thing.** Each destination has one route, and there is no "More" junk drawer. |
| P-7 | **Calm.** No decorative gradients, glows, emoji, borders on everything or filler copy. Depth comes from tone, not lines or shadows. |

## 2. Testable visual requirements

| ID | Requirement |
|---|---|
| VIS-01 | Contrast: text ≥ 4.5:1 on its surface (large numbers ≥ 3:1), and control boundaries ≥ 3:1. Checked 2026-11-02 by computed WCAG ratios: light text pairs are 4.62–16.3:1 (lowest is `t3` on `accSoft`), dark 5.19–14.4:1, state text on its own background 5.67:1 or more, and white on every light person colour 5.15:1 or more. The mockups' field outline `#CBD3D3` failed at 1.5:1 and is replaced by `field`. |
| VIS-02 | Type: one family, IBM Plex Sans. The bundled Google Fonts variable build (`res/font/ibm_plex_sans.ttf`) has tabular digits **by default**: all ten advances are 600 units, checked 2026-11-02. It has no `tnum` feature, so don't rely on one. Body ≥ 15 sp, labels ≥ 12 sp, nothing below 11 sp (chart axes only). |
| VIS-03 | One card style, one list row, one section header, one top bar, one bottom navigation. Every screen uses the kit in §5; no screen hand-rolls these. |
| VIS-04 | Button hierarchy: at most **one** primary (filled `acc`) action per screen region. Secondary actions are tonal and tertiary actions are text. A destructive action uses `crit` text with an icon. |
| VIS-05 | A disabled primary action shows why it is disabled, in text next to it. |
| VIS-06 | Touch targets ≥ 48 dp for frequent actions and ≥ 44 dp for everything else. |
| VIS-07 | Dates are "Mon 2 Nov" within the current year and "12 Oct 2026" otherwise. Times follow the system 12 h or 24 h setting (`DateFormat.is24HourFormat`). Plurals and units come from resources (`plurals.xml`), so "1 tablet" and "5 tablets" agree. |
| VIS-08 | Text scaling: `sp` already follows the system font scale. The in-app large-text option raises the effective scale to `max(system, 1.3)` and never multiplies on top of it. No dose, lab value or person name is truncated at effective scale 1.3 or 2.0. |
| VIS-09 | Light theme first: light is the default, with no Material dynamic colour. The dark theme (slice 10, owner-approved 2026-11-03) is an opt-in choice in Settings → Display → Appearance (Light · Dark · Match phone). |
| VIS-10 | Motion: standard Material easing, 200–300 ms, and respect reduced-motion. |
| VIS-11 | Selection cues: a selected segment, chip or tab adds weight 600 plus a check icon or a ≥ 3:1 edge, not only the `s1`/`s2` tone change (1.18:1). |
| VIS-12 | **Wrap vertically, never squeeze sideways** (owner request, 2026-11-02). Facts that don't fit comfortably on one line stack one per line, left-aligned in a straight column (`MetaLines`, `ListRow(metaLines = …)`). Don't join more than two facts with " · ", because they break mid-phrase (e.g. "every Wednesday · ⏎ 20:00"). Groups of badges or chips wrap onto the next line (`BadgeRow`, a `FlowRow`) and never overflow or scroll sideways. Names, doses, values and segment labels wrap rather than ellipsize. The kit test checks this at font scale 2.0. |

## 3. Tokens (frozen)

### Colour

| Token | Light (default) | Dark (slice 10; owner-approved 2026-11-03, opt-in) | Use |
|---|---|---|---|
| `bg` | `#F3F5F5` | `#0E1316` | Page ground |
| `s1` | `#FFFFFF` | `#161D21` | Cards, top bar, bottom nav, action bar |
| `s2` | `#E9EDED` | `#1F282D` | Tonal buttons, segmented track, icon wells |
| `line` | `#DDE3E3` | `#2A353B` | Dividers inside cards (decorative only, never a control boundary) |
| `field` | `#7E8A8A` | `#64737B` | Text-field, checkbox and unselected-chip outlines (3.26:1 on `bg` and 3.57:1 on `s1` light; 3.47–3.81:1 dark) |
| `t1` | `#11191B` | `#E7EDEF` | Primary text |
| `t2` | `#45524F` | `#AEBBC1` | Secondary text |
| `t3` | `#5F6B6D` | `#8D9AA1` | Labels and captions |
| `acc` | `#0E5E5A` | `#9AD4CB` | Primary action fill, links, selected nav |
| `onAcc` | `#FFFFFF` | `#0E1316` | Text on `acc` |
| `accSoft` | `#DCEFEC` | `#1C3532` | Selected nav pill |
| `crit` / `critBg` | `#B3261E` / `#FCEBEA` | `#F4978E` / `#3A1E1C` | Abnormal value, overdue, error, destructive action. Also M3 `error`, which today wrongly equals the control colour (`Theme.kt:93`) |
| `warn` / `warnBg` | `#8A5300` / `#FFF4DE` | `#EBC06A` / `#33291A` | Low stock, due soon, action needed by a date |
| `att` / `attBg` | `#4A3AB5` / `#EEEBFC` | `#BDB2F7` / `#282443` | Needs review, check this field |
| `ok` / `okBg` | `#1D6B43` / `#E5F3EA` | `#8ED3A6` / `#183022` | Taken, in range, clear |
| `info` / `infoBg` | `#1F57A3` / `#E7EEF9` | `#A3C3EE` / `#1A2A3F` | Scheduled, upcoming, suggestion |

**Person identity.** Colour appears inside the avatar only, with white initials. The light palette, in order: `#6A5FA3`, `#3D6F86`, `#9A5A72`, `#5B6E3A`, `#80602F`, `#4F5D78`. The dark palette (slice 10) uses lighter tints with `#0E1316` initials; check each one at ≥ 3:1 against dark `s1` before it ships.
- Mapping happens **at render time**, and nothing is written back to the database. A person's stored `colorArgb` (which is synced in Person JSON) picks the nearest palette entry.
- When two active people would land on the same entry, the later-created person takes the next free entry, so no two people in a household share a colour.

### Type: IBM Plex Sans (OFL, bundled under `res/font/`, licence in `docs/licenses/`)

| Style | Size / line height | Weight | Notes |
|---|---|---|---|
| `display` | 40 / 46 sp | 600 | Hero values, `tnum` |
| `screenTitle` | 30 / 36 sp | 600 | Tab screen titles |
| `barTitle` | 20 / 26 sp | 600 | Detail top bar |
| `cardTitle` | 19 / 24 sp | 600 | Medicine and record titles |
| `rowTitle` | 15 / 20 sp | 600 | List row titles |
| `body` | 15 / 22 sp | 400 | |
| `meta` | 13 / 18 sp | 400 | Secondary lines |
| `label` | 12 / 16 sp | 600 | Uppercase, +0.06 em; section headers and field captions |
| `badge` | 13 / 18 sp | 600 | Status badges |
| `axis` | 11 / 14 sp | 400 | Charts only |

### Spacing, shape, size and icons

- **Spacing:** 4, 8, 12, 16, 20, 24, 32 dp only. Screen gutter 16, card padding 16, gap between cards 12, section header margin 24 above and 8 below.
- **Radius:** cards 16, buttons, fields and segments 12 (track 14, segment 10), badges 8, avatars circular.
- **Heights:** primary and secondary buttons 48, compact buttons 44, top-bar actions 44, badges 28–30, list rows ≥ 60.
- **Icons:** **Material Icons Outlined** from the existing `material-icons-extended` dependency. The app does not use Material Symbols. Sizes: 22 dp in bars and nav, 18–20 dp in rows, 14–16 dp in badges. Use `Icons.Outlined.Report` (octagon) for high-alert. Use a custom vector only where the set has no match, and record it in `res/drawable`.

## 4. Information architecture

| Tab | Contains | Replaces |
|---|---|---|
| **Today** | Family-wide: summary tiles (due, to review, running low), due now, earlier today, coming up. A first-run state guides setting up the family. | Today |
| **Medicines** | Current · As needed · Stopped for the scoped person; stock, adherence, monitoring | Medicines |
| **Records** | Documents (Review pinned as an inbox, Backfill and its coverage grid inside Documents, the document viewer), Labs, Vitals, Visits and Next visit, Vaccines, Growth, Health events, Bills | Documents, Review queue, Backfill, Labs, Vitals, Next visit, Vaccines, Growth, Health events, Bills |
| **Family** | Person list → **person hub (spec S6)**: Emergency card, Allergies and conditions, Summary for the doctor, Diary, Fever diary. Also the Doctor and facility directory, which the emergency card uses for tap-to-call | People, Emergency cards, Health profile, Doctor summary, Diary, Fever, Directory |

- **Top bar:** the global person switcher on the left, then Capture and Settings. Settings holds Backup, Drive, Extraction, Lab aliases, the large-text option and the sample preview.
- **Sample preview marker:** one app-level marker in the top bar, replacing the in-content chip on every screen.
- **"More" is removed in slice 2b.**

### Person scope model

- `selectedScope` is `Everyone` (`null`) or one `personId`. It drives Today, plus the default person on every scoped screen.
- Person-scoped screens (Medicines, Labs, Vitals, Growth, Vaccines, Visits, Diary, Fever, Emergency card, Summary) take `personId` as a **route argument**. When the scope is Everyone, they open on a separately stored `lastScopedPersonId` and show their own switcher. Opening them never changes `selectedScope`.
- **Review always binds to `document.personId`** (`ReviewUi.kt:477`). It never uses the scope or the selected person. The header shows that owner's avatar and name, and "Change" reassigns the document explicitly.
- Deep links (widgets, notifications) carry `personId` as a route argument and **never** call `selectPerson` (today they do: `FamilyHealthApp.kt:160`).

## 5. Component kit (`ui/design/`)

| Component | Notes |
|---|---|
| `HealthTheme` | Tokens via `CompositionLocal`, mapped M3 `ColorScheme` (`error = crit`), Plex `Typography`, no dynamic colour, the VIS-08 scale rule |
| `TopBar` | Person switcher, title (detail screens: back + `barTitle`), up to 2 icon actions, preview marker |
| `PersonSwitcher` / `PersonAvatar` | Avatar always paired with the name, except in the switcher's stacked group, which has an accessible label naming everyone |
| `BottomNav` | 4 items; selected = `accSoft` pill + `acc` + weight 700; a count badge in `att` |
| `Card` | `s1`, radius 16, no border; an emphasis variant adds a 2 dp `att` or `crit` border only where a state requires it |
| `ListRow` | Leading icon well or avatar, title, one short meta line *or* `metaLines` stacked vertically (VIS-12), optional badge, chevron when it navigates |
| `MetaLines` / `BadgeRow` | Vertical fact stack, and a wrapping badge group (VIS-12) |
| `SectionHeader` | `label` style in `t3` |
| `StatusBadge(role, icon, text)` | Roles: critical, warn, attention, ok, info. Text is required, as is a content description |
| `HighAlertBadge` | Octagon icon + schedule words ("Once a week · Mondays only") on `s2`, bold `t1` |
| `SummaryTile` | Number (`tnum`) + optional state icon + label |
| `PrimaryButton` / `SecondaryButton` / `TextAction` / `DestructiveAction` | One primary per region |
| `SegmentedControl` | Track `s2`, selected segment `s1` + weight 600 + check (VIS-11) |
| `RowHeader` | Card or row header line: optional 28 dp avatar, text in 13/18 semibold `t2`, and a trailing badge or time pushed to the end. The trailing item drops under the text when it doesn't fit (VIS-12); the text never truncates (§6b) |
| `RangeBar` | Lab range band in `okBg` with a 1.5 dp `ok` outline, value marker in the state colour, low and high labels under the band edges (merged into one "low – high" line when they would touch), labelled |
| `AdherenceGridChart` / `AdherenceLegend` | Fixed small cells (12 dp daily, 14 dp weekly). The legend (Taken · Missed · Skipped · Not due) sits with the "n of m taken" count beside the grid and wraps below it when narrow (§6b) |
| `FormSheet` | Bottom-sheet editor replacing multi-field `AlertDialog`s; state in `rememberSaveable` |
| `EmptyState` | Icon, one line of guidance, at most one action. Used for first run and empty lists |
| `Formatters` | `formatDay`, `formatDate`, `formatTime` (system 12/24 h), and quantity plurals from `plurals.xml`. All new copy lives in `strings.xml` |

## 6. High-alert medicines

- A plan is **high-alert** when its medicine's **salt** (not its brand or label, e.g. "Folitrax") contains, as a whole word, an entry on `HighAlertRules`, a reviewed list starting with methotrexate. **Any schedule counts.** A *daily* methotrexate plan is the classic fatal error, so `isDailyHighAlert` flags it as a warning instead of letting it pass as routine. (This replaces the earlier "not daily" condition, changed 2026-11-02 while implementing slice 0.)
- High-alert plans show `HighAlertBadge` with the weekday on Today, Medicines, Review and Next visit, in their dose notification text, and on the Today's doses widget.
- Review requires the weekday field to be confirmed explicitly before Confirm is enabled.
- The rule lives in the domain layer with unit tests. The UI never decides high-alert on its own.

## 6a. Interaction rules (iteration A2, advisor review 2026-11-02)

The mockup canvas row "A2" draws these. They are binding for the slices named.

| ID | Rule | Slice |
|---|---|---|
| R-1 | **Undo every one-tap log.** Taken, Given and Skip show a 5 s snackbar ("Folic acid marked taken, 8:05 am · Undo"). The widget shows a confirmation row with Undo. | 3, 9 |
| R-2 | **Off-day high-alert guard.** Logging a high-alert plan on a day it isn't scheduled opens a sheet: "Methotrexate is Mondays only". The safe default is "Don't log". The other two choices are "It was Monday's dose, taken late" and "Record an extra dose today" (in `crit`), with the line "If an extra dose was taken, call the doctor before the next one." This is a domain rule next to `HighAlertRules`. | 4 |
| R-3 | **Today composition.** Tiles show only when non-zero: Overdue (`crit`), Due, Running low (`warn`). The review count is not a tile, because the Records badge carries it. Sections: Overdue → Due now → Later today → collapsed "N taken today" → Coming up. A dose is "due now" from 30 minutes before its slot to 60 minutes after; later than that it is overdue (`TodayBoard`). A high-alert dose gets the full card; every other dose is a compact row with one action, and tapping the row opens a sheet for Skip, Snooze and actual time. Today also has an all-clear state ("Everyone is up to date" + next dose) and a first-run setup checklist (family, notifications, exact alarms, battery, Drive, AI) until it is complete or dismissed. | 3 |
| R-4 | **Stock states.** Low (≤ `lowStockDays`) is `warn`; none left or expired is `crit`. One fact has one state colour. | 4 |
| R-5 | **The filled button is the item's next required action**, e.g. Refill when stock is low, Taken when a dose is due. | all |
| R-6 | **Notifications** (P-5): the title is "Person · Medicine strength", the body is the dose in words plus the schedule, and high-alert plans add the weekday line. Actions: Taken · Snooze 30 min · Skip. Notifications are grouped per family. Tapping one opens that dose through the slice 2a intent mapping (`setContentIntent`). | 9 |
| R-7 | **Widget logs doses.** A Glance `actionRunCallback` Taken/Given button, with overdue doses first, then the R-1 confirmation. | 9 |
| R-8 | **Review keeps the original in view.** A pinned crop of the line being checked sits above the fields, with the uncertain text highlighted. "Whole page" opens a sheet and keeps form state. The Confirm label stays plain, with the reason line above it (VIS-05). Policy text is a `t3` footnote, not a warning banner. | 7 |
| R-9 | **Records is a hub.** Search, then an Inbox with per-document states (Reading… · Needs review · Couldn't read + Retry · Failed + reason, e.g. no AI key or offline), then Browse rows (Documents, Labs, Visits, Vaccines, Growth, Vitals, Events, Bills). Child-only rows are hidden for adults. The Labs test picker wraps (VIS-12). | 5, 6 |
| R-10 | **Motion.** Tab changes have no animation. Detail screens fade through in 200 ms. Sheets slide. Taken morphs to a check. Lists don't animate reflow. | 1–3 |
| R-11 | **Adherence.** Daily plans show week rows of 7 with a weekday header; weekly plans show 12 cells, one per week. No more than 7 cells in a row. | 4 |

The product spec needs matching amendments in slice 2b: 6.6 R7 ("WEEKLY badge" becomes the R-2/P-5 treatment), and §8 S6, whose hub tabs duplicate Records and break P-6.

## 6b. Combined design refresh (owner-approved 2026-12-04)

A layout-only refresh that keeps the §3 tokens. The owner compared mockups from Google Stitch, ChatGPT and the current app, and approved a combined mockup that takes the best part of each.

- **Header line over body.** A Today dose row or card, a Records inbox document row and a Labs result card start with a `RowHeader`. The person (avatar + name) or the date is on the left. On the right is the state: a "Was due …" `crit` badge, a document-state badge or a lab flag, or else the plain time. The body below holds the title and meta on the left and the action on the right.
- **Today, filled button (refines R-5 under VIS-04).** Only the first compact row of the Overdue section gets a filled Taken/Given, and only when that section has no high-alert card, which carries its own filled Taken. Every other compact row, and a pinned reminder dose, uses the tonal button. When the Overdue section holds a high-alert card, that card's filled Taken stays the section's one filled action even if a compact dose there is older. This is a deliberate trade-off: the high-alert dose is the one that must not be missed or doubled.
- **Records inbox.** Document actions (Set up · Retry · Read) are tonal buttons. None is filled, because none is the single next required action. Documents that need review stay in the Review queue row and are not repeated.
- **Labs.** The result card shows the date and flag on the header line, then the value, the `RangeBar`, the printed range, and "Open original" as a text action. The chart card header reads "Test · date" with the flag, then the value in `screenTitle`.
- **Medicines adherence.** Small fixed cells, with the count and the legend beside them (P-4: state is never colour alone). R-11's rows of at most 7 are unchanged.

## 7. Build plan

Each slice is one reviewable change. It keeps all unit and instrumented tests green (instrumented runs always use `ANDROID_SERIAL=emulator-5554` and `-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true`, and never a phone holding real data), records screenshots at effective scales 1.0 and 1.3 using the sample preview, and updates the progress notes.

| # | Slice | Contents | Exit criteria |
|---|---|---|---|
| 0 | **Guardrails** | A test-tag contract: a list of tags plus a test that fails if one disappears, with an explicit allowlist for planned renames (`nav_people`, `nav_documents`, `nav_more`). `Formatters` + `plurals.xml` + unit tests. Bundled IBM Plex Sans; the font download needs the owner's OK. `HighAlertRules` + tests. | Contract test passes; formatter and high-alert tests pass; the font renders |
| 1 | **Foundation** | `ui/design/` tokens, `HealthTheme` and the §5 kit with previews. **This intentionally restyles every screen through the global theme** (colours, type, `error`), without layout changes. VIS-08 scaling fix. Person-colour render mapping. | Kit previews; contrast unit test over the token pairs; a font-scale test of the kit at 1.3 and 2.0; TalkBack labels on the kit |
| 2a | **Navigation engine** | Add navigation-compose (check its current API in the docs first). A NavHost hosts the **current five tabs and screens unchanged**, with a route per `DetailScreen`, a real back stack, and parents derived from the back stack rather than hard-coded `closeDetail` (`FamilyHealthApp.kt:175`). Widget and notification intents keep the **explicit extras-to-route mapping, applied after unlock** (`MainActivity.kt:116,289`). **No `navDeepLink`**: the activity is exported. | Route-table test (every `DetailScreen` has exactly one route); a test per widget target, including while locked and on `onNewIntent` mid-review; back-stack tests for Backfill→Review→back and NextVisit→Summary→back; tab switches never change the selection; `StateRestorationTester` on Review's unsaved-changes guard (`ReviewUi.kt:215`) |
| 2b | **New IA** | Four tabs, top bar with person switcher and Settings, the §4 scope model, "More" removed, `selectPerson` removed from deep links, spec §8 amended | Every old destination is reachable by exactly one route; switching scope never changes Review's owner |
| 3 | **Today** | Rebuilt per the mockup, including the first-run state | Mockup parity screenshot; Today tests updated in the same change |
| 4 | **Medicines** | Cards, segmented lists, high-alert treatment, stock and adherence, monitoring row; stock and dose editors become `FormSheet`s | MTX weekday everywhere; editors survive rotation |
| 5 | **Records: documents** | Documents list with the Review inbox, a Filter button replacing the always-open filter panel, Capture flow, Backfill and its coverage grid, document viewer | Capture and backfill journeys pass; no filter fields shown by default |
| 6 | **Records: clinical** | Labs (range bar, trend chart), Vitals, Visits and Next visit, Vaccines, Growth, Events, Bills | Lab, growth and vaccine tests pass; chart screenshots |
| 7 | **Review** | Owner header bound to `document.personId`; "Check this" and "Unreadable" instead of percentages; dose spelled out; required weekday for high-alert plans; Reject as a destructive action (keeps `review_reject_confirm`); disabled Confirm with its reason | Tests written first: with the scope set to person B, a document for A shows and files under A; Confirm stays disabled until the person is confirmed; the MTX weekday appears. `ReviewFlowUiTest`, `ReviewLifecycleTest` and `ReviewResumeTest` pass with text matchers updated in the same change; manual misfile check |
| 8 | **Family + Settings** | Person hub (S6), emergency card route with `personId`, directory, remaining editors moved to sheets, Settings consolidated | No `AlertDialog` editors left with more than one field |
| 9 | **Widgets and notifications** | Glance widgets restyled; notification copy per P-5; **add notification tap targets** (`setContentIntent` exists nowhere today) through the slice 2a intent mapping | Widget screenshots; MTX notification names the weekday and opens the right dose |
| 10 | **Dark theme** (done, opt-in) | Dark column of §3 and dark person tints; owner approved 2026-11-03 | VIS-01 recomputed for dark |

**Order rationale:** guardrails and the kit come first, so screens never hand-roll styles. The navigation engine changes with no visible difference, so regressions are easy to isolate, and only then does the IA move. Review comes last among the core screens because it guards record safety, and its guard tests are written before it changes.
