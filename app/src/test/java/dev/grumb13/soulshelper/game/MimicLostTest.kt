package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.experimental.categories.Category
import java.util.Random

/**
 * Prøver alle måder at bruge bomberne på, når mimic'en hopper, som den plejer. Siger [Mimic.advise], at der ingen
 * sikker
 * plan er, skal det være, fordi pladen ikke kan vindes, og ikke fordi planen blev overset.
 */
class MimicLostTest {
    private class Search {
        private val seen = Array(Mimic.BOMBS + 1) { HashSet<Long>() }
        /** Kan mimic'en fanges med [k] bomber? Felter, den ikke kan nå, er ens: ét af dem står for en spildt bombe. */
        fun win(open: Long, at: Int, k: Int): Boolean {
            if (k == 0) return false
            val reach = Mimic.reach(open, at); val out = open and reach.inv()
            var m = (reach and Mimic.bit(at).inv()) or (out and -out)
            var found = false
            while (m != 0L && !found) {
                val o = open and (m and -m).inv(); m = m and (m - 1)
                val n = Mimic.jump(o, at)
                found = n < 0 || (Mimic.EDGE and Mimic.bit(n) == 0L &&
                    seen[k - 1].add(o * Mimic.CELLS + n) && win(o, n, k - 1))
            }
            return found
        }
    }

    @Category(Slow::class) @Test fun noPlanMeansLost() {
        val r = Random(12); var lost = 0; val n = 6000
        repeat(n) { i ->
            var open = Mimic.ALL
            while (java.lang.Long.bitCount(open) > Mimic.CELLS - Mimic.HOLES) {
                val t = r.nextInt(Mimic.CELLS)
                if (t != 24) open = open and Mimic.bit(t).inv()
            }
            val plan = Mimic.jump(open, 24) < 0 || Mimic.advise(open, 24)?.chance == 1f
            if (!plan) lost++
            assertEquals("plade $i open=$open", plan, Mimic.jump(open, 24) < 0 || Search().win(open, 24, Mimic.BOMBS))
        }
        println("mimic-tabt: $n plader, $lost kan ikke vindes, ingen plan overset")
    }
}
