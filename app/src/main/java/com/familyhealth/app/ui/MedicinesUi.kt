package com.familyhealth.app.ui

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.AdherenceGrid
import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.logic.InhalerReconciliation
import com.familyhealth.app.domain.logic.MedicationAdherence
import com.familyhealth.app.domain.logic.MedicationPlanAuthoring
import com.familyhealth.app.domain.logic.MedicationSchedule
import com.familyhealth.app.domain.logic.MedicineStock
import com.familyhealth.app.domain.logic.OffDayDecision
import com.familyhealth.app.domain.logic.OffDayGuard
import com.familyhealth.app.domain.logic.PlanRevisionRules
import com.familyhealth.app.domain.logic.ScheduledDose
import com.familyhealth.app.domain.logic.StockState
import com.familyhealth.app.domain.logic.StockStatus
import com.familyhealth.app.domain.logic.WeightBasedDoseHelper
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.FoodTiming
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.InventoryEventReason
import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.InventoryUnit
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.model.StandingOrder
import com.familyhealth.app.domain.model.StandingOrderStatus
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.ui.design.AdherenceGridChart
import com.familyhealth.app.ui.design.AdherenceLegend
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.Radius
import com.familyhealth.app.ui.design.ScreenTitle
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.SegmentedControl
import com.familyhealth.app.ui.design.Sizes
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.WeekdayChips
import com.familyhealth.app.ui.design.scaled
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private enum class MedicineDialog { SCHEDULED_LOG, OFF_DAY_GUARD, PRN_LOG, STOP, CHANGE, ADHERENCE, SIDE_EFFECT, MONITORING }

private const val TAB_CURRENT = 0
private const val TAB_AS_NEEDED = 1
private const val TAB_STOPPED = 2

/** What each card can ask the screen to do; every handler takes the plan it was tapped on. */
private class PlanActions(
    val log: (MedicationPlan) -> Unit,
    val logActual: (MedicationPlan) -> Unit,
    val stock: (MedicationPlan) -> Unit,
    val reconcileInhaler: (MedicationPlan) -> Unit,
    val stop: (MedicationPlan) -> Unit,
    val change: (MedicationPlan) -> Unit,
    val adherence: (MedicationPlan) -> Unit,
    val sideEffect: (MedicationPlan) -> Unit,
    val reviewMonitoring: (MedicationPlan) -> Unit,
    val auditHistory: (MedicationPlan) -> Unit,
    val showTab: (Int) -> Unit,
)

