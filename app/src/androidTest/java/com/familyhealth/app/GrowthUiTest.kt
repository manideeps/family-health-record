package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.GrowthScreen
import com.familyhealth.app.ui.rememberScopedPerson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** DESIGN-V3 slice 6: the growth chart speaks its latest point and percentile, the picker wraps, and the add sheet saves once. */
class GrowthUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var child: Person

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "growth-ui", "Growth UI")
        repository.initialize()
        val starter = repository.healthState.first().people.first { it.name == "Child" }
        val birth = LocalDate.now().minusMonths(27)
        repository.upsertPerson(starter.copy(dateOfBirth = birth.toString(), sex = Sex.FEMALE))
        child = repository.healthState.first().people.first { it.id == starter.id }
        // Girls' WHO median at 26 months is about 11.9 kg, so 12.6 kg sits between the 50th and 85th curves.
        listOf(12L to 9.0, 24L to 11.8, 26L to 12.6).forEachIndexed { index, (months, kg) ->
            repository.upsertVital(
                Vital(
                    id = "weight-$index", personId = child.id,
                    at = birth.plusMonths(months).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    type = VitalType.WEIGHT, value1 = kg, unit = "kg", audit = AuditStamp(0, 0, "test"),
                ),
            )
        }
    }

    /** Holds the vital save open until [release] and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val calls = mutableListOf<Vital>()
        val release = CompletableDeferred<Unit>()

        override suspend fun upsertVital(vital: Vital) {
            calls += vital
            release.await()
            delegate.upsertVital(vital)
        }
    }

    private fun showScreen(repo: HealthRepository = repository) {
        compose.setContent {
            val state by repo.healthState.collectAsState(HealthState())
            val scope = rememberCoroutineScope()
            val scoped = rememberScopedPerson(state, child.id, repo, scope)
            FamilyHealthTheme { GrowthScreen(state, scoped, {}, repo) }
        }
        // The WHO table loads off the main thread; the chart appears once it is parsed.
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("growth_chart").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun chartDescriptionNamesTheLatestPointAndItsPercentileBand() {
        showScreen()

        compose.onNodeWithTag("growth_chart").assertContentDescriptionContains("Weight for age: 12.6 kg at", substring = true)
        compose.onNodeWithTag("growth_chart").assertContentDescriptionContains("50th–85th percentile", substring = true)
        compose.onNodeWithTag("growth_latest").assertIsDisplayed()
        // The person chip carries the name; chips wrap rather than scroll.
        compose.onNodeWithText(child.name).assertIsDisplayed()
    }

    @Test fun switchingTheChartKindChangesTheChartAndItsDescription() {
        showScreen()

        compose.onNodeWithTag("growth_kind_head_age").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasTestTag("growth_chart") and hasContentDescription("Head circumference for age", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        // No head measurements were seeded, so the description says so instead of inventing a percentile.
        compose.onNodeWithTag("growth_chart").assertContentDescriptionContains("no measurements yet", substring = true)

        compose.onNodeWithTag("growth_kind_weight_age").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasTestTag("growth_chart") and hasContentDescription("Weight for age: 12.6 kg", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun addMeasurementSheetValidatesThenSavesOnce() {
        val gated = GatedRepository(repository)
        showScreen(gated)

        compose.onNodeWithTag("growth_add").performScrollTo().performClick()
        // Nothing to save until a value is typed; the reason is shown next to the button.
        compose.onNodeWithTag("growth_add_save").assertIsNotEnabled()
        compose.onNodeWithTag("growth_add_value").performTextInput("abc")
        compose.onNodeWithTag("growth_add_save").assertIsEnabled().performClick()
        compose.onNodeWithText("Enter a numeric measurement.").assertIsDisplayed()
        assertEquals(0, gated.calls.size)

        compose.onNodeWithTag("growth_add_value").performTextReplacement("12.9")
        compose.onNodeWithTag("growth_add_save").performClick()
        compose.waitUntil(10_000) { gated.calls.size == 1 }
        // While the save is running the button is off, so a second tap cannot save again.
        compose.onNodeWithTag("growth_add_save").assertIsNotEnabled().performClick()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("growth_add_value").fetchSemanticsNodes().isEmpty() }

        assertEquals(1, gated.calls.size)
        assertEquals(12.9, gated.calls.single().value1, 0.0)
        assertEquals(VitalType.WEIGHT, gated.calls.single().type)
        val stored = runBlocking { repository.healthState.first().recentVitals.filter { it.personId == child.id && it.value1 == 12.9 } }
        assertEquals(1, stored.size)
    }
}
