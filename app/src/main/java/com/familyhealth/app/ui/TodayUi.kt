package com.familyhealth.app.ui

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DoseLogTime
import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.logic.PhoneMaker
import com.familyhealth.app.domain.logic.SetupChecklist
import com.familyhealth.app.domain.logic.SetupStep
import com.familyhealth.app.domain.logic.TodayBoard
import com.familyhealth.app.domain.logic.WeekdayCheckRules
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.CaptureMode
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.FoodTiming
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.ImmunizationStatus
import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.OrderStatus
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Reminder
import com.familyhealth.app.domain.model.ReminderKind
import com.familyhealth.app.domain.model.ReminderState
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.platform.WeekdayCheckStore
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.HighAlertBadge
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonAvatar
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.Radius
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.RowHeader
import com.familyhealth.app.ui.design.ScreenTitle
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Sizes
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.SummaryTile
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import com.familyhealth.app.ui.navigation.DetailScreen
import com.familyhealth.app.widget.DoseKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

/** How long the Undo snackbar stays up after a one-tap log (DESIGN-V3 R-1). */
private const val UNDO_SNACKBAR_MILLIS = 5_000L
private const val SNOOZE_MILLIS = 30 * 60_000L
private const val COMING_UP_STOCK_ROWS = 3
private const val COMING_UP_REMINDER_ROWS = 2

/** How long the dose a reminder opened stays highlighted. */
private const val FOCUS_HIGHLIGHT_MILLIS = 3_000L

/** Saves the one-shot "open on this dose" request across rotation and process death; null is simply not saved. */
internal val DoseKeySaver: Saver<DoseKey?, Any> = Saver(
    save = { key -> key?.let { listOf(it.planId, it.scheduledAt) } },
    restore = { saved -> (saved as? List<*>)?.let { DoseKey(it[0] as String, it[1] as Long) } },
)

/** A due dose with everything the rows need, resolved once. [highAlert] comes from `HighAlertRules`, never from the UI. */
private class DoseView(
    val dose: TodayBoard.Dose,
    val person: Person,
    val color: Color,
    val medicine: Medicine?,
    val highAlert: Boolean,
    val reminder: Reminder?,
) {
    val plan: MedicationPlan get() = dose.plan
    val key: String get() = "${plan.id}_${dose.scheduledAt}"
    val isChild: Boolean get() = person.isChildOverride == true
}

private class DoseActions(
    val resources: Resources,
    val time: (Instant) -> String,
    val oneTap: (DoseView) -> Unit,
    val more: (DoseView) -> Unit,
    /** [DoseView.key] of the dose a reminder just opened, while it is highlighted. */
    val highlightKey: String? = null,
    val focusRequester: BringIntoViewRequester = BringIntoViewRequester(),
)

/**
 * The Today tab (DESIGN-V3 R-3): summary tiles, then Overdue, Due now, Later today, a collapsed "taken" row
 * and Coming up, or an all-clear card once every dose is logged. It honours the household scope
 * (`state.selectedPersonId`). Which doses are overdue is decided by `TodayBoard`; this only presents.
 */
