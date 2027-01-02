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
    private val round = listOf(
        41 to 30,
        14 to 29,
        28 to 37,
        45 to 38,
        34 to 39,
        20 to 32,
        3 to 25,
        5 to 17,
        1 to 10,
        7 to 10
    )

    @Test fun hopsMatchARealRound() {
        var open = first; var at = 24
        assertEquals(10, Mimic.bombsLeft(open))
        for ((bomb, to) in round) {
            open = open and Mimic.bit(bomb).inv()
            val h = Mimic.hops(open, at)
            if (to == at) assertEquals(0L, h) else assertTrue("bombe $bomb", h and Mimic.bit(to) != 0L)
            assertEquals("bombe $bomb", if (to == at) -1 else to, Mimic.jump(open, at))
            at = to
        }
        assertEquals(0, Mimic.bombsLeft(open))
        assertEquals(19, java.lang.Long.bitCount(Mimic.reach(open, at)))
    }

    private fun board(r: Random): Long {
        var o = Mimic.ALL
        while (java.lang.Long.bitCount(o) > Mimic.CELLS - Mimic.HOLES) {
            val t = r.nextInt(Mimic.CELLS)
            if (t != 24) o = o and Mimic.bit(t).inv()
        }
        return o
    }

    @Category(Slow::class) @Test fun safePlansAlwaysHoldAndNeverShrink() {
        val r = Random(11)
        var safe = 0
        var none = 0
        var won = 0
        var area = 0
        var slow = 0L
        val times = ArrayList<Long>()
        val n = 1000
        repeat(n) {
            var open = board(r); var at = 24; var promised = 0
            var t = System.nanoTime()
            var a = Mimic.advise(open, at, trust = false)
            t = System.nanoTime() - t
            slow = maxOf(slow, t)
            times += t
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
                a = Mimic.advise(open, at, trust = false)
            }
            val caught = Mimic.reach(open, at) and Mimic.EDGE == 0L
            if (caught) won++
            if (sure) { assertTrue(caught); assertTrue(java.lang.Long.bitCount(Mimic.reach(open, at)) >= promised) }
        }
        times.sort()
        println(
            "mimic: $n plader, sikre $safe, uden plan $none, fanget $won, areal ${area / safe.toFloat()}, median " +
                "${times[n / 2] / 1000} us, 99% ${times[n * 99 / 100] / 1000} us, max ${slow / 1000} us"
        )
    }

    /** Hopper mimic'en, som den plejer, holder hver sikker plan, og indhegningen bliver aldrig mindre end lovet. */
    @Category(Slow::class) @Test fun usualPlansAlwaysHold() {
        val r = Random(12); var sure = 0; var won = 0; var area = 0; val times = ArrayList<Long>(); val n = 1000
        repeat(n) {
            var open = board(r); var at = 24; var promised = 0; var planned = false
            var running = true
            while (running) {
                val t = System.nanoTime(); val a = Mimic.advise(open, at); if (!planned) times += System.nanoTime() - t
                if (planned) { assertNotNull(a); assertEquals(1f, a!!.chance) }
                running = a != null
                if (a != null) {
                    if (a.chance == 1f) {
                        if (!planned) sure++
                        planned = true
                        assertTrue(a.area >= promised)
                        promised = a.area
                    }
                    open = open and Mimic.bit(a.cell).inv()
                    val to = Mimic.jump(open, at)
                    running = to >= 0
                    if (running) {
                        assertTrue(Mimic.hops(open, at) and Mimic.bit(to) != 0L)
                        at = to
                        running = Mimic.EDGE and Mimic.bit(at) == 0L
                    }
                }
            }
            val caught = Mimic.reach(open, at) and Mimic.EDGE == 0L
            if (caught) { won++; area += java.lang.Long.bitCount(Mimic.reach(open, at)) }
            if (planned) { assertTrue(caught); assertTrue(java.lang.Long.bitCount(Mimic.reach(open, at)) >= promised) }
        }
        times.sort()
        println(
            "mimic: vane: $n plader, sikre $sure, fanget $won, areal ${area / won.toFloat()}, median " +
                "${times[n / 2] / 1000} us, 99% ${times[n * 99 / 100] / 1000} us, max ${times.last() / 1000} us"
        )
        assertTrue("$sure sikre", sure >= n * 98 / 100)
    }

    @Test fun trackerStopsTrustingAfterAnOddJump() {
        val t = MimicTracker(); fun see(o: Long, at: Int) { repeat(2) { t.onReading(MimicScanner.Reading(o, at)) } }
        see(first, 24)
        val open = first and Mimic.bit(41).inv(); see(open, 24); see(open, Mimic.jump(open, 24))
        assertEquals(1, t.asUsual); assertTrue(t.trust)
        // En bombe, hvor der er flere veje at vælge mellem, og mimic'en tager en anden end ventet.
        val at = t.state.at
        val b = (0 until Mimic.CELLS).first { b ->
            b != at &&
                open and Mimic.bit(b) != 0L &&
                java.lang.Long.bitCount(Mimic.hops(open and Mimic.bit(b).inv(), at)) > 1
        }
        val o = open and Mimic.bit(b).inv(); val odd = Mimic.hops(o, at) and Mimic.bit(Mimic.jump(o, at)).inv()
        see(o, at); see(o, java.lang.Long.numberOfTrailingZeros(odd))
        assertEquals(1, t.unusual); assertTrue(!t.trust)
        repeat(3) { t.onReading(MimicScanner.Reading(first, 24)) }   // en ny plade begynder forfra
        assertEquals(0, t.unusual); assertTrue(t.trust)
    }

    @Test fun trackerUsesTheGamesCounter() {
        val t = MimicTracker(); val open = first or Mimic.bit(2)   // et hul mindre end normalt, men stadig 10 bomber
        fun see(o: Long, at: Int, c: Int?, n: Int = 2) { repeat(n) { t.onReading(MimicScanner.Reading(o, at, c)) } }
        see(open, 24, 10); assertEquals(10, t.state.bombs)
        val o = open and Mimic.bit(41).inv(); val to = Mimic.jump(o, 24)
        see(o, 24, 10, 1); see(o, 24, 9); see(o, to, 9); assertEquals(9, t.state.bombs)
        see(o, to, null, 5); assertEquals(9, t.state.bombs)      // ulæselig tæller ændrer intet
        see(o, to, 8, 4); assertEquals(9, t.state.bombs)         // heller ikke et par forkerte
        see(o, to, 9, 1); see(o, to, 8, 5); assertEquals(8, t.state.bombs)
    }

    @Test fun onlyFiveEqualCountsInARowCorrectTheBombs() {
        val t = MimicTracker(); val open = first and Mimic.bit(41).inv(); val at = 24
        fun see(c: Int?, n: Int = 1) { repeat(n) { t.onReading(MimicScanner.Reading(open, at, c)) } }
        see(6, 2); assertEquals(6, t.state.bombs)
        for (c in listOf(5, 4, 5, 7, 4)) see(c)
        assertEquals("fem forskellige fejl", 6, t.state.bombs)
        see(6); see(5, 4); t.onReading(null); see(5)
        assertEquals("ikke hen over et manglende bræt", 6, t.state.bombs)
        see(6); see(5, 4); see(null); see(5)
        assertEquals("ikke hen over en ulæselig tæller", 6, t.state.bombs)
        see(5, 3); assertEquals(6, t.state.bombs)
        see(5); assertEquals("fem ens i træk", 5, t.state.bombs)
        see(5, 5); assertEquals("rettes kun én gang", 5, t.state.bombs)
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

    @Test fun aLeapIsSeenOnceMore() {
        val t = MimicTracker(); repeat(2) { t.onReading(MimicScanner.Reading(first, 24)) }
        val two = java.lang.Long.lowestOneBit(first).let { a ->
            first and a.inv() and java.lang.Long.lowestOneBit(first and a.inv()).inv()
        }
        repeat(2) { t.onReading(MimicScanner.Reading(two, 24)) }
        assertEquals(first, t.state.open)
        assertEquals(two, t.onReading(MimicScanner.Reading(two, 24)).open)
    }

    @Test fun trackerWaitsForTheJump() {
        val t = MimicTracker()
        fun see(o: Long, at: Int, n: Int = 2) { repeat(n) { t.onReading(MimicScanner.Reading(o, at)) } }
        see(first, 24, 1); assertEquals(MimicTracker.Phase.WAITING, t.state.phase)
        see(first, 24, 1); assertEquals(MimicTracker.Phase.PLAY, t.state.phase)
        var open = first; var at = 24
        for ((bomb, to) in round) {
            open = open and Mimic.bit(bomb).inv()
            see(open, at)
            if (to != at) { assertEquals("bombe $bomb", MimicTracker.Phase.MOVING, t.state.phase); see(open, to) }
            assertEquals(
                "bombe $bomb",
                if (to == at) MimicTracker.Phase.CAUGHT else MimicTracker.Phase.PLAY,
                t.state.phase
            )
            assertEquals(to, t.state.at); at = to
        }
        repeat(2) { t.onReading(null) }; assertEquals(MimicTracker.Phase.COVERED, t.state.phase)
        see(first, 24, 3); assertEquals(MimicTracker.Phase.PLAY, t.state.phase)     // ny plade
        // hænger ikke
        see(first and Mimic.bit(41).inv(), 24, 12); assertEquals(MimicTracker.Phase.PLAY, t.state.phase)
    }
}
