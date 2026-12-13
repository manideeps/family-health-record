package com.familyhealth.app.ui

import com.familyhealth.app.ui.design.PersonColors
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.familyhealth.app.ui.navigation.AppScreen
import com.familyhealth.app.ui.navigation.DetailScreen
import com.familyhealth.app.ui.navigation.TodayRoute
import com.familyhealth.app.ui.navigation.detailDestinations
import com.familyhealth.app.ui.navigation.open
import com.familyhealth.app.ui.navigation.openTab
import com.familyhealth.app.ui.navigation.resetToTab
import com.familyhealth.app.ui.navigation.routeClass
import com.familyhealth.app.ui.navigation.tabDestinations
import com.familyhealth.app.ui.navigation.toRoute
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.ui.design.HealthBottomNav
import com.familyhealth.app.ui.design.NavEntry
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.ClinicalProfileRules
import com.familyhealth.app.domain.logic.PersonRules
import com.familyhealth.app.domain.logic.PersonScope
import com.familyhealth.app.domain.logic.DocumentSearchRules
import com.familyhealth.app.domain.logic.EmergencyCardContent
import com.familyhealth.app.domain.logic.LabRangeNotices
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.domain.review.ReviewLabField
import com.familyhealth.app.domain.review.ReviewMedicineField
import com.familyhealth.app.domain.review.ReviewPresentation
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import com.familyhealth.app.integration.export.VisitSummary
import com.familyhealth.app.integration.export.EmergencyCardImage
import com.familyhealth.app.integration.export.VisitSummaryPdf
import com.familyhealth.app.widget.DoseKey
import com.familyhealth.app.widget.WidgetNavigation
import com.familyhealth.app.widget.WidgetRoute
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * Root of the native UI. Capture and file picking live in Activity because the system scanner and
 * document picker return Android activity results; all persistent user actions remain repository calls.
 */
