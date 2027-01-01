package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Finder kalibreringen pladen, når den er større, mindre eller ligger lidt højere, end på telefonerne i testbillederne?
 */
class CalibrationTest {
    private val zooms = listOf(0.88, 0.91, 0.94, 0.97, 1.0, 1.03, 1.06)

    /** Billedet skaleret [z] gange og flyttet [up] pixels op på en skærm, der stadig er 1080 bred. */
    private fun screen(img: BufferedImage, z: Double, up: Int): Pixels {
        val w = (1080 * z).toInt(); val ih = img.height * w / img.width; val h = 1080 * img.height / img.width
        val o = BufferedImage(1080, h, BufferedImage.TYPE_INT_RGB)
        o.createGraphics().apply {
            color = Color(0x30, 0x38, 0x40); fillRect(0, 0, 1080, h)
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(img, (1080 - w) / 2, (h - ih) / 2 - up, w, ih, null); dispose()
        }
        return Pixels(1080, h, o.getRGB(0, 0, 1080, h, null, 0, 1080))
    }

    /** Aldrig en forkert aflæsning; skriver ud, hvor pladen slet ikke blev læst. */
    private fun <T> sweepImage(name: String, img: BufferedImage, want: T, read: (Pixels) -> T?): Int {
        var missed = 0
        for (z in zooms) for (up in listOf(0, 40)) {
            val got = read(screen(img, z, up))
            if (got == null) {
                missed++
                println("kalibrering: $name zoom=$z op=$up ikke læst")
            } else assertEquals("$name zoom=$z op=$up", want, got)
        }
        return missed
    }

    private fun <T> sweep(names: List<String>, read: (Pixels) -> T?): Int {
        var missed = 0
        for (n in names) {
            val img = ImageIO.read(File("../../test-images/$n").also { assumeTrue(it.exists()) })
            val want = read(screen(img, 1.0, 0)); assertNotNull(n, want)
            missed += sweepImage(n, img, want, read)
        }
        println(
            "kalibrering: ${names.size * zooms.size * 2 - missed} af ${names.size * zooms.size * 2} læst " +
                "(${names[0]} …)"
        )
        return missed
    }

    @Test fun mimic() {
        val m = sweep(
            listOf(
                "mimic_items_it.jpg",
                "mimic_first.png",
                "mimic_t1.0.png",
                "mimic_t18.5.png",
                "mimic_t33.0.png",
                "mimic_t29.0.png"
            )
        ) { px ->
            // Tælleren må godt være ulæselig på et zoomet billede, men aldrig forkert.
            MimicScanner.find(px)?.second?.let { r ->
                assertTrue("$r", r.counted == null || r.counted == Mimic.bombsLeft(r.open))
                r.copy(counted = null)
            }
        }
        assertTrue("$m", m <= 8)
    }

    @Test fun bingo() {
        val m = sweep(listOf("bingo_autumn_a.jpg", "bingo_autumn_b.jpg", "bingo_crystal_6of8.jpg")) {
            BingoScanner.find(it)?.second
        }
        assertTrue("$m", m <= 4)
    }

    /** Pet Memory måler allerede bredt og må ikke vente på et ekstra billede: kortene vises kun få sekunder. */
    @Test fun pets() {
        val m = sweep(listOf("../database/sources/2026-12-25-pet-memory-main.png")) { px ->
            PetScanner.find(px)?.let { PetMemory.allPairs(it.second.cards)?.toList() }
        }
        assertTrue("$m", m <= 2)
    }

    @Test fun twoPicturesMustAgree() {
        val c = Calibration()
        assertFalse(c.confirm(540f, 1300f, 2f)); assertTrue(c.pending)
        assertFalse("en række forskudt", c.confirm(540f, 1418f, 2f))
        assertTrue(c.confirm(541f, 1420f, 2.01f)); assertFalse(c.pending)
        assertFalse(c.confirm(540f, 1300f, 2f)); c.miss()
        assertFalse("ikke i træk", c.confirm(540f, 1300f, 2f))
    }
}
