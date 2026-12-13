package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.logic.SetupSignals
import com.familyhealth.app.domain.logic.SetupStep
import com.familyhealth.app.domain.model.HealthState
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

/** Statuses the test sets directly, so nothing depends on the emulator's permissions. */
internal class FakeSetupEnvironment(
    var hidden: Boolean = false,
    var notifications: Boolean = false,
    var exactAlarms: Boolean = false,
    var battery: Boolean = false,
    var drive: Boolean = false,
    var ai: Boolean = false,
    override val manufacturer: String = "",
) : SetupEnvironment {
    override fun signals(personNames: List<String>) = SetupSignals(personNames, notifications, exactAlarms, battery, drive, ai)
    override fun isHidden() = hidden
    override fun hide() { hidden = true }
}

/** DESIGN-V3 R-3: the first-run setup checklist at the top of Today. */
class TodaySetupChecklistTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private val snackbars = SnackbarHostState()
    private val steps = mutableListOf<SetupStep>()

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        val clock = MutableClock(LocalDateTime.of(2026, 11, 2, 20, 5).atZone(ZoneId.systemDefault()).toInstant())
        repository = RoomHealthRepository(context, database, "setup-ui", "Setup UI", clock = clock)
        repository.initialize() // the three starter people: Me, Family member, Child
    }

    private fun show(environment: SetupEnvironment) {
        compose.setContent {
            FamilyHealthTheme {
                val state by repository.healthState.collectAsState(HealthState())
                val scope = rememberCoroutineScope()
                Box(Modifier.fillMaxSize()) {
                    TodayScreen(state, {}, repository, scope, snackbars, {}, {}, setupEnvironment = environment, onSetupStep = { steps += it })
                }
            }
        }
    }

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    // The filled button wraps its Material button, the plain one is the Material button: accept either.
    private fun hasLabel(text: String) = hasText(text) or hasAnyDescendant(hasText(text))
    private fun hasState(description: String) = SemanticsMatcher("state is $description") { it.config.getOrNull(SemanticsProperties.StateDescription) == description }

    @Test fun aFreshInstallShowsSixOpenStepsAndNothingIsRequestedOnItsOwn() {
        show(FakeSetupEnvironment())
        waitForTag("setup_checklist")
        compose.onNodeWithText("0 of 6 done").assertExists()
        compose.onNodeWithContentDescription("0 of 6 steps done").assertExists()
        listOf("family", "notifications", "exact_alarms", "battery", "drive", "ai").forEach { step ->
            compose.onNodeWithTag("setup_step_$step").assert(hasState("Not done yet"))
            compose.onNodeWithTag("setup_action_$step").assertExists()
        }
        compose.onNodeWithTag("setup_action_family").assert(hasLabel("Add"))
        compose.onNodeWithTag("setup_action_battery").assert(hasLabel("Open"))
        compose.onNodeWithTag("setup_action_drive").assert(hasLabel("Set up"))
        compose.onNodeWithText("Optional, encrypted").assertExists()
        // Showing the card never runs a step.
        assertTrue(steps.isEmpty())
    }

    @Test fun doneStepsShowAsDoneWithoutAButtonAndTheCountFollows() {
        show(FakeSetupEnvironment(notifications = true, drive = true))
        waitForTag("setup_checklist")
        compose.onNodeWithText("2 of 6 done").assertExists()
        compose.onNodeWithContentDescription("2 of 6 steps done").assertExists()
        compose.onNodeWithTag("setup_step_notifications").assert(hasState("Done"))
        compose.onNodeWithTag("setup_step_drive").assert(hasState("Done"))
        compose.onAllNodesWithTag("setup_action_notifications").assertCountEquals(0)
        compose.onAllNodesWithTag("setup_action_drive").assertCountEquals(0)
        compose.onNodeWithTag("setup_action_exact_alarms").assertExists()
    }

    @Test fun renamingAStarterPersonCompletesTheFamilyStepLive() {
        show(FakeSetupEnvironment())
        waitForTag("setup_checklist")
        compose.onNodeWithTag("setup_step_family").assert(hasState("Not done yet"))
        val me = runBlocking { repository.healthState.first().people.first { it.name == "Me" } }
        runBlocking { repository.upsertPerson(me.copy(name = "Meera")) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 of 6 done").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("setup_step_family").assert(hasState("Done"))
        compose.onNodeWithText("Meera").assertExists()
    }

    @Test fun eachButtonReportsItsOwnStep() {
        show(FakeSetupEnvironment())
        waitForTag("setup_checklist")
        listOf("family", "notifications", "exact_alarms", "battery", "drive", "ai").forEach { compose.onNodeWithTag("setup_action_$it").performClick() }
        assertEquals(SetupStep.entries.toList(), steps)
    }

    @Test fun hideSetupRemovesTheCardAndIsRemembered() {
        val environment = FakeSetupEnvironment()
        show(environment)
        waitForTag("setup_hide")
        compose.onNodeWithTag("setup_hide").performClick()
        compose.onAllNodesWithTag("setup_checklist").assertCountEquals(0)
        assertTrue(environment.hidden)
    }

    @Test fun aChecklistHiddenEarlierStaysHidden() {
        show(FakeSetupEnvironment(hidden = true))
        waitForTag("today_section_coming_up")
        runBlocking { repository.healthState.first() } // people are loaded, so only "hidden" can be keeping the card away
        compose.waitForIdle()
        compose.onAllNodesWithTag("setup_checklist").assertCountEquals(0)
    }

    @Test fun theCardClosesItselfOnceTheFourRequiredStepsAreDone() {
        val environment = FakeSetupEnvironment(notifications = true, exactAlarms = true, battery = true)
        show(environment)
        waitForTag("setup_checklist") // family is still open
        val me = runBlocking { repository.healthState.first().people.first { it.name == "Me" } }
        runBlocking { repository.upsertPerson(me.copy(name = "Meera")) }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("setup_checklist").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun statusesAreReadAgainWhenTheAppResumes() {
        val environment = FakeSetupEnvironment()
        show(environment)
        waitForTag("setup_checklist")
        compose.onNodeWithText("0 of 6 done").assertExists()
        // The person grants the permission on a settings page, then comes back.
        environment.notifications = true
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 of 6 done").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("setup_step_notifications").assert(hasState("Done"))
    }

    @Test fun anAutostartHintShowsUnderTheBatteryRowOnXiaomiOnly() {
        show(FakeSetupEnvironment(manufacturer = "Xiaomi"))
        waitForTag("setup_checklist")
        compose.onNodeWithText("Autostart", substring = true).assertExists()
        compose.onNodeWithText("Names vary by phone version", substring = true).assertExists()
        // Text only: still six steps, and the battery row has the same single button.
        compose.onNodeWithText("0 of 6 done").assertExists()
        compose.onNodeWithTag("setup_step_battery").assert(hasState("Not done yet"))
        compose.onAllNodesWithText("Autostart", substring = true).assertCountEquals(1)
    }

    @Test fun noAutostartHintOnSamsung() {
        show(FakeSetupEnvironment(manufacturer = "samsung"))
        waitForTag("setup_checklist")
        compose.onAllNodesWithText("Autostart", substring = true, ignoreCase = true).assertCountEquals(0)
        compose.onAllNodesWithText("Names vary by phone version", substring = true).assertCountEquals(0)
    }
}
