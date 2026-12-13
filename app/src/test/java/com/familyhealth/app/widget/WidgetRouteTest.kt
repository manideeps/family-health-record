package com.familyhealth.app.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/** DESIGN-V3 slice 2a/9: the intent-to-destination mapping behind widget and notification taps. */
class WidgetRouteTest {
    private fun dose(planId: String? = "plan-1", scheduledAt: Long? = 1_700_000_000_000L, personId: String? = "p1") =
        WidgetNavigation(WidgetActions.TARGET_DOSE, personId, planId = planId, scheduledAt = scheduledAt)

    @Test fun aValidDoseRequestFocusesThatDose() {
        assertEquals(WidgetRoute.Today(DoseKey("plan-1", 1_700_000_000_000L)), WidgetRoute.from(dose()))
    }

    @Test fun theDoseDoesNotNeedAPerson() {
        assertEquals(WidgetRoute.Today(DoseKey("plan-1", 1_700_000_000_000L)), WidgetRoute.from(dose(personId = null)))
    }

    @Test fun aMissingOrBlankPlanFallsBackToPlainToday() {
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(planId = null)))
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(planId = "")))
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(planId = "   ")))
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(planId = "x".repeat(500))))
    }

    @Test fun aMissingOrMalformedTimeFallsBackToPlainToday() {
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(scheduledAt = null)))
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(scheduledAt = 0L)))
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(dose(scheduledAt = -5L)))
    }

    @Test fun theOtherTargetsKeepTheirMeaning() {
        assertEquals(WidgetRoute.Today(null), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_TODAY, "p1", planId = "plan-1", scheduledAt = 5L)))
        assertEquals(WidgetRoute.Capture("p1", true), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_CAPTURE, "p1", backfill = true)))
        assertEquals(WidgetRoute.Capture(null, false), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_CAPTURE, null)))
        assertEquals(WidgetRoute.Emergency("p2"), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_EMERGENCY, "p2")))
        assertEquals(WidgetRoute.Emergency(null), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_EMERGENCY, null)))
    }

    @Test fun aVaccinesRequestOpensVaccinesForThatPerson() {
        assertEquals(WidgetRoute.Vaccines("p3"), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_VACCINES, "p3")))
        assertEquals(WidgetRoute.Vaccines(null), WidgetRoute.from(WidgetNavigation(WidgetActions.TARGET_VACCINES, null)))
    }

    @Test fun anUnknownTargetIsIgnored() {
        assertEquals(WidgetRoute.Ignore, WidgetRoute.from(WidgetNavigation("somewhere-else", null)))
    }
}
