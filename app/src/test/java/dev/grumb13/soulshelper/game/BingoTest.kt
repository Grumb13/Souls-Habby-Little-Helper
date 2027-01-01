package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import dev.grumb13.soulshelper.game.BingoTracker.Phase
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/** Magic Bingo: beregningen, aflæsningen og det, der sker mellem to billeder. */
class BingoTest {
    private fun mask(s: String) = s.replace(" ", "").foldIndexed(0) { i, m, c -> if (c == '1') m or (1 shl i) else m }

    // ------------------------------------------------------------------ beregning

    @Test fun linesAreCounted() {
        assertEquals(12, Bingo.LINES.size)
        assertEquals(12, Bingo.bingos((1 shl 25) - 1))
        assertEquals(0, Bingo.bingos(0))
        assertEquals(4, Bingo.bingos(mask("10111 11111 00101 00111 00101")))
    }

    /** Uafhængig facit: ren rekursion uden de smarte bitmasker. */
    private fun brute(open: Int, memo: HashMap<Int, Double>): Double = memo.getOrPut(open) {
        val k = Integer.bitCount(open)
        if (k == Bingo.OPENED) return@getOrPut minOf(Bingo.bingos(open), Bingo.TOP).toDouble()
        val next = (0 until 25).filter { open shr it and 1 == 0 }.map { brute(open or (1 shl it), memo) }
        if (k % 2 == 0) next.max() else next.average()
    }

    @Test fun adviceMatchesBruteForce() {
        val rnd = Random(3)
        repeat(12) { round ->
            val k = if (round < 4) 8 else 10 + 2 * (round % 3)
            var m = 0
            while (Integer.bitCount(m) < k) m = m or (1 shl rnd.nextInt(25))
            val memo = HashMap<Int, Double>()
            val a = Bingo.advise(m)!!
            assertEquals(0, m shr a.cell and 1)
            assertEquals(brute(m, memo), a.expected.toDouble(), 1e-3)
            assertEquals(brute(m, memo), brute(m or (1 shl a.cell), memo), 1e-3)
        }
    }

    @Test fun middleFirstAndNothingOutOfTurn() {
        assertEquals(12, Bingo.advise(0)!!.cell)
        assertNull(Bingo.advise(1))
        assertNull(Bingo.advise(0xFFFF))
    }

    @Category(Slow::class) @Test fun firstValueMatchesPlay() {
        // Snittet over spillets første felt er værdien af at åbne midten.
        var sum = 0.0; var slowest = 0L
        for (c in 0 until 25) if (c != 12) {
            val t = System.nanoTime()
            sum += Bingo.advise((1 shl 12) or (1 shl c))!!.expected
            slowest = maxOf(slowest, System.nanoTime() - t)
        }
        println("bingo: værdi af midten ${sum / 24}, langsomste beregning ${slowest / 1_000_000} ms")
        assertEquals(Bingo.FIRST.toDouble(), sum / 24, 2e-3)
    }

    /**
     * Tallene, appen viser for de to mål (Ui.bingoGoalRow og Content). De er regnet præcist ud over alle plader;
     * her spilles med [Bingo.advise] selv for at se, at de passer.
     */
    @Category(Slow::class) @Test fun goalOdds() {
        for (o in listOf(
            Odds(Bingo.Goal.MOST_BINGOS, 0.9667, 0.2585, 3.2252), Odds(Bingo.Goal.CHEST_4, 0.9472, 0.2624, 3.2095))) {
            val rnd = Random(11); val n = 800; var a3 = 0; var a4 = 0; var sum = 0
            repeat(n) {
                var m = 0
                while (Integer.bitCount(m) < Bingo.OPENED) {
                    m = m or (1 shl Bingo.advise(m, o.goal)!!.cell)
                    var c: Int
                    do c = rnd.nextInt(25) while (m shr c and 1 == 1)
                    m = m or (1 shl c)
                }
                val b = minOf(Bingo.bingos(m), Bingo.TOP)
                sum += b
                if (b >= 3) a3++
                if (b >= 4) a4++
            }
            println("bingo: ${o.goal} 3+ ${a3 * 100.0 / n} % · 4 ${a4 * 100.0 / n} % · snit ${sum.toDouble() / n}")
            // Omkring fire standardafvigelser.
            assertEquals(o.three, a3.toDouble() / n, 0.032)
            assertEquals(o.four, a4.toDouble() / n, 0.062)
            assertEquals(o.mean, sum.toDouble() / n, 0.075)
        }
    }

