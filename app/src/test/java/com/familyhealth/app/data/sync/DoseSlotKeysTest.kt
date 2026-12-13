package com.familyhealth.app.data.sync

import com.familyhealth.app.domain.model.DoseAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoseSlotKeysTest {
    private fun contender(id: String, loggedAt: Long) = DoseContender(id, loggedAt)

    @Test
    fun theEarlierLogWinsAndTheSmallerIdBreaksATie() {
        assertTrue(DoseSlotKeys.beats(contender("z", 100), contender("a", 101)))
        assertFalse(DoseSlotKeys.beats(contender("a", 101), contender("z", 100)))
        assertTrue(DoseSlotKeys.beats(contender("a", 100), contender("b", 100)))
        assertFalse(DoseSlotKeys.beats(contender("b", 100), contender("a", 100)))
        assertFalse(DoseSlotKeys.beats(contender("a", 100), contender("a", 100)))
    }

    @Test
    fun anIncomingEventTakesAnUnheldKeyAndOnlyBeatsAHolderItSortsBefore() {
        assertTrue(DoseSlotKeys.incomingHolds(contender("b", 5), null))
        assertTrue(DoseSlotKeys.incomingHolds(contender("b", 5), contender("a", 6)))
        assertFalse(DoseSlotKeys.incomingHolds(contender("b", 5), contender("a", 4)))
    }

    @Test
    fun theHeirOfAKeyIsTheFirstOfTheRestInTheOrder() {
        assertNull(DoseSlotKeys.heir(emptyList()))
        assertEquals("b", DoseSlotKeys.heir(listOf(contender("a", 9), contender("c", 3), contender("b", 3)))?.id)
    }

    @Test
    fun aLosersKeyIsTheCanonicalKeyPlusItsOwnIdAndStripsBackToIt() {
        val key = DoseSlotKeys.loserKey("dose:plan:1:TAKEN", "b-1")
        assertEquals("dose:plan:1:TAKEN:b-1", key)
        assertEquals("dose:plan:1:TAKEN", DoseSlotKeys.baseKey("b-1", key))
        // The holder's own key, or a key that ends with another event's id, is already canonical.
        assertEquals("dose:plan:1:TAKEN", DoseSlotKeys.baseKey("b-1", "dose:plan:1:TAKEN"))
        assertEquals("dose:plan:1:TAKEN:a-1", DoseSlotKeys.baseKey("b-1", "dose:plan:1:TAKEN:a-1"))
    }

    @Test
    fun onlyATakenOrSkippedScheduledDoseHasASlotKey() {
        assertEquals("plan:1000", DoseSlotKeys.slotKey("plan", 1000L, DoseAction.TAKEN))
        assertEquals("plan:1000", DoseSlotKeys.slotKey("plan", 1000L, DoseAction.SKIPPED))
        assertNull(DoseSlotKeys.slotKey("plan", 1000L, DoseAction.SNOOZED))
        assertNull(DoseSlotKeys.slotKey("plan", null, DoseAction.TAKEN))
    }

    @Test
    fun theLoserKeyPatternEscapesLikeWildcards() {
        assertEquals("dose\\_a\\%b\\\\c:%", DoseSlotKeys.loserKeyPattern("dose_a%b\\c"))
    }

    // ---- the rule over a whole arrival order ------------------------------------------------------------------------------

    /** What the database holds per event: its stored key (canonical or loser form) and whether it holds the slot. */
    private class Store {
        class Row(val contender: DoseContender, val base: String, var key: String, var slot: Boolean)
        val rows = mutableListOf<Row>()

        /** The same steps as [DoseEventElection.insert], over lists instead of unique indexes. */
        fun insert(contender: DoseContender, base: String) {
            val incoming = contender
            var key = base
            rows.firstOrNull { it.key == base }?.let { holder ->
                if (DoseSlotKeys.incomingHolds(incoming, holder.contender)) holder.key = DoseSlotKeys.loserKey(base, holder.contender.id) else key = DoseSlotKeys.loserKey(base, incoming.id)
            }
            var slot = true
            rows.firstOrNull { it.slot }?.let { holder ->
                if (DoseSlotKeys.incomingHolds(incoming, holder.contender)) holder.slot = false else slot = false
            }
            check(rows.none { it.key == key } && (!slot || rows.none { it.slot })) { "a unique index would be violated" }
            rows += Row(contender, base, key, slot)
        }

        /** The same steps as [DoseEventElection.remove]. */
        fun remove(id: String) {
            val removed = rows.first { it.contender.id == id }
            rows.remove(removed)
            if (removed.key == removed.base) {
                val heirs = rows.filter { it.base == removed.base && it.key != it.base }
                DoseSlotKeys.heir(heirs.map { it.contender })?.let { heir -> rows.first { it.contender.id == heir.id }.key = removed.base }
            }
            if (removed.slot) {
                DoseSlotKeys.heir(rows.map { it.contender })?.let { heir -> rows.first { it.contender.id == heir.id }.slot = true }
            }
        }

        fun state(): Map<String, Pair<String, Boolean>> = rows.associate { it.contender.id to (it.key to it.slot) }
    }

    private fun <T> permutations(items: List<T>): List<List<T>> =
        if (items.size <= 1) listOf(items) else items.flatMap { head -> permutations(items - head).map { listOf(head) + it } }

    private val three = listOf(contender("a-6", 1_000), contender("b-1", 1_005), contender("c-9", 1_005))

    @Test
    fun threeEventsForOneKeyAndSlotEndInTheSameStateInEveryArrivalOrder() {
        val states = permutations(three).map { order -> Store().also { store -> order.forEach { store.insert(it, "K") } }.state() }
        assertEquals(6, states.size)
        states.forEach { assertEquals(states.first(), it) }
        // The earliest (a-6) holds both keys; the others hold their loser key and no slot.
        assertEquals(
            mapOf("a-6" to ("K" to true), "b-1" to ("K:b-1" to false), "c-9" to ("K:c-9" to false)),
            states.first(),
        )
    }

    @Test
    fun removingTheHolderHandsTheKeysToTheNextEventInEveryArrivalOrder() {
        val states = permutations(three).map { order ->
            Store().also { store -> order.forEach { store.insert(it, "K") }; store.remove("a-6") }.state()
        }
        states.forEach { assertEquals(states.first(), it) }
        assertEquals(mapOf("b-1" to ("K" to true), "c-9" to ("K:c-9" to false)), states.first())
    }

    @Test
    fun removingALoserChangesNothingForTheHolder() {
        val states = permutations(three).map { order ->
            Store().also { store -> order.forEach { store.insert(it, "K") }; store.remove("c-9") }.state()
        }
        states.forEach { assertEquals(states.first(), it) }
        assertEquals(mapOf("a-6" to ("K" to true), "b-1" to ("K:b-1" to false)), states.first())
    }

    @Test
    fun aRemovalBeforeAnArrivalLeavesTheSameStateAsTheArrivalFirst() {
        // b-1 arrives, a-6 arrives and is undone, then c-9 arrives: the same as if a-6 never existed.
        val undoneEarly = Store().also { it.insert(three[1], "K"); it.insert(three[0], "K"); it.remove("a-6"); it.insert(three[2], "K") }
        val neverLogged = Store().also { it.insert(three[2], "K"); it.insert(three[1], "K") }
        assertEquals(neverLogged.state(), undoneEarly.state())
    }

    @Test
    fun aLoserCarriedByACheckpointWithItsStoredKeyStillElectsCorrectly() {
        // A restored phone sees the loser first with its stored key (K:b-1, so base K), then the winner.
        val store = Store()
        store.insert(three[1], DoseSlotKeys.baseKey("b-1", "K:b-1"))
        assertEquals("K" to true, store.state().getValue("b-1"))
        store.insert(three[0], DoseSlotKeys.baseKey("a-6", "K"))
        assertEquals(mapOf("a-6" to ("K" to true), "b-1" to ("K:b-1" to false)), store.state())
    }
}
