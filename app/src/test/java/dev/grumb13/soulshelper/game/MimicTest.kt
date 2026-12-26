package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/** Mimic Capture: reglerne mod en rigtig runde og løseren mod en mimic, der gør det værste. */
class MimicTest {
    private fun mask(s: String) = s.foldIndexed(0L) { i, m, c -> if (c == 'O') m or Mimic.bit(i) else m }
    private val first = mask("OO.O.OOOOOOOO.OO.O.OO.OOOO..OOO.OOO..OOO.OOO.O.OO")
    /** Aflæst af en optagelse fra spillet: bombe og feltet, mimic'en derefter stod på. */
    private val round = listOf(41 to 30, 14 to 29, 28 to 37, 45 to 38, 34 to 39, 20 to 32, 3 to 25, 5 to 17, 1 to 10, 7 to 10)

    @Test fun hopsMatchARealRound() {
        var open = first; var at = 24
        assertEquals(10, Mimic.bombsLeft(open))
        for ((bomb, to) in round) {
            open = open and Mimic.bit(bomb).inv()
            val h = Mimic.hops(open, at)
            if (to == at) assertEquals(0L, h) else assertTrue("bombe $bomb", h and Mimic.bit(to) != 0L)
            at = to
        }
        assertEquals(0, Mimic.bombsLeft(open))
        assertEquals(19, java.lang.Long.bitCount(Mimic.reach(open, at)))
    }

    private fun board(r: Random): Long {
        var o = Mimic.ALL
        while (java.lang.Long.bitCount(o) > Mimic.CELLS - Mimic.HOLES) { val t = r.nextInt(Mimic.CELLS); if (t != 24) o = o and Mimic.bit(t).inv() }
        return o
    }

    @Category(Slow::class) @Test fun safePlansAlwaysHoldAndNeverShrink() {
        val r = Random(11); var safe = 0; var none = 0; var won = 0; var area = 0; var slow = 0L; val times = ArrayList<Long>(); val n = 1000
        repeat(n) {
            var open = board(r); var at = 24; var promised = 0
            var t = System.nanoTime(); var a = Mimic.advise(open, at); t = System.nanoTime() - t; slow = maxOf(slow, t); times += t
            if (a == null) { none++; return@repeat }
            val sure = a.chance == 1f
            if (sure) { safe++; area += a.area }
            while (a != null) {
                if (sure) { assertEquals(1f, a.chance); assertTrue(a.area >= promised); promised = a.area }
                assertTrue(open and Mimic.bit(a.cell) != 0L && a.cell != at)
                open = open and Mimic.bit(a.cell).inv()
                val h = Mimic.hops(open, at)
                if (h == 0L) break
                val c = (0 until Mimic.CELLS).filter { h and Mimic.bit(it) != 0L }
                at = c[r.nextInt(c.size)]
                a = Mimic.advise(open, at)
            }
            val caught = Mimic.reach(open, at) and Mimic.EDGE == 0L
            if (caught) won++
            if (sure) { assertTrue(caught); assertTrue(java.lang.Long.bitCount(Mimic.reach(open, at)) >= promised) }
        }
        times.sort()
        println("mimic: $n plader, sikre $safe, uden plan $none, fanget $won, areal ${area / safe.toFloat()}, median ${times[n / 2] / 1000} us, 99% ${times[n * 99 / 100] / 1000} us, max ${slow / 1000} us")
    }

    @Test fun realBoardHasASafePlan() {
        val a = Mimic.advise(first, 24)
        println("mimic: rigtig plade $a")
        assertNotNull(a); assertEquals(1f, a!!.chance)
    }

    @Test fun nothingToDo() {
        assertNull(Mimic.advise(first, 0))                       // allerede på kanten
        assertNull(Mimic.advise(Mimic.bit(24), 24))              // fanget
        assertNull(Mimic.advise(first, 24, 0))
    }

    @Test fun trackerWaitsForTheJump() {
        val t = MimicTracker(); fun see(o: Long, at: Int, n: Int = 2) { repeat(n) { t.onReading(MimicScanner.Reading(o, at)) } }
        see(first, 24, 1); assertEquals(MimicTracker.Phase.WAITING, t.state.phase)
        see(first, 24, 1); assertEquals(MimicTracker.Phase.PLAY, t.state.phase)
        var open = first; var at = 24
        for ((bomb, to) in round) {
            open = open and Mimic.bit(bomb).inv()
            see(open, at)
            if (to != at) { assertEquals("bombe $bomb", MimicTracker.Phase.MOVING, t.state.phase); see(open, to) }
            assertEquals("bombe $bomb", if (to == at) MimicTracker.Phase.CAUGHT else MimicTracker.Phase.PLAY, t.state.phase)
            assertEquals(to, t.state.at); at = to
        }
        repeat(2) { t.onReading(null) }; assertEquals(MimicTracker.Phase.COVERED, t.state.phase)
        see(first, 24, 3); assertEquals(MimicTracker.Phase.PLAY, t.state.phase)     // ny plade
        see(first and Mimic.bit(41).inv(), 24, 12); assertEquals(MimicTracker.Phase.PLAY, t.state.phase)   // hænger ikke
    }
}