@Composable
internal fun TodayScreen(
    state: HealthState,
    open: (DetailScreen) -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onCapture: (CaptureMode) -> Unit,
    onOpenMedicines: () -> Unit,
    clock: Clock = Clock.systemDefaultZone(),
    onOpenFamily: () -> Unit = {},
    setupEnvironment: SetupEnvironment = rememberAndroidSetupEnvironment(),
    onSetupStep: ((SetupStep) -> Unit)? = null,
    focusDose: DoseKey? = null,
    onFocusDoseHandled: () -> Unit = {},
    weekdayCheckStore: WeekdayCheckStore = rememberWeekdayCheckStore(),
) {
    val context = LocalContext.current
    val resources = context.resources
    val zone = ZoneId.systemDefault()
    val is24Hour = DateFormat.is24HourFormat(context)
    val locale = Locale.getDefault()

    // Doses slip from "due now" to overdue as the day goes on, so the screen re-reads the clock every minute.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L); tick++ } }
    val now = remember(state, tick) { clock.instant() }
    val today = now.atZone(zone).toLocalDate()
    fun timeText(at: Instant) = Formatters.time(at.atZone(zone).toLocalTime(), is24Hour, locale)

    val scopeId = state.selectedPersonId
    val colors = PersonColors.forPeople(state.people)
    val peopleById = state.people.associateBy { it.id }
    val medicinesById = state.medicines.associateBy { it.id }
    val accent = LocalHealthColors.current.acc

    val board = remember(state.activePlans, state.recentDoseEvents, now, scopeId) {
        TodayBoard.board(state.activePlans, state.recentDoseEvents, now, zone, scopeId)
    }
    val hasSchedule = state.activePlans.any { it.active && it.scheduleType != ScheduleType.AS_NEEDED && (scopeId == null || it.personId == scopeId) }

    fun view(dose: TodayBoard.Dose): DoseView? {
        val person = peopleById[dose.plan.personId] ?: return null
        val medicine = medicinesById[dose.plan.medicineId]
        val reminder = state.reminders.firstOrNull {
            it.kind == ReminderKind.DOSE && it.refId == dose.plan.id && it.originalFireAt == dose.scheduledAt &&
                it.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED, ReminderState.FIRED)
        }
        return DoseView(dose, person, colors[person.id] ?: accent, medicine, HighAlertRules.isHighAlert(medicine), reminder)
    }

    val overdue = board.overdue.mapNotNull(::view)
    val dueNow = board.dueNow.mapNotNull(::view)
    val later = board.later.mapNotNull(::view)
    val logged = board.logged.mapNotNull(::view)

    // One-tap log with an Undo snackbar (R-1). The snackbar lives in the shell, so Undo still works after leaving Today.
    // [at] is when the dose happened: now for a one-tap log, or the time picked in "taken at a different time".
    fun log(view: DoseView, action: DoseAction, at: Instant? = null) {
        scope.launch {
            val loggedAt = at ?: clock.instant()
            val result = runCatching {
                repository.logDose(
                    LogDose(
                        view.plan.id, scheduledAt = view.dose.scheduledAt, loggedAt = loggedAt.toEpochMilli(), action = action,
                        amount = view.dose.scheduled.amount, loggedByUser = "Household",
                        idempotencyKey = "dose:${view.plan.id}:${view.dose.scheduledAt}:$action",
                    ),
                )
            }
            val event = result.getOrNull()
            if (event == null) {
                snackbars.currentSnackbarData?.dismiss()
                snackbars.showSnackbar(result.exceptionOrNull()?.message ?: resources.getString(R.string.today_dose_save_failed))
                return@launch
            }
            val template = when {
                event.action == DoseAction.SKIPPED -> R.string.today_marked_skipped
                view.isChild -> R.string.today_marked_given
                else -> R.string.today_marked_taken
            }
            val message = resources.getString(template, view.plan.label, timeText(loggedAt))
            snackbars.currentSnackbarData?.dismiss()
            val timeout = launch {
                delay(UNDO_SNACKBAR_MILLIS)
                snackbars.currentSnackbarData?.takeIf { it.visuals.message == message }?.dismiss()
            }
            val outcome = snackbars.showSnackbar(message, actionLabel = resources.getString(R.string.today_undo), duration = SnackbarDuration.Indefinite)
            timeout.cancel()
            if (outcome == SnackbarResult.ActionPerformed) {
                runCatching { repository.undoDoseEvent(event.id) }
                    .onSuccess { snackbars.showSnackbar(resources.getString(R.string.today_undone, view.plan.label)) }
                    .onFailure { snackbars.showSnackbar(it.message ?: resources.getString(R.string.today_undo_failed)) }
            }
        }
    }

    fun snooze(view: DoseView) {
        val reminder = view.reminder ?: return
        scope.launch {
            runCatching { repository.snoozeReminder(reminder.id, clock.millis() + SNOOZE_MILLIS) }
                .onSuccess { snackbars.showSnackbar(resources.getString(R.string.today_snoozed)) }
                .onFailure { snackbars.showSnackbar(it.message ?: resources.getString(R.string.today_snooze_failed)) }
        }
    }

    // First-run setup (R-3). Statuses are read from the device on every resume, so coming back from a settings page updates them.
    var setupRefresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { setupRefresh++; onPauseOrDispose { } }
    var setupHidden by remember { mutableStateOf(setupEnvironment.isHidden()) }
    val setupProgress = remember(setupRefresh, state.people, setupEnvironment) {
        SetupChecklist.progress(setupEnvironment.signals(state.people.map(Person::name)))
    }
    val setupActions = rememberSetupActions(onOpenFamily, { open(DetailScreen.Settings) }, { setupRefresh++ })

    // One-time weekday check for existing weekly high-alert plans. Shown for everyone whatever the household scope (a
    // safety prompt must not hide behind a filter), and never over the sample preview.
    var weekdayConfirmed by remember(weekdayCheckStore) { mutableStateOf(weekdayCheckStore.confirmed()) }
    val weekdayChecks = remember(state.activePlans, state.medicines, weekdayConfirmed, state.isDemoDataVisible) {
        if (state.isDemoDataVisible) emptyList()
        else WeekdayCheckRules.plansNeedingCheck(state.activePlans, medicinesById, weekdayConfirmed)
    }

    var sheetKey by rememberSaveable { mutableStateOf<String?>(null) }
    var takenExpanded by rememberSaveable { mutableStateOf(false) }
    val overdueRequester = remember { BringIntoViewRequester() }
    val dueRequester = remember { BringIntoViewRequester() }

    // A reminder or widget opened one dose (R-6). It is scrolled to and highlighted briefly. The household scope is
    // never changed for it: a dose of someone outside the scope (or a logged one while the board shows only the all-clear
    // card) is pinned as its own small section at the top instead, until the user hides it.
    var pinnedKey by rememberSaveable(stateSaver = DoseKeySaver) { mutableStateOf<DoseKey?>(null) }
    var highlightKey by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { BringIntoViewRequester() }
    val latestState by rememberUpdatedState(state)
    val latestBoard by rememberUpdatedState(board)
    val householdLoaded = state.people.isNotEmpty()
    // Survives rotation, so a request that was already acted on is not replayed when the screen is rebuilt.
    var focusConsumed by rememberSaveable(focusDose) { mutableStateOf(false) }

    LaunchedEffect(focusDose, householdLoaded) {
        val key = focusDose ?: return@LaunchedEffect
        // Until the household has loaded, "no such dose" would be a false alarm.
        if (focusConsumed || !householdLoaded) return@LaunchedEffect
        focusConsumed = true
        val dose = findDose(latestState, key, clock.instant(), zone)
        if (dose == null) {
            pinnedKey = null
            highlightKey = null
            scope.launch {
                snackbars.currentSnackbarData?.dismiss()
                snackbars.showSnackbar(resources.getString(R.string.today_focus_gone))
            }
        } else {
            val scoped = latestState.selectedPersonId
            val outsideScope = scoped != null && dose.plan.personId != scoped
            if (outsideScope || (dose.isLogged && latestBoard.isAllClear)) pinnedKey = key
            else {
                pinnedKey = null
                if (dose.isLogged) takenExpanded = true
            }
            highlightKey = "${key.planId}_${key.scheduledAt}"
            if (dose.isLogged) scope.launch {
                snackbars.currentSnackbarData?.dismiss()
                snackbars.showSnackbar(resources.getString(R.string.today_focus_already_logged, dose.plan.label))
            }
        }
        onFocusDoseHandled()
    }
    LaunchedEffect(highlightKey) {
        if (highlightKey == null) return@LaunchedEffect
        withFrameNanos { } // let the pinned section or the expanded taken list compose first
        focusRequester.bringIntoView()
        delay(FOCUS_HIGHLIGHT_MILLIS)
        highlightKey = null
    }

    val pinnedDose = remember(pinnedKey, state.activePlans, state.recentDoseEvents, now) { pinnedKey?.let { findDose(state, it, now, zone) } }
    val pinnedOutsideScope = pinnedDose != null && scopeId != null && pinnedDose.plan.personId != scopeId
    // Shown only while it is not already visible in the normal layout (and not at all if its plan was stopped meanwhile).
    val pinnedView = pinnedDose?.takeIf { pinnedOutsideScope || (it.isLogged && board.isAllClear) }?.let(::view)

    val actions = DoseActions(
        resources = resources,
        time = ::timeText,
        oneTap = { log(it, DoseAction.TAKEN) },
        more = { sheetKey = it.key },
        highlightKey = highlightKey,
        focusRequester = focusRequester,
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.l).padding(bottom = Space.xxl),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Column(Modifier.padding(horizontal = Space.xs, vertical = Space.s)) {
            MetaLines(listOf(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale).format(today)))
            ScreenTitle(stringResource(R.string.today_title))
        }

        // Until the first state arrives there are no people, which would flash the card for someone who finished setup.
        if (state.people.isNotEmpty() && SetupChecklist.isVisible(setupProgress, setupHidden)) SetupChecklistCard(
            setupProgress, onSetupStep ?: setupActions,
            autostart = PhoneMaker.autostartAdvice(setupEnvironment.manufacturer),
            onHide = { setupEnvironment.hide(); setupHidden = true },
        )

        weekdayChecks.forEach { item ->
            val person = peopleById[item.plan.personId] ?: return@forEach
            WeekdayCheckCard(
                item, person.name,
                onConfirm = { weekdayCheckStore.confirm(item.plan.id, item.days); weekdayConfirmed = weekdayCheckStore.confirmed() },
                onChange = onOpenMedicines,
            )
        }

        pinnedView?.let { PinnedDose(it, pinnedOutsideScope, now, actions, onHide = { pinnedKey = null }) }

        val lowStock = remember(state.inventory, state.activePlans, scopeId) { TodayBoard.lowStock(state.inventory, state.activePlans, scopeId) }
        val dueCount = dueNow.size + later.size
        if (overdue.isNotEmpty() || dueCount > 0 || lowStock.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                if (overdue.isNotEmpty()) SummaryTile(
                    "${overdue.size}", stringResource(R.string.today_tile_overdue), { scope.launch { overdueRequester.bringIntoView() } },
                    Modifier.weight(1f).fillMaxHeight().testTag("today_tile_overdue"), StatusRole.Critical,
                )
                if (dueCount > 0) SummaryTile(
                    "$dueCount", stringResource(R.string.today_tile_due), { scope.launch { dueRequester.bringIntoView() } },
                    Modifier.weight(1f).fillMaxHeight().testTag("today_tile_due"),
                )
                if (lowStock.isNotEmpty()) SummaryTile(
                    "${lowStock.size}", stringResource(R.string.today_tile_low), onOpenMedicines,
                    Modifier.weight(1f).fillMaxHeight().testTag("today_tile_low"), StatusRole.Warn,
                )
            }
        }

        if (!hasSchedule) {
            EmptyState(
                Icons.Outlined.EventAvailable, stringResource(R.string.today_no_doses),
                Modifier.testTag("today_no_doses"),
                actionLabel = stringResource(R.string.today_capture_prescription),
                onAction = { onCapture(CaptureMode(scopeId)) },
            )
        } else if (board.isAllClear) {
            AllClearCard(state, board, scopeId, now, today, zone, actions, colors, ::timeText)
        } else {
            if (overdue.isNotEmpty()) {
                SectionHeader(stringResource(R.string.today_section_overdue), Modifier.bringIntoViewRequester(overdueRequester).testTag("today_section_overdue"))
                DoseSection(overdue, TodayBoard.Phase.OVERDUE, actions, primaryFirst = true)
            }
            if (dueNow.isNotEmpty()) {
                val times = dueNow.map { it.dose.scheduled.at }.distinct()
                SectionHeader(
                    if (times.size == 1) stringResource(R.string.today_section_due_now_at, timeText(times.single())) else stringResource(R.string.today_section_due_now),
                    Modifier.bringIntoViewRequester(dueRequester).testTag("today_section_due_now"),
                )
                DoseSection(dueNow, TodayBoard.Phase.DUE_NOW, actions)
            }
            if (later.isNotEmpty()) {
                SectionHeader(
                    stringResource(R.string.today_section_later),
                    (if (dueNow.isEmpty()) Modifier.bringIntoViewRequester(dueRequester) else Modifier).testTag("today_section_later"),
                )
                DoseSection(later, TodayBoard.Phase.LATER, actions)
            }
            if (logged.isNotEmpty()) TakenToday(logged, board, takenExpanded, { takenExpanded = !takenExpanded }, actions)
        }

        SectionHeader(stringResource(R.string.today_section_coming_up), Modifier.testTag("today_section_coming_up"))
        ComingUp(state, scopeId, today, zone, lowStock, open, onOpenMedicines, ::timeText)
    }

    val sheetView = sheetKey?.let { key -> (overdue + dueNow + later + listOfNotNull(pinnedView)).firstOrNull { it.key == key && !it.dose.isLogged } }
    if (sheetKey != null && sheetView == null) sheetKey = null // the dose was logged or rescheduled meanwhile
    sheetView?.let { target ->
        var picking by rememberSaveable(target.key) { mutableStateOf(false) }
        FormSheet(target.plan.label, onDismiss = { sheetKey = null }) {
            MetaLines(listOf(target.person.name, timeText(target.dose.scheduled.at)))
            if (picking) {
                DoseTimePicker(
                    target, clock, zone, is24Hour, locale,
                    onBack = { picking = false },
                    onLog = { at -> sheetKey = null; log(target, DoseAction.TAKEN, at) },
                )
            } else {
                SecondaryButton(
                    stringResource(if (target.isChild) R.string.today_dose_other_time_given else R.string.today_dose_other_time_taken),
                    { picking = true },
                    Modifier.fillMaxWidth().testTag("today_sheet_other_time"),
                )
                SecondaryButton(
                    stringResource(R.string.today_dose_skip),
                    { sheetKey = null; log(target, DoseAction.SKIPPED) },
                    Modifier.fillMaxWidth().testTag("today_sheet_skip"),
                )
                if (target.reminder != null) SecondaryButton(
                    stringResource(R.string.today_dose_snooze),
                    { sheetKey = null; snooze(target) },
                    Modifier.fillMaxWidth().testTag("today_sheet_snooze"),
                )
            }
        }
    }
}

