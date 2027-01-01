package dev.grumb13.soulshelper.game

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Polygon
import java.awt.image.BufferedImage
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hurtig JVM-test af logikken og opgraderingerne i alle 5 værktøjer (inkl. syntetiske testbænk-plader),
 * helt uden emulator.
 */
class AllToolsLogicTest {
    private fun toPixels(img: BufferedImage) =
        Pixels(img.width, img.height, img.getRGB(0, 0, img.width, img.height, null, 0, img.width))

    // ------------------------------------------------------------------ 1. Lucky Puzzle

    private class LuckyPen(val g: java.awt.Graphics2D, val s: Float) {
        fun shape(sh: Shape, cx: Float, cy: Float, refPitch: Float, rgb: Int) {
            val pitch = refPitch * s; val size = ((refPitch - 2.5f) * s).toInt()
            val rows = sh.pattern.maxOf { it.first } + 1; val cols = sh.pattern.maxOf { it.second } + 1
            val ox = cx - cols * pitch / 2f; val oy = cy - rows * pitch / 2f
            g.color = Color(rgb)
            for ((r, c) in sh.pattern) g.fillRoundRect(
                (ox + c * pitch).toInt(),
                (oy + r * pitch).toInt(),
                size,
                size,
                (4 * s).toInt(),
                (4 * s).toInt()
            )
        }
    }

    private inner class LuckyBench {
        val w = 1080; val h = 2400; val s = w / 540f; val yOff = (h - 1202f * s) / 2f

        fun drawLucky(mask: Int, cur: Shape, hold: Shape?): Pixels {
            val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.color = Color(0x1E1B28); g.fillRect(0, 0, w, h)
            g.color = Color(0x685A48)
            g.fillRect((96 * s).toInt(), (yOff + 559 * s).toInt(), (284 * s).toInt(), (284 * s).toInt())
            val grid = BoardGrid(BoardGrid.REF_X0 * s, yOff + BoardGrid.REF_Y0 * s, BoardGrid.REF_PITCH * s)
            val half = (25.5f * s).toInt()
            for (r in 0 until Board.N) for (c in 0 until Board.N) {
                val cx = grid.cx(c).toInt(); val cy = grid.cy(r).toInt()
                if (mask and Board.bit(r, c) != 0) {
                    g.color = Color(0xE9DCC0)
                    g.fillRoundRect(cx - half, cy - half, half * 2, half * 2, (13 * s).toInt(), (13 * s).toInt())
                    g.color = Color(0xD4A843)
                    val rr = (half * 0.34f).toInt()
                    g.fillOval(cx - rr, cy - rr, rr * 2, rr * 2)
                } else {
                    g.color = Color(0x7A5B41)
                    g.fillRoundRect(cx - half, cy - half, half * 2, half * 2, (13 * s).toInt(), (13 * s).toInt())
                }
            }
            g.color = Color(0x423A52)
            g.fillRoundRect(
                (97 * s).toInt(),
                (yOff + 888 * s).toInt(),
                (81 * s).toInt(),
                (80 * s).toInt(),
                (12 * s).toInt(),
                (12 * s).toInt()
            )
            g.fillRoundRect(
                (205 * s).toInt(),
                (yOff + 880 * s).toInt(),
                (130 * s).toInt(),
                (100 * s).toInt(),
                (14 * s).toInt(),
                (14 * s).toInt()
            )
            val pen = LuckyPen(g, s)
            pen.shape(cur, 270 * s, yOff + 930 * s, 26f, 0x3FE0C5)
            hold?.let { pen.shape(it, 137.5f * s, yOff + 928 * s, 18.5f, 0x56948F) }
            g.dispose()
            return toPixels(img)
        }
    }

    @Test fun luckyBenchPixelsAreReadAndSolvedTo80Percent() {
        val bench = LuckyBench()
        val table = SolverTableTest.table(20)
        val rng = Random(7)
        var mask = 0; var cur = Shape.L; var hold: Shape? = null; var moves = 0
        val px0 = bench.drawLucky(mask, cur, hold)
        val grid = Calibrator.find(px0)
        assertNotNull("Lucky bench board calibrated", grid)
        assertTrue(Calibrator.verify(px0, grid!!))

        while (moves < 10) {
            val px = bench.drawLucky(mask, cur, hold)
            val res = Detector.read(px, grid)
            assertEquals("mask @move $moves", mask, res.mask)
            assertEquals("cur @move $moves", cur, res.current)
            assertEquals("hold @move $moves", hold, res.hold)
            val sug = Solver.suggest(res.mask, res.current, res.hold, 20, table, res.holdUnknown)
            when (sug) {
                Suggestion.Done -> break
                is Suggestion.PutInHold -> { hold = cur; cur = Shape.entries[rng.nextInt(5)] }
                is Suggestion.Place -> {
                    val shape = if (sug.useHold) { val tmp = hold!!; hold = cur; tmp } else cur
                    assertEquals(shape, sug.shape)
                    mask = Board.place(mask, shape, sug.row, sug.col)
                    cur = Shape.entries[rng.nextInt(5)]
                    moves++
                }
                else -> error("unexpected $sug")
            }
        }
        assertTrue("Reached 80% ($moves moves, ${Board.count(mask)} tiles)", Board.count(mask) >= 20 && moves in 5..7)
    }

