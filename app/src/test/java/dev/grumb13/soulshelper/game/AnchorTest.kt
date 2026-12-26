package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Prikken (feltet, spilleren trykker på) skal stå på et uvendt felt, når et lige så godt træk tillader
 * det. Spillet beder om "a tile to flip"; om et tryk på et vendt felt accepteres, er ikke afprøvet.
 * Før 0.3.5 stod prikken på et vendt felt i ca. 12 % af forslagene (ren tie-break i rækkefølge).
 */
class AnchorTest {
    private val covers = IntArray(125) { i -> Board.cover(Shape.entries[i / 25], (i % 25) / 5, i % 5) }

    /** Stillinger fra tilfældige spil fra et tomt bræt. */
    private fun sample(n: Int, target: Int): List<Int> {
        val rnd = Random(7); val out = ArrayList<Int>()
        while (out.size < n) {
            var m = 0
            while (Board.count(m) < target) {
                out += m
                var c: Int
                do c = covers[rnd.nextInt(125)] while (c and m.inv() == 0)
                m = m or c
            }
        }
        return out.take(n)
    }

    private fun flippedDotShare(target: Int): Pair<Int, Int> {
        val table = SolverTableTest.table(target)
        var places = 0; var flippedDot = 0
        val rnd = Random(11)
        for (m in sample(600, target)) {
            val cur = Shape.entries[rnd.nextInt(5)]; val hold = Shape.entries[rnd.nextInt(5)]
            val s = Solver.suggest(m, cur, hold, target, table) as? Suggestion.Place ?: continue
            places++
            if (m and Board.bit(s.row, s.col) != 0) flippedDot++
        }
        return flippedDot to places
    }

    @Category(Slow::class) @Test fun dotRarelyOnFlippedTile() {
        // Tilfældige stillinger (værre end dem, forslagene selv fører til, se PolicyValueTest). De
        // resterende er dem, hvor et uvendt felt ville koste mere end [LuckyTable.dotCost].
        for ((t, pct) in listOf(20 to 3, 25 to 10)) {
            val (bad, places) = flippedDotShare(t)
            println("target $t: dot on flipped tile in $bad of $places")
            assertTrue(places > 300)
            assertTrue("target $t: $bad of $places", bad * 100 < places * pct)
        }
    }
}
