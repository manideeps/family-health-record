package com.familyhealth.app.integration.sync.runtime

import android.content.Context
import android.util.Log
import com.familyhealth.app.integration.drive.DriveAccountStore
import com.familyhealth.app.integration.drive.DriveAuthorizationRefresher
import com.familyhealth.app.integration.drive.DriveRestClient
import com.familyhealth.app.integration.drive.GoogleIdentityDriveAuthorizationRefresher
import com.familyhealth.app.integration.drive.KeystoreDriveTokenProvider
import com.familyhealth.app.integration.sync.FamilyKeyStore
import com.familyhealth.app.integration.sync.checkpoint.CheckpointStore
import com.familyhealth.app.integration.sync.engine.RestoreController
import com.familyhealth.app.integration.sync.engine.SyncLedger
import com.familyhealth.app.integration.sync.transport.DriveSyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransport

/**
 * What [FamilySyncWorker] needs, installed once per process like `DriveUploadRuntime`. `HealthApplication` calls [install]
 * once `repository.initialize()` has finished. Until then [isReady] is false and nothing is scheduled.
 */
object FamilySyncRuntime {
    @Volatile private var dependencies: Dependencies? = null

    /** The process-wide "one run at a time, remember requests made during a run" state. See [SyncRunGate]. */
    val gate = SyncRunGate()

    /**
     * Wires the production pieces. [ledger] returns the repository-backed ledger, or null while there is none; it is
     * called on every run and for [isReady], so it must be cheap. [checkpoints] is the repository side of checkpoint writing
     * and restore (null while there is none).
     */
    fun install(context: Context, ledger: () -> SyncLedger?, checkpoints: () -> CheckpointStore? = { null }) {
        val app = context.applicationContext
        val tokens = KeystoreDriveTokenProvider(app)
        val accounts = DriveAccountStore(app)
        val driveSettings = app.getSharedPreferences(DriveAccountStore.PREFS, Context.MODE_PRIVATE)
        install(
            Dependencies(
                ledger = ledger,
                keys = FamilyKeyStore(app),
                accounts = accounts,
                status = FamilySyncStatusStore(app),
                refresher = GoogleIdentityDriveAuthorizationRefresher(app, tokens, accounts),
                notifier = FamilySyncNotifications(app),
                // A fresh transport per run: it caches folder ids for its lifetime only.
                transport = {
                    val drive = DriveRestClient(tokens)
                    DriveSyncTransport(drive) { driveSettings.getString("root_id", null) ?: drive.ensureFolder("Family Health", "root") }
                },
                followUp = { slot -> FamilySyncScheduler.followUp(app, slot) },
                checkpoints = checkpoints,
                requestSync = { FamilySyncScheduler.syncSoon(app) },
                // Only the exception type: a Drive or database message could carry personal data.
                onCheckpointFailure = { error -> Log.w(TAG, "Checkpoint write failed (${error.javaClass.simpleName}); the next sync retries") },
            ),
        )
    }

    fun install(dependencies: Dependencies) {
        this.dependencies = dependencies
    }

    /** The installed dependencies, or null when `HealthApplication` has not installed them. */
    fun peek(): Dependencies? = dependencies

    /** True when a ledger is installed and a family key exists: the only state in which sync work is scheduled. */
    fun isReady(): Boolean {
        val installed = dependencies ?: return false
        return installed.ledger() != null && installed.keys.hasKey()
    }

    fun uninstall() {
        dependencies = null
    }

    class Dependencies(
        val ledger: () -> SyncLedger?,
        val keys: FamilyKeyStore,
        val accounts: DriveAccountStore,
        val status: FamilySyncStatusStore,
        val refresher: DriveAuthorizationRefresher,
        val notifier: ReconnectNotifier,
        val transport: () -> SyncTransport,
        /** Enqueues the one follow-up run for a request that arrived during a run. The slot alternates 0 and 1. */
        val followUp: (slot: Int) -> Unit = {},
        /** The repository side of checkpoint writing and restore, or null while there is none. */
        val checkpoints: () -> CheckpointStore? = { null },
        /** Requests a normal sync as soon as possible (used once a restore has finished). */
        val requestSync: () -> Unit = {},
        val onCheckpointFailure: (Throwable) -> Unit = {},
    ) {
        /** The join and reinstall restore; one per process so every screen sees the same state. */
        val restore: RestoreController = RestoreController(
            isPending = { status.restorePending },
            clearPending = { status.clearRestorePending() },
            store = checkpoints,
            familyKey = { keys.load()?.key },
            transport = transport,
            requestSync = requestSync,
            refresh = { refresher.refreshWithoutUserInteraction() },
        )

        fun newRunner(): FamilySyncRunner = FamilySyncRunner(
            ledger = ledger,
            familyKey = { keys.load()?.key },
            accounts = accounts,
            status = status,
            transport = transport,
            refresher = refresher,
            notifier = notifier,
            gate = gate,
            onFollowUp = followUp,
            checkpoints = checkpoints,
            onCheckpointFailure = onCheckpointFailure,
        )
    }

    private const val TAG = "FamilySync"
}
