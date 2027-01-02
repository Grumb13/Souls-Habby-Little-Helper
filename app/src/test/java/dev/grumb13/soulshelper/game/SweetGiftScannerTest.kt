package dev.grumb13.soulshelper.game

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Aflæsning af rigtige Sweet Gift-skærmbilleder på tværs af 3 telefoner + Golden Board (kun i den private kopi). */
class SweetGiftScannerTest {
    private fun pixels(name: String, w: Int = 0): Pixels {
        val f = File("../../test-images/$name")
        assumeTrue("skærmbillede mangler: $name", f.exists())
        return pixels(ImageIO.read(f), w)
    }

    private fun pixels(img: BufferedImage, width: Int): Pixels {
        val w = if (width == 0) img.width else width
        val h = img.height * w / img.width
        val o = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        o.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(img, 0, 0, w, h, null)
            dispose()
        }
        return Pixels(w, h, o.getRGB(0, 0, w, h, null, 0, w))
    }

    private fun mask(vararg cells: Pair<Int, Int>): Long {
        var m = 0L
        for ((r, c) in cells) m = m or SweetGift.bit(SweetGift.cell(r, c))
        return m
    }

    private data class Expected(
        val file: String,
        val rowGroups: List<Int>,
        val colGroups: List<Int>,
        val gates: Long,
        val golds: Long,
        val isGolden: Boolean,
        val bar: SweetGift.BarState,
    )

    private val readableBoards = listOf(
        // Phone 1 (945×2048) – normal 2/2
        Expected(
            "sweetgift_main.jpg",
            rowGroups = listOf(0, 0, 1, 2, 3, 0),
            colGroups = listOf(0, 1, 2, 2, 2, 3),
            gates = mask(1 to 5, 2 to 1),
            golds = mask(0 to 5, 1 to 2, 3 to 5, 4 to 5),
            isGolden = false,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 2 (1080×2404) – normal 2/2 (runde 2: 3× Mørk, 2× Blå)
        Expected(
            "sweetgift_r2.png",
            rowGroups = listOf(0, 0, 1, 2, 3, 0),
            colGroups = listOf(0, 1, 2, 3, 1, 4),
            gates = mask(3 to 1, 4 to 1),
            golds = mask(0 to 1, 3 to 3, 3 to 5, 4 to 0),
            isGolden = false,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 2 (1080×2404) – normal 2/2 lige før Golden Gate
        Expected(
            "sweetgift_gold_pre.png",
            rowGroups = listOf(0, 1, 0, 2, 3, 0),
            colGroups = listOf(0, 1, 2, 3, 4, 0),
            gates = mask(2 to 2, 5 to 1),
            golds = mask(0 to 3, 1 to 0, 3 to 1, 5 to 3),
            isGolden = false,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 2 (1080×2404) – GOLDEN BOARD 2/2 (0 Gates, 4× 100 Epic Hero Fragments!)
        Expected(
            "sweetgift_golden.png",
            rowGroups = listOf(0, 0, 1, 2, 3, 4),
            colGroups = listOf(0, 1, 2, 3, 4, 2),
            gates = 0L,
            golds = mask(2 to 0, 2 to 5, 5 to 4, 5 to 5),
            isGolden = true,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 2 (1080×2404) – normal 2/2 efter Golden Board
        Expected(
            "sweetgift_gold_post.png",
            rowGroups = listOf(0, 1, 2, 3, 4, 0),
            colGroups = listOf(0, 1, 1, 2, 3, 1),
            gates = mask(3 to 2, 4 to 5),
            golds = mask(0 to 4, 0 to 5, 2 to 4, 4 to 0),
            isGolden = false,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 2 (1080×2404) – normal 2/2 (runde 8)
        Expected(
            "sweetgift_r8.png",
            rowGroups = listOf(0, 0, 1, 2, 3, 4),
            colGroups = listOf(0, 1, 2, 3, 4, 0),
            gates = mask(0 to 3, 4 to 1),
            golds = mask(1 to 3, 4 to 4, 5 to 0, 5 to 4),
            isGolden = false,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 3 (480×1068) – redigeringstilstand ("Select a reward to change:")
        Expected(
            "sweetgift_edit.png",
            rowGroups = listOf(0, 1, 2, 0, 0, 3),
            colGroups = listOf(0, 1, 0, 0, 2, 3),
            gates = mask(2 to 4, 4 to 4),
            golds = mask(0 to 2, 1 to 0, 3 to 0, 5 to 3),
            isGolden = false,
            bar = SweetGift.BarState.EDITING,
        ),
        // Phone 3 (480×1068) – 1/2 bytte tilbage
        Expected(
            "sweetgift_1of2.png",
            rowGroups = listOf(0, 1, 2, 0, 0, 3),
            colGroups = listOf(0, 1, 0, 0, 2, 3),
            gates = mask(2 to 4, 4 to 2),
            golds = mask(0 to 2, 1 to 0, 3 to 0, 5 to 3),
            isGolden = false,
            bar = SweetGift.BarState.CAN_SWAP,
        ),
        // Phone 3 (480×1068) – 0/2 bytter tilbage (låst før træk)
        Expected(
            "sweetgift_0of2.png",
            rowGroups = listOf(0, 1, 2, 0, 0, 3),
            colGroups = listOf(0, 1, 0, 0, 2, 3),
            gates = mask(2 to 3, 4 to 2),
            golds = mask(0 to 2, 1 to 0, 3 to 0, 5 to 3),
            isGolden = false,
            bar = SweetGift.BarState.LOCKED,
        ),
    )

    @Test fun readsAllNormalEditAndGoldenBoardsAcrossResolutions() {
        for (e in readableBoards) {
            for (w in listOf(0, 720, 1080, 1440)) {
                val px = pixels(e.file, w)
                val found = SweetGiftScanner.find(px)
                assertNotNull("${e.file} w=$w (bestFit=${SweetGiftScanner.bestFit(px)})", found)
                val (loc, board) = found!!
                assertEquals("${e.file} w=$w rowGroups", e.rowGroups, board.rowGroups)
                assertEquals("${e.file} w=$w colGroups", e.colGroups, board.colGroups)
                assertEquals("${e.file} w=$w gates", e.gates, board.gates)
                assertEquals("${e.file} w=$w golds", e.golds, board.golds)
                assertEquals("${e.file} w=$w isGolden", e.isGolden, board.isGolden)
                assertEquals("${e.file} w=$w bar", e.bar, board.bar)
                // Gen-aflæsning via read() på den fundne placering skal give eksakt samme bræt.
                assertEquals("${e.file} w=$w read()", board, SweetGiftScanner.read(px, loc))
            }
        }
    }

    /** "2/2" og "1/2" i bjælken læses på alle telefoner og opløsninger. */
    @Test fun readsSwapsLeft() {
        for (e in readableBoards) for (w in listOf(0, 720, 1080, 1440)) {
            val px = pixels(e.file, w)
            val (at, b) = SweetGiftScanner.find(px)!!
            val want = if (e.bar != SweetGift.BarState.CAN_SWAP) null else if ("1of2" in e.file) 1 else 2
            println(
                "swaps ${e.file} w=$w ${b.swapsLeft} lum=${SweetGiftScanner.barLum(px, at.grid)} " +
                    "${SweetGiftScanner.swapLikeness(px, at.grid)}"
            )
            assertEquals("${e.file} w=$w", want, b.swapsLeft)
        }
    }

    /** Med valgte felter er brættet dæmpet, men redigeringsfeltet ses stadig. Ellers ikke. */
    /** Er bjælken ikke med på billedet, vides det ikke, om der må byttes. Så gives intet svar frem for et gæt. */
    @Test fun noAnswerWhenTheBarIsOutOfSight() {
        val px = pixels("sweetgift_r2.png")
        val at = SweetGiftScanner.find(px)!!.first
        val g = at.grid
        fun cut(bottom: Float): SweetGift.Board? {
            val h = bottom.toInt()
            return SweetGiftScanner.read(Pixels(px.width, h, px.argb.copyOf(px.width * h)), at)
        }
        assertEquals(SweetGift.BarState.CAN_SWAP, cut(g.cy + 4.35f * g.pitch + 14 * g.scale)?.bar)
        assertNull(cut(g.cy + 4.35f * g.pitch))
    }

    @Test fun editPanelIsSeenWhileTilesArePicked() {
        val at = SweetGiftScanner.find(pixels("sweetgift_edit.png"))!!.first
        assertEquals(true, SweetGiftScanner.editing(pixels("sweetgift_edit_sel.png"), at))
        assertEquals(false, SweetGiftScanner.editing(pixels("sweetgift_1of2.png"), at))
        assertEquals(false, SweetGiftScanner.editing(pixels("sweetgift_0of2.png"), at))
        val big = SweetGiftScanner.find(pixels("sweetgift_r2.png"))!!.first
        for (n in listOf(
            "drawing",
            "box",
            "candy_fly",
            "golden",
            "r8"
        )) assertEquals(n, false, SweetGiftScanner.editing(pixels("sweetgift_$n.png"), big))
    }

    @Test fun rejectsMidDrawBoxFlyDimmedEditAndGuidePopup() {
        for (name in listOf(
            "sweetgift_edit_sel.png",
            "sweetgift_drawing.png",
            "sweetgift_box.png",
            "sweetgift_candy_fly.png",
            "sweetgift_guide.jpg",
        )) {
            assertNull("Skal afvise $name", SweetGiftScanner.find(pixels(name)))
        }
    }

    @Test fun rejectsOtherGamesAndPopups() {
        val dir = File("../../test-images")
        assumeTrue("test-images mangler", dir.isDirectory)
        val others = dir.listFiles().orEmpty()
            .filter { it.extension in setOf("png", "jpg") && !it.name.startsWith("sweetgift_") }
        assumeTrue("ingen andre skærmbilleder", others.isNotEmpty())
        var checked = 0
        for (f in others) {
            val img = ImageIO.read(f)
            if (img == null || img.width < 400 || img.height < img.width * 1.3) continue
            checked++
            assertNull("Falsk positiv på ${f.name}", SweetGiftScanner.find(pixels(img, 540)))
        }
        assert(checked >= 10)
    }

    @Test fun endToEndScanAndSolveMatchesVideoShowcases() {
        // 1. Normalt bræt (runde 2): skanner + solver løfter Gate-chancen fra 11,1 % til 25,0 % i 2 bytter.
        val r2 = SweetGiftScanner.find(pixels("sweetgift_r2.png"))
        assertNotNull(r2)
        val r2Plan = SweetGift.solve(r2!!.second, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE)
        assertEquals(4.0 / 36.0, r2Plan.gateBefore, 1e-9)
        assertEquals(9.0 / 36.0, r2Plan.gateAfter, 1e-9)
        assertEquals(2, r2Plan.swaps.size)

        // 2. Golden Board: opdages automatisk og fordobler forventet 100× Epic Hero-gevinst (6/36 → 12/36).
        val gold = SweetGiftScanner.find(pixels("sweetgift_golden.png"))
        assertNotNull(gold)
        val goldPlan = SweetGift.solve(gold!!.second, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE)
        assertEquals(SweetGift.Goal.GOLD_ITEMS, goldPlan.effectiveGoal)
        assertEquals(6.0 / 36.0, goldPlan.goldBefore, 1e-9)
        assertEquals(12.0 / 36.0, goldPlan.goldAfter, 1e-9)
        assertEquals(2, goldPlan.swaps.size)

        // 3. Låst 0/2-bræt: melder klar (0 bytter).
        val locked = SweetGiftScanner.find(pixels("sweetgift_0of2.png"))
        assertNotNull(locked)
        assertEquals(SweetGift.BarState.LOCKED, locked!!.second.bar)
        assertEquals(0, SweetGift.solve(locked.second, maxSwaps = 2).swaps.size)
    }

    /**
     * De fire præmier på det rigtige Golden Board kan kendes fra hinanden, også i en anden størrelse og efter et bytte.
     */
    @Test fun goldenRewardsAreToldApart() {
        fun read(w: Int) = pixels("sweetgift_golden.png", w).let { px ->
            SweetGiftScanner.find(px)!!.let { (f, b) -> Triple(px, f.grid, b) }
        }
        val (px, g, b) = read(1080)
        val h = SweetGiftScanner.heroes(px, g, b)
        assertEquals(4, h.pics.size); assertEquals(h.size * h.size, h.pics[0].size)
        val repeated = SweetGiftScanner.heroes(px, g, b, h)
        org.junit.Assert.assertSame(h.pics, repeated.pics)
        val (px2, g2, b2) = read(1440)
        assertEquals(h.cells, h.locate(SweetGiftScanner.heroes(px2, g2, b2)))
        // Byt om på to af billederne i selve skærmbilledet: brættet læses ens, men præmierne er flyttet.
        val (i, j) = h.cells
        val argb = px.argb.copyOf(); val r = (g.half * 0.95f).toInt()
        for (dy in -r..r) for (dx in -r..r) {
            val a = (g.y(i).toInt() + dy) * px.width + g.x(i).toInt() + dx
            val c = (g.y(j).toInt() + dy) * px.width + g.x(j).toInt() + dx
            argb[a] = px.argb[c]; argb[c] = px.argb[a]
        }
        val moved = SweetGiftScanner.heroes(Pixels(px.width, px.height, argb), g, b, h)
        assertEquals(listOf(j, i) + h.cells.drop(2), h.locate(moved))
        org.junit.Assert.assertSame(h.pics[1], moved.pics[0])
        org.junit.Assert.assertSame(h.pics[0], moved.pics[1])
    }
}
