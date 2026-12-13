package com.familyhealth.app.integration.sync.checkpoint

/**
 * What a checkpoint restore did on this phone. Counts are per checkpoint entry, so a second restore of the same checkpoint
 * reports everything as [alreadyPresent] or [keptLocal] and [applied] is 0.
 *
 * @property applied entries that changed this phone (a row inserted or replaced by a newer version, an event appended, an undo recorded).
 * @property alreadyPresent entries this phone already held in the same version.
 * @property keptLocal rows where this phone's own version is newer, so the checkpoint's was not used.
 * @property unsupported entries that cannot be applied by this build and were ignored (device-local types, unknown types).
 * @property tombstonesRecorded undo tombstones written to the change log, so a later copy of the dose cannot come back.
 * @property parked entries from the checkpoint's parked list that are waiting in this phone's parked table.
 * @property starterPeopleDiscarded placeholder people ("Me", "Family member", "Child") this phone dropped because nobody had edited them.
 * @property cursors the applied cursors that were raised (own device excluded); an origin whose cursor was already at or above the vector is absent.
 * @property rejectedNewerSchema the checkpoint came from a newer schema than this build understands; nothing was changed.
 */
data class CheckpointRestoreSummary(
    val applied: Int = 0,
    val alreadyPresent: Int = 0,
    val keptLocal: Int = 0,
    val unsupported: Int = 0,
    val tombstonesRecorded: Int = 0,
    val parked: Int = 0,
    val starterPeopleDiscarded: Int = 0,
    val cursors: Map<String, Long> = emptyMap(),
    val rejectedNewerSchema: Boolean = false,
)
