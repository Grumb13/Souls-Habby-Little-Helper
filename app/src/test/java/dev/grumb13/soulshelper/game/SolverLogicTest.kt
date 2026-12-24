package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Uafhængig kontrol af tabellen og løseren med appens egne regler ([Board], [Shape]); intet her
 * bruger koden, der lavede tabellen. Tilsammen viser testene: tabellen dækker præcis de brætter, der
 * kan opstå i spillet, og dens tal opfylder den optimale ligning (Bellman). Da hver placering vender
 * mindst ét felt, har ligningen kun én løsning, så tabellen ER det optimale (op til afrunding 1/1024).
 */
class SolverLogicTest {
    private fun table(t: Int) = SolverTableTest.table(t)

    private val covers = IntArray(125) { i -> Board.cover(Shape.entries[i / 25], (i % 25) / 5, i % 5) }

    /** Alle brætter under [target], som lovlige træk fra et tomt bræt kan give. */
    private fun reachable(target: Int): IntArray {
        val seen = BooleanArray(1 shl 25)
        val queue = IntArray(4_000_000)
        var head = 0; var tail = 0
        seen[0] = true; queue[tail++] = 0
        while (head < tail) {
            val m = queue[head++]
            for (c in covers) {
                if (c and m.inv() == 0) continue          // ulovligt: vender intet nyt
                val n = m or c
                if (Board.count(n) >= target || seen[n]) continue
                seen[n] = true; queue[tail++] = n
            }
        }
        return queue.copyOf(tail)
    }

    private fun checkCoverage(target: Int) {
        val t = table(target)
        val reach = reachable(target)
        for (m in reach) if (t.w(m, Shape.H3) == null) fail("T=$target: reachable board $m missing")
        // Samme antal + alle nåbare findes = tabellen indeholder præcis de nåbare brætter.
        assertEquals("T=$target state count", reach.size, t.states)
        // Og hvert bræt i tabellen kan forklares med rigtige placeringer.
        for (i in 0 until t.states step 97) assertTrue(Board.isPossible(t.mask(i)))
    }

    @Test fun tableCoversExactlyReachableBoards20() = checkCoverage(20)
    @Test fun tableCoversExactlyReachableBoards25() = checkCoverage(25)

    /** W(m,h) = gennemsnit over næste blok c af 1 + bedste træk med c eller h. */
    private fun bellman(t: LuckyTable, m: Int, h: Shape): Double {
        var sum = 0.0
        for (c in Shape.entries) {
            var best = Float.MAX_VALUE
            for ((shape, keep) in listOf(c to h, h to c)) for (p in 0 until 25) {
                val cov = Board.cover(shape, p / 5, p % 5)
                if (cov and m.inv() == 0) continue
                best = minOf(best, t.w(m or cov, keep)!!)
            }
            sum += 1 + best
        }
        return sum / 5
    }

    private fun checkBellman(target: Int) {
        val t = table(target); val rng = Random(11)
        var worst = 0.0
        repeat(60_000) {
            val m = if (it == 0) 0 else t.mask(rng.nextInt(t.states))
            for (h in Shape.entries) {
                val err = abs(t.w(m, h)!! - bellman(t, m, h))
                worst = maxOf(worst, err)
                if (err > 0.002) fail("T=$target mask=$m hold=$h table=${t.w(m, h)} bellman=${bellman(t, m, h)}")
            }
        }
        println("T=$target Bellman worst error $worst")
    }

    @Test fun tableIsOptimal20() = checkBellman(20)
    @Test fun tableIsOptimal25() = checkBellman(25)

    /**
     * Midt i en runde og efter forkerte tryk: start fra brætter lavet med tilfældige (dårlige) træk
     * og tilfældig Hold, og spil derfra efter forslagene. Hvert forslag skal være lovligt, have et
     * tal fra tabellen, og i gennemsnit skal det faktiske antal træk passe med tabellens forudsigelse.
     */
    @Test fun recomputesFromAnyMidRoundState() {
        for (target in listOf(20, 25)) {
            val t = table(target); val rng = Random(5)
            var predicted = 0.0; var actual = 0; var starts = 0; var greedyActual = 0
            repeat(4000) {
                var mask = 0
                val wrong = rng.nextInt(1, 6)                 // 1-5 tilfældige træk først
                repeat(wrong) {
                    val sh = Shape.entries[rng.nextInt(5)]
                    val legal = (0 until 25).filter { Board.isValid(mask, sh, it / 5, it % 5) }
                    if (legal.isNotEmpty() && Board.count(mask) < target) { val p = legal.random(rng); mask = Board.place(mask, sh, p / 5, p % 5) }
                }
                if (Board.count(mask) >= target) return@repeat
                val cur = Shape.entries[rng.nextInt(5)]; val hold = Shape.entries[rng.nextInt(5)]
                val first = Solver.suggest(mask, cur, hold, target, t) as Suggestion.Place
                predicted += first.movesLeft!!
                val seed = rng.nextLong()
                actual += play(mask, cur, hold, target, t, Random(seed))
                greedyActual += play(mask, cur, hold, target, null, Random(seed))
                starts++
            }
            val bias = (actual - predicted) / starts
            println("T=$target mid-round starts=$starts predicted=${predicted / starts} exact=${actual.toDouble() / starts} greedy=${greedyActual.toDouble() / starts}")
            assertTrue("T=$target prediction bias $bias", abs(bias) < 0.03)
            assertTrue(actual < greedyActual)
        }
    }

