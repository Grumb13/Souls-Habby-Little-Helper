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

    private fun runLuckySim(
        target: Int,
        games: Int,
        seed: Long,
        skewed: Boolean = false,
        holdUnknownRate: Double = 0.0,
        useTable: Boolean = true,
    ): LuckyStats {
        val table = if (useTable) SolverTableTest.table(target) else null
        val rng = Random(seed)
        val latencies = LongArray(games * 8)
        var latCount = 0

        var sumMoves = 0
        var sumCost = 0.0
        var le5 = 0
        var le6 = 0
        var maxMoves = 0
        var flipAlls = 0
        var holdUses = 0

        // Skæv fordeling: færre 5-felters I/PLUS-brikker, flere L/Z/T (stress-test mod uheldige træk).
        fun nextShape(): Shape {
            if (!skewed) return Shape.entries[rng.nextInt(Shape.entries.size)]
            val r = rng.nextInt(100)
            return when {
                r < 28 -> Shape.H3
                r < 56 -> Shape.L
                r < 80 -> Shape.O
                r < 90 -> Shape.T
                else -> Shape.PLUS
            }
        }

        for (g in 0 until games) {
            var mask = 0
            var hold: Shape? = null
            var cur = nextShape()
            var moves = 0
            var cost = 0.0
            var steps = 0

            while (true) {
                steps++
                assertTrue("Lucky uendelig løkke (seed=$seed game=$g mask=$mask)", steps <= 40)
                val hideHold = hold != null && holdUnknownRate > 0.0 && rng.nextDouble() < holdUnknownRate
                val t0 = System.nanoTime()
                val sug = Solver.suggest(mask, cur, if (hideHold) null else hold, target, table, holdUnknown = hideHold)
                val dt = System.nanoTime() - t0
                if (latCount < latencies.size) latencies[latCount++] = dt

                when (sug) {
                    Suggestion.Done -> {
                        assertTrue("Done før target=$target (count=${Board.count(mask)})", Board.count(mask) >= target)
                        break
                    }
                    is Suggestion.PutInHold -> {
                        assertTrue("PutInHold med optaget hold (hideHold=$hideHold)", hold == null || hideHold)
                        if (hold == null) {
                            hold = cur
                            cur = nextShape()
                            holdUses++
                        } else {
                            // I praksis sker PutInHold kun når hold faktisk er tom; ved simuleret hideHold falder vi tilbage.
                            val fallback = Solver.suggest(mask, cur, hold, target, table, holdUnknown = false)
                            assertTrue("Fallback skal være Place/Done/FlipAll", fallback !is Suggestion.PutInHold)
                            if (fallback is Suggestion.Place) {
                                if (fallback.useHold) { val tmp = hold; hold = cur; cur = tmp!!; holdUses++ }
                                mask = Board.place(mask, fallback.shape, fallback.row, fallback.col)
                                cur = nextShape(); moves++; cost += 1.0
                            } else if (fallback is Suggestion.FlipAll) {
                                flipAlls++; cost += fallback.tickets / 200.0; break
                            } else break
                        }
                    }
                    is Suggestion.Place -> {
                        assertTrue("Ulovlig placering i Lucky (seed=$seed game=$g)", Board.isValid(mask, sug.shape, sug.row, sug.col))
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
                    is Suggestion.FlipAll -> {
                        if (hideHold) {
                            assertTrue("FlipAll ved holdUnknown må kun ske ved >= 24 felter", Board.count(mask) >= 24)
                        }
                        flipAlls++
                        cost += sug.tickets / 200.0
                        break
                    }
                    Suggestion.NoBlock -> error("NoBlock med gyldig brik")
                }
            }
            sumMoves += moves
            sumCost += cost
            if (moves <= 5) le5++
            if (moves <= 6) le6++
            if (moves > maxMoves) maxMoves = moves
        }

        val used = latencies.copyOf(latCount).apply { sort() }
        return LuckyStats(
            games = games,
            avgMoves = sumMoves.toDouble() / games,
            avgCostMoves = sumCost / games,
            pctLe5 = 100.0 * le5 / games,
            pctLe6 = 100.0 * le6 / games,
            maxMoves = maxMoves,
            flipAllCount = flipAlls,
            holdUses = holdUses,
            p50Ms = percentile(used, 0.50),
            p99Ms = percentile(used, 0.99),
            maxMs = percentile(used, 1.0),
        )
    }

    @Test fun simLuckyPuzzleAllSettings() {
        val n80 = 1_000 * scale()
        val n100 = 400 * scale()

        val s80 = runLuckySim(target = 20, games = n80, seed = 101L)
        val s80Greedy = runLuckySim(target = 20, games = 1_000, seed = 101L, useTable = false)
        val s80Skewed = runLuckySim(target = 20, games = 500, seed = 102L, skewed = true)
        val s80Hidden = runLuckySim(target = 20, games = 500, seed = 103L, holdUnknownRate = 0.25)
        val s100 = runLuckySim(target = 25, games = n100, seed = 201L)

        println("=== SCORECARD: LUCKY PUZZLE ===")
        println("  [80% / 20 felter, exact]   n=${s80.games}  avg=${fmt(s80.avgMoves, 3)} træk  <=5: ${fmt(s80.pctLe5, 1)}%  <=6: ${fmt(s80.pctLe6, 1)}%  max=${s80.maxMoves}  p99=${fmt(s80.p99Ms, 3)}ms")
        println("  [80% / 20 felter, greedy]  n=${s80Greedy.games}  avg=${fmt(s80Greedy.avgMoves, 3)} træk  <=5: ${fmt(s80Greedy.pctLe5, 1)}%  <=6: ${fmt(s80Greedy.pctLe6, 1)}%  max=${s80Greedy.maxMoves}")
        println("  [80% skæv fordeling]       n=${s80Skewed.games}  avg=${fmt(s80Skewed.avgMoves, 3)} træk  <=5: ${fmt(s80Skewed.pctLe5, 1)}%  <=6: ${fmt(s80Skewed.pctLe6, 1)}%")
        println("  [80% holdUnknown 25%]      n=${s80Hidden.games}  avg=${fmt(s80Hidden.avgMoves, 3)} træk  flipAll=${s80Hidden.flipAllCount}")
        println("  [100% / 25 felter, exact]  n=${s100.games}  avgCost=${fmt(s100.avgCostMoves, 3)}  avgMoves=${fmt(s100.avgMoves, 3)}  flipAll=${s100.flipAllCount}  p99=${fmt(s100.p99Ms, 3)}ms")

        // Hårde fokus-krav:
        // 80% med exact table: teoretisk gns ~5.51 træk, >50% på <= 5 træk, >95% på <= 6 træk, og markant bedre end greedy.
        assertTrue("80% exact avg (${s80.avgMoves}) skal være <= 5.60", s80.avgMoves <= 5.60)
        assertTrue("80% exact skal nå <=5 træk i mindst 48% af spil (var ${s80.pctLe5}%)", s80.pctLe5 >= 48.0)
        assertTrue("80% exact skal nå <=6 træk i mindst 95% af spil (var ${s80.pctLe6}%)", s80.pctLe6 >= 95.0)
        assertTrue("80% exact (${s80.avgMoves}) skal slå greedy (${s80Greedy.avgMoves})", s80.avgMoves < s80Greedy.avgMoves - 0.15)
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
        println("  [MOST_BINGOS]  n=${most.games}  avg=${fmt(most.avgBingosCapped, 3)} bingos  >=3: ${fmt(most.pct3Plus, 1)}%  >=4: ${fmt(most.pct4Plus, 1)}%  p50=${fmt(most.p50Ms, 2)}ms  p99=${fmt(most.p99Ms, 1)}ms  max=${fmt(most.maxMs, 1)}ms")
        println("  [CHEST_4]      n=${chest.games}  avg=${fmt(chest.avgBingosCapped, 3)} bingos  >=3: ${fmt(chest.pct3Plus, 1)}%  >=4: ${fmt(chest.pct4Plus, 1)}%  p50=${fmt(chest.p50Ms, 2)}ms  p99=${fmt(chest.p99Ms, 1)}ms  max=${fmt(chest.maxMs, 1)}ms")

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

    private fun runMimicSim(policy: MimicPolicy, games: Int, seed: Long, holes: Int = Mimic.HOLES): MimicStats {
        val rng = Random(seed)
        val latencies = LongArray(games * Mimic.BOMBS)
        var latCount = 0
        var caught = 0
        var safePromised = 0
        var safeBroken = 0
        var areaSum = 0
        var bombsSum = 0

        for (g in 0 until games) {
            var (open, at) = randomMimicBoard(rng, holes)
            // Spring brætter over hvor mimic allerede er fanget fra start
            if (Mimic.hops(open, at) == 0L) { caught++; areaSum += java.lang.Long.bitCount(Mimic.reach(open, at)); continue }
            var bombsLeft = Mimic.BOMBS
            var promisedSafe = false
            var escaped = false

            while (bombsLeft > 0 && Mimic.hops(open, at) != 0L && (Mimic.EDGE and Mimic.bit(at)) == 0L) {
                val t0 = System.nanoTime()
                val adv = Mimic.advise(open, at, bombsLeft, trust = false)   // her hopper den tilfældigt
                val dt = System.nanoTime() - t0
                if (latCount < latencies.size) latencies[latCount++] = dt
                if (adv == null) { escaped = true; break }

                assertTrue("Mimic foreslog lukket felt eller mimic-felt (seed=$seed g=$g)", (open and Mimic.bit(adv.cell)) != 0L && adv.cell != at)
                if (adv.chance >= 1f && !promisedSafe) {
                    promisedSafe = true
                    safePromised++
                }

                open = open and Mimic.bit(adv.cell).inv()
                bombsLeft--
                val hops = Mimic.hops(open, at)
                if (hops == 0L) break
                at = pickMimicHop(open, hops, policy, rng)
                if ((Mimic.EDGE and Mimic.bit(at)) != 0L) { escaped = true; break }
            }

            val isCaught = !escaped && Mimic.hops(open, at) == 0L && (Mimic.EDGE and Mimic.bit(at)) == 0L
            if (isCaught) {
                caught++
                areaSum += java.lang.Long.bitCount(Mimic.reach(open, at))
                bombsSum += (Mimic.BOMBS - bombsLeft)
            } else if (promisedSafe) {
                safeBroken++
            }
        }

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

    @Test fun simMimicCaptureAllAdversaries() {
        val n = 100 * scale()
        val rand = runMimicSim(MimicPolicy.RANDOM, n, seed = 401L)
        val adv = runMimicSim(MimicPolicy.ADVERSARIAL_OPEN, n, seed = 401L)
        val edge = runMimicSim(MimicPolicy.EDGE_GREEDY, n, seed = 401L)
        val stress12 = runMimicSim(MimicPolicy.ADVERSARIAL_OPEN, 30 * scale(), seed = 402L, holes = 12)

        println("=== SCORECARD: MIMIC CAPTURE ===")
        for (s in listOf(rand, adv, edge, stress12)) {
            val rate = 100.0 * s.caught / s.games
            println("  [${s.policy.name.padEnd(16)}] n=${s.games}  fanget=${fmt(rate, 1)}%  safeBroken=${s.safeBroken}/${s.safePromised}  avgArea=${fmt(s.avgArea, 1)}  avgBombs=${fmt(s.avgBombsUsed, 2)}  p50=${fmt(s.p50Ms, 2)}ms  p99=${fmt(s.p99Ms, 1)}ms  max=${fmt(s.maxMs, 1)}ms")
        }

        // HÅRD INVARIANT: Når Mimic.advise() lover chance == 1f, må mimic'en ALDRIG slippe væk!
        assertEquals("SAFE-PLAN BRUDT mod RANDOM!", 0, rand.safeBroken)
        assertEquals("SAFE-PLAN BRUDT mod ADVERSARIAL_OPEN!", 0, adv.safeBroken)
        assertEquals("SAFE-PLAN BRUDT mod EDGE_GREEDY!", 0, edge.safeBroken)
        assertEquals("SAFE-PLAN BRUDT på 12-huls stressbræt!", 0, stress12.safeBroken)

        assertTrue("Mimic fangstrate mod RANDOM for lav (${100.0 * rand.caught / rand.games}%)", rand.caught * 100 >= rand.games * 85)
        assertTrue("Mimic fangstrate mod ADVERSARIAL for lav (${100.0 * adv.caught / adv.games}%)", adv.caught * 100 >= adv.games * 80)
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

    /** Uafhængigt brute-force orakel over samtlige 630 enkeltbytte + 2-bytte (til 100% paritetskontrol). */
    private fun bruteForceBestScore(board: SweetGift.Board, goal: SweetGift.Goal, swapsLeft: Int, allowCrossAxis: Boolean): Pair<Int, Int> {
        val effGoal = if (board.isGolden || board.gates == 0L) SweetGift.Goal.GOLD_ITEMS else goal
        fun score(b: SweetGift.Board): Pair<Int, Int> {
            val g = SweetGift.gateScore36(b.rowGroups, b.colGroups, b.rowCounts, b.colCounts, b.gates)
            val y = SweetGift.goldScore36(b.rowCounts, b.colCounts, b.golds)
            return if (effGoal == SweetGift.Goal.GOLDEN_GATE) g to y else y to g
        }
        fun better(a: Pair<Int, Int>, b: Pair<Int, Int>) = a.first > b.first || (a.first == b.first && a.second > b.second)

        var best = score(board)
        if (swapsLeft <= 0) return best
        val pairs = ArrayList<Pair<Int, Int>>()
        for (a in 0 until SweetGift.CELLS) for (b in a + 1 until SweetGift.CELLS) {
            if (!allowCrossAxis && (a / 6 != b / 6 && a % 6 != b % 6)) continue
            pairs += a to b
        }
        for ((a, b) in pairs) {
            val b1 = board.withSwap(a, b)
            val s1 = score(b1)
            if (better(s1, best)) best = s1
            if (swapsLeft >= 2) {
                for ((c, d) in pairs) {
                    val s2 = score(b1.withSwap(c, d))
                    if (better(s2, best)) best = s2
                }
            }
        }
        return best
    }

    @Test fun simSweetGiftAllSettingsAndOracle() {
        // 1) Eksakt brute-force orakel-kontrol på 80 tilfældige brætter på tværs af alle indstillinger:
        val oracleRng = Random(501L)
        for (isGolden in listOf(false, true)) {
            for (goal in SweetGift.Goal.entries) {
                for (cross in listOf(true, false)) {
                    for (swaps in listOf(1, 2)) {
                        repeat(10) {
                            val b = randomSweetBoard(oracleRng, isGolden)
                            val plan = SweetGift.solve(b, maxSwaps = swaps, goal = goal, allowCrossAxis = cross)
                            var cur = b
                            for (sw in plan.swaps) {
                                if (!cross) {
                                    assertTrue(
                                        "Cross-axis swap forbudt men foreslået: $sw",
                                        sw.from / 6 == sw.to / 6 || sw.from % 6 == sw.to % 6,
                                    )
                                }
                                cur = cur.withSwap(sw.from, sw.to)
                            }
                            val gotG = SweetGift.gateScore36(cur.rowGroups, cur.colGroups, cur.rowCounts, cur.colCounts, cur.gates)
                            val gotY = SweetGift.goldScore36(cur.rowCounts, cur.colCounts, cur.golds)
                            val effGoal = if (b.isGolden || b.gates == 0L) SweetGift.Goal.GOLD_ITEMS else goal
                            assertEquals(effGoal, plan.effectiveGoal)
                            val got = if (effGoal == SweetGift.Goal.GOLDEN_GATE) gotG to gotY else gotY to gotG
                            val expected = bruteForceBestScore(b, goal, swaps, cross)
                            assertEquals("SweetGift ikke optimal (golden=$isGolden goal=$goal cross=$cross swaps=$swaps)", expected, got)
                        }
                    }
                }
            }
        }

        // 2) Samme bræt-dominans-invariant: fri (allowCrossAxis=true) MÅ ALDRIG være dårligere end kun-akse på samme bræt!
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

        // 3) Storskala Monte Carlo (parret med SAMME seed pr. bræt-type, så indstillinger sammenlignes 1:1 uden støj):
        val n = 3_000 * scale()
        println("=== SCORECARD: SWEET GIFT (100% brute-force paritet + 100% fri>=akse dominans) ===")

        data class Config(val label: String, val isGolden: Boolean, val goal: SweetGift.Goal, val swaps: Int, val cross: Boolean)
        val configs = listOf(
            Config("Normal | GOLDEN_GATE | 2 swaps | fri", false, SweetGift.Goal.GOLDEN_GATE, 2, true),
            Config("Normal | GOLDEN_GATE | 1 swap  | fri", false, SweetGift.Goal.GOLDEN_GATE, 1, true),
            Config("Normal | GOLD_ITEMS  | 2 swaps | fri", false, SweetGift.Goal.GOLD_ITEMS, 2, true),
            Config("Normal | GOLDEN_GATE | 2 swaps | akse", false, SweetGift.Goal.GOLDEN_GATE, 2, false),
            Config("Golden | GOLDEN_GATE->GOLD | 2 swaps", true, SweetGift.Goal.GOLDEN_GATE, 2, true),
            Config("Golden | GOLD_ITEMS  | 2 swaps | fri", true, SweetGift.Goal.GOLD_ITEMS, 2, true),
        )

        for (cfg in configs) {
            // Identisk seed for alle Normal-brætter (600L) og alle Golden-brætter (700L) -> eksakt 1:1 sammenligning!
            val rng = Random(if (cfg.isGolden) 700L else 600L)
            val latencies = LongArray(n)
            var gateHitsBefore = 0
            var gateHitsAfter = 0
            var goldHitsBefore = 0
            var goldHitsAfter = 0

            for (i in 0 until n) {
                val b = randomSweetBoard(rng, cfg.isGolden)
                val t0 = System.nanoTime()
                val plan = SweetGift.solve(b, maxSwaps = cfg.swaps, goal = cfg.goal, allowCrossAxis = cfg.cross)
                latencies[i] = System.nanoTime() - t0
                assertTrue("For mange swaps: ${plan.swaps.size}", plan.swaps.size <= cfg.swaps)
                assertTrue("Plan må aldrig forværre hovedmålet",
                    if (plan.effectiveGoal == SweetGift.Goal.GOLDEN_GATE) plan.gateAfter >= plan.gateBefore - 1e-9
                    else plan.goldAfter >= plan.goldBefore - 1e-9,
                )

                var after = b
                for (sw in plan.swaps) after = after.withSwap(sw.from, sw.to)

                // Model B trækning: vælg tilfældig kage-slot (0..5) og tilfældigt bolsje-slot (0..5)
                val drawnRowGroup = b.rowGroups[rng.nextInt(SweetGift.N)]
                val drawnColGroup = b.colGroups[rng.nextInt(SweetGift.N)]
                var hitGateB = false; var hitGateA = false
                for (r in 0 until SweetGift.N) if (b.rowGroups[r] == drawnRowGroup) {
                    for (c in 0 until SweetGift.N) if (b.colGroups[c] == drawnColGroup) {
                        val bit = SweetGift.bit(SweetGift.cell(r, c))
                        if ((b.gates and bit) != 0L) hitGateB = true
                        if ((after.gates and bit) != 0L) hitGateA = true
                        if ((b.golds and bit) != 0L) goldHitsBefore++
                        if ((after.golds and bit) != 0L) goldHitsAfter++
                    }
                }
                if (hitGateB) gateHitsBefore++
                if (hitGateA) gateHitsAfter++
            }
            latencies.sort()
            val gBefore = 100.0 * gateHitsBefore / n
            val gAfter = 100.0 * gateHitsAfter / n
            val yBefore = goldHitsBefore.toDouble() / n
            val yAfter = goldHitsAfter.toDouble() / n
            println(
                "  [${cfg.label.padEnd(36)}] n=$n  Gate: ${fmt(gBefore, 1)}% -> ${fmt(gAfter, 1)}%  GoldEV: ${fmt(yBefore, 2)} -> ${fmt(yAfter, 2)}  p99=${fmt(percentile(latencies, 0.99), 3)}ms  max=${fmt(percentile(latencies, 1.0), 3)}ms",
            )
            if (!cfg.isGolden && cfg.goal == SweetGift.Goal.GOLDEN_GATE) {
                val minLift = if (cfg.swaps >= 2 && cfg.cross) 10.0 else 5.0
                assertTrue("Golden Gate rate skal stige markant (${gBefore}% -> ${gAfter}%)", gAfter > gBefore + minLift)
            } else {
                assertTrue("Gold EV skal stige markant (${yBefore} -> ${yAfter})", yAfter > yBefore + 0.20)
            }
            assertTrue("SweetGift p99 skal være < 50 ms (var ${percentile(latencies, 0.99)} ms)", percentile(latencies, 0.99) < 50.0)
        }
    }

    companion object {
        @JvmStatic fun main(args: Array<String>) {
            val t = LogicMonteCarloSimTest()
            val which = args.toSet().ifEmpty { setOf("lucky", "sweet", "bingo", "mimic") }
            if ("lucky" in which) { val s = System.currentTimeMillis(); t.simLuckyPuzzleAllSettings(); println("  -> Lucky done in ${System.currentTimeMillis() - s} ms"); System.out.flush() }
            if ("sweet" in which) { val s = System.currentTimeMillis(); t.simSweetGiftAllSettingsAndOracle(); println("  -> SweetGift done in ${System.currentTimeMillis() - s} ms"); System.out.flush() }
            if ("bingo" in which) { val s = System.currentTimeMillis(); t.simMagicBingoAllSettings(); println("  -> Bingo done in ${System.currentTimeMillis() - s} ms"); System.out.flush() }
            if ("mimic" in which) { val s = System.currentTimeMillis(); t.simMimicCaptureAllAdversaries(); println("  -> Mimic done in ${System.currentTimeMillis() - s} ms"); System.out.flush() }
        }
    }
}