@Composable
private fun rememberWeekdayCheckStore(): WeekdayCheckStore {
    val context = LocalContext.current
    return remember(context) { WeekdayCheckStore(context) }
}

/**
 * The one-time weekday check (DESIGN-V3 §6, P-5) for an existing weekly high-alert plan: the stored days in words and
 * the question to ask against the prescription. "Change" goes to Medicines, where the plan can be edited.
 */
@Composable
private fun WeekdayCheckCard(item: WeekdayCheckRules.Item, personName: String, onConfirm: () -> Unit, onChange: () -> Unit) {
    val colors = LocalHealthColors.current
    val plan = item.plan
    val weekdays = Formatters.weekdays(item.days)
    val schedule = if (plan.scheduleType == ScheduleType.WEEKLY && item.days.size == 1) stringResource(R.string.highalert_weekly_one, weekdays)
    else stringResource(R.string.highalert_days_only, weekdays)
    HealthCard(Modifier.testTag("today_weekday_check_${plan.id}"), emphasis = StatusRole.Attention) {
        Text(
            stringResource(R.string.today_weekday_check_title, personName, plan.label),
            style = HealthType.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold).scaled(), color = colors.t1,
        )
        Text(stringResource(R.string.today_weekday_check_body, schedule), style = HealthType.body.scaled(), color = colors.t2)
        PrimaryButton(stringResource(R.string.today_weekday_check_ok), onConfirm, Modifier.testTag("today_weekday_check_ok_${plan.id}"))
        SecondaryButton(stringResource(R.string.today_weekday_check_change), onChange, Modifier.fillMaxWidth().testTag("today_weekday_check_change_${plan.id}"))
    }
}

