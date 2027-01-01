package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Uafhængig kontrol af tabellen og løseren med appens egne regler ([Board], [Shape]); intet her
 * bruger koden, der lavede tabellen. Tilsammen viser testene: tabellen dækker præcis de brætter, der
 * kan opstå i spillet, og dens tal opfylder den optimale ligning (Bellman). Da hver placering vender
 * mindst ét felt, har ligningen kun én løsning, så tabellen ER det optimale (op til afrunding 1/8192).
 */
class SolverLogicTest {
    private fun table(t: Int) = SolverTableTest.table(t)

    private val covers = IntArray(125) { i -> Board.cover(Shape.entries[i / 25], (i % 25) / 5, i % 5) }

    /** Alle brætter under [target], som lovlige træk fra et tomt bræt kan give. */
    internal fun reachable(target: Int): IntArray {
        val seen = BooleanArray(1 shl 25)
        val queue = IntArray(4_000_000)
        var head = 0; var tail = 0
        seen[0] = true; queue[tail++] = 0
        while (head < tail) {
            val m = queue[head++]
            for (c in covers) {
                val n = m or c
                if (c and m.inv() != 0 && Board.count(n) < target && !seen[n]) {
                    seen[n] = true; queue[tail++] = n
                }
            }
        }
        return queue.copyOf(tail)
    }

    private fun checkCoverage(target: Int) {
        val t = table(target)
        val reach = reachable(target).filter { Board.count(it) <= t.stored }
        for (m in reach) if (t.w(m, Shape.H3) == null) fail("T=$target: reachable board $m missing")
        // Samme antal + alle nåbare findes = filen indeholder præcis de nåbare brætter op til [stored].
        assertEquals("T=$target state count", reach.size, t.states)
        // Og hvert bræt i filen kan forklares med rigtige placeringer.
        for (i in 0 until t.states step 97) assertTrue(Board.isPossible(t.mask(i)))
    }

    @Category(Slow::class) @Test fun tableCoversExactlyReachableBoards20() = checkCoverage(20)
    @Category(Slow::class) @Test fun tableCoversExactlyReachableBoards25() = checkCoverage(25)

    /** Målets regnestykke skrevet ud igen, uafhængigt af [LuckyTable]: hvad et nået mål er værd. */
    private fun reward(
        t: LuckyTable,
        m: Int
    ) = t.lineBonus * Board.fullLines(m) + t.tileBonus * (Board.count(m) - t.target)

    /** Det billigste af at lægge [c], lægge [h], eller (mål 25, kisten hentet) Flip All. */
    private fun bestAfter(t: LuckyTable, m: Int, h: Shape, c: Shape): Double {
        var best = if (t.target == 25 && Board.count(m) >= 20) 0.8 * (25 - Board.count(m)) else Double.MAX_VALUE
        for ((shape, keep) in listOf(c to h, h to c)) for (p in 0 until 25) {
            val cov = Board.cover(shape, p / 5, p % 5)
            if (cov and m.inv() == 0) continue
            val a = m or cov
            val dot = if (m and Board.bit(p / 5, p % 5) != 0) t.dotCost else 0f
            val rest = if (Board.count(a) >= t.target) -reward(t, a) else t.w(a, keep)!!
            best = minOf(best, 1.0 + dot + rest)
        }
        return best
    }

    /** W(m,h) = gennemsnit over næste blok c af det billigste: læg c, læg h, eller (mål 25, kisten hentet) Flip All. */
    private fun bellman(t: LuckyTable, m: Int, h: Shape): Double {
        var sum = 0.0
        for (c in Shape.entries) sum += bestAfter(t, m, h, c)
        return sum / 5
    }

    /** Hele spil, så både filen, overgangen og slutspillet (regnet i appen) kontrolleres mod samme ligning. */
    private fun checkBellman(target: Int) {
        val t = table(target); val rng = Random(11)
        var worst = 0.0; val byCount = IntArray(25)
        repeat(150) {
            var m = 0
            while (Board.count(m) < target) {
                t.prepare(m)
                for (h in Shape.entries) {
                    val err = abs(t.w(m, h)!! - bellman(t, m, h))
                    worst = maxOf(worst, err)
                    if (err > 2e-4) fail("T=$target mask=$m hold=$h table=${t.w(m, h)} bellman=${bellman(t, m, h)}")
                }
                byCount[Board.count(m)]++
                var c: Int
                do c = covers[rng.nextInt(125)] while (c and m.inv() == 0)
                m = m or c
            }
        }
        // Og filen alene, bredt: alle brætter, hvor hvert træk ender i filen.
        repeat(60_000) {
            val m = t.mask(rng.nextInt(t.states))
            if (Board.count(m) + 5 > t.stored) return@repeat
            for (h in Shape.entries) worst = maxOf(worst, abs(t.w(m, h)!! - bellman(t, m, h)))
        }
        assertTrue("worst $worst", worst < 2e-4)
        assertTrue(byCount.slice(t.stored + 1 until target).all { it > 0 })
        println("T=$target Bellman worst error $worst")
    }

