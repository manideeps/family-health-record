package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.platform.MonitoringScheduleLoader
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class MonitoringStandingOrdersTest {
    private val audit = AuditStamp(1, 1, "device")

    @Before fun installCatalog() {
        MonitoringScheduleLoader.installFromClasspath()
    }

    private fun plan(id: String = "plan") = MedicationPlan(
        id = id,
        personId = "person",
        medicineId = "med",
        label = "Methotrexate",
        doseAmount = 15.0,
        doseUnit = "mg",
        scheduleType = ScheduleType.WEEKLY,
        startDate = "2026-01-01",
        audit = audit,
    )

    @Test fun suggestsMonitoringTestsForKnownSalt() {
        val suggestions = MonitoringStandingOrders.suggestionsForPlan(plan(), "methotrexate", emptyList())
        assertEquals(3, suggestions.size)
        assertTrue(suggestions.all { it.status == StandingOrderStatus.SUGGESTED })
        assertEquals(setOf("CBC", "LFT", "Creatinine"), suggestions.map { it.freeText }.toSet())
        assertTrue(suggestions.all { it.everyDays == 90 && it.suggestedEveryDays == 90 })
    }

    @Test fun inactivePlanProducesNoSuggestions() {
        assertTrue(MonitoringStandingOrders.suggestionsForPlan(plan().copy(active = false), "methotrexate", emptyList()).isEmpty())
    }

    @Test fun unknownSaltProducesNoSuggestions() {
        assertTrue(MonitoringStandingOrders.suggestionsForPlan(plan(), "paracetamol", emptyList()).isEmpty())
    }

    @Test fun existingSuggestedOrActiveRowsAreNotDuplicated() {
        val existing = MonitoringStandingOrders.suggestionsForPlan(plan(), "methotrexate", emptyList()).first()
        val again = MonitoringStandingOrders.suggestionsForPlan(plan(), "methotrexate", listOf(existing))
        assertEquals(2, again.size)
        val dismissed = existing.copy(status = StandingOrderStatus.DISMISSED)
        val afterDismiss = MonitoringStandingOrders.suggestionsForPlan(plan(), "methotrexate", listOf(dismissed))
        assertEquals(3, afterDismiss.size)
    }

    @Test fun confirmRequiresSuggestedStatusAndPositiveInterval() {
        val suggested = MonitoringStandingOrders.suggestionsForPlan(plan(), "hydroxychloroquine", emptyList()).single()
        val confirmed = MonitoringStandingOrders.confirm(suggested, 180)
        assertEquals(StandingOrderStatus.ACTIVE, confirmed.status)
        assertEquals(180, confirmed.everyDays)
        assertTrue(runCatching { MonitoringStandingOrders.confirm(confirmed, 180) }.isFailure)
        assertTrue(runCatching { MonitoringStandingOrders.validateEveryDays(0) }.isFailure)
    }

    @Test fun dismissMarksSuggestedOnly() {
        val suggested = MonitoringStandingOrders.suggestionsForPlan(plan(), "hydroxychloroquine", emptyList()).single()
        val dismissed = MonitoringStandingOrders.dismiss(suggested)
        assertEquals(StandingOrderStatus.DISMISSED, dismissed.status)
    }

    @Test fun deactivateForPlanDismissesActiveRowsOnly() {
        val suggested = MonitoringStandingOrders.suggestionsForPlan(plan(), "hydroxychloroquine", emptyList()).single()
        val active = MonitoringStandingOrders.confirm(suggested, 365)
        val otherPlan = MonitoringStandingOrders.confirm(
            MonitoringStandingOrders.suggestionsForPlan(plan("other"), "hydroxychloroquine", emptyList()).single(),
            365,
        )
        val deactivated = MonitoringStandingOrders.deactivateForPlan(listOf(active, otherPlan, suggested), plan().id)
        assertEquals(1, deactivated.size)
        assertEquals(StandingOrderStatus.DISMISSED, deactivated.single().status)
    }
}