/**
 * "Taken at a different time": the Material time picker, starting at now, that logs the dose at the picked time
 * today. A time later than now keeps the button disabled with its reason (VIS-05); a dose cannot be taken in the future.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DoseTimePicker(
    view: DoseView,
    clock: Clock,
    zone: ZoneId,
    is24Hour: Boolean,
    locale: Locale,
    onBack: () -> Unit,
    onLog: (Instant) -> Unit,
) {
    val start = remember { clock.instant().atZone(zone) }
    val picker = rememberTimePickerState(initialHour = start.hour, initialMinute = start.minute, is24Hour = is24Hour)
    // Re-read the clock on each pick, so a time that was valid a minute ago cannot slip into the future.
    fun chosenNow(): Instant? = DoseLogTime.chosen(start.toLocalDate(), picker.hour, picker.minute, zone, clock.instant())
    val chosen = chosenNow()
    Text(
        stringResource(if (view.isChild) R.string.today_time_when_given else R.string.today_time_when_taken),
        style = HealthType.body.scaled(), color = LocalHealthColors.current.t2,
    )
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        TimePicker(picker, Modifier.testTag("today_time_picker"))
    }
    PrimaryButton(
        stringResource(
            if (view.isChild) R.string.today_time_log_given else R.string.today_time_log_taken,
            Formatters.time(java.time.LocalTime.of(picker.hour, picker.minute), is24Hour, locale),
        ),
        { chosenNow()?.let(onLog) },
        Modifier.testTag("today_time_log"),
        enabled = chosen != null,
        disabledReason = stringResource(R.string.today_time_future),
    )
    TextAction(stringResource(R.string.today_time_back), onBack, Modifier.testTag("today_time_back"))
}

// ---------- Doses ----------

/** Today's slot for [key], whatever its state, looked up for that plan's person (ignoring the household scope); null if the plan or slot is gone. */
private fun findDose(state: HealthState, key: DoseKey, now: Instant, zone: ZoneId): TodayBoard.Dose? {
    val plan = state.activePlans.firstOrNull { it.id == key.planId } ?: return null
    val board = TodayBoard.board(state.activePlans, state.recentDoseEvents, now, zone, plan.personId)
    return (board.overdue + board.dueNow + board.later + board.logged).firstOrNull { it.plan.id == key.planId && it.scheduledAt == key.scheduledAt }
}

