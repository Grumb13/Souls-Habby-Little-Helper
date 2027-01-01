package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Render-fri Monte Carlo logik-simulator for alle strategiske tools og alle deres indstillinger.
 *
 * Kører tusindvis af komplette spil direkte på JVM (ingen emulator, ingen bitmaps, ingen UI)
 * med fokus på hvert tools konkrete spilmål + hårde invarianter og latenstid (p50/p99/max).
 */
@Category(Slow::class)
class LogicMonteCarloSimTest {

    private fun scale(): Int = System.getProperty("sim.scale")?.toIntOrNull()?.coerceIn(1, 20) ?: 1

    private fun percentile(sorted: LongArray, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = ((sorted.size - 1) * p).roundToInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx] / 1_000_000.0
    }

    private fun fmt(v: Double, dec: Int = 2): String = String.format(Locale.US, "%.${dec}f", v)

    // =========================================================================
    // 1. LUCKY PUZZLE — Fokus: 80% (20 felter) på <= 5 træk / 100% (25 felter)
    // =========================================================================

    private data class LuckyStats(
        val games: Int,
        val avgMoves: Double,
        val avgCostMoves: Double,
        val pctLe5: Double,
        val pctLe6: Double,
        val maxMoves: Int,
        val flipAllCount: Int,
        val holdUses: Int,
        val p50Ms: Double,
        val p99Ms: Double,
        val maxMs: Double,
    )

    private data class LuckyConfig(
        val target: Int,
        val games: Int,
        val seed: Long,
        val skewed: Boolean = false,
        val holdUnknownRate: Double = 0.0,
        val useTable: Boolean = true,
    )

    private inner class LuckyRun(val cfg: LuckyConfig) {
        private val table = if (cfg.useTable) SolverTableTest.table(cfg.target) else null
        private val rng = Random(cfg.seed)
        private val latencies = LongArray(cfg.games * 8)
        private var latCount = 0
        private var sumMoves = 0
        private var sumCost = 0.0
        private var le5 = 0
        private var le6 = 0
        private var maxMoves = 0
        private var flipAlls = 0
        private var holdUses = 0
        private var mask = 0
        private var hold: Shape? = null
        private lateinit var cur: Shape
        private var moves = 0
        private var cost = 0.0
        private var steps = 0
        private var hideHold = false
        private var finished = false
        private var gameIndex = 0

        // Skæv fordeling: færre 5-felters I/PLUS-brikker, flere L/Z/T (stress-test mod uheldige træk).
        private fun nextShape(): Shape {
            if (!cfg.skewed) return Shape.entries[rng.nextInt(Shape.entries.size)]
            val r = rng.nextInt(100)
            return when {
                r < 28 -> Shape.H3
                r < 56 -> Shape.L
                r < 80 -> Shape.O
                r < 90 -> Shape.T
                else -> Shape.PLUS
            }
        }

        fun run(): LuckyStats {
            for (g in 0 until cfg.games) playGame(g)
            val used = latencies.copyOf(latCount).apply { sort() }
            return LuckyStats(
                games = cfg.games,
                avgMoves = sumMoves.toDouble() / cfg.games,
                avgCostMoves = sumCost / cfg.games,
                pctLe5 = 100.0 * le5 / cfg.games,
                pctLe6 = 100.0 * le6 / cfg.games,
                maxMoves = maxMoves,
                flipAllCount = flipAlls,
                holdUses = holdUses,
                p50Ms = percentile(used, 0.50),
                p99Ms = percentile(used, 0.99),
                maxMs = percentile(used, 1.0),
            )
        }

        private fun playGame(g: Int) {
            gameIndex = g
            mask = 0
            hold = null
            cur = nextShape()
            moves = 0
            cost = 0.0
            steps = 0
            finished = false
            while (!finished) step()
            sumMoves += moves
            sumCost += cost
            if (moves <= 5) le5++
            if (moves <= 6) le6++
            if (moves > maxMoves) maxMoves = moves
        }

        private fun step() {
            steps++
            assertTrue("Lucky uendelig løkke (seed=${cfg.seed} game=$gameIndex mask=$mask)", steps <= 40)
            hideHold = hold != null && cfg.holdUnknownRate > 0.0 && rng.nextDouble() < cfg.holdUnknownRate
            val t0 = System.nanoTime()
            val sug = Solver.suggest(mask, cur, if (hideHold) null else hold, cfg.target, table, holdUnknown = hideHold)
            val dt = System.nanoTime() - t0
            if (latCount < latencies.size) latencies[latCount++] = dt

            when (sug) {
                Suggestion.Done -> done()
                is Suggestion.PutInHold -> putInHold()
                is Suggestion.Place -> place(sug)
                is Suggestion.FlipAll -> flipAll(sug)
                Suggestion.NoBlock -> error("NoBlock med gyldig brik")
            }
        }

        private fun done() {
            assertTrue("Done før target=${cfg.target} (count=${Board.count(mask)})", Board.count(mask) >= cfg.target)
            finished = true
        }

        private fun place(sug: Suggestion.Place) {
            assertTrue(
                "Ulovlig placering i Lucky (seed=${cfg.seed} game=$gameIndex)",
                Board.isValid(mask, sug.shape, sug.row, sug.col)
            )
            if (sug.useHold) {
                assertNotNull("useHold uden hold", hold)
                assertEquals(hold, sug.shape)
                hold = cur
                holdUses++
            } else {
                assertEquals(cur, sug.shape)
            }
            mask = Board.place(mask, sug.shape, sug.row, sug.col)
            cur = nextShape()
            moves++
            cost += 1.0
        }

        private fun flipAll(sug: Suggestion.FlipAll) {
            if (hideHold) {
                assertTrue("FlipAll ved holdUnknown må kun ske ved >= 24 felter", Board.count(mask) >= 24)
            }
            flipAlls++
            cost += sug.tickets / 200.0
            finished = true
        }

        private fun putInHold() {
            assertTrue("PutInHold med optaget hold (hideHold=$hideHold)", hold == null || hideHold)
            if (hold == null) {
                hold = cur
                cur = nextShape()
                holdUses++
            } else {
                // I praksis sker PutInHold kun når hold faktisk er tom; ved simuleret hideHold falder vi
                // tilbage.
                val fallback = Solver.suggest(mask, cur, hold, cfg.target, table, holdUnknown = false)
                assertTrue("Fallback skal være Place/Done/FlipAll", fallback !is Suggestion.PutInHold)
                applyFallback(fallback)
            }
        }

        private fun applyFallback(fallback: Suggestion?) {
            when (fallback) {
                is Suggestion.Place -> {
                    if (fallback.useHold) { val tmp = hold; hold = cur; cur = tmp!!; holdUses++ }
                    mask = Board.place(mask, fallback.shape, fallback.row, fallback.col)
                    cur = nextShape(); moves++; cost += 1.0
                }
                is Suggestion.FlipAll -> {
                    flipAlls++; cost += fallback.tickets / 200.0; finished = true
                }
                else -> finished = true
            }
        }
    }

    private fun runLuckySim(cfg: LuckyConfig): LuckyStats = LuckyRun(cfg).run()

    @Test fun simLuckyPuzzleAllSettings() {
        val n80 = 1_000 * scale()
        val n100 = 400 * scale()

        val s80 = runLuckySim(LuckyConfig(target = 20, games = n80, seed = 101L))
        val s80Greedy = runLuckySim(LuckyConfig(target = 20, games = 1_000, seed = 101L, useTable = false))
        val s80Skewed = runLuckySim(LuckyConfig(target = 20, games = 500, seed = 102L, skewed = true))
        val s80Hidden = runLuckySim(LuckyConfig(target = 20, games = 500, seed = 103L, holdUnknownRate = 0.25))
        val s100 = runLuckySim(LuckyConfig(target = 25, games = n100, seed = 201L))

        println("=== SCORECARD: LUCKY PUZZLE ===")
        println(
            "  [80% / 20 felter, exact]   n=${s80.games}  avg=${fmt(s80.avgMoves, 3)} træk  <=5: " +
                "${fmt(s80.pctLe5, 1)}%  <=6: ${fmt(s80.pctLe6, 1)}%  max=${s80.maxMoves}  p99=${fmt(s80.p99Ms, 3)}ms"
        )
        println(
            "  [80% / 20 felter, greedy]  n=${s80Greedy.games}  avg=${fmt(s80Greedy.avgMoves, 3)} træk  <=5: " +
                "${fmt(s80Greedy.pctLe5, 1)}%  <=6: ${fmt(s80Greedy.pctLe6, 1)}%  max=${s80Greedy.maxMoves}"
        )
        println(
            "  [80% skæv fordeling]       n=${s80Skewed.games}  avg=${fmt(s80Skewed.avgMoves, 3)} træk  <=5: " +
                "${fmt(s80Skewed.pctLe5, 1)}%  <=6: ${fmt(s80Skewed.pctLe6, 1)}%"
        )
        println(
            "  [80% holdUnknown 25%]      n=${s80Hidden.games}  avg=${fmt(s80Hidden.avgMoves, 3)} træk  " +
                "flipAll=${s80Hidden.flipAllCount}"
        )
        println(
            "  [100% / 25 felter, exact]  n=${s100.games}  avgCost=${fmt(s100.avgCostMoves, 3)}  " +
                "avgMoves=${fmt(s100.avgMoves, 3)}  flipAll=${s100.flipAllCount}  p99=${fmt(s100.p99Ms, 3)}ms"
        )

        // Hårde fokus-krav:
        // 80% med exact table: teoretisk gns ~5.51 træk, >50% på <= 5 træk, >95% på <= 6 træk, og markant bedre end
        // greedy.
        assertTrue("80% exact avg (${s80.avgMoves}) skal være <= 5.60", s80.avgMoves <= 5.60)
        assertTrue("80% exact skal nå <=5 træk i mindst 48% af spil (var ${s80.pctLe5}%)", s80.pctLe5 >= 48.0)
        assertTrue("80% exact skal nå <=6 træk i mindst 95% af spil (var ${s80.pctLe6}%)", s80.pctLe6 >= 95.0)
        assertTrue(
            "80% exact (${s80.avgMoves}) skal slå greedy (${s80Greedy.avgMoves})",
            s80.avgMoves < s80Greedy.avgMoves - 0.15
        )
        // 100% (25 felter): teoretisk gns ~7.56 træk-ækvivalenter
        assertTrue("100% exact avgCost (${s100.avgCostMoves}) skal være <= 7.80", s100.avgCostMoves <= 7.80)
        assertTrue("Lucky p99 latenstid skal være < 35 ms (var ${s80.p99Ms} ms)", s80.p99Ms < 35.0)
    }

    // =========================================================================
    // 2. MAGIC BINGO — Fokus: MOST_BINGOS (flest på stribe) vs CHEST_4 (4+ kiste)
    // =========================================================================

    private data class BingoStats(
        val goal: Bingo.Goal,
        val games: Int,
        val avgBingosCapped: Double,
        val pct3Plus: Double,
        val pct4Plus: Double,
        val p50Ms: Double,
        val p99Ms: Double,
        val maxMs: Double,
    )

    private fun runBingoSim(goal: Bingo.Goal, games: Int, seed: Long): BingoStats {
        val rng = Random(seed)
        val latencies = LongArray(games * Bingo.TURNS)
        var latCount = 0
        var sumCapped = 0
        var c3 = 0
        var c4 = 0

        for (g in 0 until games) {
            var open = 0
            for (turn in 0 until Bingo.TURNS) {
                val t0 = System.nanoTime()
                val adv = Bingo.advise(open, goal)
                val dt = System.nanoTime() - t0
                if (latCount < latencies.size) latencies[latCount++] = dt
                assertNotNull("Bingo.advise null på tur $turn (open=$open)", adv)
                val cell = adv!!.cell
                assertTrue("Bingo foreslog allerede åbent felt $cell", (open and (1 shl cell)) == 0)
                open = open or (1 shl cell)

                // Spillets tilfældige felt blandt de resterende lukkede felter:
                val closed = IntArray(Bingo.CELLS - Integer.bitCount(open))
                var idx = 0
                for (i in 0 until Bingo.CELLS) if ((open and (1 shl i)) == 0) closed[idx++] = i
                val randCell = closed[rng.nextInt(closed.size)]
                open = open or (1 shl randCell)
            }
            assertEquals("Slutbræt skal have 16 åbne felter", Bingo.OPENED, Integer.bitCount(open))
            val b = Bingo.bingos(open)
            sumCapped += minOf(b, Bingo.TOP)
            if (b >= 3) c3++
            if (b >= 4) c4++
        }

        val used = latencies.copyOf(latCount).apply { sort() }
        return BingoStats(
            goal = goal,
            games = games,
            avgBingosCapped = sumCapped.toDouble() / games,
            pct3Plus = 100.0 * c3 / games,
            pct4Plus = 100.0 * c4 / games,
            p50Ms = percentile(used, 0.50),
            p99Ms = percentile(used, 0.99),
            maxMs = percentile(used, 1.0),
        )
    }

    @Test fun simMagicBingoAllSettings() {
        // 1) Verificér samtlige 300 mulige tur-2-brætter (0 ms opslag) for BEGGE mål:
        for (goal in Bingo.Goal.entries) {
            var checked = 0
            for (a in 0 until Bingo.CELLS) for (b in a + 1 until Bingo.CELLS) {
                val open = (1 shl a) or (1 shl b)
                val adv = Bingo.advise(open, goal)
                assertNotNull("Tur 2 lookup fejlede for goal=$goal a=$a b=$b", adv)
                assertEquals("Tur 2 foreslog åbent felt for goal=$goal a=$a b=$b", 0, open and (1 shl adv!!.cell))
                assertTrue("Ugyldig expected=${adv.expected}", adv.expected > 0f)
                checked++
            }
            assertEquals(300, checked)
        }

        // 2) Simulér hele 8-turs spil for begge mål med identiske tilfældigheds-seeds:
        val n = 80 * scale()
        val most = runBingoSim(Bingo.Goal.MOST_BINGOS, n, seed = 301L)
        val chest = runBingoSim(Bingo.Goal.CHEST_4, n, seed = 301L)

        println("=== SCORECARD: MAGIC BINGO (300/300 tur-2 opslag OK) ===")
        println(
            "  [MOST_BINGOS]  n=${most.games}  avg=${fmt(most.avgBingosCapped, 3)} bingos  >=3: " +
                "${fmt(most.pct3Plus, 1)}%  >=4: ${fmt(most.pct4Plus, 1)}%  p50=${fmt(most.p50Ms, 2)}ms  " +
                    "p99=${fmt(most.p99Ms, 1)}ms  max=${fmt(most.maxMs, 1)}ms"
        )
        println(
            "  [CHEST_4]      n=${chest.games}  avg=${fmt(chest.avgBingosCapped, 3)} bingos  >=3: " +
                "${fmt(chest.pct3Plus, 1)}%  >=4: ${fmt(chest.pct4Plus, 1)}%  p50=${fmt(chest.p50Ms, 2)}ms  " +
                    "p99=${fmt(chest.p99Ms, 1)}ms  max=${fmt(chest.maxMs, 1)}ms"
        )

        // Teoretisk EV for MOST_BINGOS er 3.225; med n=80 er std-fejl ~0.08, så >= 2.95 er meget sikkert.
        assertTrue("MOST_BINGOS avg (${most.avgBingosCapped}) for lav", most.avgBingosCapped >= 2.95)
        assertTrue("CHEST_4 >=4 rate (${chest.pct4Plus}%) for lav", chest.pct4Plus >= 15.0)
    }

    // =========================================================================
    // 3. MIMIC CAPTURE — Fokus: Fangstrate + 100% ubrydelig safe-plan garanti
    // =========================================================================

    private enum class MimicPolicy { RANDOM, ADVERSARIAL_OPEN, EDGE_GREEDY }

    private fun randomMimicBoard(rng: Random, holes: Int = Mimic.HOLES): Pair<Long, Int> {
        val center = 3 * Mimic.N + 3
        val candidates = (0 until Mimic.CELLS).filter { it != center }.shuffled(rng)
        var open = Mimic.ALL
        for (i in 0 until holes) open = open and Mimic.bit(candidates[i]).inv()
        return open to center
    }

    private fun pickMimicHop(open: Long, hops: Long, policy: MimicPolicy, rng: Random): Int {
        val list = ArrayList<Int>()
        var m = hops
        while (m != 0L) {
            list += java.lang.Long.numberOfTrailingZeros(m)
            m = m and (m - 1)
        }
        return when (policy) {
            MimicPolicy.RANDOM -> list[rng.nextInt(list.size)]
            MimicPolicy.ADVERSARIAL_OPEN -> list.maxBy { h ->
                // Vælg det hop der giver flest fortsatte flugtmuligheder / størst reach
                val nextHops = java.lang.Long.bitCount(Mimic.hops(open, h))
                nextHops * 100 + java.lang.Long.bitCount(Mimic.reach(open, h))
            }
            MimicPolicy.EDGE_GREEDY -> list.maxBy { h ->
                val edgeHit = if ((Mimic.EDGE and Mimic.bit(h)) != 0L) 10_000 else 0
                edgeHit + java.lang.Long.bitCount(Mimic.hops(open, h))
            }
        }
    }

    private data class MimicStats(
        val policy: MimicPolicy,
        val games: Int,
        val caught: Int,
        val safePromised: Int,
        val safeBroken: Int,
        val avgArea: Double,
        val avgBombsUsed: Double,
        val p50Ms: Double,
        val p99Ms: Double,
        val maxMs: Double,
    )

    /** Ét spil undervejs: brættet, mimic'ens plads og det, der er sket indtil nu. */
    private class MimicGame(var open: Long, var at: Int) {
        var bombsLeft = Mimic.BOMBS
        var promisedSafe = false
        var escaped = false
    }

    private inner class MimicRun(
        val policy: MimicPolicy,
        val games: Int,
        val seed: Long,
        val holes: Int
    ) {
        private val rng = Random(seed)
        private val latencies = LongArray(games * Mimic.BOMBS)
        private var latCount = 0
        private var caught = 0
        private var safePromised = 0
        private var safeBroken = 0
        private var areaSum = 0
        private var bombsSum = 0
        private var currentG = 0

        fun run(): MimicStats {
            for (g in 0 until games) playGame(g)
            val used = latencies.copyOf(latCount).apply { sort() }
            return MimicStats(
                policy = policy,
                games = games,
                caught = caught,
                safePromised = safePromised,
                safeBroken = safeBroken,
                avgArea = if (caught > 0) areaSum.toDouble() / caught else 0.0,
                avgBombsUsed = if (caught > 0) bombsSum.toDouble() / caught else 0.0,
                p50Ms = percentile(used, 0.50),
                p99Ms = percentile(used, 0.99),
                maxMs = percentile(used, 1.0),
            )
        }

        private fun playGame(g: Int) {
            currentG = g
            val (openStart, atStart) = randomMimicBoard(rng, holes)
            val st = MimicGame(openStart, atStart)
            // Spring brætter over hvor mimic allerede er fanget fra start
            if (Mimic.hops(st.open, st.at) == 0L) {
                caught++
                areaSum += java.lang.Long.bitCount(Mimic.reach(st.open, st.at))
                return
            }
            while (canContinue(st)) mimicStep(st)
            if (mimicCaught(st)) {
                caught++
                areaSum += java.lang.Long.bitCount(Mimic.reach(st.open, st.at))
                bombsSum += (Mimic.BOMBS - st.bombsLeft)
            } else if (st.promisedSafe) {
                safeBroken++
            }
        }

        private fun canContinue(st: MimicGame): Boolean = when {
            st.bombsLeft <= 0 -> false
            st.escaped -> false
            Mimic.hops(st.open, st.at) == 0L -> false
            else -> (Mimic.EDGE and Mimic.bit(st.at)) == 0L
        }

        private fun mimicStep(st: MimicGame) {
            val t0 = System.nanoTime()
            val adv = Mimic.advise(st.open, st.at, st.bombsLeft, trust = false)   // her hopper den tilfældigt
            val dt = System.nanoTime() - t0
            if (latCount < latencies.size) latencies[latCount++] = dt
            if (adv == null) { st.escaped = true; return }

            assertTrue(
                "Mimic foreslog lukket felt eller mimic-felt (seed=$seed g=$currentG)",
                (st.open and Mimic.bit(adv.cell)) != 0L && adv.cell != st.at
            )
            if (adv.chance >= 1f && !st.promisedSafe) {
                st.promisedSafe = true
                safePromised++
            }

            st.open = st.open and Mimic.bit(adv.cell).inv()
            st.bombsLeft--
            val hops = Mimic.hops(st.open, st.at)
            if (hops == 0L) return
            st.at = pickMimicHop(st.open, hops, policy, rng)
            if ((Mimic.EDGE and Mimic.bit(st.at)) != 0L) st.escaped = true
        }

        private fun mimicCaught(st: MimicGame): Boolean =
            !st.escaped && Mimic.hops(st.open, st.at) == 0L && (Mimic.EDGE and Mimic.bit(st.at)) == 0L
    }

    private fun runMimicSim(policy: MimicPolicy, games: Int, seed: Long, holes: Int = Mimic.HOLES): MimicStats =
        MimicRun(policy, games, seed, holes).run()

    @Test fun simMimicCaptureAllAdversaries() {
        val n = 100 * scale()
        val rand = runMimicSim(MimicPolicy.RANDOM, n, seed = 401L)
        val adv = runMimicSim(MimicPolicy.ADVERSARIAL_OPEN, n, seed = 401L)
        val edge = runMimicSim(MimicPolicy.EDGE_GREEDY, n, seed = 401L)
        val stress12 = runMimicSim(MimicPolicy.ADVERSARIAL_OPEN, 30 * scale(), seed = 402L, holes = 12)

        println("=== SCORECARD: MIMIC CAPTURE ===")
        for (s in listOf(rand, adv, edge, stress12)) {
            val rate = 100.0 * s.caught / s.games
            println(
                "  [${s.policy.name.padEnd(16)}] n=${s.games}  fanget=${fmt(rate, 1)}%  " +
                    "safeBroken=${s.safeBroken}/${s.safePromised}  avgArea=${fmt(s.avgArea, 1)}  " +
                        "avgBombs=${fmt(s.avgBombsUsed, 2)}  p50=${fmt(s.p50Ms, 2)}ms  p99=${fmt(s.p99Ms, 1)}ms  " +
                            "max=${fmt(s.maxMs, 1)}ms"
            )
        }

        // HÅRD INVARIANT: Når Mimic.advise() lover chance == 1f, må mimic'en ALDRIG slippe væk!
        assertEquals("SAFE-PLAN BRUDT mod RANDOM!", 0, rand.safeBroken)
        assertEquals("SAFE-PLAN BRUDT mod ADVERSARIAL_OPEN!", 0, adv.safeBroken)
        assertEquals("SAFE-PLAN BRUDT mod EDGE_GREEDY!", 0, edge.safeBroken)
        assertEquals("SAFE-PLAN BRUDT på 12-huls stressbræt!", 0, stress12.safeBroken)

        assertTrue(
            "Mimic fangstrate mod RANDOM for lav (${100.0 * rand.caught / rand.games}%)",
            rand.caught * 100 >= rand.games * 85
        )
        assertTrue(
            "Mimic fangstrate mod ADVERSARIAL for lav (${100.0 * adv.caught / adv.games}%)",
            adv.caught * 100 >= adv.games * 80
        )
    }

    // =========================================================================
    // 4. SWEET GIFT — Fokus: GOLDEN_GATE vs GOLD_ITEMS, Normal vs Golden Board,
    //    allowCrossAxis true/false, 1 vs 2 swaps + eksakt brute-force orakel
    // =========================================================================

    private fun randomSweetBoard(rng: Random, isGolden: Boolean): SweetGift.Board {
        // Realistisk fordeling: 6 kager (typer 0..3) og 6 bolsjer (typer 0..3) så der er både duplikater og enere
        val rowRaw = IntArray(SweetGift.N) { rng.nextInt(4) }
        val colRaw = IntArray(SweetGift.N) { rng.nextInt(4) }
        val rg = SweetGift.canonicalize(rowRaw)
        val cg = SweetGift.canonicalize(colRaw)
        val perm = (0 until SweetGift.CELLS).shuffled(rng)
        var gates = 0L
        var golds = 0L
        if (isGolden) {
            // Golden Board: 0 gates, 2..6 guldfelter (fx 100× Epic Hero Fragments)
            val nGold = 2 + rng.nextInt(5)
            for (i in 0 until nGold) golds = golds or SweetGift.bit(perm[i])
        } else {
            val nGate = 1 + rng.nextInt(3) // 1..3 Golden Gates
            val nGold = 2 + rng.nextInt(4) // 2..5 guldpræmier
            for (i in 0 until nGate) gates = gates or SweetGift.bit(perm[i])
            for (i in nGate until nGate + nGold) golds = golds or SweetGift.bit(perm[i])
        }
        return SweetGift.Board(rg, cg, gates, golds, isGolden = isGolden)
    }

    private fun sweetScoreWith(b: SweetGift.Board, effGoal: SweetGift.Goal): Pair<Int, Int> {
        val g = SweetGift.gateScore36(b.rowGroups, b.colGroups, b.rowCounts, b.colCounts, b.gates)
        val y = SweetGift.goldScore36(b.rowCounts, b.colCounts, b.golds)
        return if (effGoal == SweetGift.Goal.GOLDEN_GATE) g to y else y to g
    }

    private fun sweetBetter(a: Pair<Int, Int>, b: Pair<Int, Int>): Boolean =
        a.first > b.first || (a.first == b.first && a.second > b.second)

    private inner class SweetOracle(
        private val board: SweetGift.Board,
        private val goal: SweetGift.Goal,
        private val swapsLeft: Int,
        private val allowCrossAxis: Boolean
    ) {
        private val effGoal =
            if (board.isGolden || board.gates == 0L) SweetGift.Goal.GOLD_ITEMS else goal

        fun best(): Pair<Int, Int> {
            var best = sweetScoreWith(board, effGoal)
            if (swapsLeft <= 0) return best
            val pairs = swapPairs()
            for (pair in pairs) {
                val b1 = board.withSwap(pair.first, pair.second)
                val s1 = sweetScoreWith(b1, effGoal)
                if (sweetBetter(s1, best)) best = s1
                if (swapsLeft >= 2) best = secondSwapBest(b1, pairs, best)
            }
            return best
        }

        private fun swapPairs(): ArrayList<Pair<Int, Int>> {
            val pairs = ArrayList<Pair<Int, Int>>()
            for (a in 0 until SweetGift.CELLS) {
                for (b in a + 1 until SweetGift.CELLS) {
                    if (!allowCrossAxis && (a / 6 != b / 6 && a % 6 != b % 6)) continue
                    pairs += a to b
                }
            }
            return pairs
        }

        private fun secondSwapBest(
            b1: SweetGift.Board,
            pairs: List<Pair<Int, Int>>,
            best: Pair<Int, Int>
        ): Pair<Int, Int> {
            var cur = best
            for ((c, d) in pairs) {
                val s2 = sweetScoreWith(b1.withSwap(c, d), effGoal)
                if (sweetBetter(s2, cur)) cur = s2
            }
            return cur
        }
    }

    /** Uafhængigt brute-force orakel over samtlige 630 enkeltbytte + 2-bytte (til 100% paritetskontrol). */
    private fun bruteForceBestScore(
        board: SweetGift.Board,
        goal: SweetGift.Goal,
        swapsLeft: Int,
        allowCrossAxis: Boolean
    ): Pair<Int, Int> = SweetOracle(board, goal, swapsLeft, allowCrossAxis).best()

    private data class SweetSimConfig(
        val label: String,
        val isGolden: Boolean,
        val goal: SweetGift.Goal,
        val swaps: Int,
        val cross: Boolean
    )

    private data class OracleCase(
        val isGolden: Boolean,
        val goal: SweetGift.Goal,
        val cross: Boolean,
        val swaps: Int
    )

    private fun oracleCases(): List<OracleCase> =
        listOf(false, true).flatMap { isGolden ->
            SweetGift.Goal.entries.flatMap { goal ->
                listOf(true, false).flatMap { cross ->
                    listOf(1, 2).map { swaps -> OracleCase(isGolden, goal, cross, swaps) }
                }
            }
        }

    private fun checkSweetOracleBoard(rng: Random, c: OracleCase) {
        val b = randomSweetBoard(rng, c.isGolden)
        val plan = SweetGift.solve(b, maxSwaps = c.swaps, goal = c.goal, allowCrossAxis = c.cross)
        var cur = b
        for (sw in plan.swaps) {
            if (!c.cross) {
                assertTrue(
                    "Cross-axis swap forbudt men foreslået: $sw",
                    sw.from / 6 == sw.to / 6 || sw.from % 6 == sw.to % 6,
                )
            }
            cur = cur.withSwap(sw.from, sw.to)
        }
        val gotG = SweetGift.gateScore36(
            cur.rowGroups,
            cur.colGroups,
            cur.rowCounts,
            cur.colCounts,
            cur.gates
        )
        val gotY = SweetGift.goldScore36(cur.rowCounts, cur.colCounts, cur.golds)
        val effGoal = if (b.isGolden || b.gates == 0L) SweetGift.Goal.GOLD_ITEMS else c.goal
        assertEquals(effGoal, plan.effectiveGoal)
        val got = if (effGoal == SweetGift.Goal.GOLDEN_GATE) gotG to gotY else gotY to gotG
        val expected = bruteForceBestScore(b, c.goal, c.swaps, c.cross)
        assertEquals(
            "SweetGift ikke optimal (golden=${c.isGolden} goal=${c.goal} cross=${c.cross} swaps=${c.swaps})",
            expected,
            got
        )
    }

    private fun checkSweetOracle() {
        val oracleRng = Random(501L)
        for (c in oracleCases()) repeat(10) { checkSweetOracleBoard(oracleRng, c) }
    }

    private fun checkSweetDominance() {
        val domRng = Random(599L)
        repeat(2_000 * scale()) {
            val b = randomSweetBoard(domRng, isGolden = false)
            val freePlan = SweetGift.solve(b, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE, allowCrossAxis = true)
            val axisPlan = SweetGift.solve(b, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE, allowCrossAxis = false)
            assertTrue(
                "DOMINANS-FEJL: fri (${freePlan.gateAfter}) < akse (${axisPlan.gateAfter}) på samme bræt!",
                freePlan.gateAfter >= axisPlan.gateAfter - 1e-9,
            )
        }
    }

    private class SweetHits {
        var gateHitsBefore = 0
        var gateHitsAfter = 0
        var goldHitsBefore = 0
        var goldHitsAfter = 0
    }

    private fun sweetConfigs(): List<SweetSimConfig> = listOf(
        SweetSimConfig("Normal | GOLDEN_GATE | 2 swaps | fri", false, SweetGift.Goal.GOLDEN_GATE, 2, true),
        SweetSimConfig("Normal | GOLDEN_GATE | 1 swap  | fri", false, SweetGift.Goal.GOLDEN_GATE, 1, true),
        SweetSimConfig("Normal | GOLD_ITEMS  | 2 swaps | fri", false, SweetGift.Goal.GOLD_ITEMS, 2, true),
        SweetSimConfig("Normal | GOLDEN_GATE | 2 swaps | akse", false, SweetGift.Goal.GOLDEN_GATE, 2, false),
        SweetSimConfig("Golden | GOLDEN_GATE->GOLD | 2 swaps", true, SweetGift.Goal.GOLDEN_GATE, 2, true),
        SweetSimConfig("Golden | GOLD_ITEMS  | 2 swaps | fri", true, SweetGift.Goal.GOLD_ITEMS, 2, true),
    )

    private fun simulateSweetGame(
        cfg: SweetSimConfig,
        rng: Random,
        latencies: LongArray,
        i: Int,
        hits: SweetHits
    ) {
        val b = randomSweetBoard(rng, cfg.isGolden)
        val t0 = System.nanoTime()
        val plan = SweetGift.solve(b, maxSwaps = cfg.swaps, goal = cfg.goal, allowCrossAxis = cfg.cross)
        latencies[i] = System.nanoTime() - t0
        assertTrue("For mange swaps: ${plan.swaps.size}", plan.swaps.size <= cfg.swaps)
        assertTrue(
            "Plan må aldrig forværre hovedmålet",
            if (plan.effectiveGoal == SweetGift.Goal.GOLDEN_GATE) plan.gateAfter >= plan.gateBefore - 1e-9
            else plan.goldAfter >= plan.goldBefore - 1e-9,
        )
        var after = b
        for (sw in plan.swaps) after = after.withSwap(sw.from, sw.to)
        sweetModelBDraw(b, after, rng, hits)
    }

    private fun sweetModelBDraw(b: SweetGift.Board, after: SweetGift.Board, rng: Random, hits: SweetHits) {
        // Model B trækning: vælg tilfældig kage-slot (0..5) og tilfældigt bolsje-slot (0..5)
        val drawnRowGroup = b.rowGroups[rng.nextInt(SweetGift.N)]
        val drawnColGroup = b.colGroups[rng.nextInt(SweetGift.N)]
        var hitGateB = false
        var hitGateA = false
        for (r in 0 until SweetGift.N) {
            if (b.rowGroups[r] != drawnRowGroup) continue
            for (c in 0 until SweetGift.N) {
                if (b.colGroups[c] != drawnColGroup) continue
                val bit = SweetGift.bit(SweetGift.cell(r, c))
                if ((b.gates and bit) != 0L) hitGateB = true
                if ((after.gates and bit) != 0L) hitGateA = true
                if ((b.golds and bit) != 0L) hits.goldHitsBefore++
                if ((after.golds and bit) != 0L) hits.goldHitsAfter++
            }
        }
        if (hitGateB) hits.gateHitsBefore++
        if (hitGateA) hits.gateHitsAfter++
    }

    private fun runSweetConfig(cfg: SweetSimConfig, n: Int) {
        // Identisk seed for alle Normal-brætter (600L) og alle Golden-brætter (700L) -> eksakt 1:1 sammenligning!
        val rng = Random(if (cfg.isGolden) 700L else 600L)
        val latencies = LongArray(n)
        val hits = SweetHits()
        for (i in 0 until n) simulateSweetGame(cfg, rng, latencies, i, hits)
        latencies.sort()
        val gBefore = 100.0 * hits.gateHitsBefore / n
        val gAfter = 100.0 * hits.gateHitsAfter / n
        val yBefore = hits.goldHitsBefore.toDouble() / n
        val yAfter = hits.goldHitsAfter.toDouble() / n
        println(
            "  [${cfg.label.padEnd(36)}] n=$n  Gate: ${fmt(gBefore, 1)}% -> ${fmt(gAfter, 1)}%  GoldEV: " +
                "${fmt(yBefore, 2)} -> ${fmt(yAfter, 2)}  p99=${fmt(percentile(latencies, 0.99), 3)}ms  " +
                    "max=${fmt(percentile(latencies, 1.0), 3)}ms",
        )
        if (!cfg.isGolden && cfg.goal == SweetGift.Goal.GOLDEN_GATE) {
            val minLift = if (cfg.swaps >= 2 && cfg.cross) 10.0 else 5.0
            assertTrue(
                "Golden Gate rate skal stige markant (${gBefore}% -> ${gAfter}%)",
                gAfter > gBefore + minLift
            )
        } else {
            assertTrue("Gold EV skal stige markant (${yBefore} -> ${yAfter})", yAfter > yBefore + 0.20)
        }
        assertTrue(
            "SweetGift p99 skal være < 50 ms (var ${percentile(latencies, 0.99)} ms)",
            percentile(latencies, 0.99) < 50.0
        )
    }

    @Test fun simSweetGiftAllSettingsAndOracle() {
        // 1) Eksakt brute-force orakel-kontrol på 80 tilfældige brætter på tværs af alle indstillinger:
        checkSweetOracle()

        // 2) Samme bræt-dominans-invariant: fri (allowCrossAxis=true) MÅ ALDRIG være dårligere end kun-akse på samme
        // bræt!
        checkSweetDominance()

        // 3) Storskala Monte Carlo (parret med SAMME seed pr. bræt-type, så indstillinger sammenlignes 1:1 uden støj):
        val n = 3_000 * scale()
        println("=== SCORECARD: SWEET GIFT (100% brute-force paritet + 100% fri>=akse dominans) ===")
        for (cfg in sweetConfigs()) runSweetConfig(cfg, n)
    }

    companion object {
        @JvmStatic fun main(args: Array<String>) {
            val t = LogicMonteCarloSimTest()
            val which = args.toSet().ifEmpty { setOf("lucky", "sweet", "bingo", "mimic") }
            if ("lucky" in which) {
                val s = System.currentTimeMillis()
                t.simLuckyPuzzleAllSettings()
                println("  -> Lucky done in ${System.currentTimeMillis() - s} ms")
                System.out.flush()
            }
            if ("sweet" in which) {
                val s = System.currentTimeMillis()
                t.simSweetGiftAllSettingsAndOracle()
                println("  -> SweetGift done in ${System.currentTimeMillis() - s} ms")
                System.out.flush()
            }
            if ("bingo" in which) {
                val s = System.currentTimeMillis()
                t.simMagicBingoAllSettings()
                println("  -> Bingo done in ${System.currentTimeMillis() - s} ms")
                System.out.flush()
            }
            if ("mimic" in which) {
                val s = System.currentTimeMillis()
                t.simMimicCaptureAllAdversaries()
                println("  -> Mimic done in ${System.currentTimeMillis() - s} ms")
                System.out.flush()
            }
        }
    }
}