@Composable
fun FamilyHealthApp(
    repository: HealthRepository,
    onCapture: (CaptureMode) -> Unit,
    onPickFile: () -> Unit,
    onOpenDocument: (HealthDocument) -> Unit,
    onRequestExtraction: (HealthDocument) -> Unit,
    settingsContent: SettingsSlots? = null,
    onExportEvent: (HealthEvent) -> Unit = {},
    onExportClaimPdf: (HealthEvent) -> Unit = {},
    /** Backfill's "Import files": the host opens the multi-file picker for the person on screen. */
    onImportFiles: (EntityId) -> Unit = {},
    widgetNavigation: WidgetNavigation? = null,
    onWidgetNavigationHandled: () -> Unit = {},
    snackbars: SnackbarHostState = remember { SnackbarHostState() },
    /** "Read again with stronger model" in review; null hides the action. */
    strongRead: StrongReadAction? = null,
) {
    val state by repository.healthState.collectAsStateWithLifecycle(initialValue = HealthState())
    val scope = rememberCoroutineScope()
    val historyRestore = remember(repository, scope, snackbars) { HistoryRestoreHost(repository, scope, snackbars) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var exportingAdherence by remember { mutableStateOf(false) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    // The selected tab comes from the back stack; null means a detail screen is on top (bar and FAB hidden).
    // Before the graph publishes its first entry the start destination (Today) is what the user sees.
    val currentTab: AppScreen? = backStackEntry?.destination
        ?.let { destination -> AppScreen.entries.firstOrNull { destination.hasRoute(it.routeClass) } }
        ?: AppScreen.Today.takeIf { backStackEntry == null }
    var personPicker by remember { mutableStateOf(false) }
    var scopePicker by remember { mutableStateOf(false) }
    // The medicine editors stay open across rotation and process death (DESIGN-V3 slice 4): the sheet is open/closed and the
    // target plan is saved by id. The id is resolved from the live state below; the state is still empty on the first frame
    // after recreation, so a plan that is not found closes the editor only once the household has loaded.
    var manualPlan by rememberSaveable { mutableStateOf(false) }
    // One-shot: the Records search entry opens Documents with its search field focused. Documents clears it once it has focused.
    var focusDocumentsSearch by remember { mutableStateOf(false) }
    // The person editor stays open across rotation and process death like the other sheets: open/closed and the person's id
    // are saved, the person is resolved from the live state (null id = add a new person).
    var showPersonEditor by rememberSaveable { mutableStateOf(false) }
    var personToEditId by rememberSaveable { mutableStateOf<String?>(null) }
    var inventoryPlanId by rememberSaveable { mutableStateOf<String?>(null) }
    var inhalerReconciliationPlanId by rememberSaveable { mutableStateOf<String?>(null) }
    val householdLoaded = state.people.isNotEmpty()
    val personToEdit = personToEditId?.let { id -> state.people.firstOrNull { it.id == id } }
    LaunchedEffect(personToEditId, personToEdit == null, householdLoaded) {
        if (personToEditId != null && householdLoaded && personToEdit == null) { personToEditId = null; showPersonEditor = false }
    }
    val inventoryPlan = inventoryPlanId?.let { id -> state.allPlans.firstOrNull { it.id == id } }
    val inhalerReconciliationPlan = inhalerReconciliationPlanId?.let { id -> state.allPlans.firstOrNull { it.id == id } }
    val inhalerInventory = inhalerReconciliationPlan?.let { plan -> state.inventory.firstOrNull { it.planId == plan.id } }
    LaunchedEffect(inventoryPlanId, inventoryPlan == null, householdLoaded) {
        if (inventoryPlanId != null && householdLoaded && inventoryPlan == null) inventoryPlanId = null
    }
    LaunchedEffect(inhalerReconciliationPlanId, inhalerInventory == null, householdLoaded) {
        if (inhalerReconciliationPlanId != null && householdLoaded && inhalerInventory == null) inhalerReconciliationPlanId = null
    }
    var showAppointmentEditor by rememberSaveable { mutableStateOf(false) }
    var appointmentPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    // The Medicines tab's own person (also the default for Add medicine); it never changes the household scope.
    // With no earlier choice, Medicines opens on someone who has current medicines rather than an empty list.
    val medicinesPerson = rememberScopedPerson(state, null, repository, scope, prefer = { id -> state.activePlans.any { it.personId == id } })

    // The back stack is the single source of truth for "where am I" and for every screen's parent.
    // Person-only screens open on the resolved person (selected, else last scoped, else first); the id is read at tap time.
    val latestState by rememberUpdatedState(state)
    val open: (DetailScreen) -> Unit = { detail -> navController.open(detail, PersonScope.resolve(latestState)) }
    val goBack: () -> Unit = { navController.popBackStack() }

    // One-shot: a dose to scroll to and highlight on Today. Saved, so a rotation between the tap and Today's first
    // load still finds it; Today reports it handled and it is cleared.
    var focusDose by rememberSaveable(stateSaver = DoseKeySaver) { mutableStateOf<DoseKey?>(null) }

    LaunchedEffect(widgetNavigation) {
        widgetNavigation ?: return@LaunchedEffect
        when (val route = WidgetRoute.from(widgetNavigation)) {
            is WidgetRoute.Today -> {
                navController.currentBackStackEntryFlow.first() // the graph is set by NavHost during first layout
                navController.resetToTab(AppScreen.Today)
                // Never selectPerson here: the household scope is the user's choice. Today shows the dose even when it is out of scope.
                focusDose = route.focusDose
            }
            is WidgetRoute.Capture -> onCapture(CaptureMode(route.personId, route.backfill))
            is WidgetRoute.Emergency -> {
                navController.currentBackStackEntryFlow.first()
                navController.resetToTab(AppScreen.Family)
                // The widget's person is a route argument; the household scope is never changed by a deep link.
                open(DetailScreen.Emergency(route.personId))
            }
            is WidgetRoute.Vaccines -> {
                navController.currentBackStackEntryFlow.first()
                navController.resetToTab(AppScreen.Records)
                // Vaccines is a Records browse row, so Records is its parent. The person is a route argument only.
                open(DetailScreen.Vaccines(route.personId))
            }
            WidgetRoute.Ignore -> Unit
        }
        onWidgetNavigationHandled()
    }

    FamilyHealthTheme(largeText = state.largeTextEnabled) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbars) },
            // Tab screens carry the top bar; detail screens draw their own back/title bar and hide both bars.
            topBar = {
                if (currentTab != null) AppTopBar(
                    state,
                    onSwitchPerson = { scopePicker = true },
                    onCapture = { if (state.people.isEmpty()) personPicker = true else onCapture(CaptureMode(state.selectedPersonId)) },
                    onSettings = { open(DetailScreen.Settings) },
                )
            },
            bottomBar = {
                currentTab?.let { tab -> BottomNavigation(tab, state.pendingReviewCount) { navController.openTab(it) } }
            },
            // Capture lives in the top bar. These two creation buttons stay until the Medicines and Family rebuilds.
            floatingActionButton = {
                val screen = currentTab
                if (screen == AppScreen.Medicines || screen == AppScreen.Family) {
                    val label = if (screen == AppScreen.Medicines) "Add medicine" else "Add person"
                    FloatingActionButton(
                        modifier = Modifier.testTag(if (screen == AppScreen.Medicines) "add_medicine_action" else "add_person_action"),
                        onClick = {
                            if (screen == AppScreen.Family) { personToEditId = null; showPersonEditor = true }
                            else {
                                if (state.people.isEmpty()) scope.launch { snackbars.showSnackbar("Add a person before recording a clinician-written medicine plan.") }
                                else manualPlan = true
                            }
                        },
                        shape = RoundedCornerShape(16.dp), containerColor = FamilyHealthColors.Accent, contentColor = FamilyHealthColors.OnControls,
                    ) { Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (screen == AppScreen.Medicines) Icons.Outlined.Add else Icons.Outlined.Person, null); Spacer(Modifier.width(8.dp)); Text(label, fontWeight = FontWeight.SemiBold) } }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                // Instant swaps, like the hand-rolled navigation they replace: no visible change in slice 2a.
                // Every record's History sheet below offers "Restore this version" through this host.
                androidx.compose.runtime.CompositionLocalProvider(LocalHistoryRestore provides historyRestore) {
                NavHost(
                    navController = navController,
                    startDestination = TodayRoute,
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    tabDestinations { tab -> when (tab) {
                        AppScreen.Today -> TodayScreen(state, open, repository, scope, snackbars, onCapture, onOpenMedicines = { navController.openTab(AppScreen.Medicines) }, onOpenFamily = { navController.openTab(AppScreen.Family) }, focusDose = focusDose, onFocusDoseHandled = { focusDose = null })
                        AppScreen.Family -> FamilyScreen(state, open, repository, scope)
                        AppScreen.Records -> RecordsHubScreen(state, open, onSearch = { focusDocumentsSearch = true; open(DetailScreen.Documents) }, onRequestExtraction = onRequestExtraction)
                        AppScreen.Medicines -> { MedicinesScreen(state, repository, scope, snackbars, medicinesPerson.id, medicinesPerson.select, onStockChange = { inventoryPlanId = it.id }, onReconcileInhaler = { inhalerReconciliationPlanId = it.id }, onExportAdherence = { personId, days ->
                            if (!exportingAdherence) {
                                exportingAdherence = true
                                val snapshot = state
                                scope.launch {
                                    try {
                                        val exporter = com.familyhealth.app.integration.export.AdherenceCsv(context)
                                        val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            exporter.create(com.familyhealth.app.integration.export.AdherenceCsvContent.build(snapshot, personId, days))
                                        }
                                        context.startActivity(exporter.shareIntent(file))
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                                    } catch (_: Exception) { snackbars.showSnackbar("Could not prepare the adherence file. Please try again.")
                                    } finally { exportingAdherence = false }
                                }
                            }
                        }) }
                    } }
                    detailDestinations { detail -> DetailHost(detail, state, onBack = goBack, repository, scope, snackbars, onCapture, onPickFile, onOpenDocument, onRequestExtraction, settingsContent, onExportEvent, onExportClaimPdf, onImportFiles = onImportFiles, onAddAppointment = { personId -> appointmentPersonId = personId; showAppointmentEditor = true }, onReviewDocument = { open(DetailScreen.ReviewDocument(it)) }, onVisitSummary = { open(DetailScreen.VisitSummary(it.id)) }, onEditPerson = { person -> personToEditId = person.id; showPersonEditor = true }, open = open, focusDocumentsSearch = focusDocumentsSearch, onDocumentsSearchFocused = { focusDocumentsSearch = false }, strongRead = strongRead) }
                }
                }
            }
        }
    }
    if (scopePicker) PersonScopeSheet(
        state,
        onPick = { person -> scopePicker = false; scope.launch { repository.selectPerson(person?.id) } },
        onDismiss = { scopePicker = false },
    )
    if (personPicker) CapturePersonSheet(state, onDismiss = { personPicker = false }, onCapture = { mode -> personPicker = false; onCapture(mode) })
    if (manualPlan) ManualPlanDialog(state, repository, initialPersonId = medicinesPerson.id, onDismiss = { manualPlan = false }, onSaved = { manualPlan = false; scope.launch { snackbars.showSnackbar("Medicine plan saved") } })
    // Editing waits for the household to load: until then the person to edit cannot be resolved from the saved id.
    if (showPersonEditor && (personToEditId == null || personToEdit != null)) PersonEditorSheet(
        personToEdit,
        state.people,
        repository,
        onDismiss = { showPersonEditor = false },
        onSaved = { showPersonEditor = false; scope.launch { snackbars.showSnackbar(context.getString(R.string.person_editor_saved)) } },
        onDeleted = { showPersonEditor = false; scope.launch { snackbars.showSnackbar(context.getString(R.string.person_editor_removed)) } },
    )
    inventoryPlan?.let { plan ->
        InventoryAdjustmentDialog(
            plan,
            state.inventory.firstOrNull { it.planId == plan.id },
            state.bills.filter { it.personId == plan.personId },
            repository,
            onDismiss = { inventoryPlanId = null },
            onSaved = { inventoryPlanId = null; scope.launch { snackbars.showSnackbar("Stock updated") } },
        )
    }
    if (inhalerReconciliationPlan != null && inhalerInventory != null) {
        InhalerReconciliationDialog(
            inhalerReconciliationPlan,
            inhalerInventory,
            repository,
            onDismiss = { inhalerReconciliationPlanId = null },
            onSaved = {
                inhalerReconciliationPlanId = null
                scope.launch { snackbars.showSnackbar("Inhaler counter saved") }
            },
        )
    }
    if (showAppointmentEditor) AppointmentEditorDialog(state, repository, scopedPersonId = appointmentPersonId, onDismiss = { showAppointmentEditor = false }, onSaved = { showAppointmentEditor = false; scope.launch { snackbars.showSnackbar("Visit and preparation list saved") } })
}


