package com.familyhealth.app.platform

import android.content.Context
import android.content.SharedPreferences
import androidx.work.WorkManager
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.integration.claude.ClaudeSettings
import com.familyhealth.app.integration.drive.DriveAccountStore
import com.familyhealth.app.integration.drive.DriveRestClient
import com.familyhealth.app.integration.drive.KeystoreDriveTokenProvider
import com.familyhealth.app.integration.gemini.GeminiSettings
import com.familyhealth.app.integration.security.KeystoreSecretStore
import com.familyhealth.app.integration.sync.FamilyKeyStore
import com.familyhealth.app.integration.sync.runtime.FamilySyncScheduler
import com.familyhealth.app.integration.sync.setup.FamilyLeaveRetirement
import com.familyhealth.app.integration.sync.setup.FamilySyncSetup
import com.familyhealth.app.integration.sync.transport.DriveSyncTransport
import kotlinx.coroutines.runBlocking
import java.io.File

/** Clears local medical data, files and app state. The device display name is kept; the device id is not (see [dropDeviceId]). */
object LocalDataWiper {
    private const val DEVICE_PREFS = DeviceIdentity.PREFS
    private const val DEVICE_ID_KEY = DeviceIdentity.ID_KEY

    private val PREFS_TO_CLEAR = listOf(
        "drive",
        "backup_status",
        "sync_state",
        "family_sync_status",
        "security",
        "gemini_configuration",
        "claude_configuration",
        "extraction_provider",
        "reminder_schedule",
        "reminder_person_preferences",
        "lab_range_notices",
        "iap_schedule_verification",
        "das28_feature",
        "large_text",
        "widget_preferences",
    )

    /** Upper bound on the best-effort "this device id is retired" call made before the family key is discarded. */
    internal const val RETIRE_TIMEOUT_MS = 6_000L

    /**
     * Wipes everything and gives this install a new identity: the device id is dropped (the next process start mints a new
     * one in `HealthApplication`; the caller restarts the app straight after) and, when the phone is in a family, the old
     * id is marked retired in `family.json` first. Blocking: call from a background thread. The retirement is bounded by
     * [RETIRE_TIMEOUT_MS] and never fails the wipe.
     */
    fun wipe(context: Context, database: HealthDatabase) {
        val appContext = context.applicationContext
        val oldDeviceId = appContext.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE).getString(DEVICE_ID_KEY, null)
        cancelBackgroundWork(appContext)
        // Before the secrets go: this needs the family key and the Drive token.
        retireOldDeviceBestEffort(appContext, oldDeviceId)
        database.close()
        appContext.deleteDatabase("family-health.db")
        deleteLocalFiles(appContext)
        clearPreferences(appContext)
        clearSecrets(appContext)
    }

    /**
     * Forgets the device id and keeps the display name. A wiped phone restarts its change log at sequence 1, so it must not
     * reuse the old id: other phones' cursors and the transport's existing chunk names would skip or swallow the new rows
     * (the phone would report "Synced" while its writes went nowhere). Committed synchronously because the process exits
     * right after the wipe. Returns the id that was dropped, or null if there was none.
     */
    internal fun dropDeviceId(devicePrefs: SharedPreferences): String? {
        val old = devicePrefs.getString(DEVICE_ID_KEY, null)
        devicePrefs.edit().remove(DEVICE_ID_KEY).commit()
        return old
    }

    private fun retireOldDeviceBestEffort(context: Context, deviceId: String?) {
        val material = try {
            FamilyKeyStore(context).load()
        } catch (_: Exception) {
            null
        } ?: return
        if (deviceId.isNullOrBlank()) {
            material.wipe()
            return
        }
        try {
            val drive = DriveRestClient(KeystoreDriveTokenProvider(context))
            val drivePrefs = context.getSharedPreferences(DriveAccountStore.PREFS, Context.MODE_PRIVATE)
            val setup = FamilySyncSetup(
                DriveSyncTransport(drive) { drivePrefs.getString("root_id", null) ?: drive.ensureFolder("Family Health", "root") },
            )
            // Wipes the key whatever happens.
            runBlocking { FamilyLeaveRetirement.retireBestEffort(setup, material.key, deviceId, RETIRE_TIMEOUT_MS) }
        } catch (_: Exception) {
            material.wipe()
        }
    }

    private fun cancelBackgroundWork(context: Context) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork("nightly-encrypted-backup")
        workManager.cancelUniqueWork("pending-drive-upload-sweep")
        workManager.cancelUniqueWork("refresh-local-reminders")
        FamilySyncScheduler.cancelAll(context)
    }

    private fun deleteLocalFiles(context: Context) {
        listOf("documents", "pending").forEach { name ->
            File(context.filesDir, name).takeIf(File::exists)?.deleteRecursively()
        }
        File(context.cacheDir, "exports").takeIf(File::exists)?.deleteRecursively()
    }

    private fun clearPreferences(context: Context) {
        // commit(), not apply(): the process exits right after the wipe and an unflushed edit would be lost.
        PREFS_TO_CLEAR.forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        dropDeviceId(context.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE))
    }

    private fun clearSecrets(context: Context) {
        val secrets = KeystoreSecretStore(context)
        secrets.remove("backup_passphrase")
        secrets.remove("gemini_api_key")
        FamilyKeyStore(secrets).clear()
        KeystoreDriveTokenProvider(context).clear()
        GeminiSettings(context).clearApiKey()
        ClaudeSettings(context).clearApiKey()
    }
}