    // ------------------------------------------------------------------ 2. Pet Memory

    @Test fun petMemoryDeducesLastPairWithRemovedCardsAndRequiresBothStable() {
        val w = 1080; val h = 2404
        val order = listOf(0, 1, 2, 3, 4, 5, 3, 1, 0, 5, 2, 4)
        val hues = listOf(0xB03A2E, 0x2E86C1, 0x28B463, 0xD4AC0D, 0x7D3C98, 0xE67E22)
        fun board(gone: Set<Int> = emptySet(), show: (Int) -> Boolean): Pixels {
            val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.color = Color(0x35506B); g.fillRect(0, 0, w, h)
            val grid = PetGrid(w / 2f, h * 0.52f, w / 540f)
            for (i in 0 until 12) {
                if (i in gone) continue
                val k = grid.scale; val l = grid.x(i) - grid.cardW / 2; val t = grid.y(i) - grid.cardH / 2
                fun rect(c: Int, x: Float, y: Float, ww: Float, hh: Float) {
                    g.color = Color(c)
                    g.fillRect((l + x * k).toInt(), (t + y * k).toInt(), (ww * k).toInt(), (hh * k).toInt())
                }
                rect(0x9A8070, 0f, 0f, 88f, 105f)
                if (show(i)) {
                    val m = order[i]
                    rect(hues[m], 6f, 6f, 76f, 93f)
                    rect(0xF4F4F4, 14f + m * 6, 30f, 26f, 40f); rect(0x1A1A2A, 30f, 14f + m * 9, 34f, 14f)
                } else {
                    rect(0x4A2F5E, 6f, 6f, 76f, 93f); rect(0xE0C070, 26f, 34f, 36f, 36f)
                }
            }
            g.dispose()
            return toPixels(img)
        }

        // Sen start: 2 par (4 kort) er allerede fjernet. Vi lærer 3 af de resterende 4 par -> det 4. udledes
        // automatisk!
        val gone = (0 until 12).filter { order[it] < 2 }.toSet()
        val mem = PetMemory()
        val at = PetScanner.find(board(gone) { false })!!.first
        fun see(show: (Int) -> Boolean) = mem.onReading(PetScanner.read(board(gone, show), at)!!.cards)
        repeat(3) { see { false } }
        for (motif in 2..4) {
            val pair = (0 until 12).filter { order[it] == motif }
            for (c in pair) { repeat(2) { see { it == c } }; see { false } }
        }
        val st = see { false }
        val lastPair = (0 until 12).filter { order[it] == 5 }
        assertTrue("Last pair deduced even with removed cards", st.pair[lastPair[0]] >= 0)
        assertEquals(st.pair[lastPair[0]], st.pair[lastPair[1]])

        // Halvt-stabilt par må aldrig give ulige antal i done.
        val mem2 = PetMemory()
        val at2 = PetScanner.find(board { true })!!.first
        fun see2(show: (Int) -> Boolean) = mem2.onReading(PetScanner.read(board(show = show), at2)!!.cards)
        see2 { true }; see2 { false }
        val p0 = (0 until 12).filter { order[it] == 0 }
        repeat(2) { see2 { it == p0[0] } }
        val s1 = see2 { it == p0[0] || it == p0[1] }
        assertEquals("No single card marked done before partner is stable", 0, s1.done.size % 2)
    }

    // ------------------------------------------------------------------ 3. Magic Bingo

