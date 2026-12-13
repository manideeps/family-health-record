package com.familyhealth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DoctorDefaults
import com.familyhealth.app.domain.logic.LabPanelSuggestions
import com.familyhealth.app.domain.logic.StandingOrderFulfilment
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AppointmentStatus
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicalOrder
import com.familyhealth.app.domain.model.OrderStatus
import com.familyhealth.app.domain.model.ReminderState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.IconWell
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Which sheet is open. A short token (not an object) so it survives rotation and process death with `rememberSaveable`.
private const val SHEET_EXACT = "exact"
private const val SHEET_RESCHEDULE = "reschedule"
private const val SHEET_SAME = "same"
private const val SHEET_QUESTION = "question:" // + index, or "new"
private const val SHEET_SKIP = "skip:" // + order id
private const val SHEET_BOOK = "book:" // + order id

/**
 * Preparation belongs to the selected person's selected appointment.  The repository remains the
 * ownership boundary for every mutation; this screen only holds draft sheet input until a save
 * succeeds so a recoverable failure never discards what someone typed. Drafts live in the sheets in
 * `rememberSaveable`; which sheet is open is a saveable token, so rotation keeps both.
 */
@Composable
internal fun NextVisitScreen(
    state: HealthState,
    personId: String?,
    onBack: () -> Unit,
    repository: HealthRepository,
    scope: CoroutineScope,
    snackbars: SnackbarHostState,
    onAdd: () -> Unit,
    onSummary: (Appointment) -> Unit,
    onSelectPerson: (String) -> Unit,
) {
    val colors = LocalHealthColors.current
    val resources = LocalContext.current.resources
    val selectedPerson = state.people.firstOrNull { it.id == personId }
    val personAppointments = state.appointments
        .filter { it.personId == selectedPerson?.id && (it.status == AppointmentStatus.PLANNED || it.status == AppointmentStatus.BOOKED) }
        .sortedWith(compareBy<Appointment> { it.date }.thenBy { it.id })
    var appointmentId by remember(selectedPerson?.id) {
        mutableStateOf(personAppointments.firstOrNull()?.id)
    }
    val appointment = personAppointments.firstOrNull { it.id == appointmentId }
        ?: personAppointments.firstOrNull()
    val orders = appointment?.let { current ->
        state.pendingOrders.filter { it.appointmentId == current.id && it.personId == current.personId && it.audit.deletedAt == null }
    }.orEmpty()
    val doctor = appointment?.doctorId?.let { id -> state.doctors.firstOrNull { it.id == id } }
    val attachableStandingOrders = appointment?.let { current ->
        StandingOrderFulfilment.proposals(
            appointment = current,
            standingOrders = state.standingOrders,
            plans = state.allPlans.associateBy { it.id },
            existingOrders = orders,
            catalog = state.labCatalog,
            zoneId = ZoneId.systemDefault(),
            today = LocalDate.now(),
        )
    }.orEmpty()
    val attachableDoctorTests = appointment?.let { current ->
        doctor?.let { linkedDoctor ->
            DoctorDefaults.applyProposals(current, linkedDoctor, orders, state.labCatalog)
        }
    }.orEmpty()
    val attachablePanelSuggestions = appointment?.let { current ->
        LabPanelSuggestions.proposals(current.id, orders, state.labCatalog)
    }.orEmpty()
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var actionError by remember(selectedPerson?.id, appointment?.id) { mutableStateOf<String?>(null) }
    var busy by remember(selectedPerson?.id, appointment?.id) { mutableStateOf(false) }
    var historyOrder by remember(selectedPerson?.id, appointment?.id) { mutableStateOf<MedicalOrder?>(null) }

    fun openSheet(token: String) {
        actionError = null
        sheet = token
    }
    fun runMutation(success: String, mutation: suspend () -> Unit) {
        if (busy) return
        busy = true
        actionError = null
        scope.launch {
            try {
                mutation()
                busy = false
                sheet = null
                snackbars.showSnackbar(success)
            } catch (cancelled: CancellationException) {
                busy = false
                throw cancelled
            } catch (failure: Throwable) {
                busy = false
                actionError = failure.message ?: resources.getString(R.string.visits_error_save)
            }
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            HealthTopBar(
                title = stringResource(R.string.visits_title),
                onBack = onBack,
                marker = state.demoLabel.takeIf { state.isDemoDataVisible },
            )
        },
        bottomBar = {
            VisitFooter(
                enabled = appointment != null && !busy,
                hasVisit = appointment != null,
                onSameAsLast = { openSheet(SHEET_SAME) },
                onSummary = { appointment?.let(onSummary) },
            )
        },
    ) { inset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inset),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.l),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (sheet == null) actionError?.let { error ->
                item(key = "action_error") {
                    HealthCard(Modifier.testTag("next_visit_action_error"), emphasis = StatusRole.Critical) { SheetErrorLine(error) }
                }
            }
            // Always the first item, even while the household is still loading: a lazy list keeps its position by key, so
            // an item that appears above the first visible one after a recreation would scroll the chips out of view.
            item(key = "people") {
                val personColors = PersonColors.forPeople(state.people)
                PersonChips(
                    people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                    selectedId = selectedPerson?.id,
                    onSelect = onSelectPerson,
                )
            }
            item(key = "subtitle") {
                Text(
                    doctor?.let { listOfNotNull(it.name, it.specialty.takeIf(String::isNotBlank)).joinToString(" · ") }
                        ?: stringResource(R.string.visits_subtitle_default),
                    style = HealthType.meta.scaled(), color = colors.t2,
                )
            }
            if (selectedPerson == null) item(key = "no_person") {
                EmptyState(Icons.Outlined.CalendarMonth, stringResource(R.string.visits_choose_person))
            } else if (appointment == null) item(key = "no_visit") {
                EmptyState(
                    Icons.Outlined.EventAvailable, stringResource(R.string.visits_no_visit),
                    actionLabel = stringResource(R.string.visits_add_appointment), onAction = onAdd,
                )
            } else {
                if (personAppointments.size > 1) item(key = "appointments") {
                    // Chips wrap onto the next line (VIS-12); the list never scrolls sideways.
                    BadgeRow {
                        personAppointments.forEach { choice ->
                            ChoiceChip(
                                visitDay(choice.date), choice.id == appointment.id, { appointmentId = choice.id },
                                Modifier.testTag("next_visit_appointment_${choice.id}"),
                            )
                        }
                    }
                }
                item(key = "appointment") {
                    HealthCard {
                        ListRow(
                            title = visitDay(appointment.date),
                            metaLines = listOfNotNull(
                                appointment.status.label(),
                                appointment.sourceVisitId?.let { sourceId ->
                                    state.visits.firstOrNull { it.id == sourceId }?.let { source -> stringResource(R.string.visits_from_visit, visitDay(source.date)) }
                                },
                                appointment.notes.takeIf(String::isNotBlank),
                            ),
                            leading = { IconWell(Icons.Outlined.CalendarMonth) },
                            badge = if (appointment.dateApproximate) {
                                { StatusBadge(StatusRole.Info, stringResource(R.string.visits_approximate)) }
                            } else null,
                        )
                        BadgeRow {
                            if (appointment.dateApproximate) {
                                SecondaryButton(stringResource(R.string.visits_set_exact), { openSheet(SHEET_EXACT) }, Modifier.testTag("next_visit_set_exact"))
                            }
                            TextAction(stringResource(R.string.visits_reschedule), { openSheet(SHEET_RESCHEDULE) }, Modifier.testTag("next_visit_reschedule"))
                        }
                    }
                }
                if (attachableStandingOrders.isNotEmpty()) item(key = "standing") {
                    val many = attachableStandingOrders.size > 1
                    SuggestionCard(
                        tag = "next_visit_standing_due_banner",
                        title = if (many) stringResource(R.string.visits_standing_many, attachableStandingOrders.size) else stringResource(R.string.visits_standing_one),
                        body = stringResource(R.string.visits_standing_body),
                        action = stringResource(if (many) R.string.visits_standing_add_many else R.string.visits_standing_add_one),
                        actionTag = "next_visit_attach_standing_orders",
                        enabled = !busy,
                        onAction = {
                            runMutation(
                                if (many) resources.getString(R.string.visits_standing_done_many, attachableStandingOrders.size)
                                else resources.getString(R.string.visits_standing_done_one),
                            ) { repository.attachDueStandingOrdersToAppointment(appointment.id) }
                        },
                    )
                }
                if (attachableDoctorTests.isNotEmpty()) item(key = "doctor_defaults") {
                    val many = attachableDoctorTests.size > 1
                    val doctorName = doctor?.name ?: stringResource(R.string.visits_doctor_fallback)
                    SuggestionCard(
                        tag = "next_visit_doctor_defaults_banner",
                        title = if (many) stringResource(R.string.visits_doctor_many, attachableDoctorTests.size, doctorName) else stringResource(R.string.visits_doctor_one, doctorName),
                        body = stringResource(R.string.visits_doctor_body),
                        action = stringResource(if (many) R.string.visits_doctor_add_many else R.string.visits_doctor_add_one),
                        actionTag = "next_visit_apply_doctor_defaults",
                        enabled = !busy,
                        onAction = {
                            runMutation(
                                if (many) resources.getString(R.string.visits_doctor_done_many, attachableDoctorTests.size)
                                else resources.getString(R.string.visits_doctor_done_one),
                            ) { repository.applyDoctorUsualTestsToAppointment(appointment.id) }
                        },
                    )
                }
                if (attachablePanelSuggestions.isNotEmpty()) item(key = "panel") {
                    val suggestion = attachablePanelSuggestions.first()
                    SuggestionCard(
                        tag = "next_visit_panel_suggestion_banner",
                        title = stringResource(R.string.visits_panel_title, suggestion.panelName),
                        body = stringResource(R.string.visits_panel_body, suggestion.summary),
                        action = stringResource(R.string.visits_panel_add, suggestion.panelCode),
                        actionTag = "next_visit_apply_panel_suggestion",
                        enabled = !busy,
                        onAction = {
                            runMutation(resources.getString(R.string.visits_panel_done, suggestion.panelCode)) {
                                repository.applyLabPanelSuggestionToAppointment(appointment.id, suggestion.panelCode)
                            }
                        },
                    )
                }
                item(key = "tests_header") {
                    Column {
                        SectionHeader(stringResource(R.string.visits_section_tests))
                        if (orders.isNotEmpty()) ReadinessBadges(orders)
                    }
                }
                if (orders.isEmpty()) item(key = "no_orders") {
                    EmptyState(Icons.Outlined.Schedule, stringResource(R.string.visits_no_preparations))
                } else item(key = "orders") {
                    HealthCard {
                        orders.forEachIndexed { index, order ->
                            if (index > 0) RowDivider()
                            PreparationRow(
                                order = order, busy = busy,
                                onBook = { openSheet(SHEET_BOOK + order.id) },
                                onDone = { runMutation(resources.getString(R.string.visits_marked_done)) { repository.setOrderStatus(order.id, OrderStatus.DONE) } },
                                onSkip = { openSheet(SHEET_SKIP + order.id) },
                                onReopen = { runMutation(resources.getString(R.string.visits_marked_pending)) { repository.setOrderStatus(order.id, OrderStatus.PENDING) } },
                                onHistory = { historyOrder = order },
                            )
                        }
                    }
                }
                item(key = "reminders_header") { SectionHeader(stringResource(R.string.visits_section_reminders)) }
                val reminders = state.reminders.filter { reminder ->
                    reminder.personId == appointment.personId &&
                        reminder.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED, ReminderState.FIRED) &&
                        (reminder.refId == appointment.id || orders.any { it.id == reminder.refId })
                }.sortedBy { it.fireAt }
                if (reminders.isEmpty()) item(key = "no_reminders") {
                    EmptyState(Icons.Outlined.Schedule, stringResource(R.string.visits_no_reminders))
                } else item(key = "reminders") {
                    HealthCard {
                        reminders.forEachIndexed { index, reminder ->
                            if (index > 0) RowDivider()
                            ListRow(title = reminder.message, meta = visitTimestamp(reminder.fireAt))
                        }
                    }
                }
                item(key = "questions_header") { SectionHeader(stringResource(R.string.visits_section_questions)) }
                if (appointment.questions.isEmpty()) item(key = "questions_hint") {
                    Text(stringResource(R.string.visits_questions_hint), style = HealthType.meta.scaled(), color = colors.t2)
                }
                items(appointment.questions.indices.toList(), key = { index -> "question_$index" }) { index ->
                    val question = appointment.questions[index]
                    HealthCard {
                        ListRow(title = question, leading = { IconWell(Icons.Outlined.HelpOutline) })
                        BadgeRow {
                            TextAction(
                                stringResource(R.string.visits_question_edit), { openSheet(SHEET_QUESTION + index) },
                                Modifier.testTag("next_visit_edit_question_$index"),
                            )
                            DestructiveAction(
                                stringResource(R.string.visits_question_remove),
                                {
                                    runMutation(resources.getString(R.string.visits_question_removed)) {
                                        repository.saveAppointmentQuestions(appointment.id, appointment.questions.filterIndexed { itemIndex, _ -> itemIndex != index })
                                    }
                                },
                                Modifier.testTag("next_visit_remove_question_$index"),
                                icon = Icons.Outlined.DeleteOutline,
                                enabled = !busy,
                            )
                        }
                    }
                }
                item(key = "add_question") {
                    SecondaryButton(
                        stringResource(R.string.visits_question_add), { openSheet(SHEET_QUESTION + "new") },
                        Modifier.fillMaxWidth().testTag("next_visit_add_question"),
                    )
                }
            }
        }
    }

    historyOrder?.let { order ->
        AuditHistoryEntitySheet(
            AuditHistoryTarget("MedicalOrder", order.id, order.freeText.ifBlank { order.labTestCode ?: order.kind.label() }),
            state.auditEntries,
            { historyOrder = null },
        )
    }

    val token = sheet
    if (token != null && appointment != null) {
        val dismiss = { if (!busy) sheet = null }
        val orderById = { id: String -> orders.firstOrNull { it.id == id } }
        when {
            token == SHEET_EXACT || token == SHEET_RESCHEDULE -> {
                val reschedule = token == SHEET_RESCHEDULE
                DateSheet(
                    title = stringResource(if (reschedule) R.string.visits_sheet_reschedule_title else R.string.visits_sheet_exact_title),
                    initialDate = appointment.date,
                    showApproximate = reschedule,
                    initialApproximate = reschedule && appointment.dateApproximate,
                    busy = busy, error = actionError,
                    onDismiss = dismiss,
                    onSave = { dateText, approximate ->
                        val exact = parseDate(dateText)
                        if (exact == null) actionError = resources.getString(R.string.visits_error_date)
                        else runMutation(resources.getString(if (reschedule) R.string.visits_rescheduled else R.string.visits_exact_saved)) {
                            repository.rescheduleAppointment(appointment.id, exact.toString(), if (reschedule) approximate else false)
                        }
                    },
                )
            }
            token.startsWith(SHEET_QUESTION) -> {
                val index = token.removePrefix(SHEET_QUESTION).toIntOrNull()
                TextSheet(
                    title = stringResource(if (index != null) R.string.visits_question_edit_title else R.string.visits_question_add),
                    label = stringResource(R.string.visits_question_label),
                    initial = index?.let { appointment.questions.getOrNull(it) }.orEmpty(),
                    busy = busy, error = actionError,
                    onDismiss = dismiss,
                    onSave = { text ->
                        val value = text.trim()
                        if (value.isBlank()) actionError = resources.getString(R.string.visits_error_question)
                        else runMutation(resources.getString(if (index == null) R.string.visits_question_added else R.string.visits_question_updated)) {
                            val revised = appointment.questions.toMutableList()
                            if (index != null) revised[index] = value else revised.add(value)
                            repository.saveAppointmentQuestions(appointment.id, revised)
                        }
                    },
                )
            }
            token.startsWith(SHEET_BOOK) -> {
                val order = orderById(token.removePrefix(SHEET_BOOK))
                if (order != null) DateSheet(
                    title = stringResource(R.string.visits_sheet_book_title),
                    initialDate = order.bookedFor.orEmpty(),
                    showApproximate = false, initialApproximate = false,
                    busy = busy, error = actionError,
                    onDismiss = dismiss,
                    onSave = { dateText, _ ->
                        val bookedFor = parseDate(dateText)
                        if (bookedFor == null) actionError = resources.getString(R.string.visits_error_booked_date)
                        else runMutation(resources.getString(R.string.visits_marked_booked, visitDay(bookedFor.toString()))) {
                            repository.setOrderStatus(order.id, OrderStatus.BOOKED, bookedFor.toString())
                        }
                    },
                )
            }
            token.startsWith(SHEET_SKIP) -> {
                val order = orderById(token.removePrefix(SHEET_SKIP))
                if (order != null) TextSheet(
                    title = stringResource(R.string.visits_sheet_skip_title),
                    label = stringResource(R.string.visits_skip_label),
                    initial = order.skipReason.orEmpty(),
                    busy = busy, error = actionError,
                    onDismiss = dismiss,
                    onSave = { text ->
                        val reason = text.trim()
                        if (reason.isBlank()) actionError = resources.getString(R.string.visits_error_skip_reason)
                        else runMutation(resources.getString(R.string.visits_marked_skipped)) {
                            repository.setOrderStatus(order.id, OrderStatus.SKIPPED, skipReason = reason)
                        }
                    },
                )
            }
            token == SHEET_SAME -> CopyPreparationsSheet(
                personName = selectedPerson?.name.orEmpty(),
                busy = busy, error = actionError,
                onDismiss = dismiss,
                onConfirm = {
                    if (!busy) {
                        busy = true; actionError = null
                        scope.launch {
                            try {
                                val copied = repository.copyPreviousAppointmentOrders(appointment.id)
                                busy = false; sheet = null
                                snackbars.showSnackbar(
                                    if (copied == 0) resources.getString(R.string.visits_copy_none)
                                    else resources.getQuantityString(R.plurals.visits_copy_done, copied, copied),
                                )
                            } catch (cancelled: CancellationException) { busy = false; throw cancelled }
                            catch (failure: Throwable) { busy = false; actionError = failure.message ?: resources.getString(R.string.visits_error_copy) }
                        }
                    }
                },
            )
        }
    }
}