/**
 * The frame that marks the dose a reminder opened: an accent border (and, on compact rows, the soft accent fill) while it
 * is [DoseActions.highlightKey]. The frame also carries the scroll target and the `today_focus_<planId>` tag.
 */
@Composable
private fun FocusFrame(view: DoseView, actions: DoseActions, shape: Shape, tinted: Boolean, content: @Composable () -> Unit) {
    val colors = LocalHealthColors.current
    val modifier = if (actions.highlightKey != view.key) Modifier else Modifier
        .testTag("today_focus_${view.plan.id}")
        .bringIntoViewRequester(actions.focusRequester)
        .clip(shape)
        .then(if (tinted) Modifier.background(colors.accSoft) else Modifier)
        .border(2.dp, colors.acc, shape)
    Box(modifier) { content() }
}

/** A dose opened from a reminder that the current view would hide: shown on its own, with a way to put it away. */
@Composable
private fun PinnedDose(view: DoseView, outsideScope: Boolean, now: Instant, actions: DoseActions, onHide: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionHeader(
            if (outsideScope) stringResource(R.string.today_focus_outside, view.person.name) else stringResource(R.string.today_focus_reminder),
            Modifier.weight(1f).testTag("today_focus_section"),
        )
        TextAction(stringResource(R.string.today_focus_hide), onHide, Modifier.testTag("today_focus_hide"))
    }
    if (view.dose.isLogged) HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) { LoggedDoseRow(view, actions) }
    else DoseSection(listOf(view), TodayBoard.phase(view.dose, now), actions)
}

/** High-alert doses get a full card each; everything else shares one card of compact rows (R-3). */
@Composable
private fun DoseSection(views: List<DoseView>, phase: TodayBoard.Phase, actions: DoseActions, primaryFirst: Boolean = false) {
    // VIS-04: one filled button per region. The first overdue row earns it, unless a high-alert card (with its own filled Taken) shares the section.
    val primaryKey = views.firstOrNull()?.key.takeIf { primaryFirst && phase == TodayBoard.Phase.OVERDUE && views.none { it.highAlert } }
    val segments = mutableListOf<Pair<Boolean, MutableList<DoseView>>>()
    views.forEach { view ->
        val last = segments.lastOrNull()
        if (last != null && !last.first && !view.highAlert) last.second += view else segments += view.highAlert to mutableListOf(view)
    }
    segments.forEach { (highAlert, items) ->
        if (highAlert) items.forEach { HighAlertDoseCard(it, phase, actions) }
        else HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
            Column {
                items.forEachIndexed { index, view ->
                    if (index > 0) RowDivider()
                    CompactDoseRow(view, phase, actions, primary = view.key == primaryKey)
                }
            }
        }
    }
}

/**
 * Header line of a dose row or card: avatar and name on the left; on the right, "Was due <time>" as a critical badge for
 * an overdue dose, or the plain time otherwise (the combined design). The badge carries icon and words, not colour alone.
 */
@Composable
private fun DoseHeader(view: DoseView, phase: TodayBoard.Phase, actions: DoseActions) {
    val colors = LocalHealthColors.current
    val timeLine = actions.time(view.dose.scheduled.at)
    RowHeader(
        view.person.name,
        leading = { PersonAvatar(view.person.name, view.color) },
        trailing = {
            if (phase == TodayBoard.Phase.OVERDUE) StatusBadge(StatusRole.Critical, actions.resources.getString(R.string.today_dose_was_due, timeLine))
            else Text(timeLine, style = HealthType.meta.scaled(), color = colors.t2)
        },
    )
}

/**
 * A compact dose: the person's header over the medicine, its amount and food line, with the Taken/Given button at the end.
 * [primary] makes that button the one filled action of its region (VIS-04).
 */
