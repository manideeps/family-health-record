package com.familyhealth.app.data.sync

import com.familyhealth.app.data.local.DoseEventEntity
import com.familyhealth.app.data.local.HealthDao
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent

/** A dose event as the key election sees it: only the immutable fields that order it. */
internal data class DoseContender(val id: String, val loggedAt: Long)

/**
 * Two phones can log the same scheduled slot, or the same request key, before they sync. `dose_events` keeps one row per
 * `idempotencyKey` and one terminal (taken or skipped) row per `terminalSlotKey`, but both events are real and both stay on
 * every phone. What differs is who holds the keys.
 *
 * - Among the events that share a key, the one that sorts first by `(loggedAt, id)` holds the canonical key; every other one
 *   holds `canonicalKey + ":" + its id` (idempotency) or no slot key (terminal slot).
 * - The order uses only immutable fields, so every phone elects the same holder whatever order the events arrive in. A pairwise
 *   comparison with a total order converges: the global minimum always ends up holding the key.
 * - When the holder is removed (an undo), the minimum of the rest takes the key back, the same way on every phone.
 *
 * This object is the pure rule; [DoseEventElection] applies it to the database.
 */
internal object DoseSlotKeys {
    /** The order: earlier `loggedAt` first, then the smaller id. */
    fun beats(a: DoseContender, b: DoseContender): Boolean =
        a.loggedAt < b.loggedAt || (a.loggedAt == b.loggedAt && a.id < b.id)

    /** Whether an incoming event takes a key from [holder], or the key when nobody holds it. */
    fun incomingHolds(incoming: DoseContender, holder: DoseContender?): Boolean = holder == null || beats(incoming, holder)

    /** The event that takes a key over when its holder is gone: the first of [candidates] in the order, or null. */
    fun heir(candidates: List<DoseContender>): DoseContender? =
        candidates.fold(null as DoseContender?) { best, next -> if (best == null || beats(next, best)) next else best }

    /** What a loser's `idempotencyKey` is made of: the canonical key, then its own id. */
    fun loserKey(baseKey: String, id: String): String = "$baseKey:$id"

    /**
     * The canonical key an event's stored key stands for: a loser's key without its own id suffix. A checkpoint carries the
     * stored key, a change carries the key the logging phone used; both name the same canonical key.
     */
    fun baseKey(id: String, idempotencyKey: String): String = idempotencyKey.removeSuffix(":$id")

    /** The terminal slot an event contests: taken or skipped doses of a scheduled slot. A snooze or an unscheduled dose has none. */
    fun slotKey(planId: String, scheduledAt: Long?, action: DoseAction): String? =
        scheduledAt?.takeIf { action != DoseAction.SNOOZED }?.let { "$planId:$it" }

    /** SQL `LIKE` pattern for the keys of the losers of [baseKey]: `baseKey:` and anything after it, wildcards escaped. */
    fun loserKeyPattern(baseKey: String): String =
        baseKey.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + ":%"
}

/** The database side of [DoseSlotKeys]: inserts a dose event and removes one, keeping the key holders elected. */
internal object DoseEventElection {
    private fun DoseEventEntity.contender() = DoseContender(id, loggedAt)

    /**
     * Inserts [event] with the keys the rule gives it, first moving the keys of a holder it beats to that holder's loser form.
     * The row is written with explicit keys (not the ones `DoseEvent.entity()` recomputes), so a loser state survives. A failed
     * insert is an error, never a silent skip: a unique index that is still violated here means the rule above has a hole.
     */
    suspend fun insert(dao: HealthDao, event: DoseEvent) {
        val incoming = DoseContender(event.id, event.loggedAt)
        val baseKey = DoseSlotKeys.baseKey(event.id, event.idempotencyKey)
        var idempotencyKey = baseKey
        dao.doseEventByKey(baseKey)?.let { holder ->
            if (DoseSlotKeys.incomingHolds(incoming, holder.contender())) {
                dao.setDoseIdempotencyKey(holder.id, DoseSlotKeys.loserKey(baseKey, holder.id))
            } else {
                idempotencyKey = DoseSlotKeys.loserKey(baseKey, event.id)
            }
        }
        var terminalSlotKey = DoseSlotKeys.slotKey(event.planId, event.scheduledAt, event.action)
        if (terminalSlotKey != null) {
            dao.terminalDoseEvent(terminalSlotKey)?.let { holder ->
                if (DoseSlotKeys.incomingHolds(incoming, holder.contender())) dao.setDoseTerminalSlotKey(holder.id, null)
                else terminalSlotKey = null
            }
        }
        val row = event.entity().copy(idempotencyKey = idempotencyKey, terminalSlotKey = terminalSlotKey)
        check(dao.insertDoseEvent(row) != -1L) {
            "Dose event ${event.id} could not be stored: key '$idempotencyKey' or slot '$terminalSlotKey' is still held by another event"
        }
    }

    /** Deletes a dose event and gives the keys it held to the event that now sorts first for each of them, if any. */
    suspend fun remove(dao: HealthDao, id: String) {
        val removed = dao.doseEvent(id) ?: return
        dao.deleteDoseEvent(id)
        val baseKey = DoseSlotKeys.baseKey(removed.id, removed.idempotencyKey)
        if (removed.idempotencyKey == baseKey) {
            val candidates = dao.doseEventsWithKeyLike(DoseSlotKeys.loserKeyPattern(baseKey))
                .filter { DoseSlotKeys.baseKey(it.id, it.idempotencyKey) == baseKey && it.idempotencyKey != baseKey }
            DoseSlotKeys.heir(candidates.map { it.contender() })?.let { dao.setDoseIdempotencyKey(it.id, baseKey) }
        }
        val scheduledAt = removed.scheduledAt
        if (removed.terminalSlotKey != null && scheduledAt != null) {
            val candidates = dao.terminalDoseCandidates(removed.planId, scheduledAt)
            DoseSlotKeys.heir(candidates.map { it.contender() })?.let { dao.setDoseTerminalSlotKey(it.id, removed.terminalSlotKey) }
        }
    }
}
