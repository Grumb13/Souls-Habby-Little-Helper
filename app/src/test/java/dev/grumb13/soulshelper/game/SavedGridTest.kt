package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Den gemte kalibrering: samme aflæsning som en ny måling, og aldrig brugt på en forkert skærm. */
class SavedGridTest {
    private fun load(name: String): Pixels {
        val i = ImageIO.read(File("../../test-images/$name").also { assumeTrue(it.exists()) })
        return Pixels(i.width, i.height, i.getRGB(0, 0, i.width, i.height, null, 0, i.width))
    }

    /** Gennem tekstformen, som i indstillingerne. */
    private fun stored(
        px: Pixels,
        a: Float,
        b: Float,
        c: Float
    ) = SavedGrid.parse(SavedGrid(px.width, px.height, a, b, c).encode())!!

    private val petImage = "../database/sources/2026-12-25-pet-memory-main.png"

    @Test fun textFormSurvivesAndBadTextIsIgnored() {
        val g = SavedGrid(1080, 2404, 539.5f, 1312.25f, 2.0123f)
        assertEquals(g, SavedGrid.parse(g.encode()))
        for (s in listOf(
            null,
            "",
            "1,2,3",
            "a,2,3,4,5",
            "1080,2404,1,2,NaN",
            "1080,2404,1,2,0",
            "0,0,1,2,3"
        )) assertNull(s, SavedGrid.parse(s))
    }

    @Test fun otherScreenSizeDoesNotFit() {
        val g = SavedGrid(4, 6, 1f, 1f, 1f)
        assertTrue(g.fits(Pixels(4, 6, IntArray(24)))); assertFalse(g.fits(Pixels(6, 4, IntArray(24))))
    }

    @Test fun bingo() {
        val px = load("bingo_autumn_a.jpg"); val (f, open) = BingoScanner.find(px)!!
        val s = stored(px, f.grid.cx, f.grid.cy, f.grid.scale)
        assertEquals(open, BingoScanner.read(px, BingoScanner.Found(BingoGrid(s.a, s.b, s.c), 0f)))
    }

    @Test fun mimic() {
        val px = load("mimic_first.png"); val (f, r) = MimicScanner.find(px)!!
        val s = stored(px, f.grid.cx, f.grid.cy, f.grid.scale)
        assertEquals(r, MimicScanner.read(px, MimicScanner.Found(MimicGrid(s.a, s.b, s.c))))
    }

    @Test fun pets() {
        val px = load(petImage); val (f, r) = PetScanner.find(px)!!
        assertTrue(f.clear)
        val s = stored(px, f.grid.cx, f.grid.cy, f.grid.scale)
        val got = PetScanner.findAt(px, PetGrid(s.a, s.b, s.c))!!
        assertEquals(PetMemory.allPairs(r.cards)?.toList(), PetMemory.allPairs(got.second.cards)?.toList())
    }

    @Test fun sweetGift() {
        val px = load("sweetgift_r2.png"); val (f, b) = SweetGiftScanner.find(px)!!
        val g = f.grid; val s = stored(px, g.cx, g.cy, g.scale)
        fun at(p: Pixels, x: Float, y: Float) =
            SweetGiftScanner.read(p, SweetGiftScanner.Found(SweetGiftGrid(x, y, s.c), 0f))
        assertEquals(b, at(px, s.a, s.b))
        // En halv eller hel plads forskudt, og andre skærme, må ikke godtages.
        for (d in listOf(-1f, -0.5f, 0.5f, 1f)) {
            assertNull("y $d", at(px, s.a, s.b + d * g.pitch))
            assertNull("x $d", at(px, s.a + d * g.pitch, s.b))
        }
        for (n in listOf("bingo_autumn_a.jpg", "mimic_first.png", "board.png", "sweetgift_guide.jpg")) {
            val o = load(n); val z = o.width / px.width.toFloat()
            assertNull(
                n,
                SweetGiftScanner.read(o, SweetGiftScanner.Found(SweetGiftGrid(g.cx * z, g.cy * z, g.scale * z), 0f))
            )
        }
    }

    /** Ét felt forskudt rammer stadig næsten alle fuger: det må ikke godtages. */
    @Test fun lucky() {
        for (n in listOf("board.png", "real_14of20_overlay.png")) {
            val px = load(n); val g = Calibrator.find(px)!!
            val s = stored(px, g.x0, g.y0, g.pitch)
            assertTrue(n, Calibrator.sits(px, BoardGrid(s.a, s.b, s.c)))
            for (d in listOf(-1f, 1f)) for (e in listOf(0.97f, 1f, 1.03f)) {
                assertFalse("$n op/ned $d", Calibrator.sits(px, g.copy(y0 = g.y0 + d * e * g.pitch)))
                assertFalse("$n side $d", Calibrator.sits(px, g.copy(x0 = g.x0 + d * e * g.pitch)))
            }
        }
        for (i in 1..6) assertFalse("popup$i", load("popup$i.png").let { p ->
            Calibrator.sits(p, Calibrator.find(load("board.png"))!!)
        })
    }

    /** Værktøjet startet på en anden skærm, eller pladen er flyttet: den gemte plads må ikke godtages. */
    @Test fun wrongScreenIsRefused() {
        val pet = load(petImage); val pg = PetScanner.find(pet)!!.first.grid
        val bingo = load("bingo_autumn_a.jpg"); val bg = BingoScanner.find(bingo)!!.first.grid
        val mimic = load("mimic_first.png"); val mg = MimicScanner.find(mimic)!!.first.grid
        fun k(a: Pixels, b: Pixels) = a.width / b.width.toFloat()
        for (o in listOf(bingo, mimic)) {
            val z = k(o, pet)
            assertNull(PetScanner.findAt(o, PetGrid(pg.cx * z, pg.cy * z, pg.scale * z)))
        }
        for (o in listOf(pet, mimic)) {
            val z = k(o, bingo)
            assertNull(BingoScanner.read(o, BingoScanner.Found(BingoGrid(bg.cx * z, bg.cy * z, bg.scale * z), 0f)))
        }
        for (o in listOf(pet, bingo)) {
            val z = k(o, mimic)
            assertNull(MimicScanner.read(o, MimicScanner.Found(MimicGrid(mg.cx * z, mg.cy * z, mg.scale * z))))
        }
        for (d in listOf(-30f, 30f)) {
            assertNull(PetScanner.findAt(pet, PetGrid(pg.cx, pg.cy + d * pg.scale, pg.scale)))
            assertNull(
                BingoScanner.read(bingo, BingoScanner.Found(BingoGrid(bg.cx, bg.cy + d * bg.scale, bg.scale), 0f))
            )
            assertNull(MimicScanner.read(mimic, MimicScanner.Found(MimicGrid(mg.cx, mg.cy + d * mg.scale, mg.scale))))
        }
    }
}