@Composable
private fun CompactDoseRow(view: DoseView, phase: TodayBoard.Phase, actions: DoseActions, primary: Boolean) {
    val colors = LocalHealthColors.current
    val plan = view.plan
    val amount = doseWords(actions.resources, view, withStrength = false)
    val label = stringResource(if (view.isChild) R.string.today_dose_given else R.string.today_dose_taken)
    FocusFrame(view, actions, RoundedCornerShape(Radius.control), tinted = true) {
        Column(
            Modifier.testTag("today_dose_${view.key}")
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.today_dose_more_label)) { actions.more(view) }
                .fillMaxWidth().heightIn(min = Sizes.listRow).padding(vertical = Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            DoseHeader(view, phase, actions)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(plan.label, style = HealthType.rowTitle.scaled(), color = colors.t1)
                    MetaLines(listOfNotNull(amount, foodLine(actions.resources, plan.timingRelativeToFood)))
                }
                // PrimaryButton's button fills its width, which would take the whole row, so it is held to its content width.
                if (primary) PrimaryButton(label, { actions.oneTap(view) }, Modifier.width(IntrinsicSize.Max).testTag("today_taken_${view.key}"))
                else SecondaryButton(label, { actions.oneTap(view) }, Modifier.testTag("today_taken_${view.key}"))
            }
        }
    }
}

@Composable
private fun HighAlertDoseCard(view: DoseView, phase: TodayBoard.Phase, actions: DoseActions) {
    val colors = LocalHealthColors.current
    val plan = view.plan
    FocusFrame(view, actions, RoundedCornerShape(Radius.card), tinted = false) { HealthCard(
        Modifier.testTag("today_dose_${view.key}"),
        emphasis = StatusRole.Critical.takeIf { phase == TodayBoard.Phase.OVERDUE },
    ) {
        DoseHeader(view, phase, actions)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(plan.label, style = HealthType.cardTitle.scaled(), color = colors.t1)
            Text(doseWords(actions.resources, view, withStrength = true), style = HealthType.body.scaled(), color = colors.t2)
            foodLine(actions.resources, plan.timingRelativeToFood)?.let { Text(it, style = HealthType.body.scaled(), color = colors.t2) }
        }
        BadgeRow {
            HighAlertScheduleBadge(plan, view.medicine, Modifier.testTag("today_high_alert_${view.key}"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton(
                stringResource(if (view.isChild) R.string.today_dose_given else R.string.today_dose_taken),
                { actions.oneTap(view) },
                Modifier.weight(1f).testTag("today_taken_${view.key}"),
                icon = Icons.Outlined.Check,
            )
            SecondaryButton(stringResource(R.string.today_dose_more), { actions.more(view) }, Modifier.testTag("today_more_${view.key}"))
        }
    } }
}

/**
 * The schedule of a high-alert plan in words (DESIGN-V3 §6): "Once a week · Mondays only", or a warning for
 * a daily plan, which is the classic dosing error. Reused wherever the medicine appears.
 */
@Composable
internal fun HighAlertScheduleBadge(plan: MedicationPlan, medicine: Medicine?, modifier: Modifier = Modifier) {
    val days = HighAlertRules.scheduledDays(plan)
    when {
        HighAlertRules.isDailyHighAlert(plan, medicine) -> StatusBadge(
            StatusRole.Warn,
            stringResource(R.string.highalert_daily, medicine?.salt?.trim()?.lowercase(Locale.getDefault()).orEmpty().ifBlank { plan.label }),
            modifier, icon = Icons.Outlined.Report,
        )
        days.isNotEmpty() -> {
            val weekdays = Formatters.weekdays(days)
            HighAlertBadge(
                if (plan.scheduleType == ScheduleType.WEEKLY && days.size == 1) stringResource(R.string.highalert_weekly_one, weekdays)
                else stringResource(R.string.highalert_days_only, weekdays),
                modifier,
            )
        }
        plan.scheduleType == ScheduleType.EVERY_N_DAYS && plan.everyNDays != null ->
            HighAlertBadge(stringResource(R.string.highalert_every_n, plan.everyNDays), modifier)
        else -> HighAlertBadge(stringResource(R.string.highalert_other), modifier)
    }
}

private fun doseWords(resources: Resources, view: DoseView, withStrength: Boolean): String {
    val quantity = Formatters.quantity(resources, view.dose.scheduled.amount, view.plan.doseUnit)
    val medicine = view.medicine
    val strength = medicine?.strength?.trim()?.takeIf { withStrength && it.isNotEmpty() && medicine.form in setOf(MedicineForm.TABLET, MedicineForm.CAPSULE) }
    return if (strength != null) resources.getString(R.string.today_dose_of_strength, quantity, strength) else quantity
}

private fun foodLine(resources: Resources, timing: FoodTiming): String? = when (timing) {
    FoodTiming.AFTER -> resources.getString(R.string.today_food_after)
    FoodTiming.BEFORE -> resources.getString(R.string.today_food_before)
    FoodTiming.WITH -> resources.getString(R.string.today_food_with)
    FoodTiming.ANY -> null
}

/** The collapsed "N doses taken today" row; expanding lists what was logged. */
@Composable
private fun TakenToday(logged: List<DoseView>, board: TodayBoard.Board, expanded: Boolean, onToggle: () -> Unit, actions: DoseActions) {
    val resources = actions.resources
    val takenCount = board.taken.size
    val skippedCount = board.skipped.size
    val title = if (skippedCount == 0) resources.getQuantityString(R.plurals.today_taken_count, takenCount, takenCount)
    else resources.getString(R.string.today_taken_mixed, takenCount, skippedCount)
    val hint = stringResource(if (expanded) R.string.today_taken_collapse else R.string.today_taken_expand)
    HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
        Column {
            ListRow(
                title = title,
                leading = { IconWell(Icons.Outlined.CheckCircle, role = StatusRole.Ok) },
                trailing = { Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = LocalHealthColors.current.t3) },
                modifier = Modifier.testTag("today_taken_toggle")
                    .clickable(role = Role.Button, onClickLabel = hint, onClick = onToggle)
                    .semantics { stateDescription = hint },
            )
            if (expanded) logged.forEach { view ->
                RowDivider()
                LoggedDoseRow(view, actions)
            }
        }
    }
}

