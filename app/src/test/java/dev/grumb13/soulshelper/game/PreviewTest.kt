package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import javax.imageio.ImageIO

/**
 * Rigtige telefonbilleder (runde 10, 14/20 vendt). preview_plus.png: spillets forhåndsvisning af
 * et kors (Cancel/Choose). real_14of20_overlay.png: samme bræt med appens egen markering på (et
 * skærmbillede fra telefonen; appen selv ser ikke sit overlay), bruges kun til at finde brættet.
 * Billederne ligger uden for repoet (test-images/); mangler de, springes testene over.
 */
class PreviewTest {
    private fun load(n: String): Pixels {
        val url = javaClass.classLoader!!.getResource(n)
        assumeTrue("test image $n not present", url != null)
        val img = ImageIO.read(url); val w = img.width; val h = img.height
        return Pixels(w, h, img.getRGB(0, 0, w, h, null, 0, w))
    }

    private fun grid() = Calibrator.find(load("real_14of20_overlay.png"))!!

    @Test fun realBoardIsFoundAndBlocksRead() {
        val r = Detector.read(load("real_14of20_overlay.png"), grid())
        assertEquals(Shape.PLUS, r.current)
        assertEquals(Shape.H3, r.hold)
        assertFalse(r.isPreview)
    }

    @Test fun gamePreviewIsRecognised() {
        val px = load("preview_plus.png"); val g = grid()
        assertTrue(Calibrator.verify(px, g))
        val r = Detector.read(px, g)
        assertTrue(r.key, r.isPreview)
        // Korsets tre felter på brættet: over, til højre for og under det trykkede felt (række 3, kol. 1).
        for ((row, col) in listOf(1 to 0, 2 to 1, 3 to 0)) assertTrue(r.key, r.preview and Board.bit(row, col) != 0)
        assertNotNull(r)
    }
}