/** The four v3 tabs, in order; the Records entry carries the pending-review count (R-3). */
@Composable private fun BottomNavigation(selected: AppScreen, pendingReviewCount: Int, onSelect: (AppScreen) -> Unit) {
    val tabs = AppScreen.entries
    val entries = tabs.map { tab ->
        when (tab) {
            AppScreen.Today -> NavEntry(stringResource(R.string.nav_today), Icons.Outlined.Today, testTag = "nav_today")
            AppScreen.Medicines -> NavEntry(stringResource(R.string.nav_medicines), Icons.Outlined.Medication, testTag = "nav_medicines")
            AppScreen.Records -> NavEntry(stringResource(R.string.nav_records), Icons.Outlined.FolderOpen, badgeCount = pendingReviewCount, testTag = "nav_records")
            AppScreen.Family -> NavEntry(stringResource(R.string.nav_family), Icons.Outlined.FamilyRestroom, testTag = "nav_family")
        }
    }
    HealthBottomNav(entries, tabs.indexOf(selected), { index -> onSelect(tabs[index]) })
}
@Composable private fun DetailHost(detail: DetailScreen, state: HealthState, onBack: () -> Unit, repository: HealthRepository, scope: kotlinx.coroutines.CoroutineScope, snackbars: SnackbarHostState, onCapture: (CaptureMode) -> Unit, onPickFile: () -> Unit, onOpenDocument: (HealthDocument) -> Unit, onRequestExtraction: (HealthDocument) -> Unit, settings: SettingsSlots?, onExportEvent: (HealthEvent) -> Unit, onExportClaimPdf: (HealthEvent) -> Unit, onImportFiles: (EntityId) -> Unit, onAddAppointment: (String?) -> Unit, onReviewDocument: (String) -> Unit, onVisitSummary: (Appointment) -> Unit, onEditPerson: (Person) -> Unit, open: (DetailScreen) -> Unit, focusDocumentsSearch: Boolean, onDocumentsSearchFocused: () -> Unit, strongRead: StrongReadAction? = null) = when (detail) {
    DetailScreen.Documents -> DocumentsScreen(state, open, onBack, onCapture, onPickFile, onOpenDocument, onRequestExtraction, repository, scope, snackbars, focusDocumentsSearch, onDocumentsSearchFocused)
    is DetailScreen.ReviewDocument -> ReviewScreen(state, onBack, repository, scope, snackbars, onOpenDocument, onRequestExtraction, initialDocumentId = detail.documentId, strongRead = strongRead)
    DetailScreen.ReviewQueue -> ReviewScreen(state, onBack, repository, scope, snackbars, onOpenDocument, onRequestExtraction, strongRead = strongRead)
    is DetailScreen.Backfill -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        BackfillScreen(state, scoped.id, onBack, onCapture, onSelectPerson = scoped.select,
            onReviewDocument = { document -> onReviewDocument(document.id) }, onOpenDocument = onOpenDocument, onImport = onImportFiles) }
    is DetailScreen.NextVisit -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        NextVisitScreen(state, scoped.id, onBack, repository, scope, snackbars, { onAddAppointment(scoped.id) }, onVisitSummary, scoped.select) }
    is DetailScreen.VisitSummary -> VisitSummaryScreen(state, onBack, appointmentId = detail.appointmentId)
    is DetailScreen.Labs -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        LabsScreen(state, scoped.id, onBack, onOpenDocument, scoped.select) }
    is DetailScreen.Growth -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        GrowthScreen(state, scoped, onBack, repository) }
    is DetailScreen.Vitals -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        VitalsScreen(state, scoped.id, onBack, repository, scope, snackbars, scoped.select, onOpenDocument) }
    is DetailScreen.Vaccines -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        VaccinesScreen(state, scoped.id, onBack, repository, scope, snackbars, scoped.select) }
    is DetailScreen.Fever -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        FeverDiaryScreen(state, scoped.id, onBack, repository, scope, snackbars, scoped.select) }
    is DetailScreen.HealthProfile -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        HealthProfileScreen(state, scoped.id, onBack, repository, scope, snackbars, scoped.select) }
    is DetailScreen.Diary -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        RaDiaryScreen(state, scoped.id, onBack, repository, scope, snackbars, scoped.select) }
    DetailScreen.Bills -> BillsScreen(state, repository, scope, snackbars, onBack)
    is DetailScreen.Emergency -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        EmergencyScreen(state, scoped, onBack, repository, scope, onOpenProfile = { open(DetailScreen.HealthProfile(it)) }) }
    is DetailScreen.PersonHub -> PersonHubScreen(state, detail.personId, onBack, open, onEditPerson)
    is DetailScreen.Summary -> { val scoped = rememberScopedPerson(state, detail.personId, repository, scope)
        VisitSummaryScreen(state, onBack, scopedPersonId = scoped.id) }
    DetailScreen.Settings -> SettingsScreen(state, onBack, settings, onOpenLabAliases = { open(DetailScreen.LabAliases) })
    DetailScreen.Directories -> DirectoryScreen(state, onBack, repository, scope, snackbars)
    DetailScreen.LabAliases -> LabAliasScreen(state, onBack, repository, scope, snackbars)
    DetailScreen.Events -> HealthEventsScreen(state, repository, onBack, onCapture, onOpenDocument, onExportEvent, onExportClaimPdf)
}

