package com.familyhealth.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.InventoryItem
import com.familyhealth.app.domain.model.InventoryUnit
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.ui.FamilyHealthApp
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.MedicinesScreen
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthPalette
import com.familyhealth.app.ui.rememberScopedPerson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

class MedicinesUiTest {
    @get:Rule(order = 1) val compose = createComposeRule()

    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private val stamp = AuditStamp(1L, 1L, "medicine-ui", "Medicine UI")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "medicine-ui", "Medicine UI")
        repository.initialize()
    }


    @Test fun selectedPersonNeverShowsAnotherPersonsCurrentPrnOrStoppedHistory() {
        val otherName = runBlocking {
            val people = repository.healthState.first().people
            val first = people.first(); val other = people[1]
            savePlan("first-current", first.id, "First current", ScheduleType.DAILY)
            savePlan("first-prn", first.id, "First as needed", ScheduleType.AS_NEEDED)
            savePlan("other-current", other.id, "Other current", ScheduleType.DAILY)
            savePlan("other-stopped", other.id, "Other stopped", ScheduleType.DAILY)
            repository.stopMedicationPlan("other-stopped", LocalDate.now().toString())
            // Everyone: the screen offers its own person chips and opens on the last scoped person.
            repository.selectPerson(null)
            repository.rememberScopedPerson(first.id)
            other.name
        }
        showScreen()
        textInList("First current").assertIsDisplayed()
        compose.onNodeWithText("Other current").assertDoesNotExist()
        openTab("As needed")
        textInList("First as needed").assertIsDisplayed()
        compose.onNode(hasText(otherName) and isSelectable()).performClick()
        // The chip changes only this screen's person; the household scope stays on Everyone.
        compose.waitUntil(5_000) { compose.onAllNodesWithText("First as needed").fetchSemanticsNodes().isEmpty() }
        assertNull(runBlocking { repository.healthState.first().selectedPersonId })
        assertEquals(runBlocking { repository.healthState.first().people[1].id }, runBlocking { repository.healthState.first().lastScopedPersonId })
        openTab("Current")
        textInList("Other current").assertIsDisplayed()
        compose.onNodeWithText("First current").assertDoesNotExist()
        openTab("Stopped")
        textInList("Other stopped").assertIsDisplayed()
    }

    @Test fun personChipsAppearOnlyWhenTheHouseholdScopeIsEveryone() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("only", person.id, "Only plan", ScheduleType.DAILY)
            repository.selectPerson(person.id)
        }
        showScreen()
        textInList("Only plan").assertIsDisplayed()
        compose.onNodeWithTag("medicines_person_chips").assertDoesNotExist()
        compose.onNodeWithText("Medicines").assertIsDisplayed()
    }

    @Test fun segmentedTabsCarryTheirCountsAndSwitchTheList() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("cur-a", person.id, "Current A", ScheduleType.DAILY)
            savePlan("cur-b", person.id, "Current B", ScheduleType.DAILY)
            savePlan("prn", person.id, "As needed A", ScheduleType.AS_NEEDED)
            savePlan("old", person.id, "Stopped A", ScheduleType.DAILY)
            repository.stopMedicationPlan("old", LocalDate.now().toString())
            repository.selectPerson(person.id)
        }
        showScreen()
        textInList("Current · 2").assertIsDisplayed()
        compose.onNodeWithText("As needed · 1").assertIsDisplayed()
        compose.onNodeWithText("Stopped · 1").assertIsDisplayed()
        compose.onNode(hasText("Current", substring = true) and isSelectable()).assertIsSelected()
        textInList("Current A").assertIsDisplayed()
        compose.onNodeWithText("As needed A").assertDoesNotExist()

        openTab("As needed")
        textInList("As needed A").assertIsDisplayed()
        compose.onNodeWithText("Current A").assertDoesNotExist()
        compose.onNodeWithText("Stopped A").assertDoesNotExist()

        openTab("Stopped")
        textInList("Stopped A").assertIsDisplayed()
        compose.onNodeWithText("As needed A").assertDoesNotExist()
    }

    @Test fun theScheduleIsStackedOneFactPerLineWithTheRightPlural() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan(
                "folic", person.id, "Folic acid 5 mg", ScheduleType.DAILY, salt = "Folic acid", dose = 5.0,
                days = listOf(2, 3, 4, 5, 6, 7), times = listOf("08:00"),
            )
            repository.selectPerson(person.id)
        }
        showScreen()
        val eight = Formatters.time(LocalTime.of(8, 0), android.text.format.DateFormat.is24HourFormat(context))
        textInList("Folic acid 5 mg").assertIsDisplayed()
        compose.onNodeWithText("5\u00A0tablets").assertIsDisplayed()
        compose.onNodeWithText("Daily except Mondays").assertIsDisplayed()
        compose.onNodeWithText(eight).assertIsDisplayed()
        compose.onNodeWithText("NEXT DOSE").assertIsDisplayed()
        compose.onNodeWithText("STOCK").assertIsDisplayed()
    }

    @Test fun aWeeklyMethotrexatePlanCarriesTheHighAlertBadgeWithItsWeekday() {
        val planId = "mtx"
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan(planId, person.id, "Methotrexate 15 mg", ScheduleType.WEEKLY, salt = "Methotrexate", days = listOf(1), times = listOf("20:00"))
            repository.selectPerson(person.id)
        }
        showScreen()
        tagInList("medicines_high_alert_$planId").assertIsDisplayed()
        compose.onNodeWithContentDescription("High-alert medicine: Once a week · Mondays only").assertExists()
        // The badge already says it, so the card does not repeat the cadence in a second line.
        compose.onNodeWithText("Weekly on Mondays").assertDoesNotExist()
        // Weekly plans draw one cell per week (R-11).
        tagInList("medicines_adherence_grid_$planId").assertIsDisplayed()
        compose.onNodeWithText("LAST 12 WEEKS").assertIsDisplayed()
        tagInList("medicines_adherence_summary_$planId").assertTextContains("taken", substring = true)
        // The suggested monitoring is the info row, and it opens the monitoring dialog.
        tagInList("medicines_monitoring_review_$planId").performClick()
        compose.onNodeWithTag("medicines_monitoring_confirm_$planId").assertIsDisplayed()
    }

    @Test fun aDailyPlanDrawsFourWeekRowsAndCountsWhatWasTaken() {
        val slot = LocalDate.now().minusDays(1).atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("daily-grid", person.id, "Daily grid", ScheduleType.DAILY)
            repository.logDose(com.familyhealth.app.domain.repository.LogDose("daily-grid", slot, slot + 60_000, DoseAction.TAKEN, loggedByUser = "Test", idempotencyKey = "grid-1"))
            repository.selectPerson(person.id)
        }
        showScreen()
        tagInList("medicines_adherence_grid_daily-grid").assertIsDisplayed()
        compose.onNodeWithText("LAST 4 WEEKS").assertIsDisplayed()
        tagInList("medicines_adherence_summary_daily-grid").assertTextContains("1 of", substring = true)
    }

    @Test fun lowStockIsAWarningEmptyIsCriticalAndOnlyTheRefillIsFilled() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("low", person.id, "Low stock", ScheduleType.DAILY)
            savePlan("empty", person.id, "Empty stock", ScheduleType.DAILY)
            savePlan("plenty", person.id, "Plenty stock", ScheduleType.DAILY)
            saveStock("low", person.id, 4.0)
            saveStock("empty", person.id, 0.0)
            saveStock("plenty", person.id, 40.0)
            repository.selectPerson(person.id)
        }
        showScreen()

        // R-4: low is a warning, none left is critical, anything else is plain text on the card.
        tagInList("medicines_stock_state_low").assertIsDisplayed()
        compose.onNodeWithContentDescription("Warning: 4 days left").assertExists()
        tagInList("medicines_stock_state_empty").assertIsDisplayed()
        compose.onNodeWithContentDescription("Alert: None left").assertExists()
        tagInList("medicines_stock_state_plenty").assertTextEquals("40\u00A0tablets · 6\u00A0weeks")

        // R-5: exactly one filled button, and it is the refill when stock is low or empty.
        assertFilled("medicines_stock_low", true)
        assertFilled("medicines_log_low", false)
        assertFilled("medicines_stock_empty", true)
        assertFilled("medicines_log_empty", false)
        assertFilled("medicines_stock_plenty", false)
        assertFilled("medicines_log_plenty", false)
    }

    @Test fun prnConfirmationStopAndChangeRetainHistoryAndLogOnlyOnce() {
        val personId = runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("prn", person.id, "PRN recorded", ScheduleType.AS_NEEDED)
            savePlan("daily", person.id, "Daily recorded", ScheduleType.DAILY)
            repository.selectPerson(person.id)
            person.id
        }
        showScreen()

        openTab("As needed")
        tagInList("medicines_prn_log_prn").performClick()
        compose.onNodeWithTag("medicines_prn_amount").performTextReplacement("0")
        compose.onNodeWithTag("medicines_prn_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("medicines_prn_amount").performTextReplacement("1.5")
        compose.onNodeWithTag("medicines_prn_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().recentDoseEvents.any { it.planId == "prn" && it.scheduledAt == null } } }

        tagInList("medicines_more_prn").performClick()
        compose.onNodeWithTag("medicines_change_prn").performClick()
        compose.onNodeWithTag("medicines_change_dose").performTextReplacement("2")
        compose.onNodeWithTag("medicines_change_date").performTextReplacement(LocalDate.now().toString())
        compose.onNodeWithTag("medicines_change_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().allPlans.count { it.label == "PRN recorded" } == 2 } }

        openTab("Current")
        tagInList("medicines_more_daily").performClick()
        compose.onNodeWithTag("medicines_stop_daily").performClick()
        compose.onNodeWithTag("medicines_stop_date").performTextReplacement("2999-01-01")
        compose.onNodeWithTag("medicines_stop_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("medicines_stop_date").performTextReplacement(LocalDate.now().toString())
        compose.onNodeWithTag("medicines_stop_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().allPlans.first { it.id == "daily" }.active.not() } }

        // A stopped plan remains visible as history and its manual PRN event stays owned by this person.
        openTab("Stopped")
        textInList("Daily recorded").assertIsDisplayed()
        assertEquals(personId, runBlocking { repository.healthState.first().recentDoseEvents.single { it.planId == "prn" }.personId })
    }

    @Test fun anotherMedicinesLogCannotHideThisPlansScheduledDose() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("logged-other", person.id, "Other medicine", ScheduleType.DAILY)
            savePlan("unlogged", person.id, "Unlogged medicine", ScheduleType.DAILY)
            val at = System.currentTimeMillis()
            val zone = java.time.ZoneId.systemDefault()
            // Other-medicine records on adjacent days must never resolve this medicine's slot.
            for (offset in -1L..1L) {
                val slot = java.time.LocalDate.now().plusDays(offset).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
                repository.logDose(com.familyhealth.app.domain.repository.LogDose("logged-other", slot, at,
                    DoseAction.TAKEN, loggedByUser = "Test", idempotencyKey = "other-slot-$offset"))
            }
            repository.selectPerson(person.id)
        }
        showScreen()
        tagInList("medicines_log_unlogged").performClick()
        compose.onNodeWithTag("medicines_scheduled_confirm").assertIsDisplayed()
    }

    // ---------- R-2: the off-day guard. The plan runs on tomorrow's weekday, so today is always its off day. ----------

    private val offDayWeekday = LocalDate.now().plusDays(1).dayOfWeek
    private val lastWeeksSlot = LocalDate.now().minusDays(6).atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun saveWeeklyMethotrexate(id: String = "mtx") = runBlocking {
        val person = repository.healthState.first().people.first()
        savePlan(id, person.id, "Methotrexate 15 mg", ScheduleType.WEEKLY, salt = "Methotrexate", days = listOf(offDayWeekday.value))
        repository.selectPerson(person.id)
    }

    private fun mtxEvents(id: String = "mtx") = runBlocking { repository.healthState.first().recentDoseEvents.filter { it.planId == id } }

    private fun waitForNoNode(tag: String) = compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    @Test fun loggingAHighAlertPlanOnAnOffDayOpensTheGuardAndDontLogWritesNothing() {
        saveWeeklyMethotrexate()
        showScreen()
        tagInList("medicines_log_mtx").performClick()

        val weekday = Formatters.weekdays(listOf(offDayWeekday.value))
        compose.onNodeWithText("Methotrexate is $weekday only").assertIsDisplayed()
        compose.onNodeWithTag("medicines_offday_dont_log").assertIsDisplayed()
        compose.onNodeWithText("Don't log").assertIsDisplayed()
        compose.onNodeWithTag("medicines_scheduled_confirm").assertDoesNotExist()
        assertEquals(0, mtxEvents().size)

        compose.onNodeWithTag("medicines_offday_dont_log").performClick()
        waitForNoNode("medicines_offday_dont_log")
        assertEquals(0, mtxEvents().size)
    }

    @Test fun takenLateLogsOneDoseAgainstThePreviousSlotAndCannotBeRepeated() {
        saveWeeklyMethotrexate()
        showScreen()
        tagInList("medicines_log_mtx").performClick()
        val slotDay = offDayWeekday.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
        compose.onNodeWithText("It was $slotDay's dose, taken late").assertIsDisplayed()

        val before = System.currentTimeMillis()
        compose.onNodeWithTag("medicines_offday_late").performClick()
        compose.waitUntil(5_000) { mtxEvents().isNotEmpty() }
        val event = mtxEvents().single()
        assertEquals(lastWeeksSlot, event.scheduledAt)
        assertEquals(DoseAction.TAKEN, event.action)
        assertTrue("taken at the time of logging", event.loggedAt in before..System.currentTimeMillis())
        waitForNoNode("medicines_offday_dont_log")

        // The slot now has an event, so the sheet offers a message instead of a second late dose.
        tagInList("medicines_log_mtx").performClick()
        compose.onNodeWithTag("medicines_offday_late_unavailable").assertIsDisplayed()
        compose.onNodeWithTag("medicines_offday_late").assertDoesNotExist()
        assertEquals(1, mtxEvents().size)
    }

    @Test fun anExtraDoseIsLoggedAsAnUnscheduledDoseWithItsDoctorWarning() {
        saveWeeklyMethotrexate()
        showScreen()
        tagInList("medicines_log_mtx").performClick()
        compose.onNodeWithTag("medicines_offday_extra_warning").assertIsDisplayed()
        compose.onNodeWithText("If an extra dose was taken, call the doctor before the next one.").assertIsDisplayed()
        compose.onNodeWithText("Record an extra dose today").assertIsDisplayed()
        assertEquals(0, mtxEvents().size)

        compose.onNodeWithTag("medicines_offday_extra").performClick()
        compose.waitUntil(5_000) { mtxEvents().isNotEmpty() }
        val event = mtxEvents().single()
        assertNull(event.scheduledAt)
        assertEquals(DoseAction.TAKEN, event.action)
        assertEquals(1.0, event.amount!!, 0.0)
        assertTrue("the extra dose is marked in its note", !event.note.isNullOrBlank())
        waitForNoNode("medicines_offday_extra")
        assertEquals(1, mtxEvents().size)
    }

    @Test fun onTheScheduledDayLogDoseOpensTheOrdinaryDialogWithoutTheGuard() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("mtx-today", person.id, "Methotrexate 15 mg", ScheduleType.WEEKLY, salt = "Methotrexate", days = listOf(LocalDate.now().dayOfWeek.value))
            repository.selectPerson(person.id)
        }
        showScreen()
        tagInList("medicines_log_mtx-today").performClick()
        compose.onNodeWithTag("medicines_scheduled_confirm").assertIsDisplayed()
        compose.onNodeWithTag("medicines_offday_dont_log").assertDoesNotExist()
        assertEquals(0, mtxEvents("mtx-today").size)
    }

    @Test fun aWeeklyPlanThatIsNotHighAlertLogsAsBeforeOnItsOffDay() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("folic-weekly", person.id, "Folic acid weekly", ScheduleType.WEEKLY, salt = "Folic acid", days = listOf(offDayWeekday.value))
            repository.selectPerson(person.id)
        }
        showScreen()
        tagInList("medicines_log_folic-weekly").performClick()
        compose.onNodeWithTag("medicines_actual_confirm").assertIsDisplayed()
        compose.onNodeWithTag("medicines_offday_dont_log").assertDoesNotExist()
    }

    // ---------- DESIGN-V3 slice 4: the editors are FormSheets and survive recreation ----------

    /** Shows the screen under a [StateRestorationTester], so `emulateSavedInstanceStateRestore` recreates it as a rotation would. */
    private fun showRestorableScreen(): StateRestorationTester {
        val loaded = runBlocking { repository.healthState.first() }
        return StateRestorationTester(compose).also { tester ->
            tester.setContent {
                val state by repository.healthState.collectAsState(loaded)
                val scope = rememberCoroutineScope()
                val scoped = rememberScopedPerson(state, null, repository, scope)
                FamilyHealthTheme {
                    MedicinesScreen(state, repository, scope, androidx.compose.material3.SnackbarHostState(), scoped.id, scoped.select, onStockChange = {})
                }
            }
        }
    }

    private fun recreate(tester: StateRestorationTester, tag: String) {
        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun logActualDoseSheetKeepsItsTypedAmountAcrossRecreationAndSavesOnce() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("prn", person.id, "PRN rotated", ScheduleType.AS_NEEDED)
            repository.selectPerson(person.id)
        }
        val tester = showRestorableScreen()
        openTab("As needed")
        tagInList("medicines_prn_log_prn").performClick()
        compose.onNodeWithTag("medicines_prn_amount").performTextReplacement("2.5")
        compose.onNodeWithTag("medicines_prn_note").performTextReplacement("after lunch")

        recreate(tester, "medicines_prn_amount")
        compose.onNodeWithTag("medicines_prn_amount").assertTextContains("2.5", substring = true)
        compose.onNodeWithTag("medicines_prn_note").assertTextContains("after lunch", substring = true)

        compose.onNodeWithTag("medicines_prn_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().recentDoseEvents.any { it.planId == "prn" } } }
        waitForNoNode("medicines_prn_amount")
        val event = runBlocking { repository.healthState.first().recentDoseEvents.single { it.planId == "prn" } }
        assertEquals(2.5, event.amount!!, 0.0)
    }

    @Test fun changePlanSheetKeepsItsEditedFieldsAcrossRecreationAndSaves() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("daily", person.id, "Daily rotated", ScheduleType.DAILY)
            repository.selectPerson(person.id)
        }
        val tester = showRestorableScreen()
        tagInList("medicines_more_daily").performClick()
        compose.onNodeWithTag("medicines_change_daily").performClick()
        compose.onNodeWithTag("medicines_change_dose").performTextReplacement("3")
        compose.onNodeWithTag("medicines_change_times").performTextReplacement("09:30")
        compose.onNodeWithTag("medicines_change_date").performTextReplacement(LocalDate.now().toString())

        recreate(tester, "medicines_change_dose")
        compose.onNodeWithTag("medicines_change_dose").assertTextContains("3", substring = true)
        compose.onNodeWithTag("medicines_change_times").assertTextContains("09:30", substring = true)

        compose.onNodeWithTag("medicines_change_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().allPlans.count { it.label == "Daily rotated" } == 2 } }
        val replacement = runBlocking { repository.healthState.first().allPlans.single { it.label == "Daily rotated" && it.doseAmount == 3.0 } }
        assertEquals(3.0, replacement.doseAmount, 0.0)
        assertEquals(listOf("09:30"), replacement.times)
    }

    @Test fun changePlanOnAWeeklyPlanPicksDaysByChipAndSavesExactlyThoseDays() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("weekly", person.id, "Weekly sample 15 mg", ScheduleType.WEEKLY, salt = "Methotrexate", days = listOf(1), times = listOf("20:00"))
            repository.selectPerson(person.id)
        }
        val tester = showRestorableScreen()
        tagInList("medicines_more_weekly").performClick()
        compose.onNodeWithTag("medicines_change_weekly").performClick()
        compose.onNodeWithTag("medicines_change_date").performTextReplacement(LocalDate.now().toString())

        // The current plan's day is preselected; the others are not.
        compose.onNodeWithTag("medicines_change_weekday_MON").performScrollTo().assertIsOn()
        compose.onNodeWithTag("medicines_change_weekday_TUE").assertIsOff()
        // With no day chosen the replacement cannot be saved.
        compose.onNodeWithTag("medicines_change_weekday_MON").performClick()
        compose.onNodeWithTag("medicines_change_weekday_MON").assertIsOff()
        compose.onNodeWithTag("medicines_change_confirm").assertIsNotEnabled()

        compose.onNodeWithTag("medicines_change_weekday_THU").performScrollTo().performClick()
        compose.onNodeWithTag("medicines_change_weekday_SAT").performClick()
        recreate(tester, "medicines_change_weekday_THU")
        compose.onNodeWithTag("medicines_change_weekday_THU").assertIsOn()
        compose.onNodeWithTag("medicines_change_weekday_SAT").assertIsOn()
        compose.onNodeWithTag("medicines_change_weekday_MON").assertIsOff()
        compose.onNodeWithTag("medicines_change_weekday_MON").performClick()
        compose.onNodeWithTag("medicines_change_weekday_MON").assertIsOn()

        compose.onNodeWithTag("medicines_change_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().allPlans.count { it.label == "Weekly sample 15 mg" } == 2 } }
        val replacement = runBlocking { repository.healthState.first().allPlans.single { it.label == "Weekly sample 15 mg" && it.id != "weekly" } }
        assertEquals(listOf(1, 4, 6), replacement.daysOfWeek)
    }

    @Test fun stopSheetStaysOpenWithItsDateAfterRecreationAndStillRefusesAFutureDate() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("daily", person.id, "Daily stop", ScheduleType.DAILY)
            repository.selectPerson(person.id)
        }
        val tester = showRestorableScreen()
        tagInList("medicines_more_daily").performClick()
        compose.onNodeWithTag("medicines_stop_daily").performClick()
        compose.onNodeWithTag("medicines_stop_date").performTextReplacement("2999-01-01")

        recreate(tester, "medicines_stop_date")
        compose.onNodeWithTag("medicines_stop_date").assertTextContains("2999-01-01", substring = true)
        compose.onNodeWithTag("medicines_stop_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("medicines_stop_date").performTextReplacement(LocalDate.now().toString())
        compose.onNodeWithTag("medicines_stop_confirm").performClick()
        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().allPlans.first { it.id == "daily" }.active.not() } }
    }

    @Test fun theOffDayGuardSheetStaysOpenAfterRecreation() {
        saveWeeklyMethotrexate()
        val tester = showRestorableScreen()
        tagInList("medicines_log_mtx").performClick()
        compose.onNodeWithTag("medicines_offday_dont_log").assertIsDisplayed()

        recreate(tester, "medicines_offday_dont_log")
        compose.onNodeWithTag("medicines_offday_late").assertIsDisplayed()
        assertEquals(0, mtxEvents().size)
    }

    // ---------- Slice 4: Add medicine and Adjust stock are FormSheets whose open state and fields survive recreation ----------
    // These two are opened by FamilyHealthApp (their open state and target live there), so they run through the whole app.

    private fun showRestorableApp(): StateRestorationTester = StateRestorationTester(compose).also { tester ->
        tester.setContent {
            FamilyHealthApp(repository = repository, onCapture = {}, onPickFile = {}, onOpenDocument = {}, onRequestExtraction = {})
        }
    }

    /** The household and the Medicines list load asynchronously after a (re)start; the tab control appears once a person is resolved. */
    private fun openMedicinesTab() {
        compose.onNodeWithTag("nav_medicines").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicines_tabs").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun appTagInList(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("medicines_screen").performScrollToNode(hasTestTag(tag)) }.isSuccess }
        return compose.onNodeWithTag(tag)
    }

    @Test fun addMedicineSheetKeepsItsTypedFieldsAcrossRecreationAndSavesOnce() {
        runBlocking { repository.selectPerson(repository.healthState.first().people.first().id) }
        val tester = showRestorableApp()
        openMedicinesTab()
        compose.onNodeWithText("Add medicine").performClick()
        compose.onNodeWithTag("manual_plan_label").performTextReplacement("Rotated medicine 5 mg")
        compose.onNodeWithTag("manual_plan_amount").performTextReplacement("2")
        compose.onNodeWithTag("manual_plan_unit").performTextReplacement("capsule")

        recreate(tester, "manual_plan_label")
        compose.onNodeWithTag("manual_plan_label").assertTextContains("Rotated medicine 5 mg", substring = true)
        compose.onNodeWithTag("manual_plan_amount").assertTextContains("2", substring = true)
        compose.onNodeWithTag("manual_plan_unit").assertTextContains("capsule", substring = true)
        assertEquals(0, runBlocking { repository.healthState.first().allPlans.count { it.label == "Rotated medicine 5 mg" } })

        compose.onNodeWithTag("manual_plan_save").performClick()
        compose.waitUntil(10_000) { runBlocking { repository.healthState.first().allPlans.any { it.label == "Rotated medicine 5 mg" } } }
        waitForNoNode("manual_plan_label")
        val plans = runBlocking { repository.healthState.first().allPlans.filter { it.label == "Rotated medicine 5 mg" } }
        assertEquals(1, plans.size)
        assertEquals(2.0, plans.single().doseAmount, 0.0)
        assertEquals("capsule", plans.single().doseUnit)
    }

    @Test fun aWeeklyPlanNeedsAChosenDayAndSavesExactlyThatDay() {
        runBlocking { repository.selectPerson(repository.healthState.first().people.first().id) }
        showRestorableApp()
        openMedicinesTab()
        compose.onNodeWithText("Add medicine").performClick()
        compose.onNodeWithTag("manual_plan_label").performTextReplacement("Weekly sample 15 mg")
        compose.onNodeWithText("Weekly").performScrollTo().performClick()
        // No day is preselected, so saving names the problem instead of quietly picking Monday.
        compose.onNodeWithTag("manual_plan_save").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("manual_plan_error").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, runBlocking { repository.healthState.first().allPlans.count { it.label == "Weekly sample 15 mg" } })

        compose.onNodeWithTag("manual_plan_weekday_TUE").performScrollTo().performClick()
        compose.onNodeWithTag("manual_plan_save").performClick()
        compose.waitUntil(10_000) { runBlocking { repository.healthState.first().allPlans.any { it.label == "Weekly sample 15 mg" } } }
        val plan = runBlocking { repository.healthState.first().allPlans.single { it.label == "Weekly sample 15 mg" } }
        assertEquals(ScheduleType.WEEKLY, plan.scheduleType)
        assertEquals(listOf(2), plan.daysOfWeek)
    }

    @Test fun addMedicineSheetStaysClosedOnceCancelled() {
        runBlocking { repository.selectPerson(repository.healthState.first().people.first().id) }
        val tester = showRestorableApp()
        openMedicinesTab()
        compose.onNodeWithText("Add medicine").performClick()
        compose.onNodeWithTag("manual_plan_cancel").performClick()
        waitForNoNode("manual_plan_label")
        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicines_tabs").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("manual_plan_label").assertCountEquals(0)
    }

    @Test fun adjustStockSheetKeepsItsTypedChangeAcrossRecreationAndSavesOnce() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("stk", person.id, "Stock rotated", ScheduleType.DAILY)
            saveStock("stk", person.id, 10.0)
            repository.selectPerson(person.id)
        }
        val tester = showRestorableApp()
        openMedicinesTab()
        appTagInList("medicines_stock_stk").performClick()
        compose.onNodeWithTag("stock_adjust_change").performTextReplacement("-3")
        compose.onNodeWithTag("stock_adjust_expiry").performTextReplacement("2031-01-31")

        recreate(tester, "stock_adjust_change")
        compose.onNodeWithTag("stock_adjust_change").assertTextContains("-3", substring = true)
        compose.onNodeWithTag("stock_adjust_expiry").assertTextContains("2031-01-31", substring = true)
        assertEquals(10.0, stockOnHand("stk"), 0.0)

        compose.onNodeWithTag("stock_adjust_save").performClick()
        compose.waitUntil(10_000) { stockOnHand("stk") == 7.0 }
        waitForNoNode("stock_adjust_change")
        // Saved exactly once: a second write would leave 4.
        assertEquals(7.0, stockOnHand("stk"), 0.0)
    }

    @Test fun adjustStockWithNoChangeShowsAnErrorAndWritesNothing() {
        runBlocking {
            val person = repository.healthState.first().people.first()
            savePlan("stk2", person.id, "Stock empty change", ScheduleType.DAILY)
            saveStock("stk2", person.id, 10.0)
            repository.selectPerson(person.id)
        }
        showRestorableApp()
        openMedicinesTab()
        appTagInList("medicines_stock_stk2").performClick()
        compose.onNodeWithTag("stock_adjust_save").performClick()
        compose.onNodeWithTag("stock_adjust_error").assertIsDisplayed()
        assertEquals(10.0, stockOnHand("stk2"), 0.0)
    }

    private fun stockOnHand(planId: String): Double = runBlocking { repository.healthState.first().inventory.first { it.planId == planId }.quantityOnHand }

    private suspend fun savePlan(
        id: String,
        personId: String,
        label: String,
        schedule: ScheduleType,
        salt: String = label,
        dose: Double = 1.0,
        days: List<Int> = emptyList(),
        times: List<String> = if (schedule == ScheduleType.AS_NEEDED) emptyList() else listOf("08:00"),
    ) {
        val medicineId = "medicine-$id"
        repository.upsertMedicine(Medicine(medicineId, salt = salt, strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = stamp))
        repository.upsertMedicationPlan(MedicationPlan(
            id = id, personId = personId, medicineId = medicineId, label = label, doseAmount = dose,
            doseUnit = "tablet", scheduleType = schedule, times = times, daysOfWeek = days,
            startDate = LocalDate.now().minusDays(15).toString(), audit = stamp,
        ))
    }

    private suspend fun saveStock(planId: String, personId: String, quantity: Double) {
        repository.upsertInventoryItem(InventoryItem(
            "stock-$planId", personId, "medicine-$planId", planId = planId, unit = InventoryUnit.TABLET,
            quantityOnHand = quantity, packSize = 30.0, lowStockDays = 7, audit = stamp,
        ))
    }

    /** True when the left edge of the button (inside its rounded corners) is painted in the primary fill. */
    private fun assertFilled(tag: String, expected: Boolean) {
        val image = captureWithRetry(tag)
        val pixel = image.toPixelMap()[6, image.height / 2]
        val acc = Color(HealthPalette.ACC)
        val filled = abs(pixel.red - acc.red) < 0.03f && abs(pixel.green - acc.green) < 0.03f && abs(pixel.blue - acc.blue) < 0.03f
        assertEquals("$tag filled", expected, filled)
    }

    /** The emulator's window capture (PixelCopy / forced redraw) occasionally times out under load; the pixels never differ. */
    private fun captureWithRetry(tag: String, attempts: Int = 3): androidx.compose.ui.graphics.ImageBitmap {
        repeat(attempts - 1) {
            try { return tagInList(tag).captureToImage() } catch (e: AssertionError) { compose.waitForIdle() } catch (e: androidx.compose.ui.test.ComposeTimeoutException) { compose.waitForIdle() }
        }
        return tagInList(tag).captureToImage()
    }

    private fun openTab(label: String) {
        compose.onNode(hasText(label, substring = true) and isSelectable()).performClick()
    }

    /**
     * The screen is a lazy list fed by Room's asynchronous flow: retry scrolling the list to the target
     * until the data has arrived, so off-screen items get composed.
     */
    private fun scrollListTo(matcher: SemanticsMatcher) = compose.waitUntil(5_000) {
        runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(matcher) }.isSuccess
    }

    private fun tagInList(tag: String): SemanticsNodeInteraction {
        scrollListTo(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }

    private fun textInList(text: String): SemanticsNodeInteraction {
        scrollListTo(hasText(text))
        return compose.onNodeWithText(text)
    }

    /**
     * Starts from the already-loaded state rather than an empty placeholder, so the first frame shows the
     * data the test inserted; Room's later emissions still update the screen.
     */
    private fun showScreen() {
        val loaded = runBlocking { repository.healthState.first() }
        compose.setContent {
            val state by repository.healthState.collectAsState(loaded)
            val scope = rememberCoroutineScope()
            val scoped = rememberScopedPerson(state, null, repository, scope)
            FamilyHealthTheme {
                MedicinesScreen(state, repository, scope, androidx.compose.material3.SnackbarHostState(), scoped.id, scoped.select, onStockChange = {})
            }
        }
    }
}
