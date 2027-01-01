package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Præcis værdi (ingen simulering) af at følge [Solver.suggest] fra et tomt bræt: alle stillinger,
 * forslagene fører til, og alle 5 lige sandsynlige næste blokke.
 */
class PolicyValueTest {
    /** Placeringer (Flip All omregnet til billetter/200), hele linjer ved målet, tryk på allerede vendte felter. */
    private class V(val moves: Double, val lines: Double, val dots: Double)

    private fun follow(target: Int): V {
        val table = SolverTableTest.table(target)
        val memo = HashMap<Long, V>()
        fun value(mask: Int, hold: Shape): V = memo.getOrPut(mask.toLong() * 5 + hold.ordinal) {
            var mv = 0.0; var ln = 0.0; var dt = 0.0
            for (cur in Shape.entries) {
                val s = when (val x = Solver.suggest(mask, cur, hold, target, table)) {
                    is Suggestion.FlipAll -> { mv += x.tickets / 200.0; ln += 10; continue }
                    else -> x as Suggestion.Place
                }
                val after = Board.place(mask, s.shape, s.row, s.col)
                val next = if (Board.count(after) >= target) V(0.0, Board.fullLines(after).toDouble(), 0.0)
                    else value(after, if (s.useHold) cur else hold)
                mv += 1 + next.moves; ln += next.lines
                dt += next.dots + if (mask and Board.bit(s.row, s.col) != 0) 1 else 0
            }
            V(mv / 5, ln / 5, dt / 5)
        }
        val all = Shape.entries.map { value(0, it) }
        return V(all.map { it.moves }.average(), all.map { it.lines }.average(), all.map { it.dots }.average())
            .also {
                println(
                    "target $target: moves=%.6f lines=%.4f flippedDots=%.4f states=%d".format(
                        it.moves,
                        it.lines,
                        it.dots,
                        memo.size
                    )
                )
            }
    }

    /**
     * 5,506348 er det mindst mulige (spikes/solver/gen2, LINE = TILE = DOT = 0). Før: 4,16 linjer.
     * Tabellen lover 4,405 linjer og 0,020 vendte prikker; afrundingen bytter lidt af det ene for det andet.
     */
    @Category(Slow::class) @Test fun value20() {
        val v = follow(20)
        assertEquals(5.506348, v.moves, 2e-5)
        assertTrue("lines ${v.lines}", v.lines > 4.39)
        assertTrue("dots ${v.dots}", v.dots < 0.025)
    }

    /** 7,558287 er det mindst mulige med Flip All; uden er det 7,641722. */
    @Category(Slow::class) @Test fun value25() {
        val v = follow(25)
        assertEquals(7.55829, v.moves, 5e-5)
        assertTrue("dots ${v.dots}", v.dots < 0.18)
    }
}