/** One suggestion (monitoring tests, doctor defaults, panel) with a quiet button: the footer owns the region's one primary. */
@Composable
private fun SuggestionCard(tag: String, title: String, body: String, action: String, actionTag: String, enabled: Boolean, onAction: () -> Unit) {
    val colors = LocalHealthColors.current
    HealthCard(Modifier.testTag(tag)) {
        Text(title, style = HealthType.rowTitle.scaled(), color = colors.t1)
        Text(body, style = HealthType.meta.scaled(), color = colors.t2)
        SecondaryButton(action, onAction, Modifier.fillMaxWidth().testTag(actionTag), enabled = enabled)
    }
}

/** Readiness as words and an icon, not a bare count: "2 of 3 ready", plus how many were skipped. */
@Composable
private fun ReadinessBadges(orders: List<MedicalOrder>) {
    val done = orders.count { it.status == OrderStatus.DONE }
    val skipped = orders.count { it.status == OrderStatus.SKIPPED }
    BadgeRow {
        if (done == orders.size) StatusBadge(StatusRole.Ok, stringResource(R.string.visits_ready_all))
        else StatusBadge(StatusRole.Info, stringResource(R.string.visits_ready_of, done, orders.size), icon = Icons.Outlined.Schedule)
        if (skipped > 0) StatusBadge(StatusRole.Info, stringResource(R.string.visits_ready_skipped, skipped), icon = Icons.Outlined.SkipNext)
    }
}