/**
 * The medicine inventory is intentionally person-scoped before any card, event, or stock lookup.
 * It holds drafts locally until a repository write succeeds, which keeps recoverable errors visible.
 * DESIGN-V3 slice 4: Current, As needed and Stopped are one segmented control; each plan is a card whose
 * schedule is stacked one fact per line (VIS-12). Stock state, adherence cells and high-alert wording come from
 * the domain layer (`MedicineStock`, `AdherenceGrid`, `HighAlertRules`); this only presents them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MedicinesScreen(
    state: HealthState,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    personId: String?,
    onSelectPerson: (String) -> Unit,
    onStockChange: (MedicationPlan) -> Unit,
    onReconcileInhaler: (MedicationPlan) -> Unit = {},
    onExportAdherence: (personId: String, days: Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val fmt = remember(state, is24Hour) { MedicineFormat(context.resources, is24Hour, Locale.getDefault(), ZoneId.systemDefault(), Instant.now()) }
    // The person is an explicit parameter; the chips below change only this screen's person, never the household scope.
    val person = state.people.firstOrNull { it.id == personId }
    val plans = state.allPlans.filter { it.personId == person?.id }
    val today = fmt.today
    val current = plans.filter { it.active && it.scheduleType != ScheduleType.AS_NEEDED && !LocalDate.parse(it.startDate).isAfter(today) && (it.endDate == null || !LocalDate.parse(it.endDate).isBefore(today)) }
    val upcoming = plans.filter { it.active && LocalDate.parse(it.startDate).isAfter(today) }
    val asNeeded = plans.filter { it.active && it.scheduleType == ScheduleType.AS_NEEDED && !LocalDate.parse(it.startDate).isAfter(today) && (it.endDate == null || !LocalDate.parse(it.endDate).isBefore(today)) }
    val stopped = plans.filter { !it.active || it.endDate?.let { date -> LocalDate.parse(date).isBefore(today) } == true }.sortedByDescending { it.endDate ?: it.audit.updatedAt.toString() }
    val scopedEvents = state.recentDoseEvents.filter { event -> event.personId == person?.id && plans.any { it.id == event.planId } }
    // Which editor is open survives rotation and process death (DESIGN-V3 slice 4): the kind, the target plan's id and
    // the idempotency key are saved, so a save retried after recreation is the same request. None of these is keyed on
    // the person, because the state is still empty on the first frame after recreation and a key change would reset them;
    // the target is looked up among this person's plans instead, so a plan that is gone closes the editor.
    var dialog by rememberSaveable { mutableStateOf<MedicineDialog?>(null) }
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var adherenceDays by rememberSaveable { mutableStateOf(30) }
    var requestId by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var guardOpenedAtMillis by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var busy by remember { mutableStateOf(false) }
    var historyPlan by remember(person?.id) { mutableStateOf<MedicationPlan?>(null) }
    var tabIndex by rememberSaveable { mutableIntStateOf(TAB_CURRENT) }
    val target = targetId?.let { id -> plans.firstOrNull { it.id == id } }
    val stateLoaded = state.people.isNotEmpty()
    LaunchedEffect(dialog, target == null, stateLoaded) {
        if (dialog != null && stateLoaded && target == null) dialog = null
    }

    fun selectDialog(kind: MedicineDialog, plan: MedicationPlan? = null) {
        if (busy) return
        targetId = plan?.id
        error = null
        requestId = UUID.randomUUID().toString()
        dialog = kind
    }
    fun mutation(success: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
                busy = false
                dialog = null
                snackbars.showSnackbar(success)
            } catch (cancelled: CancellationException) {
                busy = false
                throw cancelled
            } catch (failure: Throwable) {
                busy = false
                error = failure.message ?: "Could not save this change. Please try again."
            }
        }
    }

    // DESIGN-V3 R-2: a high-alert plan on a day it is not scheduled never reaches the ordinary log dialog directly.
    fun guardFor(plan: MedicationPlan, at: Instant): OffDayDecision =
        OffDayGuard.check(plan, state.medicines.firstOrNull { it.id == plan.medicineId }, at, ZoneId.systemDefault(), scopedEvents)

    val actions = PlanActions(
        log = { plan ->
            val opened = Instant.now()
            if (guardFor(plan, opened) is OffDayDecision.OffDay) {
                guardOpenedAtMillis = opened.toEpochMilli()
                selectDialog(MedicineDialog.OFF_DAY_GUARD, plan)
            } else selectDialog(MedicineDialog.SCHEDULED_LOG, plan)
        },
        logActual = { selectDialog(MedicineDialog.PRN_LOG, it) },
        stock = onStockChange,
        reconcileInhaler = onReconcileInhaler,
        stop = { selectDialog(MedicineDialog.STOP, it) },
        change = { selectDialog(MedicineDialog.CHANGE, it) },
        adherence = { selectDialog(MedicineDialog.ADHERENCE, it) },
        sideEffect = { selectDialog(MedicineDialog.SIDE_EFFECT, it) },
        reviewMonitoring = { selectDialog(MedicineDialog.MONITORING, it) },
        auditHistory = { historyPlan = it },
        showTab = { tabIndex = it },
    )
    val everyone = state.selectedPersonId == null
    val personColors = PersonColors.forPeople(state.people)
    val accent = LocalHealthColors.current.acc

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("medicines_screen"),
        contentPadding = PaddingValues(start = Space.l, end = Space.l, top = Space.s, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        item { ScreenTitle(stringResource(R.string.medicines_title), Modifier.padding(horizontal = Space.xs, vertical = Space.s)) }
        // Under a single-person scope the top bar already names the person; chips appear only when the scope is Everyone.
        if (everyone && state.people.isNotEmpty()) item {
            PersonChips(
                people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: accent) },
                selectedId = person?.id,
                onSelect = { id -> if (!busy) onSelectPerson(id) },
                modifier = Modifier.testTag("medicines_person_chips"),
            )
        }
        if (person == null) item { EmptyState(Icons.Outlined.Person, stringResource(R.string.medicines_choose_person)) }
        else {
            item {
                SegmentedControl(
                    listOf(
                        stringResource(R.string.medicines_tab_current, current.size),
                        stringResource(R.string.medicines_tab_as_needed, asNeeded.size),
                        stringResource(R.string.medicines_tab_stopped, stopped.size),
                    ),
                    tabIndex, { tabIndex = it }, Modifier.testTag("medicines_tabs"),
                )
            }
            when (tabIndex) {
                TAB_CURRENT -> {
                    if (current.isEmpty()) item { EmptyState(Icons.Outlined.Medication, stringResource(R.string.medicines_empty_current)) }
                    items(current, key = { it.id }) { plan -> CurrentCard(plan, state, scopedEvents.filter { it.planId == plan.id }, fmt, actions) }
                    if (upcoming.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.medicines_upcoming_header)) }
                        items(upcoming, key = { it.id }) { plan -> UpcomingCard(plan, state, fmt) }
                    }
                }
                TAB_AS_NEEDED -> {
                    if (asNeeded.isEmpty()) item { EmptyState(Icons.Outlined.Medication, stringResource(R.string.medicines_empty_as_needed)) }
                    items(asNeeded, key = { it.id }) { plan -> AsNeededCard(plan, state, scopedEvents.filter { it.planId == plan.id }, fmt, actions) }
                }
                else -> {
                    if (stopped.isEmpty()) item { EmptyState(Icons.Outlined.Medication, stringResource(R.string.medicines_empty_stopped)) }
                    items(stopped, key = { it.id }) { plan -> StoppedCard(plan, state, plans, current, upcoming, asNeeded, fmt, actions) }
                }
            }
        }
    }

    when (dialog) {
        MedicineDialog.SCHEDULED_LOG -> target?.let { plan -> ScheduledDoseDialog(plan, scopedEvents, busy, error, onDismiss = { dialog = null }, onSave = { dose, scheduled ->
            val now = System.currentTimeMillis()
            mutation("Dose logged") { repository.logDose(LogDose(plan.id, scheduledAt = scheduled, loggedAt = now, action = DoseAction.TAKEN, amount = dose, loggedByUser = "Household", idempotencyKey = requestId)) }
        }) }
        MedicineDialog.OFF_DAY_GUARD -> target?.let { plan ->
            val medicine = state.medicines.firstOrNull { it.id == plan.medicineId }
            // Recomputed from live events, so a slot logged elsewhere meanwhile turns the "taken late" option off.
            val decision = guardFor(plan, Instant.ofEpochMilli(guardOpenedAtMillis)) as? OffDayDecision.OffDay
            if (decision != null) OffDayLogSheet(
                plan, medicine, decision, busy, error,
                onDismiss = { if (!busy) dialog = null },
                onLate = { slot ->
                    mutation(context.getString(R.string.medicines_offday_logged_late)) {
                        repository.logDose(LogDose(plan.id, scheduledAt = slot.toEpochMilli(), loggedAt = System.currentTimeMillis(), action = DoseAction.TAKEN, loggedByUser = "Household", idempotencyKey = requestId))
                    }
                },
                onExtra = {
                    mutation(context.getString(R.string.medicines_offday_logged_extra)) {
                        repository.logDose(LogDose(plan.id, loggedAt = System.currentTimeMillis(), action = DoseAction.TAKEN, amount = plan.doseAmount, loggedByUser = "Household", note = context.getString(R.string.medicines_offday_extra_note), idempotencyKey = requestId))
                    }
                },
            )
        }
        MedicineDialog.PRN_LOG -> target?.let { plan ->
            val planPerson = state.people.firstOrNull { it.id == plan.personId }
            PrnDoseDialog(plan, planPerson, state.recentVitals, busy, error, onDismiss = { dialog = null }, onSave = { amount, note ->
            val now = System.currentTimeMillis()
            mutation("Actual dose logged") { repository.logDose(LogDose(plan.id, loggedAt = now, action = DoseAction.TAKEN, amount = amount, loggedByUser = "Household", note = note.ifBlank { null }, idempotencyKey = requestId)) }
        }) }
        MedicineDialog.STOP -> target?.let { plan -> StopPlanDialog(plan, busy, error, onDismiss = { dialog = null }, onSave = { date -> mutation("Medicine stopped") { repository.stopMedicationPlan(plan.id, date) } }) }
        MedicineDialog.CHANGE -> target?.let { plan -> ChangePlanDialog(plan, busy, error, onDismiss = { dialog = null }, onSave = { replacement -> mutation("Updated medicine plan") { repository.replaceMedicationPlan(plan.id, replacement) } }) }
        MedicineDialog.ADHERENCE -> target?.let { plan -> AdherenceDialog(plan, scopedEvents.filter { it.planId == plan.id }, adherenceDays, onDays = { adherenceDays = it }, onExport = { person?.id?.let { onExportAdherence(it, adherenceDays) } }, onDismiss = { dialog = null }) }
        MedicineDialog.SIDE_EFFECT -> target?.let { plan -> SideEffectDialog(plan, state.medicationSideEffects.filter { it.planId == plan.id && it.audit.deletedAt == null }, busy, error, onDismiss = { dialog = null }, onSave = { text -> mutation("Side effect logged") { repository.logMedicationSideEffect(plan.id, text) } }) }
        MedicineDialog.MONITORING -> target?.let { plan ->
            MonitoringStandingOrdersDialog(
                plan,
                state.standingOrders,
                repository,
                onDismiss = { dialog = null },
                onSaved = { dialog = null; scope.launch { snackbars.showSnackbar("Monitoring saved") } },
            )
        }
        null -> Unit
    }
    historyPlan?.let { plan ->
        AuditHistoryEntitySheet(
            AuditHistoryTarget("MedicationPlan", plan.id, plan.label),
            state.auditEntries,
            { historyPlan = null },
        )
    }
}

// ---------- Presentation helpers ----------

/** Words for a card, resolved once per state: dates, times and quantities follow DESIGN-V3 VIS-07. */
private class MedicineFormat(val resources: Resources, val is24Hour: Boolean, val locale: Locale, val zone: ZoneId, val now: Instant) {
    val today: LocalDate = now.atZone(zone).toLocalDate()