/** One taken or skipped dose, with the time it was logged. */
@Composable
private fun LoggedDoseRow(view: DoseView, actions: DoseActions) {
    val resources = actions.resources
    val terminal = view.dose.terminal
    val at = terminal?.let { actions.time(Instant.ofEpochMilli(it.loggedAt)) }.orEmpty()
    val taken = terminal?.action == DoseAction.TAKEN
    FocusFrame(view, actions, RoundedCornerShape(Radius.control), tinted = true) { ListRow(
        title = view.plan.label,
        metaLines = listOf(
            resources.getString(R.string.today_dose_person_amount, view.person.name, doseWords(resources, view, withStrength = false)),
            if (taken) "" else resources.getString(R.string.today_dose_skipped_at, at),
        ),
        leading = { PersonAvatar(view.person.name, view.color) },
        badge = {
            BadgeRow {
                if (view.highAlert) HighAlertScheduleBadge(view.plan, view.medicine)
                if (taken) StatusBadge(StatusRole.Ok, resources.getString(R.string.today_dose_taken_at, at))
            }
        },
        modifier = Modifier.testTag("today_logged_${view.key}"),
    ) }
}

// ---------- All clear ----------

@Composable
private fun AllClearCard(
    state: HealthState,
    board: TodayBoard.Board,
    scopeId: String?,
    now: Instant,
    today: LocalDate,
    zone: ZoneId,
    actions: DoseActions,
    colors: Map<String, Color>,
    timeText: (Instant) -> String,
) {
    val resources = actions.resources
    val tokens = LocalHealthColors.current
    val next = TodayBoard.nextDose(state.activePlans, state.recentDoseEvents, now, zone, scopeId)
    val nextPerson = next?.let { dose -> state.people.firstOrNull { it.id == dose.plan.personId } }
    val scopePerson = state.people.firstOrNull { it.id == scopeId }
    HealthCard(Modifier.testTag("today_all_clear")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            IconWell(Icons.Outlined.Check, role = StatusRole.Ok, size = 44.dp)
            Column {
                Text(
                    if (scopePerson != null) resources.getString(R.string.today_all_clear_person, scopePerson.name) else resources.getString(R.string.today_all_clear_everyone),
                    style = HealthType.cardTitle.scaled(), color = tokens.t1,
                )
                if (board.totalCount > 0) Text(
                    resources.getQuantityString(R.plurals.today_all_logged, board.totalCount, board.totalCount),
                    style = HealthType.body.scaled(), color = tokens.t2,
                )
            }
        }
        if (next != null && nextPerson != null) {
            RowDivider()
            Text(resources.getString(R.string.today_next_dose).uppercase(), style = HealthType.label.scaled(), color = tokens.t3)
            val date = next.scheduled.at.atZone(zone).toLocalDate()
            val day = if (date == today.plusDays(1)) resources.getString(R.string.today_tomorrow) else Formatters.day(date, today)
            ListRow(
                title = next.plan.label,
                metaLines = listOf(nextPerson.name, resources.getString(R.string.today_day_time, day, timeText(next.scheduled.at))),
                leading = { PersonAvatar(nextPerson.name, colors[nextPerson.id] ?: tokens.acc) },
                modifier = Modifier.testTag("today_next_dose"),
            )
        }
    }
}

// ---------- Coming up ----------

