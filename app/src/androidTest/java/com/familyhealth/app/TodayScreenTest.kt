package com.familyhealth.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasAnyDescendant
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ReminderState
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.platform.WeekdayCheckStore
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.SetupEnvironment
import com.familyhealth.app.ui.TodayScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * DESIGN-V3 slice 3 (R-1, R-3): the Today tab on a fixed Monday evening, 2 Nov 2026 20:05, seeded through the
 * repository. Child has an overdue vitamin; Me has the weekly methotrexate due now and a later tablet; the
 * family member has a later tablet.
 */
class TodayScreenTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var clock: MutableClock
    private lateinit var me: Person
    private lateinit var child: Person
    private lateinit var relative: Person
    private val snackbars = SnackbarHostState()
    private val audit = AuditStamp(1L, 1L, "today-ui", "Today UI")
    private val zone = ZoneId.systemDefault()

    private fun slot(hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 11, 2, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun tag(prefix: String, planId: String, hour: Int) = "${prefix}_${planId}_${slot(hour)}"

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        clock = MutableClock(LocalDateTime.of(2026, 11, 2, 20, 5).atZone(zone).toInstant())
        repository = RoomHealthRepository(context, database, "today-ui", "Today UI", clock = clock)
        repository.initialize()
        val people = repository.healthState.first().people
        me = people.first { it.name == "Me" }
        child = people.first { it.name == "Child" }
        relative = people.first { it.name == "Family member" }
    }

    private suspend fun addPlan(
        id: String, person: Person, label: String, salt: String, strength: String, hour: Int,
        amount: Double = 1.0, unit: String = "tablet", form: MedicineForm = MedicineForm.TABLET,
        schedule: ScheduleType = ScheduleType.DAILY, days: List<Int> = emptyList(),
    ) {
        repository.upsertMedicine(Medicine("med-$id", salt = salt, strength = strength, form = form, unitPerDose = unit, audit = audit))
        repository.upsertMedicationPlan(
            MedicationPlan(
                id, person.id, medicineId = "med-$id", label = label, doseAmount = amount, doseUnit = unit, scheduleType = schedule,
                times = listOf("%02d:00".format(hour)), daysOfWeek = days, startDate = "2026-10-01", audit = audit,
            ),
        )
    }

    private suspend fun seedEvening() {
        addPlan("vitd", child, "Vitamin D3 drops", "Cholecalciferol", "400 IU/ml", 9, unit = "ml", form = MedicineForm.DROPS)
        addPlan("mtx", me, "Methotrexate 15 mg", "Methotrexate", "2.5 mg", 20, amount = 6.0, schedule = ScheduleType.WEEKLY, days = listOf(1))
        addPlan("hcq", me, "Hydroxychloroquine 200 mg", "Hydroxychloroquine", "200 mg", 21)
        addPlan("folic", relative, "Folic acid 5 mg", "Folic acid", "5 mg", 22)
        repository.adjustMedicationStock("hcq", 10.0)
    }

    // The dose tests don't want the setup card pushing rows down; TodaySetupChecklistTest covers the card itself.
    // The weekday-check card has its own tests; the other tests start with the seeded weekly methotrexate (Mondays) confirmed.
    private val weekdayPrefs by lazy {
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("weekday_check_test_${System.nanoTime()}", android.content.Context.MODE_PRIVATE)
    }

    private fun show(setup: SetupEnvironment = FakeSetupEnvironment(hidden = true), mtxMondayConfirmed: Boolean = true) {
        if (mtxMondayConfirmed) WeekdayCheckStore(weekdayPrefs).confirm("mtx", listOf(1))
        compose.setContent {
            FamilyHealthTheme {
                val state by repository.healthState.collectAsState(HealthState())
                val scope = rememberCoroutineScope()
                val weekdayStore = remember { WeekdayCheckStore(weekdayPrefs) } // a fresh store over the same file after recreation
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        TodayScreen(state, {}, repository, scope, snackbars, {}, {}, clock, setupEnvironment = setup, weekdayCheckStore = weekdayStore)
                    }
                    SnackbarHost(snackbars)
                }
            }
        }
    }

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun waitForText(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun stock() = runBlocking { repository.healthState.first().inventory.single { it.planId == "hcq" }.quantityOnHand }
    private fun doseEvents() = runBlocking { repository.healthState.first().recentDoseEvents }

    @Test fun anOverdueDoseSitsUnderOverdueWithACriticalTile() {
        runBlocking { seedEvening() }
        show()
        waitForTag(tag("today_dose", "vitd", 9))
        compose.onNodeWithTag("today_section_overdue").assertExists()
        compose.onNodeWithContentDescription("1 overdue, Alert").assertExists()
        compose.onNodeWithContentDescription("3 due today").assertExists()
        compose.onAllNodesWithTag("today_tile_low").assertCountEquals(0)
        // The overdue row says when it was due, and the child's action is "Given".
        compose.onNodeWithContentDescription("Alert: Was due", substring = true).assertExists()
        // It is the section's one filled button (VIS-04); PrimaryButton's inner Button holds the label as its own merged node.
        compose.onNodeWithTag(tag("today_taken", "vitd", 9)).assert(hasAnyDescendant(hasText("Given")))
        // Due now and later sections hold the other doses, and no "to review" chip is on Today.
        compose.onNodeWithTag("today_section_due_now").assertExists()
        compose.onNodeWithTag("today_section_later").assertExists()
        compose.onAllNodesWithText("to review", substring = true).assertCountEquals(0)
    }

    @Test fun onlyTheFirstOverdueCompactRowGetsTheFilledButton() {
        runBlocking {
            seedEvening()
            addPlan("iron", relative, "Iron 100 mg", "Ferrous fumarate", "100 mg", 13)
        }
        show()
        waitForTag(tag("today_dose", "iron", 13))
        compose.onNodeWithContentDescription("2 overdue, Alert").assertExists()
        // The earlier dose carries PrimaryButton (label in an inner merged node); the later one is tonal (label on the tagged node).
        val first = compose.onNodeWithTag(tag("today_taken", "vitd", 9))
        first.assert(hasAnyDescendant(hasText("Given")))
        first.assert(!hasText("Given"))
        val second = compose.onNodeWithTag(tag("today_taken", "iron", 13))
        second.assert(hasText("Taken"))
        second.assert(!hasAnyDescendant(hasText("Taken")))
        // Exactly one filled button in the Overdue section: only one overdue tagged node lacks its own label.
        val overdue = listOf(tag("today_taken", "vitd", 9) to "Given", tag("today_taken", "iron", 13) to "Taken")
        val filled = overdue.count { (tag, label) -> compose.onNodeWithTag(tag).fetchSemanticsNode().let { !hasText(label).matches(it) } }
        assertEquals(1, filled)
    }

    @Test fun anOverdueSectionWithAHighAlertDoseGivesNoCompactRowTheFilledButton() {
        runBlocking {
            // Not seedEvening(): its 20:00 methotrexate is the same salt, and only one plan per salt may be active.
            addPlan("vitd", child, "Vitamin D3 drops", "Cholecalciferol", "400 IU/ml", 9, unit = "ml", form = MedicineForm.DROPS)
            addPlan("mtxlate", me, "Methotrexate 10 mg", "Methotrexate", "2.5 mg", 12, amount = 4.0, schedule = ScheduleType.WEEKLY, days = listOf(1))
        }
        WeekdayCheckStore(weekdayPrefs).confirm("mtxlate", listOf(1))
        show()
        waitForTag(tag("today_dose", "mtxlate", 12))
        compose.onNodeWithContentDescription("2 overdue, Alert").assertExists()
        // The high-alert card keeps its own filled Taken; the overdue compact row is tonal (its label sits on the tagged node).
        compose.onNodeWithTag(tag("today_high_alert", "mtxlate", 12), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(tag("today_taken", "vitd", 9)).assert(hasText("Given"))
    }

    @Test fun theHighAlertDoseGetsAFullCardWithItsWeekday() {
        runBlocking { seedEvening() }
        show()
        waitForTag(tag("today_dose", "mtx", 20))
        compose.onNodeWithContentDescription("High-alert medicine: Once a week · Mondays only").assertExists()
        compose.onNodeWithText("6\u00A0tablets of 2.5 mg").assertExists()
        compose.onNodeWithTag(tag("today_more", "mtx", 20)).assertExists()
        // Everything else is a compact row with no More button.
        compose.onAllNodesWithTag(tag("today_more", "hcq", 21)).assertCountEquals(0)
        compose.onAllNodesWithTag(tag("today_more", "vitd", 9)).assertCountEquals(0)
    }

    // ---------- One-time weekday check for existing weekly high-alert plans (DESIGN-V3 §6, P-5) ----------

    @Test fun aWeeklyMethotrexatePlanAsksToCheckTheDayAndStaysHiddenOnceConfirmed() {
        runBlocking {
            addPlan("mtx", me, "Methotrexate 15 mg", "Methotrexate", "2.5 mg", 20, amount = 6.0, schedule = ScheduleType.WEEKLY, days = listOf(2))
            addPlan("hcq", me, "Hydroxychloroquine 200 mg", "Hydroxychloroquine", "200 mg", 21)
        }
        val tester = StateRestorationTester(compose)
        tester.setContent {
            FamilyHealthTheme {
                val state by repository.healthState.collectAsState(HealthState())
                val scope = rememberCoroutineScope()
                val store = remember { WeekdayCheckStore(weekdayPrefs) }
                Box(Modifier.fillMaxSize()) {
                    TodayScreen(
                        state, {}, repository, scope, snackbars, {}, {}, clock,
                        setupEnvironment = FakeSetupEnvironment(hidden = true), weekdayCheckStore = store,
                    )
                }
            }
        }
        waitForTag("today_weekday_check_mtx")
        compose.onNodeWithText("Check the day for Me · Methotrexate 15 mg").assertExists()
        compose.onNodeWithText("Once a week · Tuesdays only. Is that what the prescription says?").assertExists()
        compose.onNodeWithTag("today_weekday_check_change_mtx").assertExists()
        // Only the weekly high-alert plan is asked about.
        compose.onAllNodesWithTag("today_weekday_check_hcq").assertCountEquals(0)

        compose.onNodeWithTag("today_weekday_check_ok_mtx").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("today_weekday_check_mtx").fetchSemanticsNodes().isEmpty() }

        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onAllNodesWithTag("today_weekday_check_mtx").assertCountEquals(0)
        // A new store over the same preferences, as after a restart, still has the confirmation.
        assertEquals(setOf("mtx:2"), WeekdayCheckStore(weekdayPrefs).confirmed())
    }

    @Test fun changingThePlansDaysAsksAgainAndChangeOpensMedicines() {
        runBlocking {
            addPlan("mtx", me, "Methotrexate 15 mg", "Methotrexate", "2.5 mg", 20, amount = 6.0, schedule = ScheduleType.WEEKLY, days = listOf(2))
        }
        WeekdayCheckStore(weekdayPrefs).confirm("mtx", listOf(1)) // confirmed for Mondays only, not for the stored Tuesday
        var medicinesOpened = 0
        compose.setContent {
            FamilyHealthTheme {
                val state by repository.healthState.collectAsState(HealthState())
                val scope = rememberCoroutineScope()
                val store = remember { WeekdayCheckStore(weekdayPrefs) }
                Box(Modifier.fillMaxSize()) {
                    TodayScreen(
                        state, {}, repository, scope, snackbars, {}, { medicinesOpened++ }, clock,
                        setupEnvironment = FakeSetupEnvironment(hidden = true), weekdayCheckStore = store,
                    )
                }
            }
        }
        waitForTag("today_weekday_check_mtx")
        compose.onNodeWithTag("today_weekday_check_change_mtx").performClick()
        assertEquals(1, medicinesOpened)
        // "Change" leaves the question open until the days are confirmed.
        compose.onNodeWithTag("today_weekday_check_mtx").assertExists()
    }

    @Test fun theWeekdayCheckIsNotShownOverTheSamplePreview() {
        runBlocking {
            addPlan("mtx", me, "Methotrexate 15 mg", "Methotrexate", "2.5 mg", 20, amount = 6.0, schedule = ScheduleType.WEEKLY, days = listOf(2))
        }
        val loaded = runBlocking { repository.healthState.first() }
        assertTrue(loaded.activePlans.any { it.id == "mtx" })
        compose.setContent {
            FamilyHealthTheme {
                val state by repository.healthState.collectAsState(loaded)
                val scope = rememberCoroutineScope()
                val store = remember { WeekdayCheckStore(weekdayPrefs) }
                Box(Modifier.fillMaxSize()) {
                    TodayScreen(
                        state.copy(isDemoDataVisible = true), {}, repository, scope, snackbars, {}, {}, clock,
                        setupEnvironment = FakeSetupEnvironment(hidden = true), weekdayCheckStore = store,
                    )
                }
            }
        }
        waitForTag("today_section_coming_up")
        compose.onAllNodesWithTag("today_weekday_check_mtx").assertCountEquals(0)
    }

    @Test fun aDailyHighAlertPlanIsAWarningNotARoutineDose() {
        runBlocking {
            addPlan("mtxdaily", me, "Methotrexate 2.5 mg", "Methotrexate", "2.5 mg", 21)
        }
        show()
        waitForTag(tag("today_dose", "mtxdaily", 21))
        compose.onNodeWithContentDescription("Warning: Daily methotrexate — check with the doctor").assertExists()
    }

    @Test fun aCompactTakenLogsTheDoseAndUndoPutsTheStockBack() {
        runBlocking { seedEvening() }
        show()
        waitForTag(tag("today_taken", "hcq", 21))
        assertEquals(10.0, stock(), 0.0)

        compose.onNodeWithTag(tag("today_taken", "hcq", 21)).performClick()
        waitForText("Hydroxychloroquine 200 mg marked taken")
        compose.onNodeWithText("Undo").assertIsDisplayed()
        assertEquals(9.0, stock(), 0.0)
        // The dose has left the pending list and is counted in the collapsed row.
        waitForText("1 dose taken today")
        compose.onAllNodesWithTag(tag("today_taken", "hcq", 21)).assertCountEquals(0)

        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(10_000) { stock() == 10.0 }
        waitForTag(tag("today_taken", "hcq", 21))
        assertTrue(doseEvents().none { it.planId == "hcq" })
        val reminder = runBlocking { repository.healthState.first().reminders.single { it.refId == "hcq" && it.originalFireAt == slot(21) } }
        assertEquals(ReminderState.SCHEDULED, reminder.state)
    }

    @Test fun givingAChildsDoseSaysGivenInTheSnackbar() {
        runBlocking { seedEvening() }
        show()
        waitForTag(tag("today_taken", "vitd", 9))
        compose.onNodeWithTag(tag("today_taken", "vitd", 9)).performClick()
        waitForText("Vitamin D3 drops marked given")
        assertEquals(DoseAction.TAKEN, doseEvents().single { it.planId == "vitd" }.action)
    }

    @Test fun theMoreSheetSkipsADoseAndOffersSnoozeOnlyWhenAReminderExists() {
        runBlocking { seedEvening() }
        show()
        waitForTag(tag("today_dose", "vitd", 9))
        // The overdue 09:00 slot is in the past, so no reminder is pending for it.
        compose.onNodeWithTag(tag("today_dose", "vitd", 9)).performClick()
        waitForTag("today_sheet_skip")
        compose.onAllNodesWithTag("today_sheet_snooze").assertCountEquals(0)
        compose.onNodeWithTag("today_sheet_skip").performClick()
        waitForText("Vitamin D3 drops marked skipped")
        assertEquals(DoseAction.SKIPPED, doseEvents().single { it.planId == "vitd" }.action)

        compose.onNodeWithTag(tag("today_dose", "hcq", 21)).performClick()
        waitForTag("today_sheet_snooze")
    }

    // The dial labels hours "5 o'clock" in 12-hour mode (the PM half stays selected at 20:05) and "17 o'clock" in 24-hour mode.
    private fun hourLabel(hour24: Int): String {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return "${if (android.text.format.DateFormat.is24HourFormat(context)) hour24 else hour24 - 12} o'clock"
    }

    // The tag sits on the kit button's wrapper, which carries no enabled state; the button itself is found by its label.
    private fun logButton() = compose.onNode(hasText("Log taken at", substring = true) and hasClickAction())

    private fun openTimePickerFor(planId: String, hour: Int) {
        waitForTag(tag("today_dose", planId, hour))
        compose.onNodeWithTag(tag("today_dose", planId, hour)).performClick()
        waitForTag("today_sheet_other_time")
        compose.onNodeWithTag("today_sheet_other_time").performClick()
        waitForTag("today_time_picker")
    }

    @Test fun takenAtADifferentTimeLogsTheDoseAtThePickedTimeAndCanBeUndone() {
        runBlocking { seedEvening() }
        show()
        openTimePickerFor("hcq", 21)
        // The picker starts at now (20:05), which is always allowed.
        logButton().assertIsEnabled()

        compose.onNodeWithContentDescription(hourLabel(17)).performClick()
        logButton().assertIsEnabled().performClick()
        waitForText("Hydroxychloroquine 200 mg marked taken")

        val event = doseEvents().single { it.planId == "hcq" }
        assertEquals(DoseAction.TAKEN, event.action)
        assertEquals(slot(21), event.scheduledAt)
        assertEquals(slot(17, 5), event.loggedAt)
        assertEquals(9.0, stock(), 0.0)
        waitForText("1 dose taken today")

        // The 10-minute undo window runs from the tap, not from the 17:05 the dose was taken.
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(10_000) { stock() == 10.0 }
        assertTrue(doseEvents().none { it.planId == "hcq" })
    }

    @Test fun aTimeInTheFutureCannotBeLoggedAndBackReturnsToTheOptions() {
        runBlocking { seedEvening() }
        show()
        openTimePickerFor("hcq", 21)

        compose.onNodeWithContentDescription(hourLabel(23)).performClick()
        logButton().assertIsNotEnabled()
        compose.onNodeWithText("That time has not happened yet", substring = true).assertExists()
        logButton().performClick()
        assertTrue(doseEvents().none { it.planId == "hcq" })
        assertEquals(10.0, stock(), 0.0)

        compose.onNodeWithTag("today_time_back").performClick()
        waitForTag("today_sheet_skip")
        compose.onAllNodesWithTag("today_time_picker").assertCountEquals(0)
    }

    @Test fun theHighAlertMoreButtonOpensTheSameSheet() {
        runBlocking { seedEvening() }
        show()
        waitForTag(tag("today_more", "mtx", 20))
        compose.onNodeWithTag(tag("today_more", "mtx", 20)).performScrollTo().performClick()
        waitForTag("today_sheet_skip")
    }

    @Test fun whenEverythingIsLoggedTheAllClearCardShowsTheNextDose() {
        runBlocking {
            seedEvening()
            listOf("vitd" to 9, "mtx" to 20, "hcq" to 21, "folic" to 22).forEach { (plan, hour) ->
                val amount = if (plan == "mtx") 6.0 else 1.0
                repository.logDose(LogDose(plan, slot(hour), clock.millis(), DoseAction.TAKEN, amount, "Test", idempotencyKey = "seed-$plan"))
            }
        }
        show()
        waitForTag("today_all_clear")
        compose.onNodeWithText("Everyone is up to date").assertExists()
        compose.onNodeWithText("All 4 doses today are logged").assertExists()
        compose.onNodeWithTag("today_next_dose").assert(hasAnyDescendant(hasText("Vitamin D3 drops")))
        compose.onNodeWithTag("today_next_dose").assert(hasAnyDescendant(hasText("Tomorrow", substring = true)))
        compose.onAllNodesWithTag("today_section_overdue").assertCountEquals(0)
        compose.onAllNodesWithTag("today_tile_overdue").assertCountEquals(0)
        compose.onNodeWithTag("today_section_coming_up").assertExists()
    }

    @Test fun theHouseholdScopeHidesOtherPeoplesDoses() {
        runBlocking { seedEvening(); repository.selectPerson(me.id) }
        show()
        waitForTag(tag("today_dose", "mtx", 20))
        compose.onNodeWithTag(tag("today_dose", "hcq", 21)).assertExists()
        compose.onAllNodesWithTag(tag("today_dose", "vitd", 9)).assertCountEquals(0)
        compose.onAllNodesWithTag(tag("today_dose", "folic", 22)).assertCountEquals(0)
        compose.onAllNodesWithTag("today_section_overdue").assertCountEquals(0)
        compose.onNodeWithContentDescription("2 due today").assertExists()

        runBlocking { repository.selectPerson(null) }
        waitForTag(tag("today_dose", "vitd", 9))
        compose.onNodeWithTag(tag("today_dose", "folic", 22)).assertExists()
    }

    @Test fun withNoMedicinesTheEmptyStateStays() {
        show()
        waitForTag("today_no_doses")
        compose.onNodeWithText("Capture prescription").assertExists()
    }
}