/** The action bar: Visit summary is the one filled button; Same as last is tonal. Stacked, so large text never squeezes them. */
@Composable
private fun VisitFooter(enabled: Boolean, hasVisit: Boolean, onSameAsLast: () -> Unit, onSummary: () -> Unit) {
    val colors = LocalHealthColors.current
    Column(Modifier.fillMaxWidth().background(colors.s1).imePadding().navigationBarsPadding().testTag("next_visit_action_bar")) {
        RowDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            PrimaryButton(
                stringResource(R.string.visits_footer_summary), onSummary,
                Modifier.fillMaxWidth().testTag("next_visit_summary"),
                enabled = enabled,
                disabledReason = if (!hasVisit) stringResource(R.string.visits_footer_summary_need) else null,
            )
            SecondaryButton(stringResource(R.string.visits_footer_same), onSameAsLast, Modifier.fillMaxWidth().testTag("next_visit_same_as_last"), enabled = enabled)
        }
    }
}

@Composable
private fun PreparationRow(order: MedicalOrder, busy: Boolean, onBook: () -> Unit, onDone: () -> Unit, onSkip: () -> Unit, onReopen: () -> Unit, onHistory: () -> Unit) {
    val colors = LocalHealthColors.current
    var menuOpen by remember(order.id) { mutableStateOf(false) }
    val metaLines = listOfNotNull(
        order.bookedFor?.let { stringResource(R.string.visits_meta_booked, visitDay(it)) },
        if (order.fasting) stringResource(R.string.visits_meta_fasting) else null,
        if (order.turnaroundDays > 0) stringResource(R.string.visits_meta_turnaround, order.turnaroundDays) else null,
        order.skipReason?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.visits_meta_reason, it) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        ListRow(
            title = order.freeText.ifBlank { order.labTestCode ?: order.kind.label() },
            metaLines = metaLines,
            leading = {
                if (order.status == OrderStatus.DONE) IconWell(Icons.Outlined.Check, role = StatusRole.Ok)
                else IconWell(Icons.Outlined.CalendarMonth)
            },
            badge = { OrderStatusBadge(order.status) },
            trailing = {
                Box {
                    IconButton(onClick = { menuOpen = true }, enabled = !busy, modifier = Modifier.testTag("next_visit_more_${order.id}")) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.visits_prep_more), tint = colors.t1)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = colors.s1) {
                        if (order.status == OrderStatus.PENDING || order.status == OrderStatus.BOOKED) {
                            DropdownMenuItem(
                                text = { MenuText(stringResource(R.string.visits_prep_mark_done)) }, onClick = { menuOpen = false; onDone() }, enabled = !busy,
                                modifier = Modifier.testTag("next_visit_done_${order.id}"),
                            )
                            DropdownMenuItem(
                                text = { MenuText(stringResource(R.string.visits_prep_skip)) }, onClick = { menuOpen = false; onSkip() }, enabled = !busy,
                                modifier = Modifier.testTag("next_visit_skip_${order.id}"),
                            )
                        }
                        if (order.status == OrderStatus.DONE || order.status == OrderStatus.SKIPPED) DropdownMenuItem(
                            text = { MenuText(stringResource(R.string.visits_prep_reopen)) }, onClick = { menuOpen = false; onReopen() }, enabled = !busy,
                            modifier = Modifier.testTag("next_visit_reopen_${order.id}"),
                        )
                        if (order.status == OrderStatus.BOOKED) DropdownMenuItem(
                            text = { MenuText(stringResource(R.string.visits_prep_change_booking)) }, onClick = { menuOpen = false; onBook() }, enabled = !busy,
                            modifier = Modifier.testTag("next_visit_change_booking_${order.id}"),
                        )
                    }
                }
            },
        )
        if (order.status == OrderStatus.PENDING) {
            SecondaryButton(stringResource(R.string.visits_prep_book), { if (!busy) onBook() }, Modifier.testTag("next_visit_book_${order.id}"))
        }
        AuditHistoryLink(onClick = onHistory)
    }
}