@Composable
private fun ComingUp(
    state: HealthState,
    scopeId: String?,
    today: LocalDate,
    zone: ZoneId,
    lowStock: List<Pair<InventoryItem, Double>>,
    open: (DetailScreen) -> Unit,
    onOpenMedicines: () -> Unit,
    timeText: (Instant) -> String,
) {
    val resources = LocalContext.current.resources
    val peopleById = state.people.associateBy { it.id }
    fun inScope(personId: String) = scopeId == null || personId == scopeId
    fun nameOf(personId: String) = peopleById[personId]?.name.orEmpty()
    fun dayOf(iso: String): String = runCatching { Formatters.day(LocalDate.parse(iso), today) }.getOrDefault(iso)

    val rows = mutableListOf<@Composable () -> Unit>()

    state.upcomingAppointments.filter { inScope(it.personId) }.minByOrNull(Appointment::date)?.let { appointment ->
        val doctor = state.doctors.firstOrNull { it.id == appointment.doctorId }
        val toPrepare = state.pendingOrders.count { it.appointmentId == appointment.id && it.status in setOf(OrderStatus.PENDING, OrderStatus.BOOKED) }
        rows += {
            ListRow(
                title = doctor?.name ?: stringResource(R.string.today_visit_default),
                metaLines = listOfNotNull(
                    dayOf(appointment.date), nameOf(appointment.personId),
                    resources.getQuantityString(R.plurals.today_prepare_count, toPrepare, toPrepare).takeIf { toPrepare > 0 },
                ),
                leading = { IconWell(Icons.Outlined.CalendarMonth) },
                badge = if (appointment.dateApproximate) {
                    { StatusBadge(StatusRole.Info, stringResource(R.string.today_visit_approximate)) }
                } else null,
                onClick = { open(DetailScreen.NextVisit(appointment.personId)) },
                modifier = Modifier.testTag("today_visit"),
            )
        }
    }

    state.pendingOrders.filter {
        inScope(it.personId) && it.status in setOf(OrderStatus.PENDING, OrderStatus.BOOKED) && state.upcomingAppointments.any { a -> a.id == it.appointmentId }
    }.take(1).forEach { order ->
        val booked = order.status == OrderStatus.BOOKED
        rows += {
            ListRow(
                title = order.freeText.ifBlank { order.labTestCode ?: stringResource(R.string.today_order_pending) },
                metaLines = listOfNotNull(
                    nameOf(order.personId),
                    stringResource(if (booked) R.string.today_order_booked else R.string.today_order_pending),
                    stringResource(R.string.today_order_fasting).takeIf { order.fasting },
                ),
                leading = { IconWell(Icons.Outlined.Biotech) },
                trailing = { SecondaryButton(stringResource(if (booked) R.string.today_order_view else R.string.today_order_book), { open(DetailScreen.NextVisit(order.personId)) }) },
                modifier = Modifier.testTag("today_order_${order.id}"),
            )
        }
    }

    state.immunizations.filter { (it.status == ImmunizationStatus.DUE || it.status == ImmunizationStatus.OVERDUE) && inScope(it.personId) }
        .minByOrNull { it.dueDate }?.let { vaccine ->
            rows += {
                ListRow(
                    title = stringResource(R.string.today_vaccine_title, vaccine.code, vaccine.doseNumber),
                    meta = nameOf(vaccine.personId),
                    leading = { IconWell(Icons.Outlined.Vaccines) },
                    badge = {
                        if (vaccine.status == ImmunizationStatus.OVERDUE) StatusBadge(StatusRole.Critical, stringResource(R.string.today_vaccine_overdue))
                        else StatusBadge(StatusRole.Info, stringResource(R.string.today_vaccine_due, dayOf(vaccine.dueDate)))
                    },
                    onClick = { open(DetailScreen.Vaccines(vaccine.personId)) },
                    modifier = Modifier.testTag("today_vaccine"),
                )
            }
        }

    lowStock.take(COMING_UP_STOCK_ROWS).forEach { (item, days) ->
        val plan = state.activePlans.firstOrNull { it.id == item.planId }
        val empty = item.displayQuantity <= 0.0
        rows += {
            ListRow(
                title = plan?.label ?: stringResource(R.string.today_visit_default),
                metaLines = listOf(
                    nameOf(item.personId),
                    stringResource(R.string.today_stock_left, Formatters.quantity(resources, item.displayQuantity, item.unit.name.lowercase())),
                ),
                leading = { IconWell(Icons.Outlined.Inventory2) },
                badge = {
                    when {
                        empty -> StatusBadge(StatusRole.Critical, stringResource(R.string.today_stock_none), icon = Icons.Outlined.Inventory2)
                        days < 1.0 -> StatusBadge(StatusRole.Warn, stringResource(R.string.today_stock_under_day), icon = Icons.Outlined.Inventory2)
                        else -> StatusBadge(StatusRole.Warn, resources.getQuantityString(R.plurals.today_days_left, floor(days).toInt(), floor(days).toInt()), icon = Icons.Outlined.Inventory2)
                    }
                },
                onClick = onOpenMedicines,
                modifier = Modifier.testTag("today_low_stock_${item.id}"),
            )
        }
    }

    state.reminders.filter {
        it.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED, ReminderState.FIRED) && inScope(it.personId) &&
            it.kind !in setOf(ReminderKind.DOSE, ReminderKind.VACCINE_DUE, ReminderKind.STOCK_LOW)
    }.take(COMING_UP_REMINDER_ROWS).forEach { reminder ->
        val at = Instant.ofEpochMilli(reminder.fireAt)
        val date = at.atZone(zone).toLocalDate()
        rows += {
            ListRow(
                title = reminder.message,
                metaLines = listOf(
                    nameOf(reminder.personId),
                    stringResource(R.string.today_scheduled_at, stringResource(R.string.today_day_time, Formatters.day(date, today), timeText(at))),
                ),
                leading = { IconWell(Icons.Outlined.Notifications) },
                onClick = { open(DetailScreen.NextVisit(reminder.personId)) },
                modifier = Modifier.testTag("today_reminder_${reminder.id}"),
            )
        }
    }

    if (rows.isEmpty()) EmptyState(Icons.Outlined.EventAvailable, stringResource(R.string.today_nothing_else), Modifier.testTag("today_nothing_else"))
    else HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) RowDivider()
                row()
            }
        }
    }
}