    fun quantity(amount: Double, unit: String): String = Formatters.quantity(resources, amount, unit)

    fun time(value: String): String = runCatching { Formatters.time(LocalTime.parse(value), is24Hour, locale) }.getOrDefault(value)

    fun day(iso: String): String = runCatching { Formatters.day(LocalDate.parse(iso), today, locale) }.getOrDefault(iso)

    /** "Today", "Yesterday" or "Mon 2 Nov"; [sentence] lower-cases the first two for use mid-sentence. */
    fun relativeDay(at: Long, sentence: Boolean = false): String {
        val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val word = when (date) {
            today -> R.string.medicines_today
            today.minusDays(1) -> R.string.medicines_yesterday
            else -> return Formatters.day(date, today, locale)
        }
        return resources.getString(word).let { if (sentence) it.lowercase(locale) else it }
    }

    private fun joinAnd(items: List<String>): String =
        if (items.size < 2) items.firstOrNull().orEmpty()
        else items.dropLast(1).joinToString(", ") + resources.getString(R.string.medicines_and) + items.last()

    /** One fact per line: the dose, how often, the times, then the food instruction. */
    fun scheduleLines(plan: MedicationPlan, withCadence: Boolean = true): List<String> = buildList {
        if (plan.scheduleType != ScheduleType.TAPER) add(quantity(plan.doseAmount, plan.doseUnit))
        if (withCadence) addAll(cadenceLines(plan))
        plan.times.map(::time).takeIf { it.isNotEmpty() }?.let { add(joinAnd(it)) }
        when (plan.timingRelativeToFood) {
            FoodTiming.AFTER -> add(resources.getString(R.string.today_food_after))
            FoodTiming.BEFORE -> add(resources.getString(R.string.today_food_before))
            FoodTiming.WITH -> add(resources.getString(R.string.today_food_with))
            FoodTiming.ANY -> Unit
        }
    }

    private fun cadenceLines(plan: MedicationPlan): List<String> = when (plan.scheduleType) {
        ScheduleType.DAILY -> {
            val days = plan.daysOfWeek.filter { it in 1..7 }.distinct()
            val off = (1..7).filterNot { it in days }
            listOf(
                when {
                    days.isEmpty() || off.isEmpty() -> resources.getString(R.string.medicines_cadence_daily)
                    off.size <= 3 -> resources.getString(R.string.medicines_cadence_daily_except, Formatters.weekdays(off, locale))
                    else -> resources.getString(R.string.medicines_cadence_on_days, Formatters.weekdays(days, locale))
                },
            )
        }
        ScheduleType.WEEKLY -> listOf(
            plan.daysOfWeek.takeIf { list -> list.any { it in 1..7 } }
                ?.let { resources.getString(R.string.medicines_cadence_weekly_on, Formatters.weekdays(it, locale)) }
                ?: resources.getString(R.string.medicines_cadence_weekly),
        )
        ScheduleType.EVERY_N_DAYS -> listOf(
            plan.everyNDays?.let { resources.getQuantityString(R.plurals.medicines_cadence_every_n_days, it, it) }
                ?: resources.getString(R.string.medicines_cadence_interval_unknown),
        )
        ScheduleType.COURSE -> listOf(
            plan.endDate?.let { end -> runCatching { LocalDate.parse(end) }.getOrNull() }
                ?.let { resources.getString(R.string.medicines_cadence_course_until, Formatters.date(it, locale)) }
                ?: resources.getString(R.string.medicines_cadence_course),
        )
        ScheduleType.TAPER -> listOf(resources.getString(R.string.medicines_cadence_taper)) +
            plan.taperSteps.map { resources.getQuantityString(R.plurals.medicines_taper_step, it.days, quantity(it.doseAmount, plan.doseUnit), it.days) }
        ScheduleType.AS_NEEDED -> listOf(resources.getString(R.string.medicines_cadence_as_needed))
    }

    /** "Today, 8:00 pm", "Tomorrow, 8:00 am" or "Mon 2 Nov, 8:00 am"; null when nothing is scheduled in the next month. */
    fun nextDose(plan: MedicationPlan): String? {
        if (plan.scheduleType == ScheduleType.AS_NEEDED) return null
        val next = MedicationSchedule.occurrences(plan, now, now.plusSeconds(32L * 86_400), zone).firstOrNull()?.at ?: return null
        val local = next.atZone(zone)
        val date = local.toLocalDate()
        val dayText = when (date) {
            today -> resources.getString(R.string.medicines_today)
            today.plusDays(1) -> resources.getString(R.string.today_tomorrow)
            else -> Formatters.day(date, today, locale)
        }
        return resources.getString(R.string.today_day_time, dayText, Formatters.time(local.toLocalTime(), is24Hour, locale))
    }

    /** "5 weeks" from two weeks up, otherwise "9 days". */
    fun horizon(days: Double): String =
        if (days >= 14.0) (days / 7).roundToInt().let { resources.getQuantityString(R.plurals.medicines_horizon_weeks, it, it) }
        else floor(days).toInt().coerceAtLeast(1).let { resources.getQuantityString(R.plurals.medicines_horizon_days, it, it) }

    fun stockQuantity(item: InventoryItem): String = quantity(item.displayQuantity, item.unit.name.lowercase(Locale.ROOT))

    fun daysLeftBadge(days: Double): String =
        if (days < 1.0) resources.getString(R.string.today_stock_under_day)
        else floor(days).toInt().let { resources.getQuantityString(R.plurals.today_days_left, it, it) }
}

// ---------- Cards ----------

@Composable
private fun CardHeader(title: String, lines: List<String>, menu: (@Composable () -> Unit)? = null) {
    val colors = LocalHealthColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(title, style = HealthType.cardTitle.scaled(), color = colors.t1)
            MetaLines(lines)
        }
        // The menu button is 44 dp; pulling it into the card padding keeps the title block from growing a row.
        if (menu != null) Box(Modifier.offset(x = Space.s, y = -Space.s)) { menu() }
    }
}

@Composable
private fun HighAlertLine(plan: MedicationPlan, state: HealthState) {
    val medicine = state.medicines.firstOrNull { it.id == plan.medicineId }
    if (HighAlertRules.isHighAlert(medicine)) HighAlertScheduleBadge(plan, medicine, Modifier.testTag("medicines_high_alert_${plan.id}"))
}

/** Daily and weekly high-alert plans spell their schedule in the badge, so the cadence line would repeat it. */
private fun cadenceInBadge(plan: MedicationPlan, state: HealthState): Boolean =
    HighAlertRules.isHighAlert(state.medicines.firstOrNull { it.id == plan.medicineId }) &&
        plan.scheduleType in setOf(ScheduleType.DAILY, ScheduleType.WEEKLY)

