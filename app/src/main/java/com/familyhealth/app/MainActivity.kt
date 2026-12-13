package com.familyhealth.app

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import androidx.activity.SystemBarStyle
import com.familyhealth.app.ui.design.HealthPalette
import com.familyhealth.app.ui.design.HealthPaletteDark
import com.familyhealth.app.ui.design.ThemeMode
import com.familyhealth.app.ui.design.resolveDark
import com.familyhealth.app.widget.HomeWidgetUpdater
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.content.ClipData
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.familyhealth.app.integration.extraction.PostCapturePipeline
import com.familyhealth.app.domain.logic.ImportBatchRules
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.logic.NearDuplicateRules
import com.familyhealth.app.domain.repository.*
import com.familyhealth.app.integration.gemini.*
import com.familyhealth.app.integration.export.ClaimBundleBuilder
import com.familyhealth.app.integration.export.ClaimBundlePdf
import com.familyhealth.app.integration.export.FullSpecDriveExport
import com.familyhealth.app.integration.export.FullSpecExport
import com.familyhealth.app.integration.drive.*
import com.familyhealth.app.integration.documents.DocumentFetcher
import com.familyhealth.app.integration.documents.DriveFileDownloader
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusStore
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.Scope
import com.familyhealth.app.widget.WidgetNavigation
import com.familyhealth.app.widget.WidgetActions
import com.familyhealth.app.platform.*
import com.familyhealth.app.ui.*
import com.familyhealth.app.ui.design.RowDivider
import com.google.mlkit.vision.documentscanner.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class MainActivity : FragmentActivity() {
    private val repository get() = (application as HealthApplication).repository

    /**
     * Gets a document's file from Drive when this phone does not have it (a document another phone captured). A token that has
     * run out is refreshed once without any screen; if that fails, the viewer asks the owner to reconnect Drive.
     * A fetched file's location is recorded on the document row without logging a change (DocumentLocalFiles).
     */
    private val documentFetcher: DocumentFetcher by lazy {
        val tokens = KeystoreDriveTokenProvider(this)
        val drive = DriveRestClient(tokens)
        val refresher = GoogleIdentityDriveAuthorizationRefresher(this, tokens)
        DocumentFetcher(
            filesDir,
            DriveFileDownloader { fileId ->
                try {
                    drive.downloadFile(fileId)
                } catch (_: DriveFailure.AuthorizationRequired) {
                    if (!refresher.refreshWithoutUserInteraction()) throw DriveFailure.AuthorizationRequired
                    drive.downloadFile(fileId)
                }
            },
            repository.documentLocalFiles(),
        )
    }
    private val pendingStore by lazy { PendingCaptureStore(this) }
    private var previewRepository by mutableStateOf<HealthRepository?>(null)
    private var captureVisible by mutableStateOf(false)
    private var captureMode by mutableStateOf(CaptureMode())
    private var pending by mutableStateOf<PendingCapture?>(null)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    /** The app's snackbar host, owned here so the document viewer (outside the app scaffold) can announce "Document deleted". */
    private val snackbars = SnackbarHostState()
    /** The open document's id, saved with the activity so rotation keeps the viewer open; the document itself comes from state. */
    private var viewingId by mutableStateOf<String?>(null)
    private var driveStatus by mutableStateOf("Not connected. Your records are saved on this phone.")
    private var unlocked by mutableStateOf(false)
    private var duplicateRequest: DocumentImport? = null
    private var duplicate by mutableStateOf<HealthDocument?>(null)
    private var captureNearDuplicate by mutableStateOf<HealthDocument?>(null)
    private var backgroundedAtElapsed: Long? = null
    private var widgetNavigation by mutableStateOf<WidgetNavigation?>(null)
    private val widgetPreferences by lazy { WidgetPreferencesStore(this) }
    private val themePreferences by lazy { ThemePreferencesStore(this) }
    /** Light until the owner opts into Dark or Match phone (DESIGN-V3 slice 10); loaded from [themePreferences] in onCreate. */
    private var themeMode by mutableStateOf(ThemeMode.Default)

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { stage(listOf(it), DocumentSource.FILE_PICKER) }
    }
    /** Bulk import (spec 6.11): the staging, the batch sheet and the loop live in the view model, not in this activity. */
    private val importModel: ImportBatchViewModel by viewModels()
    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        // The picker's grants end with this task, so the files are copied before anything else happens.
        importModel.stage(uris)
    }
    private var pendingSyncImport: ((File?) -> Unit)? = null
    private val syncImportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = pendingSyncImport
        pendingSyncImport = null
        if (uri == null || callback == null) {
            callback?.invoke(null)
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val target = File(cacheDir, "imports/sync-import-${System.currentTimeMillis()}.fhsync")
                    target.parentFile?.mkdirs()
                    contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use(input::copyTo)
                    } ?: error("Could not read sync bundle")
                    target
                }
                callback(file)
            } catch (_: Exception) {
                message = "The sync bundle could not be read."
                callback(null)
            }
        }
    }
    private val scannerLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            scan?.pdf?.let { stage(listOf(it.uri), DocumentSource.CAMERA, it.pageCount) }
                ?: scan?.pages?.map { it.imageUri }?.let { stage(it, DocumentSource.CAMERA) }
        }
    }

    private val authorizationLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            try { acceptAuthorization(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(result.data!!)) }
            catch (_: Exception) { driveStatus = "Google authorization could not be completed." }
        } else driveStatus = "Connection cancelled. Records remain on this phone."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewingId = savedInstanceState?.getString("viewing_document")
        savedInstanceState?.getString("capture_mode")?.let { saved -> runCatching { Json.decodeFromString<CaptureMode>(saved) }.getOrNull()?.let { captureMode = it } }
        widgetNavigation = savedInstanceState?.getString("widget_target")?.let { target ->
            WidgetNavigation(
                target = target,
                personId = savedInstanceState.getString("widget_person_id"),
                backfill = savedInstanceState.getBoolean("widget_backfill"),
                planId = savedInstanceState.getString("widget_plan_id"),
                scheduledAt = if (savedInstanceState.containsKey("widget_scheduled_at")) savedInstanceState.getLong("widget_scheduled_at") else null,
            )
        }
        themeMode = themePreferences.mode()
        val phoneIsDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        applySystemBars(themeMode.isDark(phoneIsDark))
        unlocked = !getSharedPreferences("security", MODE_PRIVATE).getBoolean("app_lock", false)
        setContent {
            val shownRepository = previewRepository ?: repository
            val state by shownRepository.healthState.collectAsStateWithLifecycle(HealthState())
            val dark = themeMode.resolveDark()
            // Status and navigation bar icons, and the window behind the first frame, follow the theme (not only the phone).
            DisposableEffect(dark) { applySystemBars(dark); onDispose {} }
            FamilyHealthTheme(largeText = state.largeTextEnabled, themeMode = themeMode) {
                if (!unlocked) {
                    Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("Family Health", style = MaterialTheme.typography.headlineMedium)
                        Button(onClick = { authenticate() }) { Text("Unlock records") }
                    } }
                } else {
                    FamilyHealthApp(
                        repository = shownRepository,
                        snackbars = snackbars,
                        widgetNavigation = widgetNavigation,
                        onWidgetNavigationHandled = { widgetNavigation = null },
                        onCapture = {
                            if (previewRepository != null) message = "Sample preview uses temporary records. Exit preview to capture your own documents."
                            else {
                                captureMode = it
                                widgetPreferences.rememberCaptureMode(it)
                                captureVisible = true
                            }
                        },
                        onPickFile = { if (previewRepository != null) message = "Exit sample preview to import your documents." else { captureMode = CaptureMode(state.selectedPersonId); captureVisible = true } },
                        onOpenDocument = { viewingId = it.id },
                        onExportEvent = { event -> exportEvent(event, shownRepository) },
                        onExportClaimPdf = { event -> exportClaimPdf(event, shownRepository) },
                        onImportFiles = { personId ->
                            if (previewRepository != null) message = "Exit sample preview to import your documents."
                            else {
                                importModel.rememberPerson(personId)
                                importPicker.launch(ImportBatchRules.ACCEPTED_MIME_TYPES.toTypedArray())
                            }
                        },
                        onRequestExtraction = { if (previewRepository != null) message = "AI calls are disabled for sample preview." else requestExtraction(it) },
                        strongRead = remember {
                            StrongReadAction(
                                modelId = { strongReadModelId() },
                                onRequest = { if (previewRepository != null) message = "AI calls are disabled for sample preview." else requestStrongExtraction(it) },
                            )
                        },
                        settingsContent = if (previewRepository != null) SettingsSlots(
                            // The sample preview offers only its own exit: no real key, backup or delete controls.
                            sample = { SamplePreviewSettings(active = true, onEnter = {}, onExit = { previewRepository = null }) },
                            previewActive = true,
                        ) else SettingsSlots(
                            ai = {
                                AiSettingsSection(
                                    monthToDateCostMicros = GeminiCostEstimator.monthToDateMicros(
                                        state.extractions,
                                        java.time.YearMonth.now(),
                                    ),
                                )
                            },
                            backup = {
                                DriveSettings(
                                    onConnectDrive = { connectDrive() },
                                    driveStatus = driveStatus,
                                    onUploadPending = { uploadPending() },
                                )
                                RowDivider()
                                FamilySyncSettings(
                                    backend = remember { DriveFamilySyncBackend(this@MainActivity) },
                                    driveConnected = remember(driveStatus) { getSharedPreferences("drive", MODE_PRIVATE).getString("root_id", null) != null },
                                )
                                RowDivider()
                                SyncBundleSettings(
                                    repository = shownRepository,
                                    onPickImportFile = { callback ->
                                        pendingSyncImport = callback
                                        syncImportPicker.launch(arrayOf("application/octet-stream", "application/x-family-health-sync", "*/*"))
                                    },
                                    onShareExportFile = { shareFile(it, "application/octet-stream") },
                                )
                            },
                            reminders = {
                                ReminderPermissionSettings()
                                ReminderPersonPreferencesSettings(
                                    people = state.people,
                                    preferences = state.reminderPersonPreferences,
                                    repository = shownRepository,
                                    scope = lifecycleScope,
                                    onStatus = { message = it },
                                )
                            },
                            privacy = {
                                PrivacySettings(
                                    onExport = { exportRecords() },
                                    onExportToDrive = { exportRecordsToDrive() },
                                    onLockChange = { enabled ->
                                        val available = BiometricManager.from(this@MainActivity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
                                        if (enabled && !available) message = "Set up a screen lock or biometric in Android settings first."
                                        else { getSharedPreferences("security", MODE_PRIVATE).edit().putBoolean("app_lock", enabled).apply(); if (enabled) { unlocked = false; authenticate() } }
                                    },
                                )
                            },
                            display = {
                                ThemeSettings(selected = themeMode, onSelect = ::chooseThemeMode)
                                RowDivider()
                                LargeTextSettings(
                                    enabled = state.largeTextEnabled,
                                    repository = shownRepository,
                                    scope = lifecycleScope,
                                    onStatus = { message = it },
                                )
                            },
                            das28 = {
                                Das28FeatureFlagSettings(
                                    enabled = state.das28FeatureEnabled,
                                    repository = shownRepository,
                                    scope = lifecycleScope,
                                    onStatus = { message = it },
                                )
                            },
                            sample = {
                                SamplePreviewSettings(
                                    active = false,
                                    onEnter = {
                                        lifecycleScope.launch {
                                            try { previewRepository = createDesignPreview(this@MainActivity) }
                                            catch (e: Exception) {
                                                // Preview data is fictional, so logging the failure exposes no medical records.
                                                Log.e("DesignPreview", "Design preview failed to load", e)
                                                message = "The design preview could not be loaded."
                                            }
                                        }
                                    },
                                    onExit = {},
                                )
                            },
                            danger = {
                                DeleteEverythingSettings(
                                    repository = shownRepository,
                                    scope = lifecycleScope,
                                    onStatus = { message = it },
                                )
                            },
                        ),
                    )
                    if (captureVisible) {
                        val event = state.events.firstOrNull { it.id == captureMode.episodeId }
                        CaptureDialog(
                            state.people,
                            captureMode,
                            pending,
                            busy,
                            ::scan,
                            { filePicker.launch(arrayOf("application/pdf", "image/jpeg", "image/png")) },
                            ::saveCapture,
                            { captureVisible = false },
                            eventTitle = event?.title,
                            eventStartDate = event?.startDate,
                        )
                    }
                    val importState by importModel.state.collectAsStateWithLifecycle()
                    // Not over the sample preview: its people are fictional and a batch belongs to the real vault.
                    if (previewRepository == null) {
                        ImportBatchHost(
                            importState, state.people,
                            onSave = importModel::start, onCancel = importModel::cancel, onDismiss = importModel::dismiss,
                            onResume = importModel::resume, onDiscard = importModel::discard, onRetry = importModel::retry,
                        )
                    }
                    val viewedDocument = viewingId?.let { id -> state.documents.firstOrNull { it.id == id } }
                    // After a rotation the state is empty until it loads; only a loaded state without the document closes the viewer.
                    if (viewingId != null && viewedDocument == null) LaunchedEffect(viewingId, state.people.isNotEmpty()) {
                        if (state.people.isNotEmpty()) viewingId = null
                    }
                    viewedDocument?.let { doc ->
                        var showHistory by rememberSaveable(doc.id) { mutableStateOf(false) }
                        var showMetadata by rememberSaveable(doc.id) { mutableStateOf(false) }
                        var showPages by rememberSaveable(doc.id) { mutableStateOf(false) }
                        var showDelete by rememberSaveable(doc.id) { mutableStateOf(false) }
                        DocumentPreview(
                            doc,
                            { viewingId = null },
                            {
                                // The file may still be on the other phone: share only what is here.
                                val local = if (previewRepository == null) documentFetcher.localFile(doc) else null
                                if (local != null) shareFile(local.file, local.mimeType)
                                else if (previewRepository == null) message = getString(R.string.doc_original_share_unavailable)
                                else shareFile(File(doc.originalLocalPath), doc.originalMimeType)
                            },
                            onHistory = { showHistory = true },
                            onEditMetadata = if (previewRepository == null) {{ showMetadata = true }} else null,
                            onManagePages = if (previewRepository == null && pagesEditable(doc)) {{ showPages = true }} else null,
                            // Any status can be deleted; the sample preview's fictional records are not the owner's to delete.
                            onDelete = if (previewRepository == null) {{ showDelete = true }} else null,
                            originalFetcher = if (previewRepository == null) documentFetcher else null,
                        )
                        if (showHistory) {
                            AuditHistoryEntitySheet(
                                AuditHistoryTarget("Document", doc.id, doc.title),
                                state.auditEntries,
                                { showHistory = false },
                            )
                        }
                        if (showMetadata) {
                            DocumentMetadataEditorDialog(
                                document = doc,
                                events = state.events,
                                repository = shownRepository,
                                onDismiss = { showMetadata = false },
                                onSaved = {
                                    showMetadata = false
                                    message = "Document details saved."
                                },
                            )
                        }
                        if (showDelete && previewRepository == null) {
                            DeleteDocumentDialog(
                                document = doc,
                                repository = shownRepository,
                                scope = lifecycleScope,
                                onDismiss = { showDelete = false },
                                onDeleted = {
                                    showDelete = false
                                    viewingId = null
                                    DriveTrashWorker.enqueue(applicationContext)
                                    lifecycleScope.launch { snackbars.showSnackbar(getString(R.string.doc_delete_done)) }
                                },
                            )
                        }
                        if (showPages) {
                            DocumentPagesEditorDialog(
                                document = doc,
                                pages = state.documentPages.filter { it.documentId == doc.id },
                                repository = shownRepository,
                                onDismiss = { showPages = false },
                                onChanged = { message = "Pages updated. Re-run review if needed." },
                            )
                        }
                    }
                }
                message?.let { text -> AlertDialog(onDismissRequest = { message = null }, title = { Text("Family Health") }, text = { Text(text) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }) }
                duplicate?.let { doc -> AlertDialog(onDismissRequest = { duplicate = null }, title = { Text("Already in your vault") }, text = { Text("These exact file bytes are already saved as ${doc.title}. Keep a separate copy only if needed.") }, confirmButton = { TextButton(onClick = { duplicate = null; duplicateRequest?.let { import(it.copy(duplicatePolicy = DuplicatePolicy.KEEP_BOTH), false) } }) { Text("Keep both") } }, dismissButton = { TextButton(onClick = { useExistingDocument(doc) }) { Text("Use existing") } }) }
                captureNearDuplicate?.let { similar ->
                    CaptureNearDuplicateDialog(similar) { captureNearDuplicate = null }
                }
            }
        }
        lifecycleScope.launch { pending = pendingStore.pending().firstOrNull(); pending?.let { captureMode = it.captureMode; widgetPreferences.rememberCaptureMode(it.captureMode); captureVisible = true } }
        handleWidgetIntent(intent)
        handleSharedIntent(intent)
        refreshDriveStatus()
    }

    /** Stores the appearance choice on this phone, applies it now, and redraws the widgets in the new palette. */
    private fun chooseThemeMode(mode: ThemeMode) {
        if (mode == themeMode) return
        themePreferences.setMode(mode)
        themeMode = mode
        HomeWidgetUpdater.requestUpdate(this)
    }

    /** Edge-to-edge bars with icon colours that match the theme (dark icons on light, light icons on dark). */
    private fun applySystemBars(dark: Boolean) {
        if (dark) enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(NAV_SCRIM_DARK),
        ) else enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(NAV_SCRIM_LIGHT, NAV_SCRIM_DARK),
        )
        window.setBackgroundDrawable(ColorDrawable((if (dark) HealthPaletteDark.BG else HealthPalette.BG).toInt()))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("capture_mode", Json.encodeToString(captureMode))
        viewingId?.let { outState.putString("viewing_document", it) }
        widgetNavigation?.let { nav ->
            outState.putString("widget_target", nav.target)
            outState.putString("widget_person_id", nav.personId)
            outState.putBoolean("widget_backfill", nav.backfill)
            nav.planId?.let { outState.putString("widget_plan_id", it) }
            nav.scheduledAt?.let { outState.putLong("widget_scheduled_at", it) }
        }
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        super.onStop()
        if (getSharedPreferences("security", MODE_PRIVATE).getBoolean("app_lock", false) && unlocked) {
            backgroundedAtElapsed = SystemClock.elapsedRealtime()
        }
    }
    override fun onStart() {
        super.onStart()
        val elapsed = backgroundedAtElapsed?.let { SystemClock.elapsedRealtime() - it }
        if (
            elapsed != null && elapsed >= APP_LOCK_TIMEOUT_MILLIS &&
            getSharedPreferences("security", MODE_PRIVATE).getBoolean("app_lock", false)
        ) unlocked = false
        backgroundedAtElapsed = null
    }
    override fun onResume() {
        super.onResume()
        if (!unlocked && getSharedPreferences("security", MODE_PRIVATE).getBoolean("app_lock", false)) authenticate()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleWidgetIntent(intent); handleSharedIntent(intent) }

    private fun handleWidgetIntent(intent: Intent?) {
        val target = intent?.getStringExtra(WidgetActions.EXTRA_WIDGET_TARGET) ?: return
        widgetNavigation = WidgetNavigation(
            target = target,
            personId = intent.getStringExtra(WidgetActions.EXTRA_PERSON_ID),
            backfill = intent.getBooleanExtra(WidgetActions.EXTRA_BACKFILL, false),
            // A wrongly typed extra reads as absent here, and WidgetRoute then falls back to plain Today.
            planId = intent.getStringExtra(WidgetActions.EXTRA_PLAN_ID),
            scheduledAt = intent.getLongExtra(WidgetActions.EXTRA_SCHEDULED_AT, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE },
        )
        intent.removeExtra(WidgetActions.EXTRA_WIDGET_TARGET)
        intent.removeExtra(WidgetActions.EXTRA_PLAN_ID)
        intent.removeExtra(WidgetActions.EXTRA_SCHEDULED_AT)
    }

    private fun authenticate() {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked = true }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Family Health").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build())
    }

    @Suppress("DEPRECATION")
    private fun handleSharedIntent(intent: Intent?) {
        val uris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) { captureMode = CaptureMode(); stage(uris, DocumentSource.SHARE_SHEET); intent?.action = null }
    }

    private fun stage(uris: List<Uri>, source: DocumentSource, pageCount: Int = 1) {
        val requestedMode = captureMode
        busy = true
        lifecycleScope.launch {
            try { uris.forEach { pendingStore.stage(it, source.name, pageCount, requestedMode) }; pending = pendingStore.pending().firstOrNull(); pending?.let { captureMode = it.captureMode; widgetPreferences.rememberCaptureMode(it.captureMode) }; captureVisible = true }
            catch (error: Exception) { message = error.message ?: "The capture could not be saved. Please try again." }
            finally { busy = false }
        }
    }

    private fun scan() {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(30).setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { scannerLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { message = "The scanner is unavailable. Update Google Play services or choose a PDF or image instead." }
    }

    private fun saveCapture(personId: String, type: DocumentType, date: String, title: String, backfill: Boolean, extract: Boolean, dateApproximate: Boolean, datePrecision: DatePrecision) {
        val item = pending ?: return
        lifecycleScope.launch {
            busy = true
            try {
                val bytes = withContext(Dispatchers.IO) { File(item.path).readBytes() }
                import(
                    DocumentImport(
                        personId = personId,
                        type = type,
                        title = title,
                        documentDate = date,
                        documentDateApproximate = dateApproximate,
                        datePrecision = datePrecision,
                        source = DocumentSource.valueOf(item.source),
                        isBackfill = backfill,
                        originalMimeType = item.mime,
                        originalBytes = bytes,
                        pageCount = item.pageCount,
                        episodeId = captureMode.episodeId,
                    ),
                    extract,
                )
            } catch (_: Exception) { busy = false; message = "Could not read the saved capture. The original remains on this phone." }
        }
    }

    private fun import(request: DocumentImport, extract: Boolean) {
        lifecycleScope.launch {
            busy = true
            try {
                when (val result = repository.importDocument(request)) {
                    is DocumentImportResult.Imported -> {
                        // The same chain a bulk import runs per file; extraction below is the capture sheet's own choice.
                        PostCapturePipeline.enqueue(this@MainActivity, result.document.id, result.document.isBackfill, requestExtraction = false)
                        val state = repository.healthState.first()
                        NearDuplicateRules.captureWarning(
                            personId = request.personId,
                            type = request.type,
                            documentDate = request.documentDate,
                            confirmedDocuments = state.documents,
                        )?.let { similar -> captureNearDuplicate = similar }
                        finishPending()
                        if (extract) requestExtraction(result.document)
                    }
                    is DocumentImportResult.Duplicate -> { duplicateRequest = request; duplicate = result.existing }
                }
            } catch (_: Exception) { message = "The record could not be saved. Your staged original is still safe; try again." }
            finally { busy = false }
        }
    }

    private fun finishPending() {
        lifecycleScope.launch { pending?.let { pendingStore.complete(it) }; pending = pendingStore.pending().firstOrNull(); pending?.let { captureMode = it.captureMode; widgetPreferences.rememberCaptureMode(it.captureMode) }; captureVisible = pending != null }
    }

    private fun useExistingDocument(document: HealthDocument) {
        lifecycleScope.launch {
            try {
                duplicateRequest?.episodeId?.let { eventId ->
                    require(document.personId == duplicateRequest?.personId) { "This original belongs to another person. Keep a separate copy for this event." }
                    require(document.episodeId == null || document.episodeId == eventId) { "This record is already linked to another event. Attach it from Health events if you want to move it." }
                    repository.linkDocumentToEvent(document.id, eventId)
                }
                duplicate = null
                finishPending()
            } catch (error: Exception) { message = error.message ?: "Could not link this record." }
        }
    }

    private fun exportEvent(event: HealthEvent, source: HealthRepository) {
        lifecycleScope.launch {
            try {
                val state = source.healthState.first()
                val file = withContext(Dispatchers.IO) { EventArchive.create(state, event.id, File(cacheDir, "exports/event-${event.id}.zip")) }
                shareFile(file, "application/zip")
            } catch (error: Exception) { message = error.message ?: "The event bundle could not be generated." }
        }
    }

    private fun exportClaimPdf(event: HealthEvent, source: HealthRepository) {
        lifecycleScope.launch {
            try {
                val state = source.healthState.first()
                val files = withContext(Dispatchers.IO) {
                    val export = ClaimBundleBuilder.build(state, event.id)
                    val created = ClaimBundlePdf(this@MainActivity).create(export)
                    listOf(created.pdf to "application/pdf", created.csv to "text/csv")
                }
                shareFiles(files)
            } catch (error: Exception) {
                message = error.message ?: "The claim PDF could not be generated."
            }
        }
    }

    private fun requestExtraction(document: HealthDocument) {
        if (!com.familyhealth.app.integration.extraction.ExtractionProviderStore.isReady(this)) { message = getString(R.string.extraction_needs_key); return }
        com.familyhealth.app.integration.extraction.ExtractionWorker.enqueue(this, document.id, document.isBackfill)
        message = if (document.isBackfill) "Queued for reading on Wi-Fi while charging. You will review all extracted fields." else "Queued for reading. You will review all extracted fields."
    }

    /** The model "Read again with stronger model" would use now; null when no AI provider is ready. Reads settings: call off the main thread. */
    private fun strongReadModelId(): String? {
        if (!com.familyhealth.app.integration.extraction.ExtractionProviderStore.isReady(this)) return null
        return com.familyhealth.app.integration.extraction.StrongRead.modelFor(
            com.familyhealth.app.integration.extraction.ExtractionProviderStore(this).provider(),
            com.familyhealth.app.integration.gemini.GeminiSettings(this).modelConfiguration(),
        )
    }

    private fun requestStrongExtraction(document: HealthDocument) {
        if (!com.familyhealth.app.integration.extraction.ExtractionProviderStore.isReady(this)) { message = getString(R.string.extraction_needs_key); return }
        lifecycleScope.launch {
            val queued = try {
                withContext(Dispatchers.IO) {
                    com.familyhealth.app.integration.extraction.ExtractionWorker.enqueueStrongIfIdle(this@MainActivity, document.id, document.isBackfill)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = getString(R.string.review_strong_failed)
                return@launch
            }
            // An earlier run for this document is still queued (it waits for charging); a second request would be dropped.
            if (queued) message = getString(R.string.review_strong_queued)
            else snackbars.showSnackbar(getString(R.string.review_strong_already_waiting))
        }
    }

    private fun shareFile(file: File, mime: String) {
        shareFiles(listOf(file to mime))
    }

    private fun shareFiles(files: List<Pair<File, String>>) {
        try {
            val uris = files.map { (file, _) ->
                FileProvider.getUriForFile(this, "$packageName.files", file)
            }
            val send = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND)
                    .setType(files.single().second)
                    .putExtra(Intent.EXTRA_STREAM, uris.single())
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE)
                    .setType("*/*")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri("Family Health record", uris.first()) }
            startActivity(Intent.createChooser(send, "Share claim bundle"))
        } catch (_: Exception) { message = "This file could not be shared." }
    }

    private fun exportRecords() {
        lifecycleScope.launch {
            try {
                val state = repository.healthState.first()
                val file = withContext(Dispatchers.IO) {
                    FullSpecExport.createZip(state, File(cacheDir, "exports/family-health-export-${java.time.LocalDate.now()}.zip")).zipFile
                        ?: error("Export zip was not created")
                }
                shareFile(file, "application/zip")
            } catch (_: Exception) { message = "Export could not be generated. Please try again." }
        }
    }

    private fun exportRecordsToDrive() {
        lifecycleScope.launch {
            try {
                val state = repository.healthState.first()
                val result = withContext(Dispatchers.IO) { FullSpecDriveExport.upload(state, cacheDir) }
                result.onSuccess { path -> message = "Export uploaded to Drive at $path." }
                    .onFailure { error -> message = error.message ?: "Drive export failed." }
            } catch (_: Exception) { message = "Drive export could not be completed." }
        }
    }
    private fun connectDrive() {
        driveStatus = "Connecting to Google…"
        // Reconnecting is pinned to the account already recorded, so Google cannot switch accounts silently.
        val request = DriveAuthorizationRequests.build(DriveAccountStore(this).email())
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) result.pendingIntent?.let { authorizationLauncher.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
                else acceptAuthorization(result)
            }
            .addOnFailureListener { driveStatus = "Google Drive could not connect. Check OAuth registration, your Google account, and internet connection." }
    }
    private fun acceptAuthorization(result: AuthorizationResult) {
        val token = result.accessToken ?: run { driveStatus = "Google did not return Drive access."; return }
        KeystoreDriveTokenProvider(this).update(token.toCharArray(), System.currentTimeMillis() + 50 * 60_000)
        lifecycleScope.launch {
            try {
                val drive = DriveRestClient(KeystoreDriveTokenProvider(this@MainActivity))
                val rootId = drive.ensureFolder("Family Health", "root")
                (application as HealthApplication).configureDrive(rootId)
                driveStatus = "Connected. Pending documents will upload automatically."
                // Record which Google account this is so later requests and sync writes stay on it. A failure here
                // must not undo the connection: sync pins the account on its first run instead.
                val pinning = runCatching { AccountPinning.pinOrCompare(DriveAccountStore(this@MainActivity)) { drive.aboutUserEmail() } }.getOrNull()
                if (pinning is PinOutcome.NewlyPinned) {
                    FamilySyncStatusStore(this@MainActivity).setPinnedAutomatically(false)
                } else if (pinning is PinOutcome.Different) {
                    driveStatus = "Connected, but this is not the Google account used for family sync. Sync stays on the original account."
                }
            } catch (_: Exception) { driveStatus = "Authorized, but Drive could not create the family folder. Check your connection and reconnect." }
        }
    }
    private fun refreshDriveStatus() {
        val rootId = getSharedPreferences("drive", MODE_PRIVATE).getString("root_id", null) ?: return
        lifecycleScope.launch {
            val provider = KeystoreDriveTokenProvider(this@MainActivity)
            val connected = runCatching { provider.accessToken(); true }.getOrElse {
                GoogleIdentityDriveAuthorizationRefresher(this@MainActivity, provider).refreshWithoutUserInteraction()
            }
            if (connected) {
                (application as HealthApplication).configureDrive(rootId)
                driveStatus = "Connected. Pending documents upload automatically."
            } else {
                driveStatus = "Google authorization is needed. Connect Drive again to resume uploads."
            }
        }
    }
    private fun uploadPending() {
        lifecycleScope.launch {
            try {
                val provider = KeystoreDriveTokenProvider(this@MainActivity)
                provider.accessToken()
                driveStatus = "Uploading pending documents…"
                val drive = DriveRestClient(provider)
                val rootId = drive.ensureFolder("Family Health", "root")
                val service = DriveDocumentService(drive, repository, rootId)
                val state = repository.healthState.first()
                var count = 0
                for (document in state.documents.filter { it.driveState != DriveState.FILED }) {
                    val upload = if (document.driveFileId == null) service.uploadToInbox(document)
                    else InboxUpload(document.driveFileId, drive.ensureFolder("Inbox", rootId))
                    if (document.status == DocumentStatus.CONFIRMED && !upload.alreadyFiled) {
                        val person = state.people.firstOrNull { it.id == document.personId } ?: continue
                        service.fileFromInbox(document, person.name, upload)
                    }
                    count++
                }
                driveStatus = "Upload finished. $count documents saved in Family Health on Drive."
            } catch (_: DriveFailure.AuthorizationRequired) {
                driveStatus = "Google authorization is needed. Connect Drive again to continue."
            } catch (_: Exception) {
                driveStatus = "Upload paused. Local originals are safe. Check your connection and try again."
            }
        }
    }

    private companion object {
        const val APP_LOCK_TIMEOUT_MILLIS = 60_000L

        // The scrims androidx.activity applies behind a 3-button navigation bar by default (EdgeToEdge.DefaultLightScrim and DefaultDarkScrim).
        val NAV_SCRIM_LIGHT = AndroidColor.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val NAV_SCRIM_DARK = AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