    private data class Odds(val goal: Bingo.Goal, val three: Double, val four: Double, val mean: Double)

    // ------------------------------------------------------------------ rigtige skærmbilleder (kun i den private kopi)

    private fun image(name: String): BufferedImage {
        val f = File("../../test-images/$name")
        assumeTrue("skærmbillede mangler", f.exists())
        return ImageIO.read(f)
    }

    private fun pixels(img: BufferedImage, w: Int = img.width): Pixels {
        val h = img.height * w / img.width
        val o = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        o.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(img, 0, 0, w, h, null)
            dispose()
        }
        return Pixels(w, h, o.getRGB(0, 0, w, h, null, 0, w))
    }

    private val real = mapOf(
        "bingo_autumn_a.jpg" to "10111 11111 00101 00111 00101",
        "bingo_autumn_b.jpg" to "00101 00111 00100 11111 11111",
        "bingo_crystal_6of8.jpg" to "00000 00100 11100 00000 00000",
    )

    @Test fun readsRealBoardsAtManySizes() {
        for ((name, want) in real) for (w in listOf(540, 720, 1080, 1170, 1220, 1440)) {
            val px = pixels(image(name), w)
            val r = BingoScanner.find(px)
            assertNotNull("$name $w fit=${BingoScanner.bestFit(px)}", r)
            assertEquals("$name $w", Integer.toBinaryString(mask(want)), Integer.toBinaryString(r!!.second))
            assertEquals(mask(want), BingoScanner.read(px, r.first))
            println("bingo: $name $w fit=${r.first.fit} ${r.first.grid}")
        }
    }

    @Test fun unclearBoardsAreNotRead() {
        for (n in listOf("bingo_autumn_reset.jpg", "bingo_crystal_reset.png", "bingo_crystal_glow.png"))
            assertNull(n, BingoScanner.find(pixels(image(n))))
        // Pladen er fundet, og så kommer Reset-vinduet hen over den.
        val at = BingoScanner.find(pixels(image("bingo_autumn_a.jpg")))!!.first
        assertNull(BingoScanner.read(pixels(image("bingo_autumn_reset.jpg")), at))
    }

    @Category(Slow::class) @Test fun otherScreensAreRejected() {
        val files = listOf("../../database/sources", "../../test-images").flatMap {
            File(it).listFiles()?.toList().orEmpty()
        }
            .filter { it.extension in setOf("png", "jpg") && !it.name.startsWith("bingo_") }
        assumeTrue("skærmbilleder mangler", files.isNotEmpty())
        var worst = 0f; var seen = 0
        for (f in files) {
            val img = ImageIO.read(f); if (img.width < 400 || img.height < img.width * 1.5) continue
            val px = pixels(img, 1080); seen++
            assertNull(f.name, BingoScanner.find(px))
            worst = maxOf(worst, BingoScanner.bestFit(px))
        }
        println("bingo: $seen andre skærme afvist, højeste fit $worst")
    }

    // ------------------------------------------------------------------ tegnet plade (virker også uden billeder)

    private class BoardStyle(
        val w: Int = 1080,
        val h: Int = 2400,
        val cy: Float = 0.547f,
        val dim: Float = 1f,
        val glow: Int = 0
    )

    private fun board(open: Int, style: BoardStyle = BoardStyle()): Pixels {
        val w = style.w; val h = style.h; val cy = style.cy; val dim = style.dim; val glow = style.glow
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); val k = w / 540f
        fun c(rgb: Int) = Color(rgb).let {
            Color((it.red * dim).toInt(), (it.green * dim).toInt(), (it.blue * dim).toInt())
        }
        g.color = c(0xC8A070); g.fillRect(0, 0, w, h)
        val x0 = w / 2f; val y0 = h * cy
        g.color = c(0x645A4A)
        g.fillRect((x0 - 178 * k).toInt(), (y0 - 178 * k).toInt(), (356 * k).toInt(), (356 * k).toInt())
        for (i in 0 until 25) {
            val x = x0 + (i % 5 - 2) * 70 * k; val y = y0 + (i / 5 - 2) * 70 * k
            g.color = c(when {
                glow shr i and 1 == 1 -> 0xC5AF7B
                open shr i and 1 == 0 -> 0xDCAD68
                i % 3 == 0 -> 0x502D67
                i % 3 == 1 -> 0x433A32
                else -> 0x741F10
            })
            g.fillRect((x - 32 * k).toInt(), (y - 32 * k).toInt(), (64 * k).toInt(), (64 * k).toInt())
        }
        g.dispose()
        return Pixels(w, h, img.getRGB(0, 0, w, h, null, 0, w))
    }

    @Test fun readsDrawnBoards() {
        val rnd = Random(5)
        for (n in 0..16 step 2) {
            var m = 0
            while (Integer.bitCount(m) < n) m = m or (1 shl rnd.nextInt(25))
            for ((w, h) in listOf(1080 to 2400, 1440 to 3120, 1080 to 1920)) {
                val r = BingoScanner.find(board(m, BoardStyle(w = w, h = h, cy = 0.45f + rnd.nextFloat() * 0.12f)))
                assertNotNull("$n $w", r); assertEquals(m, r!!.second)
            }
        }
        val at = BingoScanner.find(board(0))!!.first
        assertNull(BingoScanner.read(board(0, BoardStyle(dim = 0.5f)), at))
        assertNull(BingoScanner.read(board(31, BoardStyle(glow = 31)), at))
    }

    // ------------------------------------------------------------------ fra billede til billede

    @Test fun aTurnIsFollowed() {
        val t = BingoTracker(); val mid = 1 shl 12
        assertEquals(Phase.WAITING, t.onReading(0).phase)
        assertEquals(BingoTracker.State(Phase.PLAY, 0), t.onReading(0))
        assertEquals(0, t.onReading(mid).open)                      // set én gang: ikke nok
        assertTrue(t.settling)
        assertEquals(BingoTracker.State(Phase.TURNING, mid), t.onReading(mid))
        t.onReading(mid or 1)
        assertEquals(BingoTracker.State(Phase.PLAY, mid or 1), t.onReading(mid or 1))
        assertTrue(!t.settling)
    }

    @Test fun aLeapIsSeenOnceMore() {
        val t = BingoTracker(); repeat(2) { t.onReading(1) }
        repeat(2) { t.onReading(0xF) }                              // tre nye felter på én gang: måske et skær
        assertEquals(1, t.state.open)
        assertEquals(0xF, t.onReading(0xF).open)                    // det bliver ved: så er det rigtigt
    }

    @Test fun popupAndResetAndMisreading() {
        val t = BingoTracker(); val full = 0xFFFF
        repeat(2) { t.onReading(full) }
        assertEquals(Phase.DONE, t.state.phase)
        assertEquals(Phase.DONE, t.onReading(null).phase)           // ét utydeligt billede ændrer intet
        assertEquals(Phase.COVERED, t.onReading(null).phase)
        t.onReading(0)
        assertEquals(BingoTracker.State(Phase.PLAY, 0), t.onReading(0))
        repeat(2) { t.onReading(3) }
        repeat(2) { t.onReading(12) }                               // to felter kan ikke lukke sig igen
        assertEquals(3, t.state.open)
        assertEquals(12, t.onReading(12).open)                      // men bliver det ved, er det en ny plade
        assertEquals(Phase.COVERED, t.run { repeat(2) { onReading(0x1FFFF) }; state.phase })
    }
}
