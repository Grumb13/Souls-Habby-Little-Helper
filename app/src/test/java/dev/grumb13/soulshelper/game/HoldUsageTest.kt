package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import kotlin.random.Random

/**
 * Bruger løseren Hold aktivt, og er det det værd? Spiller rigtige runder efter forslagene og tæller,
 * hvor tit der byttes til Hold-blokken, og sammenligner med det bedst mulige spil helt UDEN Hold
 * (eksakt værdi uden Hold, beregnet her; Flip All må også bruges uden Hold).
 */
class HoldUsageTest {
    private fun table(t: Int) = SolverTableTest.table(t)

    private fun bestAfter(t: LuckyTable, m: Int, c: Shape, v: FloatArray, masks: IntArray): Float {
        var best = Float.MAX_VALUE
        for (p in 0 until 25) {
            val cov = Board.cover(c, p / 5, p % 5)
            if (cov and m.inv() == 0) continue
            val a = m or cov
            val w = if (Board.count(a) >= t.target) 0f else v[masks.binarySearch(a)]
            best = minOf(best, w)
        }
        return best
    }

    /** Eksakt forventet antal træk fra tomt bræt, hvis man aldrig bruger Hold. */
    private fun noHoldValue(t: LuckyTable): Double {
        val masks = SolverLogicTest().reachable(t.target).apply { sort() }
        val n = masks.size
        val v = FloatArray(n)
        // Flere vendte felter først: alle efterfølgere er allerede beregnet.
        val order = (0 until n).sortedByDescending { Integer.bitCount(masks[it]) }
        for (i in order) {
            val m = masks[i]; var sum = 0f
            for (c in Shape.entries) {
                sum += minOf(1 + bestAfter(t, m, c, v, masks), t.flipAll(Board.count(m)))
            }
            v[i] = sum / 5
        }
        return v[0].toDouble()
    }

    @Category(Slow::class) @Test fun holdIsUsedAndPaysOff() {
        for (target in listOf(20, 25)) {
            val t = table(target); val rng = Random(7)
            var games = 0; var moves = 0; var flips = 0.0; var holdMoves = 0; var putInHold = 0
            repeat(400) {
                var mask = 0; var hold: Shape? = null; var cur = Shape.entries[rng.nextInt(5)]
                var running = true
                while (running) {
                    when (val s = Solver.suggest(mask, cur, hold, target, t)) {
                        Suggestion.Done -> running = false
                        is Suggestion.FlipAll -> { flips += s.tickets / 200.0; running = false }
                        is Suggestion.PutInHold -> { hold = cur; cur = Shape.entries[rng.nextInt(5)]; putInHold++ }
                        is Suggestion.Place -> {
                            if (s.useHold) { hold = cur; holdMoves++ }
                            mask = Board.place(mask, s.shape, s.row, s.col); moves++
                            cur = Shape.entries[rng.nextInt(5)]
                        }
                        else -> error("unexpected $s")
                    }
                }
                games++
            }
            val withHold = (moves + flips) / games
            val without = noHoldValue(t)
            println(("T=$target with Hold=%.3f moves, best without Hold=%.3f, Hold block placed in %.1f %% of moves, " +
                "PutInHold per game=%.2f")
                .format(withHold, without, 100.0 * holdMoves / moves, putInHold.toDouble() / games))
            assertTrue(holdMoves > 0)
            assertTrue(withHold < without)
        }
    }
}