@Composable
private fun CurrentCard(plan: MedicationPlan, state: HealthState, events: List<DoseEvent>, fmt: MedicineFormat, actions: PlanActions) {
    val inventory = state.inventory.firstOrNull { it.personId == plan.personId && it.planId == plan.id }
    val stock = MedicineStock.status(inventory, state.activePlans.filter { it.personId == plan.personId }, fmt.today)
    HealthCard(Modifier.testTag("medicines_card_${plan.id}")) {
        CardHeader(plan.label, fmt.scheduleLines(plan, withCadence = !cadenceInBadge(plan, state)), menu = { PlanMenu(plan, inventory, actions) })
        HighAlertLine(plan, state)
        FactsRow(
            stringResource(R.string.medicines_fact_next_dose), { FactValue(fmt.nextDose(plan) ?: stringResource(R.string.medicines_not_scheduled), Modifier.testTag("medicines_next_${plan.id}")) },
            stringResource(R.string.medicines_fact_stock), { StockFact(plan, stock, fmt) },
        )
        if (inventory?.unit == InventoryUnit.PUFF) InhalerCounts(inventory)
        AdherenceBlock(plan, events, fmt)
        MonitoringRow(plan, state.standingOrders, actions.reviewMonitoring)
        NoteLines(cardNotes(plan, state, inventory, fmt))
        CardActions(plan, stock, actual = false, { actions.log(plan) }, { actions.stock(plan) })
    }
}

@Composable
private fun AsNeededCard(plan: MedicationPlan, state: HealthState, events: List<DoseEvent>, fmt: MedicineFormat, actions: PlanActions) {
    val inventory = state.inventory.firstOrNull { it.personId == plan.personId && it.planId == plan.id }
    val stock = MedicineStock.status(inventory, state.activePlans.filter { it.personId == plan.personId }, fmt.today)
    val planPerson = state.people.firstOrNull { it.id == plan.personId }
    val lastTaken = events.filter { it.planId == plan.id && it.action == DoseAction.TAKEN }.maxByOrNull { it.loggedAt }
    HealthCard(Modifier.testTag("medicines_card_${plan.id}")) {
        CardHeader(plan.label, fmt.scheduleLines(plan), menu = { PlanMenu(plan, inventory, actions) })
        HighAlertLine(plan, state)
        planPerson?.let { WeightDoseHelperLines(plan, it, state.recentVitals) }
        FactsRow(
            stringResource(R.string.medicines_fact_last_taken), { FactValue(lastTaken?.let { fmt.relativeDay(it.loggedAt) } ?: stringResource(R.string.medicines_not_recorded)) },
            stringResource(R.string.medicines_fact_stock), { StockFact(plan, stock, fmt) },
        )
        if (inventory?.unit == InventoryUnit.PUFF) InhalerCounts(inventory)
        MonitoringRow(plan, state.standingOrders, actions.reviewMonitoring)
        NoteLines(listOfNotNull(activeMonitoringText(plan, state.standingOrders, fmt)))
        CardActions(plan, stock, actual = true, { actions.logActual(plan) }, { actions.stock(plan) })
    }
}

@Composable
private fun UpcomingCard(plan: MedicationPlan, state: HealthState, fmt: MedicineFormat) {
    HealthCard(Modifier.testTag("medicines_upcoming_${plan.id}")) {
        CardHeader(plan.label, listOf(stringResource(R.string.medicines_starts, fmt.day(plan.startDate))) + fmt.scheduleLines(plan, withCadence = !cadenceInBadge(plan, state)))
        HighAlertLine(plan, state)
    }
}

@Composable
private fun StoppedCard(
    plan: MedicationPlan,
    state: HealthState,
    all: List<MedicationPlan>,
    current: List<MedicationPlan>,
    upcoming: List<MedicationPlan>,
    asNeeded: List<MedicationPlan>,
    fmt: MedicineFormat,
    actions: PlanActions,
) {
    val replacement = plan.replacedByPlanId?.let { id -> all.firstOrNull { it.id == id } }
    val dates = listOf(
        stringResource(R.string.medicines_started, fmt.day(plan.startDate)),
        plan.endDate?.let { stringResource(R.string.medicines_stopped_on, fmt.day(it)) } ?: stringResource(R.string.medicines_stopped),
    )
    HealthCard(Modifier.testTag("medicines_card_${plan.id}")) {
        CardHeader(plan.label, dates + fmt.scheduleLines(plan, withCadence = !cadenceInBadge(plan, state)))
        HighAlertLine(plan, state)
        if (replacement != null) ListRow(
            title = stringResource(R.string.medicines_replaced_by, replacement.label),
            onClick = {
                actions.showTab(
                    when {
                        replacement in current || replacement in upcoming -> TAB_CURRENT
                        replacement in asNeeded -> TAB_AS_NEEDED
                        else -> TAB_STOPPED
                    },
                )
            },
            modifier = Modifier.testTag("medicines_replacement_${plan.id}"),
        )
        BadgeRow {
            TextAction(stringResource(R.string.medicines_action_details), { actions.adherence(plan) }, Modifier.testTag("medicines_adherence_${plan.id}"))
            TextAction(stringResource(R.string.medicines_action_change_history), { actions.auditHistory(plan) }, Modifier.testTag("audit_history_open"))
        }
    }
}

/** Last refill (with its linked bill), latest side effect, a scheduled change and active monitoring, one per line. */
private fun cardNotes(plan: MedicationPlan, state: HealthState, inventory: InventoryItem?, fmt: MedicineFormat): List<String> {
    val resources = fmt.resources
    val lastRefill = inventory?.let { item ->
        state.inventoryEvents.filter { it.inventoryItemId == item.id && it.reason == InventoryEventReason.REFILL }.maxByOrNull { it.at }
    }
    val linkedBill = lastRefill?.billId?.let { billId -> state.bills.firstOrNull { it.id == billId } }
    val latestSideEffect = state.medicationSideEffects.filter { it.planId == plan.id && it.audit.deletedAt == null }.maxByOrNull { it.loggedAt }
    val scheduledReplacement = plan.replacedByPlanId?.let { replacementId ->
        state.allPlans.firstOrNull { it.id == replacementId && LocalDate.parse(it.startDate).isAfter(fmt.today) }
    }
    return listOfNotNull(
        lastRefill?.let { resources.getString(R.string.medicines_last_refill, fmt.relativeDay(it.at, sentence = true)) },
        linkedBill?.let { resources.getString(R.string.medicines_linked_bill, it.currency, number(it.amount)) },
        latestSideEffect?.let { resources.getString(R.string.medicines_latest_side_effect, fmt.relativeDay(it.loggedAt, sentence = true), it.text) },
        scheduledReplacement?.let { resources.getString(R.string.medicines_scheduled_change, fmt.day(it.startDate)) },
        activeMonitoringText(plan, state.standingOrders, fmt),
    )
}

private fun activeMonitoringText(plan: MedicationPlan, orders: List<StandingOrder>, fmt: MedicineFormat): String? {
    val active = orders.filter { it.planId == plan.id && it.status == StandingOrderStatus.ACTIVE }
    if (active.isEmpty()) return null
    return fmt.resources.getString(R.string.medicines_monitoring_active, active.first().everyDays, active.joinToString(", ") { it.freeText })
}

