package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/** Den eksakte tabel fra assets: startværdi, fuld dækning og simuleret gennemsnit mod grådig. */
class SolverTableTest {
    companion object {
        private val tables = HashMap<Int, LuckyTable>()
        fun table(t: Int) = tables.getOrPut(t) {
            File("src/main/assets/${LuckyTable.asset(t)}").inputStream().use { LuckyTable.read(it) }
        }
    }

    /** Spiller ét spil med fast seed; returnerer antal placeringer (Flip All i placeringer: billetter / 200). */
    private fun play(rng: Random, target: Int, table: LuckyTable?): Double {
        var mask = 0; var hold: Shape? = null; var cur = Shape.entries[rng.nextInt(5)]; var n = 0.0
        while (true) {
            when (val s = Solver.suggest(mask, cur, hold, target, table)) {
                Suggestion.Done -> return n
                is Suggestion.PutInHold -> { hold = cur; cur = Shape.entries[rng.nextInt(5)] }
                is Suggestion.Place -> {
                    if (table != null) assertNotNull("table miss at mask=$mask", s.movesLeft)
                    assertTrue(Board.isValid(mask, s.shape, s.row, s.col))
                    if (s.useHold) hold = cur
                    mask = Board.place(mask, s.shape, s.row, s.col); n++
                    cur = Shape.entries[rng.nextInt(5)]
                }
                is Suggestion.FlipAll -> return n + s.tickets / 200.0
                Suggestion.NoBlock -> error("no block")
            }
        }
    }

    private fun mean(target: Int, table: LuckyTable?, games: Int = 400): Double {
        val rng = Random(7)
        return (1..games).sumOf { play(rng, target, table) } / games
    }

    @Category(Slow::class) @Test fun startValuesMatchExactDp() {
        val e20 = Shape.entries.map { table(20).w(0, it)!! }.average()
        val e25 = Shape.entries.map { table(25).w(0, it)!! }.average()
        // Mål 20: 5,5063 placeringer minus belønningerne for 4,40 linjer og 0,50 ekstra felter.
        val t = table(20)
        assertEquals(5.506348 - 4.4046 * t.lineBonus - 0.5045 * t.tileBonus + 0.0204 * t.dotCost, e20, 1e-3)
        assertEquals(7.558296 + 0.1652 * table(25).dotCost, e25, 1e-3)
    }

    @Category(Slow::class) @Test fun tableBeatsGreedy20() {
        val exact = mean(20, table(20)); val greedy = mean(20, null)
        println("T=20 exact $exact greedy $greedy")
        assertEquals(5.51, exact, 0.2)
        assertTrue(exact < greedy)
    }

    @Category(Slow::class) @Test fun tableBeatsGreedy25() {
        val exact = mean(25, table(25)); val greedy = mean(25, null)
        println("T=25 exact $exact greedy $greedy")
        assertEquals(7.56, exact, 0.2)
        assertTrue(exact < greedy - 0.5)
    }

    @Category(Slow::class) @Test fun recoversAfterNonOptimalMoves() {
        // Brættet efter vilkårlige (grådige) træk skal stadig findes i tabellen.
        val rng = Random(3)
        repeat(60) {
            var mask = 0
            while (Board.count(mask) < 20) {
                val sh = Shape.entries[rng.nextInt(5)]
                val legal = (0 until 25).filter { Board.isValid(mask, sh, it / 5, it % 5) }
                val p = legal[rng.nextInt(legal.size)]
                mask = Board.place(mask, sh, p / 5, p % 5)
                for (h in Shape.entries) assertNotNull("mask=$mask", table(20).w(mask, h))
            }
        }
    }
}
