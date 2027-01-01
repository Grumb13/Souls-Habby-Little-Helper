package dev.grumb13.soulshelper.game

import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Aflæsning af rigtige skærmbilleder fra spillet. Billederne tilhører spillets udgiver og ligger
 * derfor ikke i repoet (se app/build.gradle.kts: test-images/); uden dem springes testene over.
 */
class GameTest {
    private fun load(name: String): BufferedImage {
        val url = javaClass.classLoader!!.getResource(name)
        assumeTrue("test image $name not present", url != null)
        return ImageIO.read(url)
    }

    private fun pixels(img: BufferedImage): Pixels {
        val w = img.width; val h = img.height
        return Pixels(w, h, img.getRGB(0, 0, w, h, null, 0, w))
    }

    private fun scaled(img: BufferedImage, f: Double): BufferedImage {
        val out = BufferedImage((img.width * f).toInt(), (img.height * f).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(
            java.awt.RenderingHints.KEY_INTERPOLATION,
            java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR
        )
        g.drawImage(img, 0, 0, out.width, out.height, null)
        g.dispose()
        return out
    }

    @Test fun findsBoardOnScreenshot() {
        val g = Calibrator.find(pixels(load("board.png")))
        assertNotNull(g)
        // Målt i billedet: felt (0,0) har centrum (128, 591), afstand 55 px.
        assertEquals(128f, g!!.x0, 1f)
        assertEquals(591f, g.y0, 1f)
        assertEquals(55f, g.pitch, 0.5f)
    }

    @Test fun findsBoardWhenScaled() {
        for (f in listOf(2.0, 2.6667)) {
            val g = Calibrator.find(pixels(scaled(load("board.png"), f)))
            assertNotNull("scale $f", g)
            assertEquals("pitch at $f", 55 * f, g!!.pitch.toDouble(), 1.0)
            assertEquals("x0 at $f", 128 * f, g.x0.toDouble(), 2.0)
            assertEquals("y0 at $f", 591 * f, g.y0.toDouble(), 2.0)
        }
    }

    @Test fun rejectsTipsPopups() {
        for (i in 1..6) assertNull("popup$i", Calibrator.find(pixels(load("popup$i.png"))))
    }

    @Test fun verifySeesBoardAndPopups() {
        val board = pixels(load("board.png"))
        val g = Calibrator.find(board)!!
        assertTrue(Calibrator.verify(board, g))
        for (i in 1..6) assertTrue("popup$i", !Calibrator.verify(pixels(load("popup$i.png")), g))
    }

    @Test fun readsEmptyBoardAndBlocks() {
        val px = pixels(load("board.png"))
        val res = Detector.read(px, Calibrator.find(px)!!)
        assertEquals(0, res.mask)
        assertEquals(Shape.L, res.current)
        assertNull(res.hold)
    }

    @Test fun readsBlocksWhenScaled() {
        val px = pixels(scaled(load("board.png"), 2.6667))
        val res = Detector.read(px, Calibrator.find(px)!!)
        assertEquals(0, res.mask)
        assertEquals(Shape.L, res.current)
    }

    /**
     * Skærmbilleder fra rigtigt spil: Hold er FYLDT (lille, mørkere blok). Den gamle detektor
     * så Hold som tom og bad om "Tap Hold" igen og igen. Billederne har vores egen ring og prik
     * ovenpå Hold; detektoren skal tåle det.
     */
    @Test fun readsFilledHold() {
        val a = pixels(load("hold_t.png"))
        val ra = Detector.read(a, Calibrator.find(a)!!)
        assertEquals(Shape.L, ra.current)
        assertEquals(Shape.T, ra.hold)
        // Her dækker vores prik næsten hele L'et i Hold; kun den aktuelle blok kan aflæses.
        // (Appen selv fotograferer kun spillets vindue, uden vores overlays.)
        val b = pixels(load("hold_l.png"))
        val rb = Detector.read(b, Calibrator.find(b)!!)
        assertEquals(Shape.T, rb.current)
        // Men Hold må aldrig ses som TOM: enten genkendt som L eller markeret ukendt.
        assertTrue("hold=${rb.hold} unknown=${rb.holdUnknown}", rb.hold == Shape.L || rb.holdUnknown)
        assertTrue(Solver.suggest(rb.mask, rb.current, rb.hold, 20, null, rb.holdUnknown) !is Suggestion.PutInHold)
    }

    @Test fun emptyHoldIsNotUnknown() {
        val px = pixels(load("board.png"))
        val res = Detector.read(px, Calibrator.find(px)!!)
        assertNull(res.hold)
        assertTrue(!res.holdUnknown)
    }

    /** Dæk en del af brættet med en mørk flade (som en popup eller et banner). */
    private fun covered(img: BufferedImage, x0: Float, y0: Float, x1: Float, y1: Float): Pixels {
        val copy = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        copy.createGraphics().apply { drawImage(img, 0, 0, null); color = java.awt.Color(30, 24, 40)
            fillRect(x0.toInt(), y0.toInt(), (x1 - x0).toInt(), (y1 - y0).toInt()); dispose() }
        return pixels(copy)
    }

    @Test fun verifyRejectsHalfCoveredBoard() {
        val img = load("board.png")
        val g = Calibrator.find(pixels(img))!!
        val midX = g.x0 + 2f * g.pitch
        // Venstre halvdel dækket (ca. 2,5 felter): afvises.
        assertTrue(!Calibrator.verify(covered(img, g.left - 5, g.top - 5, midX, g.bottom + 5), g))
        // Et lille område (ét felt over et kryds): godtages stadig.
        val cx = g.x0 + 1.5f * g.pitch; val cy = g.y0 + 1.5f * g.pitch
        assertTrue(
            Calibrator.verify(
                covered(img, cx - g.pitch / 2, cy - g.pitch / 2, cx + g.pitch / 2, cy + g.pitch / 2),
                g
            )
        )
        // En forhåndsvisning lidt større end et felt (1,1 × pitch) over et kryds: godtages også.
        val h = 0.55f * g.pitch
        assertTrue(Calibrator.verify(covered(img, cx - h, cy - h, cx + h, cy + h), g))
    }

    @Test fun shapesMatchGameTips() {
        assertEquals(setOf(0 to 0, 0 to 1, 0 to 2), Shape.H3.pattern)
        assertEquals(setOf(0 to 0, 0 to 1, 1 to 0), Shape.L.pattern)
        assertEquals(setOf(0 to 0, 0 to 1, 1 to 0, 1 to 1), Shape.O.pattern)
        assertEquals(setOf(0 to 0, 0 to 1, 0 to 2, 1 to 1), Shape.T.pattern)
        assertEquals(setOf(0 to 1, 1 to 0, 1 to 1, 1 to 2, 2 to 1), Shape.PLUS.pattern)
    }

    @Test fun edgeClipsAndValidity() {
        assertEquals(2, Board.count(Board.cover(Shape.H3, 0, 0)))
        val full = (1 shl 25) - 1
        assertTrue(!Board.isValid(full, Shape.PLUS, 2, 2))
        // Mangler kun (0,0): række 0 og kolonne 0 er ufærdige, de andre 8 linjer er fulde.
        assertEquals(8, Board.fullLines(full and Board.bit(0, 0).inv()))
    }

    @Test fun solverFillsHoldThenReachesTarget() {
        assertEquals(Suggestion.PutInHold(Shape.L), Solver.suggest(0, Shape.L, null, 20))
        var mask = 0
        var moves = 0
        while (Board.count(mask) < 20 && moves < 25) {
            val s = Solver.suggest(mask, Shape.PLUS, Shape.O, 20) as Suggestion.Place
            mask = Board.place(mask, s.shape, s.row, s.col)
            moves++
        }
        assertTrue("reached 20 in $moves", Board.count(mask) >= 20)
        assertEquals(Suggestion.Done, Solver.suggest(mask, Shape.PLUS, Shape.O, 20))
        assertTrue(Solver.suggest(mask, Shape.PLUS, Shape.O, 25) is Suggestion.Place)
    }
}
