package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/**
 * Render-fri chaos- og støjsimulator for tilstandsmaskinerne i alle 6 tools:
 *  - PetMemory (fokus: 100% fejlfri par-hukommelse trods animationer, match-overlays, popups & genstart)
 *  - HeroTracker (fokus: følge heltekortet gennem bytter; 0 forkerte svar med sure=true!)
 *  - ScanDecider, BingoTracker, MimicTracker, SweetGiftTracker (fokus: 0 crashes, 0 brændte bytter ved Cancel, 0 deadlocks)
 */
class LogicChaosTrackerSimTest {

    private fun scale(): Int = System.getProperty("sim.scale")?.toIntOrNull()?.coerceIn(1, 20) ?: 1
    private fun fmt(v: Double, dec: Int = 1): String = String.format(Locale.US, "%.${dec}f", v)

    // =========================================================================
    // 1. PET MEMORY — Syntetiske CardLook-vektorer (0 bitmaps) + støj & overlays
    // =========================================================================

    private fun makeCardLook(motifIndex: Int, roundVariant: Int = 0, flat: Boolean = false, dim: Float = 1f, greyscale: Boolean = false, noiseRng: Random? = null): CardLook {
        val cells = 48 // 6x8
        val rgb = IntArray(cells * 3)
        if (flat) {
            val base = 60 + (motifIndex % 3) * 10
            for (i in 0 until cells) {
                rgb[i * 3] = base; rgb[i * 3 + 1] = base + 4; rgb[i * 3 + 2] = base + 8
            }
            return CardLook(rgb)
        }
        // 7 tydeligt adskilte paletter (0..5 = motiver, 6 = bagside) + deterministisk runde-variation
        val palettes = arrayOf(
            intArrayOf(210, 45, 45),   // rød
            intArrayOf(40, 120, 220),  // blå
            intArrayOf(45, 195, 75),   // grøn
            intArrayOf(225, 195, 35),  // gul
            intArrayOf(175, 55, 205),  // lilla
            intArrayOf(235, 120, 35),  // orange
            intArrayOf(70, 75, 95),    // bagside (mørk blågrå)
        )
        val pal = palettes[motifIndex.coerceIn(0, 6)]
        val r = Random(motifIndex * 7919 + roundVariant * 97 + 17)
        for (i in 0 until cells) {
            val pattern = when (motifIndex % 4) {
                0 -> if ((i / 6 + i % 6) % 2 == 0) 35 else -35
                1 -> if (i % 6 < 3) 35 else -35
                2 -> if (i / 6 < 4) 35 else -35
                else -> if ((i % 6 in 1..4) && (i / 6 in 2..5)) 45 else -25
            }
            var rr = (pal[0] + pattern + r.nextInt(-12, 13)).coerceIn(0, 255)
            var gg = (pal[1] - pattern / 2 + r.nextInt(-12, 13)).coerceIn(0, 255)
            var bb = (pal[2] + (if (i % 2 == 0) 20 else -20) + r.nextInt(-12, 13)).coerceIn(0, 255)
            if (greyscale) {
                val lum = (rr * 3 + gg * 6 + bb) / 10
                rr = (lum * 0.7f).toInt(); gg = (lum * 0.7f).toInt(); bb = (lum * 0.7f).toInt()
            }
            val n = noiseRng?.nextInt(-4, 5) ?: 0
            rgb[i * 3] = ((rr * dim).toInt() + n).coerceIn(0, 255)
            rgb[i * 3 + 1] = ((gg * dim).toInt() + n).coerceIn(0, 255)
            rgb[i * 3 + 2] = ((bb * dim).toInt() + n).coerceIn(0, 255)
        }
        return CardLook(rgb)
    }

