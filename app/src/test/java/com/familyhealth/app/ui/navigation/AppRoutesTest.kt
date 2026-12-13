package com.familyhealth.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Route-table guardrail (DESIGN-V3 slice 2a): every screen has exactly one route type, and ids survive. */
class AppRoutesTest {
    private val samples: List<DetailScreen> = listOf(
        DetailScreen.Documents,
        DetailScreen.ReviewQueue,
        DetailScreen.ReviewDocument("doc-1"),
        DetailScreen.Backfill(),
        DetailScreen.NextVisit(),
        DetailScreen.VisitSummary("visit-1"),
        DetailScreen.Labs(),
        DetailScreen.Growth(),
        DetailScreen.Vitals(),
        DetailScreen.Vaccines(),
        DetailScreen.Fever(),
        DetailScreen.HealthProfile(),
        DetailScreen.Diary(),
        DetailScreen.Bills,
        DetailScreen.Emergency(),
        DetailScreen.Summary(),
        DetailScreen.PersonHub("p1"),
        DetailScreen.Settings,
        DetailScreen.Directories,
        DetailScreen.LabAliases,
        DetailScreen.Events,
    )

    @Test fun samplesCoverEveryDetailScreenSubtype() {
        val declared = DetailScreen::class.java.permittedSubclasses.map { it.name }.toSet()
        assertTrue("Reflection should list the sealed subtypes", declared.size > 10)
        assertEquals(declared, samples.map { it::class.java.name }.toSet())
    }

    @Test fun everyDetailScreenMapsToItsOwnRouteType() {
        val routeTypes = samples.map { it.toRoute()::class }
        assertEquals(samples.size, routeTypes.toSet().size)
    }

    @Test fun summaryAndVisitSummaryStayDistinctRoutes() {
        assertTrue(DetailScreen.Summary().toRoute()::class != DetailScreen.VisitSummary("visit-1").toRoute()::class)
    }

    @Test fun dataCarryingRoutesKeepTheirIds() {
        assertEquals(ReviewDocumentRoute("doc-1"), DetailScreen.ReviewDocument("doc-1").toRoute())
        assertEquals(VisitSummaryRoute("visit-1"), DetailScreen.VisitSummary("visit-1").toRoute())
        assertEquals(ReviewDocumentRoute("a"), DetailScreen.ReviewDocument("a").toRoute())
        assertTrue(DetailScreen.ReviewDocument("a").toRoute() != DetailScreen.ReviewDocument("b").toRoute())
    }

    @Test fun personOnlyRoutesCarryTheirPersonAndFillInTheResolvedOneOnlyWhenUnset() {
        assertEquals(LabsRoute("p1"), DetailScreen.Labs("p1").toRoute(defaultPersonId = "p2"))
        assertEquals(LabsRoute("p2"), DetailScreen.Labs().toRoute(defaultPersonId = "p2"))
        assertEquals(EmergencyRoute(null), DetailScreen.Emergency().toRoute())
        assertEquals(SummaryRoute("p3"), DetailScreen.Summary().toRoute(defaultPersonId = "p3"))
        assertEquals(NextVisitRoute("p4"), DetailScreen.NextVisit("p4").toRoute())
        // The person hub always names its person; the resolved default never replaces it.
        assertEquals(PersonHubRoute("p5"), DetailScreen.PersonHub("p5").toRoute(defaultPersonId = "p2"))
        // Screens that are not person-only ignore the default.
        assertEquals(BillsRoute, DetailScreen.Bills.toRoute(defaultPersonId = "p2"))
        assertEquals(VisitSummaryRoute("visit-1"), DetailScreen.VisitSummary("visit-1").toRoute(defaultPersonId = "p2"))
    }

    @Test fun everyTabMapsToItsOwnRouteType() {
        val routeTypes = AppScreen.entries.map { it.toRoute()::class }
        assertEquals(AppScreen.entries.size, routeTypes.toSet().size)
        assertEquals(AppScreen.entries.map { it.routeClass }, routeTypes)
    }

    @Test fun theShellHasFourTabsInOrderAndNoMoreTab() {
        assertEquals(listOf("Today", "Medicines", "Records", "Family"), AppScreen.entries.map { it.name })
    }

    @Test fun tabRoutesNeverCollideWithDetailRoutes() {
        val tabTypes = AppScreen.entries.map { it.toRoute()::class }.toSet()
        val detailTypes = samples.map { it.toRoute()::class }.toSet()
        assertTrue(tabTypes.intersect(detailTypes).isEmpty())
    }
}
