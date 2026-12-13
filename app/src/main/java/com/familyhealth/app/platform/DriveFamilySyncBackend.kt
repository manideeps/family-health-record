package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.integration.drive.DriveAccountStore
import com.familyhealth.app.integration.drive.DriveRestClient
import com.familyhealth.app.integration.drive.GoogleIdentityDriveAuthorizationRefresher
import com.familyhealth.app.integration.drive.KeystoreDriveTokenProvider
import com.familyhealth.app.integration.sync.FamilyKeyStore
import com.familyhealth.app.integration.sync.engine.CheckpointWriter
import com.familyhealth.app.integration.sync.engine.RestoreState
import com.familyhealth.app.integration.sync.runtime.FamilySyncRuntime
import com.familyhealth.app.integration.sync.runtime.FamilySyncScheduler
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusSnapshot
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusStore
import com.familyhealth.app.integration.sync.setup.FamilyDevice
import com.familyhealth.app.integration.sync.setup.FamilyLeaveRetirement
import com.familyhealth.app.integration.sync.setup.FamilySetupOutcome
import com.familyhealth.app.integration.sync.setup.FamilySetupFailure
import com.familyhealth.app.integration.sync.setup.FamilySetupResult
import com.familyhealth.app.integration.sync.setup.FamilySyncSetup
import com.familyhealth.app.integration.sync.transport.DriveSyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The real [FamilySyncBackend]: [FamilySyncSetup] over the Drive transport, the family key in [FamilyKeyStore], and the
 * status flags in [FamilySyncStatusStore]. Nothing here logs, and the passphrase and key only ever live in arrays that are
 * zeroed after use.
 */
class DriveFamilySyncBackend(context: Context) : FamilySyncBackend {
    private val app = context.applicationContext
    private val keys = FamilyKeyStore(app)
    private val accounts = DriveAccountStore(app)
    private val status = FamilySyncStatusStore(app)
    private val devicePrefs = app.getSharedPreferences("device", Context.MODE_PRIVATE)
    private val drivePrefs = app.getSharedPreferences(DriveAccountStore.PREFS, Context.MODE_PRIVATE)

    override fun isSetUp(): Boolean = keys.hasKey()

    override fun accountEmail(): String? = accounts.email()