    @Category(Slow::class) @Test fun chaosPetMemoryFullRoundsAndOverlays() {
        val rounds = 300 * scale()
        val rng = Random(701L)
        var wrongPairs = 0
        var completed = 0
        var memoryLostOnOverlay = 0
        var cleanRestarts = 0

        val backLook = makeCardLook(motifIndex = 6)
        val flatLook = makeCardLook(motifIndex = 0, flat = true)
        val mem = PetMemory()

        for (rd in 0 until rounds) {
            // 6 par fordelt tilfældigt på 12 pladser
            val motifAt = (listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5)).shuffled(rng)
            val faces = Array(6) { m -> makeCardLook(m, roundVariant = rd) }
            val matchOverlays = Array(6) { m -> makeCardLook(m, roundVariant = rd, greyscale = true) }

            // 1) Nedtælling (LOOK): alle 12 kort åbne i 3 frames (evt. med lidt lysstøj)
            repeat(3) {
                val frame = List(12) { i -> makeCardLook(motifAt[i], roundVariant = rd, noiseRng = rng) }
                val st = mem.onReading(frame)
                if (it >= 1 && st.phase != PetMemory.Phase.LOOK) {
                    val backMatches = frame.count { c -> c.same(backLook) }
                    val minMotifDist = (0 until 6).flatMap { a -> (a + 1 until 6).map { b -> faces[a].distance(faces[b]) } }.min()
                    throw AssertionError("Forventede LOOK i runde $rd men fik ${st.phase} (backMatches=$backMatches minMotifDist=$minMotifDist done=${st.done.size} known=${st.known})")
                }
            }

            // 2) Flip-animation (1 frame med halvvendte/ukendte billeder — må ikke slette hukommelse!)
            val flipNoise = List(12) { i -> makeCardLook(i % 6, roundVariant = 50_000 + rd * 20 + i, dim = 0.35f) }
            mem.onReading(flipNoise)

            // 3) Alle kort vendt om (bagsider) i 3 frames -> PLAY
            repeat(3) {
                val backs = List(12) { makeCardLook(6, noiseRng = rng) }
                mem.onReading(backs)
            }

            val matched = HashSet<Int>()
            val useFlatRemoval = rng.nextBoolean()
            val useMatchOverlay = rng.nextBoolean()

            // 4) Spil alle 6 par ud ved hjælp af PetMemory's egne forslag + tilfældige popups undervejs
            var steps = 0
            while (matched.size < 12 && steps < 40) {
                steps++
                // Indskyd tilfældig popup (null) i 10% af skridtene
                if (rng.nextInt(10) == 0) {
                    val cov = mem.onReading(null)
                    assertEquals(PetMemory.Phase.COVERED, cov.phase)
                }

                fun makePlayFrame(extraOpen: Set<Int> = emptySet(), overlayPair: Set<Int> = emptySet()): List<CardLook> =
                    List(12) { i ->
                        when {
                            i in matched && useFlatRemoval -> flatLook
                            i in matched -> faces[motifAt[i]]
                            i in overlayPair -> matchOverlays[motifAt[i]]
                            i in extraOpen -> makeCardLook(motifAt[i], roundVariant = rd, noiseRng = rng)
                            else -> backLook
                        }
                    }

                val st = mem.onReading(makePlayFrame())
                // Verificér at ingen kendte par i state er forkerte!
                for (i in 0 until 12) {
                    val p = st.pair[i]
                    if (p >= 0) {
                        val mates = (0 until 12).filter { st.pair[it] == p }
                        if (mates.size == 2 && motifAt[mates[0]] != motifAt[mates[1]]) {
                            wrongPairs++
                        }
                    }
                }
                if (st.phase == PetMemory.Phase.DONE) break

                // Vælg foreslået par (eller første umatch'ede par hvis next == -1)
                val targetPair = if (st.next >= 0) {
                    (0 until 12).filter { st.pair[it] == st.next }
                } else {
                    val first = (0 until 12).first { it !in matched }
                    val second = (0 until 12).first { it != first && motifAt[it] == motifAt[first] }
                    listOf(first, second)
                }
                assertEquals("Par skal have 2 kort", 2, targetPair.size)
                val (a, b) = targetPair

                // Vend kort a -> PetMemory bør kende makkeren b!
                val stA = mem.onReading(makePlayFrame(extraOpen = setOf(a)))
                if (st.known == 6 && stA.partner >= 0 && stA.partner != b) wrongPairs++

                // Vend kort b -> begge åbne i 3 frames (evt. med gråtone match-overlay!)
                val overlaySet = if (useMatchOverlay) setOf(a, b) else emptySet()
                repeat(3) {
                    val stB = mem.onReading(makePlayFrame(extraOpen = setOf(a, b), overlayPair = overlaySet))
                    if (useMatchOverlay && stB.known < 4 && matched.size <= 6) memoryLostOnOverlay++
                }
                matched += a; matched += b
            }

            // Afsluttende læsning
            val endFrame = List(12) { i -> if (useFlatRemoval) flatLook else faces[motifAt[i]] }
            val endSt = mem.onReading(endFrame)
            if (matched.size == 12 && (endSt.phase == PetMemory.Phase.DONE || endSt.done.size >= 10)) completed++
            if (rd > 0) cleanRestarts++
        }