    private fun play(mask0: Int, cur0: Shape, hold0: Shape, target: Int, t: LuckyTable?, rng: Random): Int {
        var mask = mask0; var cur = cur0; var hold = hold0; var n = 0
        while (true) {
            when (val s = Solver.suggest(mask, cur, hold, target, t)) {
                Suggestion.Done -> return n
                is Suggestion.Place -> {
                    assertTrue(Board.isValid(mask, s.shape, s.row, s.col))
                    assertEquals(if (s.useHold) hold else cur, s.shape)
                    if (t != null) assertNotNull(s.movesLeft)
                    if (s.useHold) hold = cur
                    mask = Board.place(mask, s.shape, s.row, s.col); n++
                    cur = Shape.entries[rng.nextInt(5)]
                }
                else -> fail("unexpected $s")
            }
        }
    }

    /** Fejlaflæsning: et bræt, spillet ikke kan lave, giver stadig et lovligt forslag fra tabellen. */
    @Test fun impossibleBoardStillGetsTableAdvice() {
        val center = Board.bit(2, 2)                         // et enkelt vendt felt i midten
        assertFalse(Board.isPossible(center))
        assertEquals(0, Board.core(center))
        val s = Solver.suggest(center, Shape.O, Shape.L, 20, table(20)) as Suggestion.Place
        assertTrue(Board.isValid(center, s.shape, s.row, s.col))
        assertNotNull(s.movesLeft)
        // Hjørnet alene kan L lave (dele uden for brættet tæller ikke).
        assertTrue(Board.isPossible(Board.bit(4, 4)))
    }

    /** Tom Hold midt i en runde: læg altid i Hold først (gratis, og aldrig dårligere). */
    @Test fun emptyHoldMidRoundIsFilledFirst() {
        val mask = Board.place(Board.place(0, Shape.PLUS, 1, 1), Shape.O, 3, 3)
        assertEquals(Suggestion.PutInHold(Shape.T), Solver.suggest(mask, Shape.T, null, 20, table(20)))
    }

    /**
     * Fyldt Hold, der ikke kunne aflæses: aldrig "læg i Hold" (et tryk ville bytte, og næste
     * scanning ville bede om det samme igen, i ring). Kun den aktuelle blok foreslås.
     */
    @Test fun unreadableHoldNeverAsksForHold() {
        val rng = Random(7)
        for (target in listOf(20, 25)) for (i in 0 until 300) {
            var mask = 0
            repeat(rng.nextInt(0, 5)) { mask = Board.place(mask, Shape.entries[rng.nextInt(5)], rng.nextInt(5), rng.nextInt(5)) }
            if (Board.count(mask) >= target) continue
            val cur = Shape.entries[rng.nextInt(5)]
            for (t in listOf(table(target), null)) {
                val s = Solver.suggest(mask, cur, null, target, t, holdUnknown = true)
                assertTrue("$s", s is Suggestion.Place)
                s as Suggestion.Place
                assertFalse(s.useHold)
                assertEquals(cur, s.shape)
                assertTrue(Board.isValid(mask, s.shape, s.row, s.col))
            }
        }
    }

    /** Når den aktuelle blok vinder nu, spildes der ikke et tryk på en tom Hold. */
    @Test fun emptyHoldDoesNotDelayTheWinningMove() {
        // Rækker 0-2 + tre felter i række 3 = 18 vendt. En 3-linje i række 3 når 20 med det samme.
        var mask = 0
        for (r in 0..2) for (c in 0..4) mask = mask or Board.bit(r, c)
        for (c in 0..2) mask = mask or Board.bit(3, c)
        assertTrue(Board.isPossible(mask))
        val s = Solver.suggest(mask, Shape.H3, null, 20)
        assertTrue("$s", s is Suggestion.Place && !s.useHold && Board.count(Board.place(mask, s.shape, s.row, s.col)) >= 20)
        // Kan målet ikke nås nu, er tom Hold stadig først.
        assertTrue(Solver.suggest(0, Shape.H3, null, 20) is Suggestion.PutInHold)
    }

    /** Et fejlaflæst bræt med "nok" vendte felter, som spillet ikke kan lave, er ikke færdigt. */
    @Test fun impossibleBoardIsNotDoneEarly() {
        // 20 vendte felter i rækker 0-3: muligt og færdigt.
        var mask = 0
        for (r in 0 until 4) for (c in 0 until 5) mask = mask or Board.bit(r, c)
        assertTrue(Board.isPossible(mask))
        assertEquals(Suggestion.Done, Solver.suggest(mask, Shape.T, Shape.L, 20, table(20)))
        // Et enkelt vendt felt i midten kan ingen placering lave: med mål 1 tæller det ikke som færdigt.
        val center = Board.bit(2, 2)
        assertFalse(Board.isPossible(center))
        assertTrue(Solver.suggest(center, Shape.T, Shape.L, 1) is Suggestion.Place)
        // Et rigtigt (muligt) felt i hjørnet er færdigt ved mål 1.
        assertEquals(Suggestion.Done, Solver.suggest(Board.bit(4, 4), Shape.T, Shape.L, 1))
    }
}