    @Test fun bingoSecondTurnSymmetryTableIsInstantExactAndCancellable() {
        val mid = 1 shl 12
        var sum = 0.0
        val t0 = System.nanoTime()
        for (c in 0 until Bingo.CELLS) if (c != 12) {
            val a = Bingo.advise(mid or (1 shl c))
            assertNotNull(a)
            assertTrue("cell ${a!!.cell} valid for $c", a.cell in 0 until 25 && a.cell != 12 && a.cell != c)
            sum += a.expected
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(Bingo.FIRST.toDouble(), sum / 24.0, 2e-3)
        assertTrue("All 24 turn-2 lookups took $elapsedMs ms", elapsedMs < 50)

        // Afbrydelse på tur 3 (k = 4) afbryder straks og returnerer null.
        assertNull(Bingo.advise(0b1111) { true })
    }

    // ------------------------------------------------------------------ 4. Mimic Capture

    private fun drawMimicBench(open: Long, at: Int, w: Int, h: Int): Pixels {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x1A2838); g.fillRect(0, 0, w, h)
        val grid = MimicGrid(w / 2f, h * 0.52f, w / 540f); val k = grid.scale
        val hw = MimicGrid.HALF_W * k; val hh = MimicGrid.HALF_H * k
        for (i in 0 until Mimic.CELLS) {
            val x = grid.x(i); val y = grid.y(i)
            val poly = Polygon(
                intArrayOf(
                    (x - hw).roundToInt(),
                    (x - hw / 2).roundToInt(),
                    (x + hw / 2).roundToInt(),
                    (x + hw).roundToInt(),
                    (x + hw / 2).roundToInt(),
                    (x - hw / 2).roundToInt()
                ),
                intArrayOf(
                    y.roundToInt(),
                    (y - hh).roundToInt(),
                    (y - hh).roundToInt(),
                    y.roundToInt(),
                    (y + hh).roundToInt(),
                    (y + hh).roundToInt()
                ),
                6,
            )
            g.color = Color(if (open and Mimic.bit(i) != 0L) 0xBBB4A4 else 0x5A5344); g.fillPolygon(poly)
            g.color = Color(0x282622); g.stroke = BasicStroke(3.5f * k); g.drawPolygon(poly)
        }
        val mx = grid.x(at); val my = grid.y(at) - 14f * k
        g.color = Color(0xE6BE45)
        g.fillRoundRect(
            (mx - 19 * k).toInt(),
            (my - 16 * k).toInt(),
            (38 * k).toInt(),
            (32 * k).toInt(),
            (6 * k).toInt(),
            (6 * k).toInt()
        )
        g.color = Color(0xC83232)
        g.fillRect((mx - 12 * k).toInt(), (my - 10 * k).toInt(), (24 * k).toInt(), (14 * k).toInt())
        g.dispose()
        return toPixels(img)
    }

    @Test fun mimicBenchPixelsAreReadAndAdaptiveSafeWorks() {
        val w = 1080; val h = 2400
        val open = "OO.O.OOOOOOOO.OO.O.OO.OOOO..OOO.OOO..OOO.OOO.O.OO".foldIndexed(0L) { i, m, ch ->
            if (ch == 'O') m or Mimic.bit(i) else m
        }
        val at = 24
        val px = drawMimicBench(open, at, w, h)
        val found = MimicScanner.find(px)
        assertNotNull("Mimic bench board calibrated", found)
        assertEquals(open, found!!.second.open)
        assertEquals(at, found.second.at)
        assertEquals(found.second, MimicScanner.read(px, found.first))

        // Afbrydelse + negativt bombetal håndteres pænt i MimicTracker.
        assertNull(Mimic.advise(open, at) { true })
        val tr = MimicTracker()
        // < 25 åbne felter -> bombsLeft < 0
        val tooManyHoles = Mimic.bit(24) or Mimic.bit(23) or Mimic.bit(22) or Mimic.bit(21)
        repeat(2) { tr.onReading(MimicScanner.Reading(tooManyHoles, 24)) }
        assertEquals(MimicTracker.Phase.NO_BOMBS, tr.state.phase)
    }

    // ------------------------------------------------------------------ 5. Find a Hero

    private class BenchCard(var x: Float, var y: Float, val hero: Boolean)

    private class HeroBench {
        val w = 360; val h = 801
        val at = listOf(86f to 531f, 180f to 531f, 273f to 531f)