    @Category(Slow::class) @Test fun tableIsOptimal20() = checkBellman(20)
    @Category(Slow::class) @Test fun tableIsOptimal25() = checkBellman(25)

    /**
     * Midt i en runde og efter forkerte tryk: start fra brætter lavet med tilfældige (dårlige) træk
     * og tilfældig Hold, og spil derfra efter forslagene. Hvert forslag skal være lovligt, have et
     * tal fra tabellen, og i gennemsnit skal det faktiske antal træk passe med tabellens forudsigelse.
     */
    @Category(Slow::class) @Test fun recomputesFromAnyMidRoundState() {
        for (target in listOf(20, 25)) {
            val t = table(target); val rng = Random(5)
            var predicted = 0.0; var actual = 0.0; var starts = 0; var greedyActual = 0.0
            repeat(400) {
                var mask = 0
                val wrong = rng.nextInt(1, 6)                 // 1-5 tilfældige træk først
                repeat(wrong) {
                    val sh = Shape.entries[rng.nextInt(5)]
                    val legal = (0 until 25).filter { Board.isValid(mask, sh, it / 5, it % 5) }
                    if (legal.isNotEmpty() && Board.count(mask) < target) {
                        val p = legal.random(rng)
                        mask = Board.place(mask, sh, p / 5, p % 5)
                    }
                }
                if (Board.count(mask) >= target) return@repeat
                val cur = Shape.entries[rng.nextInt(5)]; val hold = Shape.entries[rng.nextInt(5)]
                predicted += when (val first = Solver.suggest(mask, cur, hold, target, t)) {
                    is Suggestion.Place -> first.movesLeft!!.toDouble()
                    is Suggestion.FlipAll -> first.tickets / 200.0
                    else -> error("unexpected $first")
                }
                val seed = rng.nextLong()
                actual += play(PlayStart(mask, cur, hold), target, t, Random(seed))
                greedyActual += play(PlayStart(mask, cur, hold), target, null, Random(seed))
                starts++
            }
            val bias = (actual - predicted) / starts
            println(
                "T=$target mid-round starts=$starts predicted=${predicted / starts} exact=${actual / starts} " +
                    "greedy=${greedyActual / starts}"
            )
            assertTrue("T=$target prediction bias $bias", abs(bias) < 0.2)
            assertTrue(actual < greedyActual)
        }
    }

    private data class PlayStart(val mask: Int, val cur: Shape, val hold: Shape)

    private fun play(start: PlayStart, target: Int, t: LuckyTable?, rng: Random): Double {
        var mask = start.mask; var cur = start.cur; var hold = start.hold; var n = 0.0
        while (true) {
            when (val s = Solver.suggest(mask, cur, hold, target, t)) {
                Suggestion.Done -> return n
                is Suggestion.FlipAll -> return n + s.tickets / 200.0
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
            repeat(rng.nextInt(0, 5)) {
                mask = Board.place(mask, Shape.entries[rng.nextInt(5)], rng.nextInt(5), rng.nextInt(5))
            }
            if (Board.count(mask) >= 20) continue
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
        assertTrue(
            "$s",
            s is Suggestion.Place && !s.useHold && Board.count(Board.place(mask, s.shape, s.row, s.col)) >= 20
        )
        // Kan målet ikke nås nu, er tom Hold stadig først.
        assertTrue(Solver.suggest(0, Shape.H3, null, 20) is Suggestion.PutInHold)
    }

    /** Mål 25: ét felt tilbage er altid billigst med Flip All, også med tom Hold; aldrig før kisten. */
    @Test fun flipAllOnlyWhenCheaperAndAfterTheChest() {
        val full = (1 shl 25) - 1
        for (cell in 0 until 25) for (hold in listOf(null, Shape.O)) {
            val m = full and (1 shl cell).inv()
            if (Board.isPossible(m))
                assertEquals(Suggestion.FlipAll(160), Solver.suggest(m, Shape.PLUS, hold, 25, table(25)))
        }
        // To felter ved siden af hinanden og en 3-linje: placeringen (200) slår Flip All (320).
        val two = full and (Board.bit(4, 3) or Board.bit(4, 4)).inv()
        assertTrue(Solver.suggest(two, Shape.H3, Shape.O, 25, table(25)) is Suggestion.Place)
        // To hjørner hver for sig kræver mindst to placeringer (400): Flip All (320).
        val corners = full and (Board.bit(0, 0) or Board.bit(4, 4)).inv()
        assertEquals(Suggestion.FlipAll(320), Solver.suggest(corners, Shape.H3, Shape.O, 25, table(25)))
        // Mål 20 foreslår det aldrig, og heller ikke mål 25 før 20 vendte felter.
        val rng = Random(3)
        repeat(60) {
            var m = 0
            while (Board.count(m) < 20) {
                for (t in listOf(
                    20,
                    25
                )) assertFalse(Solver.suggest(m, Shape.L, Shape.PLUS, t, table(t)) is Suggestion.FlipAll)
                var c: Int
                do c = covers[rng.nextInt(125)] while (c and m.inv() == 0)
                m = m or c
            }
        }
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
