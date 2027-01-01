package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeTest {
    @Test fun linesKeepTheirOwnerAndTimeEvenWhenTwoFinishTogether() {
        val b = PracticeBingo()
        for (i in listOf(1, 2, 3, 4, 5, 10, 15, 20)) b.mark(i, i % 2 == 0, 100L)
        assertEquals(0, Bingo.bingos(b.open))
        b.mark(0, true, 200L)
        assertEquals(2, b.since.count { it == 200L })
        b.mark(0, false, 300L)
        assertTrue(b.mine(0)); assertFalse(b.mine(1))
        assertEquals(2, b.since.count { it == 200L })
        b.reset()
        assertEquals(0, b.open); assertFalse(b.mine(0)); assertTrue(b.since.all { it < 0 })
        for (i in listOf(4, 8, 12, 16, 20)) b.mark(i, false, 400L)
        assertEquals(1, b.since.count { it == 400L })
    }

    @Test fun reportsEvenASwapThatDoesNotMoveTheHero() {
        val tracker = HeroTracker()
        val back = FloatArray(4) { 0.4f }
        tracker.startSynthetic(2, 2, 0, back, 100L)
        tracker.stepLevels(floatArrayOf(0.4f, 1f, 1f, 0.4f), 120L)
        tracker.stepLevels(back, 140L)
        assertEquals(1 to 2, tracker.lastPair)
        assertEquals(0, tracker.state.slot)
        tracker.stepLevels(floatArrayOf(1f, 0.4f, 0.4f, 1f), 160L)
        tracker.stepLevels(back, 180L)
        assertEquals(0 to 3, tracker.lastPair); assertEquals(3, tracker.state.slot)
        tracker.startSynthetic(2, 2, 1, back, 220L)
        assertNull(tracker.lastPair)
        assertEquals(listOf(9, 12, 15), listOf(3, 4, 6).map { HeroTracker.usualSwaps(it) })
    }
}