        fun draw(cards: List<BenchCard>, open: Boolean, glintSlot: Int = -1): Pixels {
            val a = IntArray(w * h) { 0x463226 }
            fun box(l: Float, t: Float, r: Float, b: Float, c: Int) {
                for (y in t.toInt().coerceAtLeast(0) until b.toInt().coerceAtMost(h))
                    for (x in l.toInt().coerceAtLeast(0) until r.toInt().coerceAtMost(w)) a[y * w + x] = c
            }
            box(24f, 425f, 336f, 652f, 0xBCA991)
            val cw = 80f; val ch = 104f
            for ((idx, c) in cards.withIndex()) {
                if (open && c.hero)
                    box(c.x - cw / 2 - 3, c.y - ch / 2 - 3, c.x + cw / 2 + 3, c.y + ch / 2 + 3, 0xFDD255)
                val col = when {
                    idx == glintSlot -> 0x62564A   // lille 1-frame glimt over MOVED (0.09), men under SWAPPED (0.20)
                    open -> 0x3C6E78
                    else -> 0x504439
                }
                box(c.x - cw / 2, c.y - ch / 2, c.x + cw / 2, c.y + ch / 2, col)
            }
            return Pixels(w, h, a)
        }
    }

    private class TrackerRun(val bench: HeroBench, val cards: List<BenchCard>) {
        val tr = HeroTracker(); var now = 1000L

        fun step(open: Boolean, glint: Int = -1) {
            tr.onFrame(bench.draw(cards, open, glint), now); now += 16
        }

        fun animateSwap(order: MutableList<BenchCard>, i: Int, j: Int) {
            val a = order[i]; val b = order[j]
            for (k in 0..11) {
                val f = k / 12f
                a.x = bench.at[i].first + (bench.at[j].first - bench.at[i].first) * f
                b.x = bench.at[j].first + (bench.at[i].first - bench.at[j].first) * f
                step(false)
            }
            a.x = bench.at[j].first; b.x = bench.at[i].first; order[i] = b; order[j] = a
        }
    }

    private fun wideHeroScreen(): Pixels {
        val ww = 500; val wh = 801
        val wide = IntArray(ww * wh) { 0x463226 }
        fun wbox(l: Int, t: Int, r: Int, b: Int, c: Int) {
            for (y in t until b) for (x in l until r) wide[y * ww + x] = c
        }
        wbox(40, 425, 460, 652, 0xBCA991)
        val wxs = listOf(156, 250, 344)   // cw = 80 <= 500 * 0.21 = 105!
        for ((idx, cx) in wxs.withIndex()) {
            if (idx == 1) wbox(cx - 43, 531 - 55, cx + 43, 531 + 55, 0xFDD255)
            wbox(cx - 40, 531 - 52, cx + 40, 531 + 52, 0x3C6E78)
        }
        return Pixels(ww, wh, wide)
    }

    @Test fun heroTrackerSurvivesPickGlintAndSplitsOverlappingSharedSwaps() {
        val bench = HeroBench()
        val cards = bench.at.mapIndexed { i, (x, y) -> BenchCard(x, y, i == 0) }
        val order = cards.toMutableList()
        val run = TrackerRun(bench, cards)
        val tr = run.tr
        repeat(20) { run.step(true) }
        repeat(15) { run.step(false) }
        assertEquals(HeroTracker.Phase.SHUFFLE, tr.state.phase)

        // 1) Overlappende bytte med fælles kort: (0,1) efterfulgt DIREKTE af (1,2) med et dyk på kort 1.
        // Bytte 1: (0,1), kun 1 frame efter landing starter bytte 2: (1,2)
        run.animateSwap(order, 0, 1)
        // Bytte 2 starter straks på fælles kort 1 + kort 2 uden ro-pause
        run.animateSwap(order, 1, 2)
        repeat(40) { run.step(false) }
        assertEquals(HeroTracker.Phase.PICK, tr.state.phase)
        assertEquals(order.indexOfFirst { it.hero }, tr.state.slot)
        assertEquals(2, tr.state.swaps)
        assertTrue("Overlapping shared-card swaps tracked with sure=true", tr.state.sure)

        // 2) Vent 2 sekunder i PICK og giv et 1-frame glimt: svaret må IKKE slettes!
        repeat(125) { run.step(false) }
        run.step(false, glint = 1)
        run.step(false)
        assertEquals("1-frame glint after 2 s wait keeps PICK intact", HeroTracker.Phase.PICK, tr.state.phase)

        // 3) Bredskærms-1×3 (hvor cw <= w * 0.21f) genkendes stadig som 3 kort via clearRow() og Scratch-genbrug.
        val scratch = HeroScanner.Scratch()
        val wf = HeroScanner.find(wideHeroScreen(), scratch)
        assertNotNull("Wide-screen 1x3 board detected", wf)
        assertEquals(3, wf!!.table.size)
        assertEquals(1, wf.hero)
    }
}
