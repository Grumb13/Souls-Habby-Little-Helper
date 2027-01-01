package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/** Aflæsning af rigtige skærmbilleder (kun i den private kopi). */
class MimicScannerTest {
    private fun pixels(name: String, w: Int = 0): Pixels {
        val f = File("../../test-images/$name")
        assumeTrue("skærmbillede mangler", f.exists())
        return pixels(ImageIO.read(f), w)
    }

    private fun pixels(img: BufferedImage, width: Int): Pixels {
        val w = if (width == 0) img.width else width; val h = img.height * w / img.width
        val o = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        o.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(img, 0, 0, w, h, null)
            dispose()
        }
        return Pixels(w, h, o.getRGB(0, 0, w, h, null, 0, w))
    }

    private fun show(open: Long) = (0 until Mimic.CELLS).joinToString("") {
        if (open and Mimic.bit(it) != 0L) "O" else "."
    }

    private val round = listOf(
        Triple(
            "1.0",
            24,
            "OO.O.OOOOOOOO.OO.O.OO.OOOO..OOO.OOO..OOO.OOO.O.OO"
        ), Triple("5.0", 30, "OO.O.OOOOOOOO.OO.O.OO.OOOO..OOO.OOO..OOO..OO.O.OO"),
        Triple(
            "8.0",
            29,
            "OO.O.OOOOOOOO..O.O.OO.OOOO..OOO.OOO..OOO..OO.O.OO"
        ), Triple("13.0", 37, "OO.O.OOOOOOOO..O.O.OO.OOOO...OO.OOO..OOO..OO.O.OO"),
        Triple(
            "18.5",
            38,
            "OO.O.OOOOOOOO..O.O.OO.OOOO...OO.OOO..OOO..OO...OO"
        ), Triple("22.0", 39, "OO.O.OOOOOOOO..O.O.OO.OOOO...OO.OO...OOO..OO...OO"),
        Triple(
            "26.5",
            32,
            "OO.O.OOOOOOOO..O.O.O..OOOO...OO.OO...OOO..OO...OO"
        ), Triple("29.0", 25, "OO...OOOOOOOO..O.O.O..OOOO...OO.OO...OOO..OO...OO"),
        Triple("33.0", 17, "OO....OOOOOOO..O.O.O..OOOO...OO.OO...OOO..OO...OO"),
    )

    @Test fun readsAWholeRound() {
        for ((t, at, open) in round) for (w in listOf(540, 720, 1080, 1220, 1440)) {
            val px = pixels("mimic_t$t.png", w); val r = MimicScanner.find(px)
            assertNotNull("$t $w", r)
            assertEquals("$t $w", open, show(r!!.second.open)); assertEquals("$t $w", at, r.second.at)
            assertEquals(r.second, MimicScanner.read(px, r.first))
            assertEquals("tæller $t $w", Mimic.bombsLeft(r.second.open), r.second.counted)
        }
    }

    @Test fun readsOtherPhonesAndDroppedItems() {
        // Telt efter på billederne: 1 bombe tilbage, 7 tabte genstande ligger på felter, der stadig findes.
        for ((name, at, open) in listOf(
            Triple("mimic_items_it.jpg", 39, "O.OOO.OO....O..OOOO...OOOOO...O.O..O.OOOOO.O....O"),
            Triple("mimic_first.png", 24, ".OOOO.OO.OOOO.OOOO.OO.O.OO..O.OOOOO.OOO.OOO.OOO.O"),
        )) for (w in listOf(0, 720, 1080, 1440)) {
            val r = MimicScanner.find(pixels(name, w))
            assertNotNull("$name $w", r)
            if (w == 0) println(
                "scan: $name ${r!!.first.grid} at=${r.second.at} bomber=${Mimic.bombsLeft(r.second.open)} " +
                    "${show(r.second.open).chunked(7)}"
            )
            assertEquals("$name $w", at, r!!.second.at)
            assertEquals("$name $w", open, show(r.second.open))
            assertEquals("tæller $name $w", if (at == 24) 10 else 1, r.second.counted)
        }
    }

    @Test fun unclearOrFinishedBoardsAreNotRead() {
        for (n in listOf(
            "mimic_autumn_start.jpg",
            "mimic_before.png",
            "mimic_success.png"
        )) assertNull(n, MimicScanner.find(pixels(n)))
    }

    @Category(Slow::class) @Test fun otherScreensAreRejected() {
        val files = listOf("../../database/sources", "../../test-images").flatMap {
            File(it).listFiles()?.toList().orEmpty()
        }
            .filter { it.extension in setOf("png", "jpg") && !it.name.startsWith("mimic_") }
        assumeTrue("skærmbilleder mangler", files.isNotEmpty())
        var worst = 0f; var seen = 0
        for (f in files) {
            val img = ImageIO.read(f); if (img.width < 400 || img.height < img.width * 1.5) continue
            val px = pixels(img, 540); seen++
            assertNull(f.name, MimicScanner.find(px)); worst = maxOf(worst, MimicScanner.bestFit(px))
        }
        println(
            "scan: $seen andre skærme afvist, højeste fit $worst; plader " +
                "${round.minOf { MimicScanner.bestFit(pixels("mimic_t${it.first}.png")) }}, " +
                    "${MimicScanner.bestFit(pixels("mimic_items_it.jpg"))}"
        )
    }
}
