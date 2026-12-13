package com.familyhealth.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.RepositorySyncLedger
import com.familyhealth.app.domain.logic.DriveUploadGuard
import com.familyhealth.app.integration.sync.runtime.FamilySyncRuntime
import com.familyhealth.app.integration.sync.runtime.FamilySyncScheduler
import com.familyhealth.app.integration.sync.runtime.FamilySyncTriggers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import java.util.concurrent.atomic.AtomicInteger
import com.familyhealth.app.integration.claude.ClaudeApiClient
import com.familyhealth.app.integration.claude.ClaudeExtractionEngine
import com.familyhealth.app.integration.claude.ClaudeSettings
import com.familyhealth.app.integration.extraction.*
import com.familyhealth.app.integration.reminder.*
import com.familyhealth.app.platform.DeviceIdentity
import com.familyhealth.app.platform.ReminderRefreshWorker
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import com.familyhealth.app.integration.gemini.*
import com.familyhealth.app.integration.drive.*
import androidx.work.WorkManager
import com.familyhealth.app.widget.HomeWidgetUpdater
import com.familyhealth.app.domain.model.ReminderState
import com.familyhealth.app.domain.logic.ReminderPersonPreferences
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job


class HealthApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var driveObserverJob: Job? = null
    private var driveTrashObserverJob: Job? = null
    val repository: RoomHealthRepository by lazy {
        val preferences = getSharedPreferences(DeviceIdentity.PREFS, MODE_PRIVATE)
        // A new id after "Delete everything": LocalDataWiper dropped the old one and the app restarted.
        val id = DeviceIdentity.idOrMint(preferences)
        RoomHealthRepository.create(this, id, preferences.getString("name", "This phone") ?: "This phone")
    }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
        // The nightly DB-snapshot backup was retired (nothing could restore it; sync checkpoints cover that). Phones that
        // already scheduled the periodic job stop running it. Cancelling a missing unique work is a harmless no-op.
        WorkManager.getInstance(this).cancelUniqueWork(RETIRED_NIGHTLY_BACKUP_WORK)
        ExtractionRuntime.install(
            repository,
            RoutingDocumentReader(
                { ExtractionProviderStore(this).provider() },
                ClaudeExtractionEngine(ClaudeSettings(this), ClaudeApiClient()),
                ExtractionEngine(GeminiSettings(this), GeminiApiClient()),
            ),
            DocumentInputPreparer(this),
        )
        SearchablePdfRuntime.install(repository, SearchablePdfGenerator(this))
        getSharedPreferences("drive", MODE_PRIVATE).getString("root_id", null)?.let(::configureDrive)
        val reminderScheduler = ReminderAlarmScheduler(this)
        ReminderRuntime.install(repository, reminderScheduler) { getSharedPreferences("device", MODE_PRIVATE).getString("name", "This phone") ?: "This phone" }
        ReminderNotifications.createChannels(this)
        ReminderRefreshWorker.install(this)
        val reminderReconciler = ReminderReconciler(this, getSharedPreferences("reminder_schedule", MODE_PRIVATE), reminderScheduler)
        registerForegroundTrigger()
        applicationScope.launch {
            repository.initialize()
            // After initialize(): the legacy-reminder marker it records must exist before any sync reads the change log.
            installFamilySync()
            repository.healthState.collectLatest { state ->
                val now = System.currentTimeMillis()
                val enabledPersonIds = ReminderPersonPreferences.enabledPersonIds(state.reminderPersonPreferences)
                val liveIds = state.reminders
                    .filter { it.personId in enabledPersonIds }
                    .filter { it.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED, ReminderState.FIRED) }
                    .mapTo(linkedSetOf()) { it.id }
                reminderReconciler.reconcile(liveIds, repository.remindersToSchedule(now, now + TimeUnit.HOURS.toMillis(49)))
                HomeWidgetUpdater.requestUpdateFromApplication(this@HealthApplication)
            }
        }
    }

    /**
     * Installs family sync over the real repository only (the sample preview builds its own throwaway repository and is
     * never passed here), schedules the periodic run when a family key exists, and starts the two app-side triggers: sync
     * soon after local writes (debounced) and a pull when the app comes to the foreground.
     */
    @OptIn(FlowPreview::class)
    private fun installFamilySync() {
        val ledger = RepositorySyncLedger(repository)
        FamilySyncRuntime.install(this, ledger = { ledger }, checkpoints = { ledger })
        FamilySyncScheduler.ensurePeriodic(this)
        val dependencies = checkNotNull(FamilySyncRuntime.peek())
        val status = dependencies.status
        // A restore that was cut short (app killed, no network) resumes once per app start; the worker refuses to run until it is done.
        if (status.restorePending && dependencies.keys.hasKey()) {
            applicationScope.launch { dependencies.restore.resume(auto = true) }
        }
        val triggers = FamilySyncTriggers(
            isReady = FamilySyncRuntime::isReady,
            isSuspended = { status.paused || status.restorePending },
            hasUnsentChanges = { ledger.ownChangesAfter(ledger.acknowledgedSequence(), 1).isNotEmpty() },
            requestSoon = { FamilySyncScheduler.syncSoon(this) },
            clock = System::currentTimeMillis,
        )
        familySyncTriggers = triggers
        // The repository's public change signal is healthState (it re-emits on every change-log, reminder or external
        // revision move). A pull also moves it, which is why onLocalChange only syncs when own rows are unacknowledged.
        applicationScope.launch {
            repository.healthState.debounce(FamilySyncTriggers.LOCAL_CHANGE_DEBOUNCE_MS).collect { triggers.onLocalChange() }
        }
        // The first activity may have started before the runtime was installed; give it its pull now.
        if (startedActivities.get() > 0) triggers.onForeground()
    }

    @Volatile private var familySyncTriggers: FamilySyncTriggers? = null
    private val startedActivities = AtomicInteger(0)

    /** Counts started activities: the 0 -> 1 step is "the app came to the foreground" (no lifecycle-process dependency). */
    private fun registerForegroundTrigger() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedActivities.incrementAndGet() == 1) {
                    // Off the main thread: the readiness check reads the Keystore.
                    familySyncTriggers?.let { triggers -> applicationScope.launch { triggers.onForeground() } }
                }
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities.updateAndGet { maxOf(0, it - 1) }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    fun configureDrive(rootId: String) {
        getSharedPreferences("drive", MODE_PRIVATE).edit().putString("root_id", rootId).apply()
        val tokens = KeystoreDriveTokenProvider(this)
        val drive = DriveRestClient(tokens)
        DriveUploadRuntime.install(
            repository,
            DriveDocumentService(drive, repository, rootId),
            GoogleIdentityDriveAuthorizationRefresher(this, tokens),
        )
        PendingDriveUploadWorker.enqueue(this)
        // Drive just got connected (or the app started with it connected): file any document deleted meanwhile, here or on
        // the other phone, under _Trash.
        DriveTrashWorker.enqueue(this)
        driveTrashObserverJob?.cancel()
        driveTrashObserverJob = applicationScope.launch {
            // A document leaving the list while the app runs is a delete (made here or arrived by sync): sweep again.
            var previous: Set<String>? = null
            repository.healthState.map { state -> state.documents.mapTo(HashSet()) { it.id } }.distinctUntilChanged().collect { ids ->
                val before = previous
                previous = ids
                if (before != null && !ids.containsAll(before)) DriveTrashWorker.enqueue(this@HealthApplication)
            }
        }
        driveObserverJob?.cancel()
        driveObserverJob = applicationScope.launch {
            repository.healthState.map { state -> state.documents.filter { it.status == com.familyhealth.app.domain.model.DocumentStatus.CONFIRMED && it.driveState != com.familyhealth.app.domain.model.DriveState.FILED && DriveUploadGuard.canUpload(it) }.map { it.id } }.distinctUntilChanged().collectLatest { ids ->
                ids.forEach { DriveUploadWorker.enqueue(this@HealthApplication, it) }
            }
        }
    }

    private companion object {
        /** Unique-work name the retired BackupWorker used; kept only so the old periodic job can be cancelled. */
        const val RETIRED_NIGHTLY_BACKUP_WORK = "nightly-encrypted-backup"
    }
}