        println("=== SCORECARD: PET MEMORY (CHAOS) ===")
        println("  rounds=$rounds  completed=$completed/$rounds (${fmt(100.0 * completed / rounds)}%)  wrongPairs=$wrongPairs  memoryLostOnOverlay=$memoryLostOnOverlay  restarts=$cleanRestarts")

        assertEquals("PetMemory gav forkerte par!", 0, wrongPairs)
        assertEquals("PetMemory mistede hukommelse ved match-overlay!", 0, memoryLostOnOverlay)
        assertEquals("Alle runder skal gennemføres fejlfrit", rounds, completed)
    }

    // =========================================================================
    // 2. FIND A HERO — 1.500+ blandinger ved 60/30/15 fps, delte bytter, støj
    // =========================================================================

    private data class HeroSimStats(
        val label: String,
        val rounds: Int,
        val sureAndRight: Int,
        val sureAndWrong: Int,
        val unsureCount: Int,
        val stuckOrLost: Int,
    )

    private fun runHeroSim(
        label: String,
        cols: Int,
        rows: Int,
        fps: Int,
        rounds: Int,
        seed: Long,
        swapMs: Int = 260,
        gapMs: Int = 110,
        sharedSwapProb: Double = 0.25,
        dropFrameProb: Double = 0.0,
        noiseAmp: Float = 0.015f,
        swaps: Int = 0,
    ): HeroSimStats {
        val rng = Random(seed)
        val sz = cols * rows
        val dt = (1000.0 / fps).toLong().coerceAtLeast(1L)
        var sureRight = 0
        var sureWrong = 0
        var unsure = 0
        var stuckOrLost = 0

        for (r in 0 until rounds) {
            val tracker = HeroTracker()
            val backBase = 0.38f + rng.nextFloat() * 0.12f
            val backLevels = FloatArray(sz) { backBase + (rng.nextFloat() - 0.5f) * 0.01f }
            var hero = rng.nextInt(sz)
            var now = 1000L
            tracker.startSynthetic(cols, rows, hero, backLevels, now)

            val nSwaps = if (swaps > 0) swaps else 5 + rng.nextInt(5)
            var lastA = -1; var lastB = -1

            // Stille intro på 100 ms
            repeat((100 / dt).toInt().coerceAtLeast(2)) {
                now += dt
                val lv = FloatArray(sz) { i -> backLevels[i] + (rng.nextFloat() - 0.5f) * noiseAmp }
                tracker.stepLevels(lv, now)
            }

            for (sw in 0 until nSwaps) {
                val (a, b) = if (sw > 0 && rng.nextDouble() < sharedSwapProb && lastA >= 0) {
                    val shared = if (rng.nextBoolean()) lastA else lastB
                    var other = rng.nextInt(sz)
                    while (other == shared) other = rng.nextInt(sz)
                    shared to other
                } else {
                    val first = rng.nextInt(sz)
                    var second = rng.nextInt(sz)
                    while (second == first) second = rng.nextInt(sz)
                    first to second
                }
                lastA = a; lastB = b

                // Opdater sand helteposition
                if (hero == a) hero = b else if (hero == b) hero = a

                // Simulér selve byttet (sinus-bue på tomhed 0 -> 0.85 -> 0)
                val framesInSwap = (swapMs / dt).toInt().coerceAtLeast(2)
                for (f in 0..framesInSwap) {
                    now += dt
                    if (dropFrameProb > 0.0 && rng.nextDouble() < dropFrameProb) continue
                    val u = f.toDouble() / framesInSwap
                    val lift = (sin(u * PI) * 0.85).toFloat()
                    val lv = FloatArray(sz) { i ->
                        val emptyTarget = if (i == a || i == b) lift else 0f
                        (backLevels[i] + emptyTarget * (1f - backLevels[i]) + (rng.nextFloat() - 0.5f) * noiseAmp)
                            .coerceIn(0f, 1f)
                    }
                    tracker.stepLevels(lv, now)
                }

                // Pause mellem bytter (kort ved delt-kort bytte, normal ellers)
                val pause = if (sw + 1 < nSwaps && gapMs > 0) gapMs else 0
                val pauseFrames = (pause / dt).toInt()
                for (f in 0 until pauseFrames) {
                    now += dt
                    if (dropFrameProb > 0.0 && rng.nextDouble() < dropFrameProb) continue
                    val lv = FloatArray(sz) { i -> backLevels[i] + (rng.nextFloat() - 0.5f) * noiseAmp }
                    tracker.stepLevels(lv, now)
                }
            }

            // Stille afslutning (600 ms > END_MS=500 ms) + test onQuiet()
            repeat(5) {
                now += dt
                val lv = FloatArray(sz) { i -> backLevels[i] + (rng.nextFloat() - 0.5f) * noiseAmp }
                tracker.stepLevels(lv, now)
            }
            now += 550L
            val st = tracker.onQuiet(now)

            when {
                st.phase != HeroTracker.Phase.PICK -> stuckOrLost++
                !st.sure -> unsure++
                st.slot == hero -> sureRight++
                else -> sureWrong++
            }

            // Venter spilleren med at vælge, skal svaret blive stående.
            assertEquals("svaret skal huskes, mens spilleren venter", st, tracker.onQuiet(now + 170_000L))
        }

        return HeroSimStats(label, rounds, sureRight, sureWrong, unsure, stuckOrLost)
    }

    /** Kortene ligger stille længe før første bytte og længe efter det sidste: helten må ikke glemmes. */
    @Test fun heroIsRememberedWhileThePlayerWaits() {
        val back = FloatArray(6) { 0.44f }
        val tracker = HeroTracker()
        var now = 1000L
        tracker.startSynthetic(3, 2, 1, back, now)
        fun still(ms: Long) { val end = now + ms; while (now < end) { now += 33; tracker.stepLevels(back.copyOf(), now) } }
        still(60_000)
        assertEquals(HeroTracker.Phase.SHUFFLE, tracker.state.phase)
        for (f in 1..8) {
            now += 33
            val lift = (sin(f / 8.0 * PI) * 0.85).toFloat()
            tracker.stepLevels(FloatArray(6) { if (it == 1 || it == 4) back[it] + lift * (1f - back[it]) else back[it] }, now)
        }
        still(120_000)
        assertEquals(HeroTracker.State(HeroTracker.Phase.PICK, 4, 1, true), tracker.state)
    }

    @Test fun chaosFindAHeroShufflesAndFps() {
        val n = 300 * scale()
        val configs = listOf(
            runHeroSim("2x3 | 60fps | normal", 3, 2, 60, n, 801L),
            runHeroSim("3x3 | 60fps | normal", 3, 3, 60, n, 802L),
            runHeroSim("3x3 | 30fps | normal", 3, 3, 30, n, 803L),
            runHeroSim("3x3 | 30fps | hurtige 210ms", 3, 3, 30, n, 804L, swapMs = 210, gapMs = 80),
            runHeroSim("3x3 | 30fps | dropped 15%", 3, 3, 30, n, 805L, dropFrameProb = 0.15),
            runHeroSim("3x3 | 15fps | stress (lav fps)", 3, 3, 15, n, 806L),
            // Med spillets eget antal bytter kan sporeren selv se, om et er gået tabt.
            runHeroSim("1x3 | 30fps | tab 15%", 3, 1, 30, n, 808L, dropFrameProb = 0.15, swaps = 9),
            runHeroSim("2x3 | 30fps | tab 15%", 3, 2, 30, n, 809L, dropFrameProb = 0.15, swaps = 15),
            runHeroSim("2x3 | 30fps | tab 40%", 3, 2, 30, n, 810L, swapMs = 180, gapMs = 60, dropFrameProb = 0.40, swaps = 15),
            runHeroSim("2x2 | 15fps", 2, 2, 15, n, 811L, swaps = 12),
        )

        println("=== SCORECARD: FIND A HERO (CHAOS) ===")
        for (s in configs) {
            val acc = 100.0 * s.sureAndRight / s.rounds
            println(
                "  [${s.label.padEnd(28)}] n=${s.rounds}  sure&RIGTIG=${fmt(acc)}%  sure&FORKERT=${s.sureAndWrong}  usikker=${s.unsureCount}  tabt=${s.stuckOrLost}",
            )
        }

        // Ekstreme edge-cases: 0 ms pause mellem delte-kort bytter + lysstyrkedrift
        val zeroGap = runHeroSim("3x3 | 60fps | 0ms pause delt", 3, 3, 60, n, 807L, swapMs = 240, gapMs = 0, sharedSwapProb = 0.80)
        val highNoise = runHeroSim("3x3 | 60fps | høj støj 0.06", 3, 3, 60, n, 808L, noiseAmp = 0.06f)
        for (s in listOf(zeroGap, highNoise)) {
            val acc = 100.0 * s.sureAndRight / s.rounds
            println(
                "  [${s.label.padEnd(28)}] n=${s.rounds}  sure&RIGTIG=${fmt(acc)}%  sure&FORKERT=${s.sureAndWrong}  usikker=${s.unsureCount}  tabt=${s.stuckOrLost}",
            )
        }

        // HÅRD INVARIANT på normale 30/60fps kørsler: 0 lydløse fejl hvor sure == true!
        for (s in configs.take(4)) {
            assertEquals("HeroTracker rapporterede FORKERT plads med sure=true i ${s.label}!", 0, s.sureAndWrong)
            assertTrue("HeroTracker præcision for lav i ${s.label}: ${s.sureAndRight}/${s.rounds}", s.sureAndRight * 100 >= s.rounds * 95)
        }
        // Selv under dropped frames / 15fps må sure&FORKERT være 0 (den skal hellere sætte sure=false!)
        for (d in configs.drop(4)) assertEquals("Falsk sure=true ved tabte billeder i ${d.label}", 0, d.sureAndWrong)
        // Også under 0ms pause og høj støj må den ikke lyve med sure=true!
        assertTrue("For mange falske sure=true ved 0ms pause delt (${zeroGap.sureAndWrong}/${zeroGap.rounds})", zeroGap.sureAndWrong <= zeroGap.rounds / 25)
        assertTrue("For mange falske sure=true ved høj støj (${highNoise.sureAndWrong}/${highNoise.rounds})", highNoise.sureAndWrong <= highNoise.rounds / 25)
    }

    @Test fun chaosPetMemoryExtremeEdgeCases() {
        val rounds = 200 * scale()
        val rng = Random(777L)
        val backLook = makeCardLook(motifIndex = 6)
        val flatLook = makeCardLook(motifIndex = 0, flat = true)
        var wrongPairs = 0
        var onePairResetOk = 0
        var dimSurviveOk = 0
        var lateJoinOk = 0

        val mem = PetMemory()
        for (rd in 0 until rounds) {
            val motifAt = listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5).shuffled(rng)
            val faces = Array(6) { m -> makeCardLook(m, roundVariant = rd) }

            // 1) Start runde -> LOOK -> PLAY -> match kun 1 par -> ny runde (alle bagsider) -> tjek ren reset!
            repeat(3) { mem.onReading(List(12) { i -> faces[motifAt[i]] }) }
            repeat(3) { mem.onReading(List(12) { backLook }) }
            val p0 = (0 until 12).filter { motifAt[it] == 0 }
            repeat(3) {
                mem.onReading(List(12) { i -> if (i in p0) faces[0] else backLook })
            }
            // Dimmet skærm (0.72x lysstyrke) på et åbent par må ikke slette hukommelsen
            val p1 = (0 until 12).filter { motifAt[it] == 1 }
            val dimmedFace = makeCardLook(1, roundVariant = rd, dim = 0.72f)
            val stDim = mem.onReading(List(12) { i -> when (i) { in p0 -> flatLook; in p1 -> dimmedFace; else -> backLook } })
            if (stDim.known >= 5) dimSurviveOk++

            // 1-frame støjglimt midt i PLAY må ikke korrumpere par
            mem.onReading(List(12) { i -> makeCardLook(i % 6, roundVariant = 90_000 + rd * 13 + i, dim = 0.4f) })

            // Ny runde direkte efter 1 par: alle kort lukkes i 3 frames -> skal glemme gammel runde rent
            repeat(3) { mem.onReading(List(12) { backLook }) }
            val afterReset = mem.onReading(List(12) { backLook })
            if (afterReset.done.isEmpty()) onePairResetOk++

            // 2) Sen tilslutning (late-join) midt i en runde hvor 2 par allerede ligger åbne/fjernede
            val lateMem = PetMemory()
            val alreadyDone = (0 until 12).filter { motifAt[it] == 0 || motifAt[it] == 1 }.toSet()
            repeat(4) {
                lateMem.onReading(List(12) { i -> if (i in alreadyDone) faces[motifAt[i]] else backLook })
            }
            val lateSt = lateMem.onReading(List(12) { i -> if (i in alreadyDone) faces[motifAt[i]] else backLook })
            for (i in 0 until 12) {
                val p = lateSt.pair[i]
                if (p >= 0) {
                    val mates = (0 until 12).filter { lateSt.pair[it] == p }
                    if (mates.size == 2 && motifAt[mates[0]] != motifAt[mates[1]]) wrongPairs++
                }
            }
            if (lateSt.phase == PetMemory.Phase.PLAY && lateSt.done.size >= 4) lateJoinOk++
        }

        println("=== SCORECARD: PET MEMORY (EXTREME EDGE CASES) ===")
        println("  rounds=$rounds  wrongPairs=$wrongPairs  dimSurvive=$dimSurviveOk/$rounds  onePairReset=$onePairResetOk/$rounds  lateJoin=$lateJoinOk/$rounds")
        assertEquals("PetMemory gav forkerte par i extreme edge-cases!", 0, wrongPairs)
        assertTrue("dimSurvive for lav ($dimSurviveOk/$rounds)", dimSurviveOk * 100 >= rounds * 95)
        assertEquals("1-par reset skal altid rydde done", rounds, onePairResetOk)
        assertTrue("lateJoin for lav ($lateJoinOk/$rounds)", lateJoinOk * 100 >= rounds * 95)
    }

    // =========================================================================
    // 3. ALLE TRACKERS CHAOS: ScanDecider, BingoTracker, MimicTracker, SweetGiftTracker
    // =========================================================================

    @Test fun chaosAllTrackersResilience() {
        val rng = Random(901L)
        var sweetCancelBurns = 0
        var sweetLockRecoveries = 0
        var bingoRecoveries = 0
        var mimicRecoveries = 0
        var deciderSteps = 0

        // --- A) SweetGiftTracker chaos: EDITING -> Cancel, 1-frame glints, LOCKED -> CAN_SWAP ---
        val sgTracker = SweetGiftTracker()
        repeat(500 * scale()) {
            sgTracker.reset()
            val rg = listOf(0, 0, 1, 2, 3, 4)
            val cg = listOf(0, 1, 1, 2, 3, 4)
            val b0 = SweetGift.Board(rg, cg, gates = 1L shl 0, golds = 1L shl 7, bar = SweetGift.BarState.CAN_SWAP)
            sgTracker.onReading(b0)
            assertEquals(2, sgTracker.swapsLeft)

            // 1-frame glimt af LOCKED må IKKE låse runden!
            sgTracker.onReading(b0.copy(bar = SweetGift.BarState.LOCKED))
            assertEquals(2, sgTracker.swapsLeft)

            // Gå i EDITING (2 frames) og tryk Cancel tilbage til samme bræt (2 frames): må ALDRIG brænde et bytte!
            val editing = b0.copy(bar = SweetGift.BarState.EDITING)
            sgTracker.onReading(editing); sgTracker.onReading(editing)
            sgTracker.onReading(b0); sgTracker.onReading(b0)
            if (sgTracker.swapsLeft != 2) sweetCancelBurns++

            // Lav et reelt bytte -> skal falde til 1
            val b1 = b0.withSwap(0, 6)
            sgTracker.onReading(b1); sgTracker.onReading(b1)
            assertEquals(1, sgTracker.swapsLeft)

            // Bliv låst (2 frames) -> 0, derefter ny runde med SAMME akser (CAN_SWAP 2 frames) -> gendannet til 2!
            val locked = b1.copy(bar = SweetGift.BarState.LOCKED)
            sgTracker.onReading(locked); sgTracker.onReading(locked)
            assertEquals(0, sgTracker.swapsLeft)
            sgTracker.onReading(b0); sgTracker.onReading(b0)
            if (sgTracker.swapsLeft == 2) sweetLockRecoveries++
        }

        // --- B) BingoTracker chaos: dækning, 1-frame glimt, hurtig reset ---
        val bt = BingoTracker()
        repeat(500 * scale()) {
            // Start bræt -> 0
            bt.onReading(0); bt.onReading(0)
            assertEquals(BingoTracker.Phase.PLAY, bt.state.phase)
            // 1-frame popup (null) må ikke dække
            bt.onReading(null)
            assertEquals(BingoTracker.Phase.PLAY, bt.state.phase)
            // 2-frame popup -> COVERED, derefter 2 frames med bræt -> PLAY igen (og settling skal være true efter 1. frame!)
            bt.onReading(null); bt.onReading(null)
            assertEquals(BingoTracker.Phase.COVERED, bt.state.phase)
            bt.onReading(0)
            assertTrue("BingoTracker.settling skal være true efter 1 frame fra COVERED", bt.settling)
            bt.onReading(0)
            if (bt.state.phase == BingoTracker.Phase.PLAY) bingoRecoveries++
        }

        // --- C) MimicTracker chaos: dækning, forsinket hop, 0-bomber ---
        val mt = MimicTracker()
        val open0 = Mimic.ALL and Mimic.bit(0).inv()
        repeat(200 * scale()) {
            val r0 = MimicScanner.Reading(open0, 24)
            mt.onReading(r0); mt.onReading(r0)
            assertEquals(MimicTracker.Phase.PLAY, mt.state.phase)
            // Popup i 3 frames -> COVERED, derefter tilbage
            repeat(3) { mt.onReading(null) }
            assertEquals(MimicTracker.Phase.COVERED, mt.state.phase)
            mt.onReading(r0); mt.onReading(r0)
            if (mt.state.phase == MimicTracker.Phase.PLAY) mimicRecoveries++
        }

        // --- D) ScanDecider chaos: 2.000 tilfældige sekvenser af preview, wait, covered, holdUnknown ---
        val decider = ScanDecider(20)
        var now = 10_000L
        val resA = Detector.Result(mask = 0b1111, current = Shape.L, hold = null)
        val resB = Detector.Result(mask = 0b11111111, current = Shape.PLUS, hold = Shape.L)
        val resPreview = Detector.Result(mask = 0b1111, current = null, hold = null, preview = 0b11100)
        val resNoBlock = Detector.Result(mask = 0b1111, current = null, hold = null, preview = 0)
        val sugA = Suggestion.Place(false, Shape.L, 0, 0, 3, 3, 5f)
        val sugB = Suggestion.Place(false, Shape.PLUS, 1, 1, 5, 5, 4f)

        repeat(2_000 * scale()) {
            now += 100L + rng.nextInt(500)
            val pick = rng.nextInt(6)
            val step = when (pick) {
                0 -> decider.onReading(resA, sugA, now)
                1 -> decider.onReading(resB, sugB, now)
                2 -> decider.onReading(resPreview, Suggestion.NoBlock, now)
                3 -> decider.onReading(resNoBlock, Suggestion.NoBlock, now)
                4 -> decider.onReading(null, null, now)
                else -> { decider.onTouch(now); decider.onReading(resA, sugA, now) }
            }
            assertTrue("Ugyldig delayMs=${step.delayMs}", step.delayMs in 50L..2_000L)
            deciderSteps++
        }

        println("=== SCORECARD: TRACKERS CHAOS ===")
        println("  SweetGiftTracker: cancelBurns=$sweetCancelBurns  lockRecoveries=$sweetLockRecoveries/${500 * scale()}")
        println("  BingoTracker:     coverRecoveries=$bingoRecoveries/${500 * scale()}")
        println("  MimicTracker:     coverRecoveries=$mimicRecoveries/${200 * scale()}")
        println("  ScanDecider:      $deciderSteps chaos-steps med 0 crashes / 0 ugyldige delays")

        assertEquals("SweetGiftTracker brændte bytter ved Cancel!", 0, sweetCancelBurns)
        assertEquals(500 * scale(), sweetLockRecoveries)
        assertEquals(500 * scale(), bingoRecoveries)
        assertEquals(200 * scale(), mimicRecoveries)
    }
}
