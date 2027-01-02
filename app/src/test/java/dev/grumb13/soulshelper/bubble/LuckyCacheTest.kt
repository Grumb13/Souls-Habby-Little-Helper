package dev.grumb13.soulshelper.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tabellen må kun ændres af den kørsel, der bestilte den. */
class LuckyCacheTest {
    private val cache = LuckyCache<String>()
    private var loads = 0

    private fun get(slot: LuckyCache.Slot<String>, target: Int, during: () -> Unit = {}): String? =
        cache.get(slot, target) { loads++; during(); "table $target" }

    @Test fun aLateTableDoesNotComeBackAfterAStop() {
        get(cache.slot, 20) { cache.clear() }
        assertNull(cache.slot.ready)
    }

    @Test fun anOrderFromBeforeTheStopLoadsNothing() {
        val old = cache.slot
        cache.clear()
        assertNull(get(old, 20))
        assertEquals(0, loads)
    }

    @Test fun aLateTableDoesNotReplaceTheNextRuns() {
        val old = cache.slot
        get(old, 20) { cache.clear(); get(cache.slot, 25) }
        assertEquals("table 25", get(cache.slot, 25))
        assertEquals(2, loads)
    }

    @Test fun aNewGoalReplacesTheTable() {
        assertEquals("table 20", get(cache.slot, 20))
        assertEquals("table 25", get(cache.slot, 25))
        assertEquals("table 25", get(cache.slot, 25))
        assertEquals(2, loads)
    }

    @Test fun aFailureBlocksOnlyTheSameRunAndGoal() {
        assertNull(cache.get(cache.slot, 20) { null })
        assertNull(get(cache.slot, 20))
        assertEquals(0, loads)
        assertEquals("table 25", get(cache.slot, 25))
        cache.renew()
        assertEquals("table 20", get(cache.slot, 20))
    }

    @Test fun anOldFailureDoesNotHitTheNextRun() {
        cache.get(cache.slot, 20) { cache.renew(); null }
        assertEquals("table 20", get(cache.slot, 20))
    }

    @Test fun aPauseKeepsAFinishedTable() {
        get(cache.slot, 20)
        val kept = cache.slot
        cache.clear()
        cache.renew(kept)
        assertEquals("table 20", get(cache.slot, 20))
        assertEquals(1, loads)
    }
}