    override fun deviceName(): String = devicePrefs.getString("name", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_DEVICE_NAME

    override fun snapshot(): FamilySyncStatusSnapshot = status.snapshot()

    override fun snapshots(): Flow<FamilySyncStatusSnapshot> = status.snapshots()

    override suspend fun connect(mode: SetupMode, passphrase: CharArray): SetupResult {
        try {
            val deviceId = devicePrefs.getString("id", null)?.takeIf { it.isNotBlank() }
                ?: return SetupResult.Problem(SetupProblem.OTHER)
            val device = FamilyDevice(deviceId, deviceName())
            return withContext(Dispatchers.IO) {
                var result = attempt(mode, passphrase.copyOf(), device)
                if (result.isAuthRequired() && refreshAuthorization()) {
                    // The stored token had expired and the silent refresh worked: the first attempt wrote nothing, so repeat it.
                    result = attempt(mode, passphrase.copyOf(), device)
                }
                finish(result)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SetupResult.Problem(SetupProblem.OTHER)
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /** [FamilySyncSetup] consumes [passphrase], so every attempt gets its own copy. A fresh transport caches folder ids per attempt. */
    private suspend fun attempt(mode: SetupMode, passphrase: CharArray, device: FamilyDevice): FamilySetupResult {
        val setup = FamilySyncSetup(newTransport())
        return when (mode) {
            SetupMode.SET_UP -> setup.createFamily(passphrase, device)
            SetupMode.JOIN -> setup.joinFamily(passphrase, device)
        }
    }

    private fun newTransport(): DriveSyncTransport {
        val drive = DriveRestClient(KeystoreDriveTokenProvider(app))
        return DriveSyncTransport(drive) { drivePrefs.getString("root_id", null) ?: drive.ensureFolder("Family Health", "root") }
    }

    private suspend fun refreshAuthorization(): Boolean =
        GoogleIdentityDriveAuthorizationRefresher(app, KeystoreDriveTokenProvider(app), accounts).refreshWithoutUserInteraction()

    private fun FamilySetupResult.isAuthRequired(): Boolean =
        this is FamilySetupResult.Failed &&
            (failure as? FamilySetupFailure.Transport)?.failure is SyncTransportFailure.AuthRequired

    /**
     * Saves the key and schedules sync. This part is not cancellable: if the screen goes away (rotation) between Drive
     * accepting this phone and the key being stored, the phone would be a member with no key.
     *
     * - A phone that created the family writes its first checkpoint before this reports Done. If that fails the phone is
     *   still set up: the next sync finds its checkpoint due and writes it.
     * - A phone that joined (or rejoined after a reinstall) is marked restore-pending **before** the key is stored, so no sync
     *   can run on the half-empty database, and then restores in the background (see [RestoreController]).
     */
    private suspend fun finish(result: FamilySetupResult): SetupResult = when (result) {
        is FamilySetupResult.Failed -> SetupResult.Problem(SetupProblem.from(result.failure))
        is FamilySetupResult.Joined -> withContext(NonCancellable) {
            try {
                val created = result.outcome == FamilySetupOutcome.CREATED
                if (created) status.clearRestorePending() else status.setRestorePending()
                keys.save(result.familyId, result.key)
                // It refuses until a ledger is installed; the schedule is also ensured at app start.
                FamilySyncScheduler.ensurePeriodic(app)
                if (created) writeFirstCheckpoint(result.key) else startRestore()
                SetupResult.Done
            } catch (_: Exception) {
                SetupResult.Problem(SetupProblem.OTHER)
            } finally {
                result.wipeKey()
            }
        }
    }

    /** Best effort: any failure is left for the next sync, which finds this device's checkpoint due. */
    private suspend fun writeFirstCheckpoint(key: ByteArray) {
        val store = FamilySyncRuntime.peek()?.checkpoints?.invoke() ?: return
        val deviceId = devicePrefs.getString("id", null)?.takeIf { it.isNotBlank() } ?: return
        try {
            CheckpointWriter(store, newTransport(), key, deviceId).write()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Not fatal: see above.
        }
    }

    /** Runs on the process scope so it outlives the sheet and the screen. A runtime that is not installed yet resumes at its install. */
    private fun startRestore() {
        restoreScope.launch { FamilySyncRuntime.peek()?.restore?.resume(auto = false) }
    }

    override fun restoreState(): Flow<RestoreState> = flow {
        // The runtime is installed once the repository has initialised; wait for it rather than showing nothing forever.
        var dependencies = FamilySyncRuntime.peek()
        while (dependencies == null) {
            delay(RUNTIME_POLL_MS)
            dependencies = FamilySyncRuntime.peek()
        }
        emitAll(dependencies.restore.state)
    }

    override fun resumeRestore(auto: Boolean) {
        restoreScope.launch { FamilySyncRuntime.peek()?.restore?.resume(auto) }
    }

    override fun setPaused(paused: Boolean) {
        status.paused = paused
        if (!paused) FamilySyncScheduler.ensurePeriodic(app)
    }

    override fun confirmAccount() = status.setPinnedAutomatically(false)

    override fun syncNow(): Boolean = FamilySyncScheduler.syncSoon(app)

    override fun leave() {
        // Copy the key before it is forgotten: the retirement below runs after leave() has returned.
        val retireKey = try {
            keys.load()
        } catch (_: Exception) {
            null
        }
        val deviceId = devicePrefs.getString("id", null)?.takeIf { it.isNotBlank() }
        keys.clear()
        FamilySyncScheduler.cancelAll(app)
        // A phone that rejoins later should not come back paused, nor stuck waiting for a restore that will never come.
        status.paused = false
        status.clearRestorePending()
        FamilySyncRuntime.peek()?.restore?.reset()
        if (retireKey == null) return
        if (deviceId == null) {
            retireKey.wipe()
            return
        }
        // Best effort and off the main thread (leave() is called from the UI): the phone has already left locally, so a
        // network failure here changes nothing. The key copy is wiped by the helper whatever happens.
        retireScope.launch {
            try {
                val drive = DriveRestClient(KeystoreDriveTokenProvider(app))
                val setup = FamilySyncSetup(
                    DriveSyncTransport(drive) { drivePrefs.getString("root_id", null) ?: drive.ensureFolder("Family Health", "root") },
                )
                FamilyLeaveRetirement.retireBestEffort(setup, retireKey.key, deviceId)
            } catch (_: Exception) {
                retireKey.wipe()
            }
        }
    }

    private companion object {
        const val DEFAULT_DEVICE_NAME = "This phone"
        const val RUNTIME_POLL_MS = 250L
        val retireScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val restoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
