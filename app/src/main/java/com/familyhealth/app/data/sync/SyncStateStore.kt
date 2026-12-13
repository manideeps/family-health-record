package com.familyhealth.app.data.sync

import android.content.Context
import android.content.SharedPreferences

/**
 * Tracks the acknowledged export cursor and the per-origin applied cursor for sync bundles.
 *
 * Acknowledged cursor: this device's own change-log sequence up to which a peer is known to hold the rows. A manual
 * export never moves it (the file may never be delivered; re-sending is safe because import is idempotent). Only a
 * later transport that confirms delivery (the Drive push, stage S2) calls [acknowledgeExportedThrough].
 *
 * Applied cursor: per origin device, the highest origin sequence this device has processed (applied, ignored on
 * purpose, or parked). Because a row that cannot be applied yet is parked, passing it never loses a change.
 * Before schema v21 the cursor was kept under `applied_seq_<device>` and was set from relayed rows' local sequence
 * numbers, so a stored value can be far above the origin's real sequence and would hide real rows for good. Those keys
 * are never read: the cursor now lives under `applied_origin_seq_<device>` and starts at zero, and the old keys are
 * removed on first use. Starting over is safe because import skips rows the change log already holds and the merge
 * is idempotent.
 */
class SyncStateStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var legacyCursorsDropped = false

    /** Removes the pre-v21 `applied_seq_*` cursors. Idempotent; runs once per store, before the first applied-cursor access. */
    internal fun migrateLegacyCursors() {
        if (legacyCursorsDropped) return
        legacyCursorsDropped = true
        val legacy = preferences.all.keys.filter { it.startsWith(LEGACY_APPLIED_PREFIX) }
        if (legacy.isEmpty()) return
        val editor = preferences.edit()
        legacy.forEach { editor.remove(it) }
        editor.apply()
    }

    fun acknowledgedExportSequence(): Long = preferences.getLong(KEY_ACKED_THROUGH, 0L)

    /** Moves the acknowledged cursor forward only. Call it once delivery of the rows through [sequence] is confirmed. */
    fun acknowledgeExportedThrough(sequence: Long) {
        if (sequence > acknowledgedExportSequence()) {
            preferences.edit().putLong(KEY_ACKED_THROUGH, sequence).apply()
        }
    }

    fun lastAppliedSequence(deviceId: String): Long {
        migrateLegacyCursors()
        return preferences.getLong("$KEY_APPLIED_PREFIX$deviceId", 0L)
    }

    fun lastAppliedByDevice(): Map<String, Long> {
        migrateLegacyCursors()
        return preferences.all
            .mapNotNull { (key, value) ->
                if (!key.startsWith(KEY_APPLIED_PREFIX) || value !is Long) null
                else key.removePrefix(KEY_APPLIED_PREFIX) to value
            }
            .toMap()
    }

    fun markAppliedThrough(deviceId: String, sequence: Long) {
        val current = lastAppliedSequence(deviceId)
        if (sequence > current) {
            preferences.edit().putLong("$KEY_APPLIED_PREFIX$deviceId", sequence).apply()
        }
    }

    /**
     * Raises several applied cursors at once, each to `max(existing, new)`; none ever moves back. One write for the whole map
     * (a checkpoint restore seeds every origin together). An origin whose new value is not above the stored one is left alone.
     */
    fun advanceAppliedCursors(cursors: Map<String, Long>) {
        migrateLegacyCursors()
        var editor: SharedPreferences.Editor? = null
        for ((deviceId, sequence) in cursors) {
            if (sequence > lastAppliedSequence(deviceId)) {
                editor = (editor ?: preferences.edit()).putLong("$KEY_APPLIED_PREFIX$deviceId", sequence)
            }
        }
        editor?.apply()
    }

    fun dualEditNoticeCount(): Int = preferences.getInt(KEY_DUAL_EDIT_NOTICES, 0)

    fun addDualEditNotices(count: Int) {
        if (count <= 0) return
        preferences.edit().putInt(KEY_DUAL_EDIT_NOTICES, dualEditNoticeCount() + count).apply()
    }

    fun clearDualEditNotices() {
        preferences.edit().remove(KEY_DUAL_EDIT_NOTICES).apply()
    }

    private companion object {
        const val PREFS = "sync_state"
        // The pre-S0a key "exported_through_seq" is left unread on purpose: it advanced on export, which could lose a bundle.
        const val KEY_ACKED_THROUGH = "acked_through_seq"
        // Pre-v21 cursors (see the class comment): removed, never read.
        const val LEGACY_APPLIED_PREFIX = "applied_seq_"
        const val KEY_APPLIED_PREFIX = "applied_origin_seq_"
        const val KEY_DUAL_EDIT_NOTICES = "dual_edit_notices"
    }
}