// ---------- Card parts ----------

@Composable
private fun FactLabel(text: String) = Text(text.uppercase(), style = HealthType.label.scaled(), color = LocalHealthColors.current.t3)

@Composable
private fun FactValue(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = HealthType.body.copy(fontWeight = FontWeight.SemiBold).scaled(), color = LocalHealthColors.current.t1)

/** Two labelled facts side by side; each column wraps its own text vertically (VIS-12). */
@Composable
private fun FactsRow(firstLabel: String, first: @Composable () -> Unit, secondLabel: String, second: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) { FactLabel(firstLabel); first() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) { FactLabel(secondLabel); second() }
    }

/** DESIGN-V3 R-4: low stock is a warning badge, none left or expired a critical one, anything else plain text. */
@Composable
private fun StockFact(plan: MedicationPlan, stock: StockStatus, fmt: MedicineFormat) {
    val item = stock.item
    val colors = LocalHealthColors.current
    val tag = Modifier.testTag("medicines_stock_state_${plan.id}")
    when {
        item == null -> Text(stringResource(R.string.medicines_no_stock_count), tag, style = HealthType.body.scaled(), color = colors.t2)
        stock.state == StockState.EMPTY -> StatusBadge(StatusRole.Critical, stringResource(R.string.today_stock_none), tag, Icons.Outlined.Inventory2)
        stock.state == StockState.EXPIRED -> StatusBadge(StatusRole.Critical, stringResource(R.string.medicines_stock_expired), tag, Icons.Outlined.Inventory2)
        stock.state == StockState.LOW -> {
            StatusBadge(StatusRole.Warn, fmt.daysLeftBadge(stock.daysLeft ?: 0.0), tag, Icons.Outlined.Inventory2)
            Text(fmt.stockQuantity(item), style = HealthType.meta.scaled(), color = colors.t2)
        }
        else -> FactValue(
            stock.daysLeft?.let { stringResource(R.string.medicines_stock_quantity_horizon, fmt.stockQuantity(item), fmt.horizon(it)) } ?: fmt.stockQuantity(item),
            tag,
        )
    }
}

@Composable
private fun InhalerCounts(inventory: InventoryItem) {
    val resources = LocalContext.current.resources
    val mismatch = InhalerReconciliation.hasMismatch(inventory.displayQuantity, inventory.deviceCounterPuffs)
    MetaLines(
        listOf(
            stringResource(R.string.medicines_inhaler_app, Formatters.quantity(resources, inventory.displayQuantity, "puff")),
            inventory.deviceCounterPuffs?.let { stringResource(R.string.medicines_inhaler_device, Formatters.quantity(resources, it, "puff")) }
                ?: stringResource(R.string.medicines_inhaler_device_missing),
        ),
        Modifier.testTag("medicines_inhaler_stock_${inventory.planId ?: inventory.id}"),
    )
    if (mismatch) StatusBadge(StatusRole.Warn, stringResource(R.string.medicines_inhaler_mismatch))
}

/** R-11 adherence: the period label, then the cells with "N of M taken" and the state legend beside them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdherenceBlock(plan: MedicationPlan, events: List<DoseEvent>, fmt: MedicineFormat) {
    val model = remember(plan, events, fmt) { AdherenceGrid.build(plan, events, fmt.now, fmt.zone) }
    val colors = LocalHealthColors.current
    val resources = fmt.resources
    val summary = if (model.scheduled == 0) stringResource(R.string.medicines_adherence_none)
    else stringResource(R.string.medicines_adherence_taken, model.taken, model.scheduled)
    val description = if (model.scheduled == 0) resources.getString(R.string.medicines_adherence_description_none, model.periodWeeks)
    else resources.getString(R.string.medicines_adherence_description, model.taken, model.scheduled, model.periodWeeks, model.skipped, model.missed)
    Column(Modifier.testTag("medicines_adherence_grid_${plan.id}"), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(
            stringResource(R.string.medicines_adherence_title, model.periodWeeks).uppercase(),
            style = HealthType.label.scaled(), color = colors.t3,
        )
        // Small fixed cells with the count and the legend beside them. When they do not fit (large text, narrow
        // screens) the pair wraps below the grid instead of truncating or scrolling (VIS-12).
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.l), verticalArrangement = Arrangement.spacedBy(Space.s),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            AdherenceGridChart(model, description)
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(summary, Modifier.testTag("medicines_adherence_summary_${plan.id}"), style = HealthType.rowTitle.scaled(), color = colors.t1)
                AdherenceLegend()
            }
        }
    }
}

/** The existing "Suggested monitoring" prompt as the mockup's info row; tapping it opens the same monitoring dialog. */
@Composable
private fun MonitoringRow(plan: MedicationPlan, orders: List<StandingOrder>, onReview: (MedicationPlan) -> Unit) {
    val suggested = orders.filter { it.planId == plan.id && it.status == StandingOrderStatus.SUGGESTED }
    if (suggested.isEmpty()) return
    val colors = LocalHealthColors.current
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(colors.infoBg).testTag("medicines_monitoring_${plan.id}")) {
        ListRow(
            title = stringResource(R.string.medicines_monitoring_title),
            meta = suggested.map { it.freeText }.sorted().joinToString(", "),
            leading = { Icon(Icons.Outlined.Biotech, contentDescription = null, tint = colors.info, modifier = Modifier.size(20.dp)) },
            onClick = { onReview(plan) },
            modifier = Modifier.padding(horizontal = Space.m).testTag("medicines_monitoring_review_${plan.id}"),
        )
    }
}

/**
 * DESIGN-V3 R-5: the one filled button is the next required action, a refill when stock is low, empty or expired.
 * Otherwise logging is the tonal button and no button is filled.
 */
@Composable
private fun CardActions(
    plan: MedicationPlan,
    stock: StockStatus,
    actual: Boolean,
    onLog: () -> Unit,
    onStock: () -> Unit,
) {
    // Literal tag templates, so the tag contract test can see them.
    val logModifier = if (actual) Modifier.testTag("medicines_prn_log_${plan.id}") else Modifier.testTag("medicines_log_${plan.id}")
    val stockModifier = Modifier.testTag("medicines_stock_${plan.id}")
    val logLabel = stringResource(if (actual) R.string.medicines_action_log_actual else R.string.medicines_action_log_dose)
    if (stock.needsRefill) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(stringResource(R.string.medicines_action_refill), onStock, Modifier.weight(1f).then(stockModifier))
        TextAction(logLabel, onLog, logModifier)
    } else BadgeRow {
        SecondaryButton(logLabel, onLog, logModifier)
        TextAction(stringResource(if (stock.item == null) R.string.medicines_action_add_stock else R.string.medicines_action_adjust_stock), onStock, stockModifier)
    }
}

