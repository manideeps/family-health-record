package com.familyhealth.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

/**
 * Navigation vocabulary for the app (DESIGN-V3 slices 2a and 2b). [AppScreen] and [DetailScreen] stay the
 * call-site vocabulary used by screens; each maps to exactly one `@Serializable` route type below so
 * navigation-compose can keep a real back stack and restore it after rotation or process death.
 *
 * Routes carry only identifiers, never medical content. Widget and notification intents are mapped to
 * routes explicitly in code; there is deliberately no `navDeepLink` because MainActivity is exported.
 */
internal enum class AppScreen { Today, Medicines, Records, Family }

internal sealed interface DetailScreen {
    /** The documents list: a detail of the Records tab since slice 2b. */
    data object Documents : DetailScreen
    data object ReviewQueue : DetailScreen
    data class ReviewDocument(val documentId: String) : DetailScreen
    data class Backfill(val personId: String? = null) : DetailScreen
    data class NextVisit(val personId: String? = null) : DetailScreen
    data class VisitSummary(val appointmentId: String) : DetailScreen
    data class Labs(val personId: String? = null) : DetailScreen
    data class Growth(val personId: String? = null) : DetailScreen
    data class Vitals(val personId: String? = null) : DetailScreen
    data class Vaccines(val personId: String? = null) : DetailScreen
    data class Fever(val personId: String? = null) : DetailScreen
    data class HealthProfile(val personId: String? = null) : DetailScreen
    data class Diary(val personId: String? = null) : DetailScreen
    data object Bills : DetailScreen
    data class Emergency(val personId: String? = null) : DetailScreen
    data class Summary(val personId: String? = null) : DetailScreen
    /** The person hub (spec S6): one person's Emergency card, profile, summary and diary. The person is always explicit. */
    data class PersonHub(val personId: String) : DetailScreen
    data object Settings : DetailScreen
    data object Directories : DetailScreen
    data object LabAliases : DetailScreen
    data object Events : DetailScreen
}

// Tab routes.
@Serializable internal data object TodayRoute
@Serializable internal data object MedicinesRoute
@Serializable internal data object RecordsRoute
@Serializable internal data object FamilyRoute

// Detail routes: one per DetailScreen subtype.
@Serializable internal data object DocumentsRoute
@Serializable internal data object ReviewQueueRoute
@Serializable internal data class ReviewDocumentRoute(val documentId: String)
@Serializable internal data class BackfillRoute(val personId: String? = null)
@Serializable internal data class NextVisitRoute(val personId: String? = null)
@Serializable internal data class VisitSummaryRoute(val appointmentId: String)
@Serializable internal data class LabsRoute(val personId: String? = null)
@Serializable internal data class GrowthRoute(val personId: String? = null)
@Serializable internal data class VitalsRoute(val personId: String? = null)
@Serializable internal data class VaccinesRoute(val personId: String? = null)
@Serializable internal data class FeverRoute(val personId: String? = null)
@Serializable internal data class HealthProfileRoute(val personId: String? = null)
@Serializable internal data class DiaryRoute(val personId: String? = null)
@Serializable internal data object BillsRoute
@Serializable internal data class EmergencyRoute(val personId: String? = null)
@Serializable internal data class SummaryRoute(val personId: String? = null)
@Serializable internal data class PersonHubRoute(val personId: String)
@Serializable internal data object SettingsRoute
@Serializable internal data object DirectoriesRoute
@Serializable internal data object LabAliasesRoute
@Serializable internal data object EventsRoute

/** The tab's route object; exhaustive so a new tab cannot be added without a route. */
internal fun AppScreen.toRoute(): Any = when (this) {
    AppScreen.Today -> TodayRoute
    AppScreen.Medicines -> MedicinesRoute
    AppScreen.Records -> RecordsRoute
    AppScreen.Family -> FamilyRoute
}

/** The route class to match with `NavDestination.hasRoute`. */
internal val AppScreen.routeClass: KClass<*> get() = toRoute()::class

