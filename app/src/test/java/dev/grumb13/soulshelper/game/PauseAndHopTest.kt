package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Random

class PauseAndHopTest {
    private fun MimicTracker.see(open: Long, at: Int) = repeat(3) { onReading(MimicScanner.Reading(open, at)) }

    /**
     * To bomber, før hoppet er set: så ved vi ikke, hvilket hop der hører til hvilken bombe, og må ikke dømme reglen
     * ude.
     */
    @Test fun twoQuickBombsDoNotBreakTheRule() {
        val r = Random(5); var tried = 0
        repeat(3000) {
            var open = Mimic.ALL
            repeat(Mimic.HOLES) { val t = r.nextInt(Mimic.CELLS); if (t != 24) open = open and Mimic.bit(t).inv() }
            val free = (0 until Mimic.CELLS).filter { it != 24 && open and Mimic.bit(it) != 0L }
            val one = open and Mimic.bit(free[r.nextInt(free.size)]).inv()
            val a = Mimic.jump(one, 24); if (a < 0 || Mimic.EDGE and Mimic.bit(a) != 0L) return@repeat
            val left = free.filter { it != a && one and Mimic.bit(it) != 0L }
            val two = one and Mimic.bit(left[r.nextInt(left.size)]).inv()
            val b = Mimic.jump(two, a); if (b < 0) return@repeat
            val t = MimicTracker()
            t.see(open, 24)
            repeat(2) { t.onReading(MimicScanner.Reading(one, 24)) }
            t.see(two, b)
            tried++
            assertTrue("open=$open one=$one two=$two", t.trust)
        }
        assertTrue(tried > 500)
    }

    /** Rust skal finde de samme planer som Kotlin, også dem den hurtige søgning ikke finder. */
    @Test fun rustAndKotlinAgreeOnHardBoards() {
        assumeTrue(!java.lang.Boolean.getBoolean("souls.noRust"))
        assertTrue("Rust library missing", Native.loaded)
        val before = Native.on; val r = Random(77)
        try {
            repeat(400) { i ->
                var open = Mimic.ALL
                while (java.lang.Long.bitCount(open) > Mimic.CELLS - Mimic.HOLES) {
                    val t = r.nextInt(Mimic.CELLS)
                    if (t != 24) open = open and Mimic.bit(t).inv()
                }
                val bombs = 2 + i % 6
                Native.on = false; val kotlin = Mimic.advise(open, 24, bombs)
                Native.on = true
                assertEquals("open=$open bombs=$bombs", kotlin, Mimic.advise(open, 24, bombs))
            }
        } finally { Native.on = before }
    }

    @Test fun resetForgetsThePlannedBoard() {
        val t = SweetGiftTracker()
        t.planned = SweetGift.Board(List(6) { it }, List(6) { it }, 0L, 0L, false, SweetGift.BarState.CAN_SWAP) to 1
        t.reset()
        assertNull(t.planned)
    }

    /**
     * En fejl i Kotlin, mens Rust spørger, om svaret stadig skal bruges, skal komme tilbage som en fejl og ikke lukke
     * appen.
     */
    @Test(expected = IllegalStateException::class) fun errorWhileAskingComesBack() {
        assumeTrue(!java.lang.Boolean.getBoolean("souls.noRust"))
        assertTrue("Rust library missing", Native.loaded)
        val lines = IntArray(12) { 0 }
        Native.bingo(lines, 16, 8, false, { throw IllegalStateException("test") }, IntArray(16))
    }
}