@Composable
private fun PlanMenu(plan: MedicationPlan, inventory: InventoryItem?, actions: PlanActions) {
    var expanded by remember(plan.id) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(Sizes.barAction).testTag("medicines_more_${plan.id}")) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.medicines_more_for, plan.label), tint = LocalHealthColors.current.t2)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            if (InhalerReconciliation.eligible(inventory, plan)) {
                DropdownMenuItem(text = { Text(stringResource(R.string.medicines_menu_reconcile)) }, onClick = { expanded = false; actions.reconcileInhaler(plan) }, modifier = Modifier.testTag("medicines_inhaler_${plan.id}"))
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.medicines_menu_side_effect)) }, onClick = { expanded = false; actions.sideEffect(plan) }, modifier = Modifier.testTag("medicines_side_effect_${plan.id}"))
            DropdownMenuItem(text = { Text(stringResource(R.string.medicines_menu_history)) }, onClick = { expanded = false; actions.adherence(plan) }, modifier = Modifier.testTag("medicines_adherence_${plan.id}"))
            DropdownMenuItem(text = { Text(stringResource(R.string.medicines_menu_change_history)) }, onClick = { expanded = false; actions.auditHistory(plan) }, modifier = Modifier.testTag("medicines_audit_history_${plan.id}"))
            DropdownMenuItem(text = { Text(stringResource(R.string.medicines_menu_change)) }, onClick = { expanded = false; actions.change(plan) }, modifier = Modifier.testTag("medicines_change_${plan.id}"))
            DropdownMenuItem(text = { Text(stringResource(R.string.medicines_menu_stop)) }, onClick = { expanded = false; actions.stop(plan) }, modifier = Modifier.testTag("medicines_stop_${plan.id}"))
        }
    }
}

@Composable
private fun WeightDoseHelperLines(plan: MedicationPlan, person: Person, vitals: List<Vital>) {
    if (!WeightBasedDoseHelper.eligiblePerson(person) || !WeightBasedDoseHelper.canCompute(plan)) return
    val weightKg = WeightBasedDoseHelper.latestWeightKg(vitals, person.id)
    val computed = weightKg?.let { WeightBasedDoseHelper.compute(plan, it) }
    val lines = when {
        computed != null -> listOfNotNull(
            stringResource(R.string.medicines_weight_dose, number(computed.doseMl), number(computed.weightKg)),
            WeightBasedDoseHelper.attributionLine(plan),
        )
        WeightBasedDoseHelper.hasStoredInputs(plan) -> listOf(stringResource(R.string.medicines_weight_dose_needed))
        else -> emptyList()
    }
    if (lines.isNotEmpty()) MetaLines(lines, Modifier.fillMaxWidth().testTag("medicines_weight_dose_${plan.id}"))
}

/** Notes under the facts; nothing is emitted when there are none, so the card's spacing stays even. */
@Composable
private fun NoteLines(lines: List<String>) {
    if (lines.isNotEmpty()) MetaLines(lines)
}

// ---------- Editors (FormSheets) ----------

/**
 * The body of an editor sheet: the fields scroll when the sheet is taller than the screen, while the error and the
 * actions below stay in view. Text wraps; nothing has a fixed width (VIS-12).
 */
@Composable
private fun ColumnScope.SheetBody(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(Space.m),
    content = content,
)

@Composable
private fun SheetText(text: String) = Text(text, style = HealthType.body.scaled(), color = LocalHealthColors.current.t2)

@Composable
private fun SheetMeta(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t2)