@Composable
private fun MenuText(text: String) = Text(text, style = HealthType.body.scaled(), color = LocalHealthColors.current.t1)

/** Order status as colour, icon and words (P-4). */
@Composable
private fun OrderStatusBadge(status: OrderStatus) {
    when (status) {
        OrderStatus.PENDING -> StatusBadge(StatusRole.Warn, stringResource(R.string.visits_status_pending), icon = Icons.Outlined.Schedule)
        OrderStatus.BOOKED -> StatusBadge(StatusRole.Info, stringResource(R.string.visits_status_booked), icon = Icons.Outlined.EventAvailable)
        OrderStatus.DONE -> StatusBadge(StatusRole.Ok, stringResource(R.string.visits_status_done))
        OrderStatus.SKIPPED -> StatusBadge(StatusRole.Info, stringResource(R.string.visits_status_skipped), icon = Icons.Outlined.SkipNext)
    }
}

/**
 * A date (and optionally "approximate") in a sheet. The fields are `rememberSaveable`; the parent validates and runs
 * the save, and while [busy] the sheet cannot be dismissed and the button is off, so one tap saves once.
 */
@Composable
private fun DateSheet(
    title: String,
    initialDate: String,
    showApproximate: Boolean,
    initialApproximate: Boolean,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (date: String, approximate: Boolean) -> Unit,
) {
    val colors = LocalHealthColors.current
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var approximate by rememberSaveable { mutableStateOf(initialApproximate) }
    FormSheet(title, onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            OutlinedTextField(
                date, { date = it }, Modifier.fillMaxWidth().testTag("next_visit_date_input"),
                label = { Text(stringResource(R.string.visits_date_label)) }, singleLine = true, enabled = !busy,
            )
            if (showApproximate) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Checkbox(approximate, { approximate = it }, enabled = !busy, modifier = Modifier.testTag("next_visit_date_approximate"))
                Text(stringResource(R.string.visits_date_approximate), Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
            }
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("next_visit_sheet_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.visits_saving else R.string.visits_save), { onSave(date, approximate) },
            Modifier.fillMaxWidth().testTag("next_visit_date_save"), enabled = !busy,
        )
        TextAction(stringResource(R.string.visits_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

/** One free-text field in a sheet (a question, or a reason for skipping). The text is `rememberSaveable`. */
@Composable
private fun TextSheet(
    title: String,
    label: String,
    initial: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    FormSheet(title, onDismiss, dismissible = !busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().testTag("next_visit_text_input"),
                label = { Text(label) }, enabled = !busy,
            )
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("next_visit_sheet_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.visits_saving else R.string.visits_save), { onSave(text) },
            Modifier.fillMaxWidth().testTag("next_visit_text_save"), enabled = !busy,
        )
        TextAction(stringResource(R.string.visits_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

@Composable
private fun CopyPreparationsSheet(personName: String, busy: Boolean, error: String?, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalHealthColors.current
    FormSheet(stringResource(R.string.visits_copy_title), onDismiss, dismissible = !busy) {
        Text(stringResource(R.string.visits_copy_body, personName), style = HealthType.body.scaled(), color = colors.t2)
        error?.let { SheetErrorLine(it, Modifier.testTag("next_visit_sheet_error")) }
        PrimaryButton(
            stringResource(R.string.visits_copy_confirm), onConfirm,
            Modifier.fillMaxWidth().testTag("next_visit_copy_confirm"), enabled = !busy,
        )
        TextAction(stringResource(R.string.visits_cancel), onDismiss, Modifier.fillMaxWidth(), enabled = !busy)
    }
}

private fun parseDate(value: String): LocalDate? = runCatching { LocalDate.parse(value.trim()) }.getOrNull()

/** "Mon 2 Nov" in the current year, "12 Oct 2026" otherwise (VIS-07); an unreadable date shows as typed. */
private fun visitDay(iso: String): String = runCatching { Formatters.day(LocalDate.parse(iso), LocalDate.now()) }.getOrDefault(iso)

private fun visitTimestamp(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