/** The route object for a detail screen; exhaustive so a new detail cannot be added without a route. */
internal fun DetailScreen.toRoute(defaultPersonId: String? = null): Any = when (this) {
    DetailScreen.Documents -> DocumentsRoute
    DetailScreen.ReviewQueue -> ReviewQueueRoute
    is DetailScreen.ReviewDocument -> ReviewDocumentRoute(documentId)
    is DetailScreen.Backfill -> BackfillRoute(personId ?: defaultPersonId)
    is DetailScreen.NextVisit -> NextVisitRoute(personId ?: defaultPersonId)
    is DetailScreen.VisitSummary -> VisitSummaryRoute(appointmentId)
    is DetailScreen.Labs -> LabsRoute(personId ?: defaultPersonId)
    is DetailScreen.Growth -> GrowthRoute(personId ?: defaultPersonId)
    is DetailScreen.Vitals -> VitalsRoute(personId ?: defaultPersonId)
    is DetailScreen.Vaccines -> VaccinesRoute(personId ?: defaultPersonId)
    is DetailScreen.Fever -> FeverRoute(personId ?: defaultPersonId)
    is DetailScreen.HealthProfile -> HealthProfileRoute(personId ?: defaultPersonId)
    is DetailScreen.Diary -> DiaryRoute(personId ?: defaultPersonId)
    DetailScreen.Bills -> BillsRoute
    is DetailScreen.Emergency -> EmergencyRoute(personId ?: defaultPersonId)
    is DetailScreen.Summary -> SummaryRoute(personId ?: defaultPersonId)
    is DetailScreen.PersonHub -> PersonHubRoute(personId)
    DetailScreen.Settings -> SettingsRoute
    DetailScreen.Directories -> DirectoriesRoute
    DetailScreen.LabAliases -> LabAliasesRoute
    DetailScreen.Events -> EventsRoute
}

/** Registers one destination per tab; [content] renders the tab. */
internal fun NavGraphBuilder.tabDestinations(content: @Composable (AppScreen) -> Unit) {
    composable<TodayRoute> { content(AppScreen.Today) }
    composable<MedicinesRoute> { content(AppScreen.Medicines) }
    composable<RecordsRoute> { content(AppScreen.Records) }
    composable<FamilyRoute> { content(AppScreen.Family) }
}

/** Registers one destination per [DetailScreen]; [content] renders the screen for the route's arguments. */
internal fun NavGraphBuilder.detailDestinations(content: @Composable (DetailScreen) -> Unit) {
    composable<DocumentsRoute> { content(DetailScreen.Documents) }
    composable<ReviewQueueRoute> { content(DetailScreen.ReviewQueue) }
    composable<ReviewDocumentRoute> { content(DetailScreen.ReviewDocument(it.toRoute<ReviewDocumentRoute>().documentId)) }
    composable<BackfillRoute> { content(DetailScreen.Backfill(it.toRoute<BackfillRoute>().personId)) }
    composable<NextVisitRoute> { content(DetailScreen.NextVisit(it.toRoute<NextVisitRoute>().personId)) }
    composable<VisitSummaryRoute> { content(DetailScreen.VisitSummary(it.toRoute<VisitSummaryRoute>().appointmentId)) }
    composable<LabsRoute> { content(DetailScreen.Labs(it.toRoute<LabsRoute>().personId)) }
    composable<GrowthRoute> { content(DetailScreen.Growth(it.toRoute<GrowthRoute>().personId)) }
    composable<VitalsRoute> { content(DetailScreen.Vitals(it.toRoute<VitalsRoute>().personId)) }
    composable<VaccinesRoute> { content(DetailScreen.Vaccines(it.toRoute<VaccinesRoute>().personId)) }
    composable<FeverRoute> { content(DetailScreen.Fever(it.toRoute<FeverRoute>().personId)) }
    composable<HealthProfileRoute> { content(DetailScreen.HealthProfile(it.toRoute<HealthProfileRoute>().personId)) }
    composable<DiaryRoute> { content(DetailScreen.Diary(it.toRoute<DiaryRoute>().personId)) }
    composable<BillsRoute> { content(DetailScreen.Bills) }
    composable<EmergencyRoute> { content(DetailScreen.Emergency(it.toRoute<EmergencyRoute>().personId)) }
    composable<SummaryRoute> { content(DetailScreen.Summary(it.toRoute<SummaryRoute>().personId)) }
    composable<PersonHubRoute> { content(DetailScreen.PersonHub(it.toRoute<PersonHubRoute>().personId)) }
    composable<SettingsRoute> { content(DetailScreen.Settings) }
    composable<DirectoriesRoute> { content(DetailScreen.Directories) }
    composable<LabAliasesRoute> { content(DetailScreen.LabAliases) }
    composable<EventsRoute> { content(DetailScreen.Events) }
}

/** A user tab tap: each tab keeps its own stack, and re-selecting the current tab does nothing. */
internal fun NavController.openTab(tab: AppScreen) {
    navigate(tab.toRoute()) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * A widget or intent target: discard whatever is open and land on [tab] with a clean stack, as the
 * hand-rolled navigation did, instead of parking the discarded screens in saved tab state.
 */
internal fun NavController.resetToTab(tab: AppScreen) {
    val start = graph.findStartDestination().id
    if (tab == AppScreen.Today) {
        if (!popBackStack(start, inclusive = false)) navigate(tab.toRoute()) { launchSingleTop = true }
    } else {
        navigate(tab.toRoute()) {
            popUpTo(start)
            launchSingleTop = true
        }
    }
}

internal fun NavController.open(detail: DetailScreen, defaultPersonId: String? = null) = navigate(detail.toRoute(defaultPersonId))
