package com.familyhealth.app.domain.sync

import kotlinx.serialization.Serializable

/** Wire-format constants shared by the sync bundle, its codec and the Room database. */
object SyncFormat {
    /**
     * The Room schema version of this build. The database is declared with this same constant, so a bundle
     * written here is labelled with exactly the schema the writer's rows came from.
     */
    const val CURRENT_SCHEMA_VERSION = 28

    /** Bundles up to this schema logged derived reminder rows (SCHEDULED creations, bare `{state}` patches). */
    const val LAST_SCHEMA_WITH_LOGGED_DERIVED_REMINDERS = 23

    /** The schema version assumed for a v1 bundle, which predates the `schemaVersion` field. */
    const val LEGACY_SCHEMA_VERSION = 20
}

/** Whether this build may apply a bundle written by a build with a different schema. */
object SyncCompatibility {
    /** A bundle from an older or equal schema can be applied; one from a newer schema must wait for an app update. */
    fun canApply(bundleSchema: Int, localSchema: Int): Boolean = bundleSchema <= localSchema
}

@Serializable
data class SyncChangeRecord(
    val sequence: Long,
    val deviceId: String,
    val deviceDisplayName: String,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val fieldPatchJson: String,
    val at: Long,
    val lamport: Long,
)

@Serializable
data class SyncBundle(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val schemaVersion: Int,
    val deviceId: String,
    val deviceDisplayName: String,
    val exportedAt: Long,
    val seqStart: Long,
    val seqEnd: Long,
    val changes: List<SyncChangeRecord>,
) {
    companion object {
        /** 2 adds `schemaVersion`. Version 1 bundles are still read. */
        const val CURRENT_FORMAT_VERSION = 2
        const val LEGACY_FORMAT_VERSION = 1
    }
}

data class SyncExportSummary(
    val changeCount: Int,
    val seqStart: Long,
    val seqEnd: Long,
    val outputFile: java.io.File,
)

data class SyncImportSummary(
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val applied: Int,
    val skippedAlreadyApplied: Int,
    val skippedConflict: Int,
    val skippedUnsupported: Int,
    val dualEditNotices: Int,
    /** Changes stored in the parked table by this import because they cannot be applied yet (retried on later imports). */
    val parked: Int = 0,
    /** The bundle came from a newer schema than this build understands; nothing was changed. */
    val rejectedNewerSchema: Boolean = false,
    /** The bundle was exported by this device; nothing was changed. */
    val ownBundle: Boolean = false,
)