@Composable private fun SideEffectDialog(
    plan: MedicationPlan,
    history: List<com.familyhealth.app.domain.model.MedicationSideEffect>,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable(plan.id) { mutableStateOf("") }
    FormSheet("Log side effect", onDismiss, dismissible = !busy) {
        SheetBody {
            SheetText("Record what you noticed while taking ${plan.label}. This is for your clinician conversation, not medical advice.")
            OutlinedTextField(text, { text = it }, label = { Text("Side effect") }, modifier = Modifier.fillMaxWidth().testTag("medicines_side_effect_text_${plan.id}"))
            if (history.isNotEmpty()) {
                SheetMeta("Recent entries for this medicine")
                history.sortedByDescending { it.loggedAt }.take(3).forEach { entry ->
                    SheetMeta("${relativeDate(entry.loggedAt)} · ${entry.text}")
                }
            }
        }
        error?.let { WarningBanner(it) }
        PrimaryButton("Save side effect", { onSave(text.trim()) }, Modifier.fillMaxWidth().testTag("medicines_side_effect_confirm_${plan.id}"), enabled = !busy && text.trim().isNotEmpty())
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable private fun PrnDoseDialog(
    plan: MedicationPlan,
    person: Person?,
    vitals: List<Vital>,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (Double, String) -> Unit,
) {
    var amount by rememberSaveable(plan.id) { mutableStateOf(number(plan.doseAmount)) }
    var note by rememberSaveable(plan.id) { mutableStateOf("") }
    val parsed = amount.toDoubleOrNull()
    val weightComputed = person?.let { candidate ->
        if (WeightBasedDoseHelper.canCompute(plan)) {
            WeightBasedDoseHelper.latestWeightKg(vitals, candidate.id)?.let { weight -> WeightBasedDoseHelper.compute(plan, weight) }
        } else null
    }
    FormSheet("Log actual dose", onDismiss, dismissible = !busy) {
        SheetBody {
            SheetText("Record what was actually taken. This medicine has no reminders.")
            weightComputed?.let { computed ->
                SheetMeta("${number(computed.doseMl)} ml for ${number(computed.weightKg)} kg from the doctor's written mg/kg")
                WeightBasedDoseHelper.attributionLine(plan)?.let { SheetMeta(it) }
            }
            OutlinedTextField(amount, { amount = it }, label = { Text("Amount (${plan.doseUnit})") }, isError = amount.isNotBlank() && (parsed == null || !parsed.isFinite() || parsed <= 0), modifier = Modifier.fillMaxWidth().testTag("medicines_prn_amount"))
            OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth().testTag("medicines_prn_note"))
        }
        error?.let { WarningBanner(it) }
        PrimaryButton("Confirm dose", { onSave(parsed!!, note) }, Modifier.fillMaxWidth().testTag("medicines_prn_confirm"), enabled = !busy && parsed != null && parsed.isFinite() && parsed > 0)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

/**
 * DESIGN-V3 R-2: logging a high-alert plan on a day it is not scheduled. "Don't log" is the filled default,
 * "taken late" books the dose against the last scheduled slot, and an extra dose is `crit` with its warning.
 */
@Composable
private fun OffDayLogSheet(
    plan: MedicationPlan,
    medicine: Medicine?,
    decision: OffDayDecision.OffDay,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onLate: (Instant) -> Unit,
    onExtra: () -> Unit,
) {
    val locale = Locale.getDefault()
    val colors = LocalHealthColors.current
    val name = medicine?.salt?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.titlecase(locale) } ?: plan.label
    val slot = decision.previousSlot
    val slotDay = slot?.let { it.atZone(ZoneId.systemDefault()).dayOfWeek.getDisplayName(TextStyle.FULL, locale) }
    FormSheet(stringResource(R.string.medicines_offday_title, name, Formatters.weekdays(decision.scheduledDays, locale)), onDismiss, dismissible = !busy) {
        error?.let { WarningBanner(it, Modifier.testTag("medicines_action_error")) }
        PrimaryButton(stringResource(R.string.medicines_offday_dont_log), onDismiss, Modifier.testTag("medicines_offday_dont_log"))
        if (slot != null && slotDay != null && !decision.previousSlotAlreadyLogged) {
            SecondaryButton(
                stringResource(R.string.medicines_offday_late, slotDay), { onLate(slot) },
                Modifier.fillMaxWidth().testTag("medicines_offday_late"), enabled = !busy,
            )
        } else Text(
            if (slotDay != null) stringResource(R.string.medicines_offday_late_logged, slotDay) else stringResource(R.string.medicines_offday_late_none),
            Modifier.testTag("medicines_offday_late_unavailable"), style = HealthType.body.scaled(), color = colors.t2,
        )
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            DestructiveAction(stringResource(R.string.medicines_offday_extra), { if (!busy) onExtra() }, Modifier.fillMaxWidth().testTag("medicines_offday_extra"))
            Text(
                stringResource(R.string.medicines_offday_extra_warning),
                Modifier.testTag("medicines_offday_extra_warning"), style = HealthType.meta.scaled(), color = colors.t2,
            )
        }
    }
}

@Composable private fun ScheduledDoseDialog(plan: MedicationPlan, events: List<DoseEvent>, busy: Boolean, error: String?, onDismiss: () -> Unit, onSave: (Double, Long?) -> Unit) {
    val slot = intendedDose(plan, events, System.currentTimeMillis())
    FormSheet("Log dose", onDismiss, dismissible = !busy) {
        SheetBody {
            if (slot == null) SheetText("No nearby scheduled dose was found. You can record this as an actual, unscheduled dose.")
            else SheetText("Scheduled for ${formatExact(slot.at.toEpochMilli())} · ${number(slot.amount)} ${plan.doseUnit}")
            SheetText("Confirm what was actually taken. This does not provide dosing advice.")
        }
        error?.let { WarningBanner(it, Modifier.testTag("medicines_action_error")) }
        if (slot != null) {
            PrimaryButton("Log scheduled dose", { onSave(slot.amount, slot.at.toEpochMilli()) }, Modifier.fillMaxWidth().testTag("medicines_scheduled_confirm"), enabled = !busy)
            SecondaryButton("Log actual dose", { onSave(plan.doseAmount, null) }, Modifier.fillMaxWidth().testTag("medicines_actual_confirm"), enabled = !busy)
        } else PrimaryButton("Confirm actual dose", { onSave(plan.doseAmount, null) }, Modifier.fillMaxWidth().testTag("medicines_actual_confirm"), enabled = !busy)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable private fun StopPlanDialog(plan: MedicationPlan, busy: Boolean, error: String?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var date by rememberSaveable(plan.id) { mutableStateOf(LocalDate.now().toString()) }
    val valid = validEffectiveDate(date)
    FormSheet("Stop ${plan.label}?", onDismiss, dismissible = !busy) {
        SheetBody {
            SheetText("This ends future reminders and keeps this plan and its dose history.")
            OutlinedTextField(date, { date = it }, label = { Text("End date (YYYY-MM-DD)") }, isError = date.isNotBlank() && !valid, modifier = Modifier.fillMaxWidth().testTag("medicines_stop_date"))
        }
        error?.let { WarningBanner(it) }
        DestructiveAction("Stop medicine", { onSave(date) }, Modifier.fillMaxWidth().testTag("medicines_stop_confirm"), enabled = !busy && valid)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

/** The taper rows as a flat list of strings (dose, days, dose, days ...), which is what the saved-state bundle can hold. */
private val TaperStepsSaver = listSaver<List<Pair<String, String>>, String>(
    save = { steps -> steps.flatMap { listOf(it.first, it.second) } },
    restore = { flat -> flat.chunked(2).map { it[0] to it[1] } },
)

/** The chosen weekdays (ISO 1..7) as a sorted list, which is what the saved-state bundle can hold. */
private val WeekdaySetSaver = listSaver<Set<Int>, Int>(save = { it.sorted() }, restore = { it.toSet() })

@Composable private fun ChangePlanDialog(plan: MedicationPlan, busy: Boolean, error: String?, onDismiss: () -> Unit, onSave: (MedicationPlan) -> Unit) {
    var dose by rememberSaveable(plan.id) { mutableStateOf(number(plan.doseAmount)) }
    var times by rememberSaveable(plan.id) { mutableStateOf(plan.times.joinToString(", ")) }
    var days by rememberSaveable(plan.id, stateSaver = WeekdaySetSaver) { mutableStateOf(plan.daysOfWeek.toSet()) }
    var every by rememberSaveable(plan.id) { mutableStateOf(plan.everyNDays?.toString().orEmpty()) }
    var courseDays by rememberSaveable(plan.id) {
        mutableStateOf(
            if (plan.scheduleType == ScheduleType.COURSE && plan.endDate != null) {
                (java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(plan.startDate), LocalDate.parse(plan.endDate)) + 1).toString()
            } else "5",
        )
    }
    var taperSteps by rememberSaveable(plan.id, stateSaver = TaperStepsSaver) {
        mutableStateOf(
            if (plan.taperSteps.isEmpty()) listOf(number(plan.doseAmount) to "1")
            else plan.taperSteps.map { number(it.doseAmount) to it.days.toString() },
        )
    }
    var startDate by rememberSaveable(plan.id) { mutableStateOf(LocalDate.now().toString()) }
    var effectiveTime by rememberSaveable(plan.id) { mutableStateOf("") }
    val amount = dose.toDoubleOrNull()
    val timesValue = times.split(',').map(String::trim).filter(String::isNotBlank)
    val everyValue = every.toIntOrNull()
    val courseValue = courseDays.toIntOrNull()
    val taperDrafts = taperSteps.mapNotNull { (doseText, daysText) ->
        val stepDose = doseText.toDoubleOrNull()
        val stepDays = daysText.toIntOrNull()
        if (stepDose == null || stepDays == null) null else MedicationPlanAuthoring.TaperStepDraft(stepDose, stepDays)
    }
    val validTimes = timesValue.all { runCatching { java.time.LocalTime.parse(it) }.isSuccess }
    val validDays = days.isNotEmpty()
    val today = LocalDate.now()
    val valid = amount != null && amount.isFinite() && amount > 0 && validReplacementEffectiveDate(startDate, plan) && runCatching { PlanRevisionRules.parseEffectiveTime(effectiveTime.ifBlank { null }) }.isSuccess && when (plan.scheduleType) {
        ScheduleType.WEEKLY -> validTimes && timesValue.isNotEmpty() && validDays
        ScheduleType.EVERY_N_DAYS -> validTimes && timesValue.isNotEmpty() && everyValue != null && everyValue > 0
        ScheduleType.COURSE -> validTimes && timesValue.isNotEmpty() && courseValue != null && courseValue > 0
        ScheduleType.TAPER -> validTimes && timesValue.isNotEmpty() && taperDrafts.size == taperSteps.size
        ScheduleType.AS_NEEDED -> true
        else -> validTimes && timesValue.isNotEmpty()
    }
    // While the date is half typed it is not a date yet; the hint waits for a whole one.
    val effective = runCatching { LocalDate.parse(startDate) }.getOrNull()
    FormSheet("Change plan", onDismiss, dismissible = !busy) {
        SheetBody {
            SheetText("A replacement starts on the effective date. The earlier plan remains in history.")
            if (plan.scheduleType == ScheduleType.TAPER) SheetMeta("Enter the exact taper steps as prescribed. Amounts must match each step.")
            OutlinedTextField(dose, { dose = it }, label = { Text(if (plan.scheduleType == ScheduleType.TAPER) "Starting dose (${plan.doseUnit})" else "Dose (${plan.doseUnit})") }, enabled = plan.scheduleType != ScheduleType.TAPER, modifier = Modifier.fillMaxWidth().testTag("medicines_change_dose"))
            if (plan.scheduleType != ScheduleType.AS_NEEDED) OutlinedTextField(times, { times = it }, label = { Text("Times, comma separated (HH:mm)") }, modifier = Modifier.fillMaxWidth().testTag("medicines_change_times"))
            if (plan.scheduleType == ScheduleType.WEEKLY) WeekdayChips(days, { day -> days = if (day in days) days - day else days + day }, "medicines_change_weekday")
            if (plan.scheduleType == ScheduleType.EVERY_N_DAYS) OutlinedTextField(every, { every = it }, label = { Text("Every N days") }, modifier = Modifier.fillMaxWidth().testTag("medicines_change_every"))
            if (plan.scheduleType == ScheduleType.COURSE) OutlinedTextField(courseDays, { courseDays = it }, label = { Text("Course length in days") }, modifier = Modifier.fillMaxWidth().testTag("medicines_change_course"))
            if (plan.scheduleType == ScheduleType.TAPER) {
                taperSteps.forEachIndexed { index, step ->
                    OutlinedTextField(step.first, { value -> taperSteps = taperSteps.toMutableList().also { it[index] = value to step.second } }, label = { Text("Step ${index + 1} dose") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(step.second, { value -> taperSteps = taperSteps.toMutableList().also { it[index] = step.first to value } }, label = { Text("Step ${index + 1} days") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                TextAction("Add taper step", { taperSteps = taperSteps + (dose to "1") }, enabled = taperSteps.size < 6)
            }
            SheetMeta(
                when {
                    effective == null -> "Effective date can be today, earlier in this plan, or a future date before the plan ends."
                    effective.isAfter(today) -> "Future changes keep the current plan until the day before the effective date."
                    effective == LocalDate.parse(plan.startDate) -> "Same-day changes end the current plan on ${formatDate(plan.startDate)} and start the replacement immediately."
                    else -> "Effective date can be today, earlier in this plan, or a future date before the plan ends."
                },
            )
            OutlinedTextField(startDate, { startDate = it }, label = { Text("Effective date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth().testTag("medicines_change_date"))
            OutlinedTextField(effectiveTime, { effectiveTime = it }, label = { Text("Effective time on that day (HH:mm, optional)") }, modifier = Modifier.fillMaxWidth().testTag("medicines_change_time"))
        }
        error?.let { WarningBanner(it) }
        PrimaryButton("Save replacement", {
            onSave(
                MedicationPlanAuthoring.preparedReplacementPlan(
                    previous = plan,
                    replacementId = UUID.randomUUID().toString(),
                    doseAmount = amount!!,
                    times = if (plan.scheduleType == ScheduleType.AS_NEEDED) emptyList() else timesValue,
                    daysOfWeek = days.sorted(),
                    everyNDays = everyValue,
                    courseDurationDays = courseValue,
                    taperDrafts = taperDrafts,
                    effectiveDate = LocalDate.parse(startDate),
                    today = today,
                    effectiveTime = effectiveTime.ifBlank { null },
                    audit = plan.audit.copy(updatedAt = System.currentTimeMillis()),
                ),
            )
        }, Modifier.fillMaxWidth().testTag("medicines_change_confirm"), enabled = !busy && valid)
        TextAction("Cancel", onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable private fun AdherenceDialog(plan: MedicationPlan, events: List<DoseEvent>, days: Int, onDays: (Int) -> Unit, onExport: () -> Unit, onDismiss: () -> Unit) {
    val report = MedicationAdherence.report(plan, events, days, Instant.now(), ZoneId.systemDefault())
    val windows = listOf(7, 30, 90)
    FormSheet("${plan.label} history", onDismiss) {
        SheetBody {
            SegmentedControl(windows.map { "$it days" }, windows.indexOf(days).coerceAtLeast(0), { onDays(windows[it]) })
            if (plan.scheduleType == ScheduleType.AS_NEEDED) SheetText("As needed medicines have no scheduled adherence expectation.") else SheetText("${report.taken} taken · ${report.skipped} skipped · ${report.missed} not logged")
            if (report.recentLogs.size > 12) SheetMeta("Latest 12 of ${report.recentLogs.size} logs. Export includes the complete selected period.")
            report.recentLogs.take(12).forEach { log -> val event = log.event; SheetMeta("${formatExact(event.loggedAt)} · ${event.loggedByUser} · ${event.action.label()}${event.amount?.let { " · ${number(it)} ${plan.doseUnit}" }.orEmpty()}${if (!log.scheduled) " · actual dose" else ""}${event.note?.let { " · $it" }.orEmpty()}") }
            if (report.recentLogs.isEmpty()) SheetMeta("No dose history in this selected window.")
        }
        PrimaryButton("Export person's $days days", onExport, Modifier.fillMaxWidth().testTag("medicines_adherence_export"))
        TextAction("Close", onDismiss, Modifier.fillMaxWidth())
    }
}

private fun intendedDose(plan: MedicationPlan, events: List<DoseEvent>, nowMillis: Long): ScheduledDose? {
    val now = Instant.ofEpochMilli(nowMillis)
    val zone = ZoneId.systemDefault()
    return MedicationSchedule.occurrences(plan, now.minusSeconds(18 * 3_600), now.plusSeconds(12 * 3_600), zone)
        .asSequence()
        .filterNot { dose -> events.any { it.planId == plan.id && it.personId == plan.personId && it.scheduledAt == dose.at.toEpochMilli() && it.action != DoseAction.SNOOZED } }
        .minByOrNull { kotlin.math.abs(it.at.toEpochMilli() - nowMillis) }
}
private fun formatExact(at: Long): String = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(at))
private fun relativeDate(at: Long): String { val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate(); val today = LocalDate.now(); return when (date) { today -> "today"; today.minusDays(1) -> "yesterday"; else -> formatDate(date.toString()) } }
private fun validEffectiveDate(value: String): Boolean = runCatching { !LocalDate.parse(value).isAfter(LocalDate.now()) }.getOrDefault(false)
private fun validReplacementEffectiveDate(value: String, plan: MedicationPlan): Boolean = runCatching {
    val date = LocalDate.parse(value)
    val start = LocalDate.parse(plan.startDate)
    !date.isBefore(start) && (plan.endDate == null || !date.isAfter(LocalDate.parse(plan.endDate)))
}.getOrDefault(false)