@Composable
internal fun DetailPage(
    title: String,
    eyebrow: String? = null,
    subtitle: String? = null,
    onBack: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.Outlined.ArrowBack, "Back") }
                Column {
                    if (eyebrow != null) Text(eyebrow, color = FamilyHealthColors.Ink3, fontSize = 13.sp)
                    TitleSmall(title)
                    if (subtitle != null) Meta(subtitle)
                }
            }
        }
        content()
    }
}

internal fun number(value: Double?): String = value?.let { if (it % 1.0 == 0.0) it.toInt().toString() else "%.1f".format(Locale.US, it) } ?: "—"
internal fun formatDate(iso: String): String = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)?.let { SimpleDateFormat("d MMM yyyy", Locale.US).format(it) } }.getOrNull() ?: iso

internal fun formatDocumentDate(document: HealthDocument): String = buildString {
    append(formatDate(document.documentDate))
    if (document.documentDateApproximate) append(" · approximate")
}
internal fun isoDate(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun scheduleDescription(plan: MedicationPlan): String = buildString { append(when (plan.scheduleType) { ScheduleType.DAILY -> "daily"; ScheduleType.WEEKLY -> "weekly"; ScheduleType.EVERY_N_DAYS -> "every ${plan.everyNDays ?: "?"} days"; ScheduleType.TAPER -> "taper"; ScheduleType.COURSE -> "course"; ScheduleType.AS_NEEDED -> "as needed" }); if (plan.times.isNotEmpty()) append(" · ${plan.times.joinToString()}"); if (plan.timingRelativeToFood != FoodTiming.ANY) append(" · ${plan.timingRelativeToFood.name.lowercase()} food") }
internal fun Enum<*>.label(): String = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
private fun labTone(flag: LabFlag) = when (flag) { LabFlag.NORMAL -> Tone.Success; LabFlag.LOW, LabFlag.HIGH, LabFlag.ABNORMAL_TEXT -> Tone.Danger; LabFlag.UNKNOWN -> Tone.Neutral }
