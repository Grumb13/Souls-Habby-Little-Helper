package dev.grumb13.soulshelper.game

import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Regressionstest for v0.3.5-feltklassificeringen: brune/gønne/highlight-andele i stedet for én
 * absolut farveuniformitet. Dækker appens egen markering, alle preview-felter (inkl. stjernecellen),
 * lysstyrke ±20 % og gnist-/glimmer-frames fra optagelsen (crops i test-resources/).
 */
class DetectorRobustnessTest {
    /** Mangler billedet (offentlig kopi), springes testen over i stedet for at bestå uden at teste noget. */
    private fun load(n: String): BufferedImage {
        val url = javaClass.classLoader!!.getResource(n)
        assumeTrue("$n mangler", url != null)
        return ImageIO.read(url)
    }

    private fun pixels(img: BufferedImage): Pixels {
        val w = img.width; val h = img.height
        val argb = img.getRGB(0, 0, w, h, null, 0, w)
        for (i in argb.indices) argb[i] = argb[i] or 0xFF000000.toInt()
        return Pixels(w, h, argb)
    }

    private fun brightness(img: BufferedImage, f: Double): BufferedImage {
        val out = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val p = img.getRGB(x, y)
            val r = (((p shr 16) and 255) * f).toInt().coerceIn(0, 255)
            val g = (((p shr 8) and 255) * f).toInt().coerceIn(0, 255)
            val b = ((p and 255) * f).toInt().coerceIn(0, 255)
            out.setRGB(x, y, (r shl 16) or (g shl 8) or b)
        }
        return out
    }

    @Test fun overlayHighlightIsNotFlipped() {
        val img = load("real_14of20_overlay.png")
        val px = pixels(img)
        val g = Calibrator.find(px)!!
        val r = Detector.read(px, g)
        assertEquals("flipped", 14, Board.count(r.mask))
        assertEquals("mask", 16647111, r.mask)
        assertEquals("no preview", 0, r.preview)
        assertEquals(Shape.PLUS, r.current)
        assertEquals(Shape.H3, r.hold)
    }

    @Test fun previewKeepsFlippedCountAndMarksAllFourCells() {
        val img = load("preview_plus.png")
        val px = pixels(img)
        val g = Calibrator.find(px)!!
        val r = Detector.read(px, g)
        assertEquals("flipped", 14, Board.count(r.mask))
        assertEquals("mask", 16647111, r.mask)
        val expected = Board.bit(1, 0) or Board.bit(2, 0) or Board.bit(2, 1) or Board.bit(3, 0)
        assertEquals("preview bits", expected, r.preview)
        assertTrue(r.isPreview)
    }

    // Fast grid fra board.png (målt: 128, 591, 55); bruges så lysstyrketesten isolerer Detector
    // fra Calibrator (hvis faste fuge-bånd stadig er absolutte).
    private fun fixedGrid() = BoardGrid(128f, 591f, 55f)

    @Test fun detectorStableUnderBrightnessChange() {
        val board = load("board.png")
        for (f in listOf(0.8, 1.2)) {
            val px = pixels(brightness(board, f))
            val r = Detector.read(px, fixedGrid())
            assertEquals("board mask at brightness $f", 0, r.mask)
            assertEquals("board preview at brightness $f", 0, r.preview)
            assertEquals("board shape at brightness $f", Shape.L, r.current)
        }
    }

    @Test fun overlayStableUnderBrightnessChange() {
        val img = load("real_14of20_overlay.png")
        for (f in listOf(0.8, 1.2)) {
            val px = pixels(brightness(img, f))
            val r = Detector.read(px, fixedGrid())
            assertEquals("overlay mask at brightness $f", 16647111, r.mask)
            assertEquals("overlay preview at brightness $f", 0, r.preview)
        }
    }

    private fun frame(name: String, x0: Float, y0: Float, pitch: Float): Detector.Result {
        val px = pixels(load(name))
        return Detector.read(px, BoardGrid(x0, y0, pitch))
    }

    /** Gnister/linje-glimmer på brune felter må ikke tælles som vendte. */
    @Test fun sparkleFramesDoNotAddFalseFlips() {
        frame("v035_f010500.png", 57.5f, 55.0f, 109.9f).let { r ->
            assertEquals(
                "10.5s mask",
                319,
                r.mask
            ); assertEquals("10.5s flipped", 7, Board.count(r.mask)); assertEquals(0, r.preview)
        }
        frame("v035_f015000.png", 58.1f, 55.1f, 109.8f).let { r ->
            assertEquals("15.0s mask", 319, r.mask); assertEquals("15.0s flipped", 7, Board.count(r.mask))
        }
        frame("v035_f015250.png", 57.0f, 55.0f, 110.0f).let { r ->
            assertEquals("15.25s mask", 319, r.mask); assertEquals("15.25s flipped", 7, Board.count(r.mask))
            val expected = Board.bit(1, 1) or Board.bit(1, 2) or Board.bit(2, 1) or Board.bit(2, 2)
            assertEquals("15.25s preview", expected, r.preview)
        }
        frame("v035_f060500.png", 57.5f, 54.5f, 110.0f).let { r ->
            assertEquals("60.5s mask", 32504319, r.mask); assertEquals("60.5s flipped", 22, Board.count(r.mask))
        }
    }
}
