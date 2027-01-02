package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.Slow
import dev.grumb13.soulshelper.game.PetMemory.Phase
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.experimental.categories.Category

/** Pet Memory: find kortene, par dem, og husk dem gennem en runde. */
class PetMemoryTest {
    private fun pixels(img: BufferedImage): Pixels {
        val argb = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        return Pixels(img.width, img.height, argb)
    }

    /** Ganger alle farver med [f]. */
    private fun shade(px: Pixels, f: Float) {
        for (i in px.argb.indices) {
            val p = px.argb[i]
            fun c(s: Int): Int = (((p shr s) and 255) * f).toInt().coerceAtMost(255) shl s
            px.argb[i] = (0xFF shl 24) or c(16) or c(8) or c(0)
        }
    }

    private fun scaled(img: BufferedImage, w: Int): BufferedImage {
        val h = img.height * w / img.width
        return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also {
            val g = it.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.drawImage(img, 0, 0, w, h, null); g.dispose()
        }
    }

    /** Skærmbilledet fra spillet er ikke med i den offentlige kopi: så springes testen over. */
    private fun real(): BufferedImage {
        val f = File("../../database/sources/2026-12-25-pet-memory-main.png")
        assumeTrue("skærmbillede mangler", f.exists())
        return ImageIO.read(f)
    }

    private val realPartners = intArrayOf(2, 11, 0, 6, 7, 8, 3, 4, 5, 10, 9, 1)

    // ------------------------------------------------------------------ tegnet plade (virker også uden billeder)

    private val order = listOf(0, 1, 2, 3, 4, 5, 3, 1, 0, 5, 2, 4)
    private val partners = IntArray(12) { i -> order.indices.first { it != i && order[it] == order[i] } }
    private val hues = listOf(0xB03A2E, 0x2E86C1, 0x28B463, 0xD4AC0D, 0x7D3C98, 0xE67E22)

    private class BoardStyle(
        val w: Int = 1080,
        val h: Int = 2404,
        val panel: Int = 0x35506B,
        val dim: Float = 1f,
        val cy: Float = 0.55f
    )

    /** Tegner en plade: [show] = motiv, "gone" = kortet er væk, ellers bagside. */
    private fun board(
        style: BoardStyle = BoardStyle(),
        order: List<Int> = this.order,
        gone: Set<Int> = emptySet(),
        show: (Int) -> Boolean
    ): Pixels {
        val w = style.w; val h = style.h; val panel = style.panel; val dim = style.dim; val cy = style.cy
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(panel); g.fillRect(0, 0, w, h)
        val grid = PetGrid(w / 2f, h * cy, w / 540f)
        for (i in 0 until 12) {
            if (i in gone) continue
            val k = grid.scale
            val l = grid.x(i) - grid.cardW / 2; val t = grid.y(i) - grid.cardH / 2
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
        val px = pixels(img)
        if (dim != 1f) shade(px, dim)
        return px
    }

    /** Kører billeder gennem samme vej som tjenesten: find først, derefter hurtig aflæsning. */
    private class Run {
        val memory = PetMemory(); var found: PetScanner.Found? = null; var covered = 0
        fun see(px: Pixels): PetMemory.State {
            val at = found
            var r = at?.let { PetScanner.read(px, it) }
            if (at == null || covered % 3 == 2) PetScanner.find(px)?.let { found = it.first; r = it.second }
            return memory.onReading(r?.cards).also { covered = if (it.phase == Phase.COVERED) covered + 1 else 0 }
        }
    }

    // ------------------------------------------------------------------ rigtigt billede

    @Test fun realScreenshotGivesSixPairs() {
        val img = real()
        for (w in listOf(540, 720, 1080, 1170, 1440)) {
            val (at, r) = PetScanner.find(pixels(scaled(img, w)))!!
            assertEquals("cx @$w", 0.4991f * w, at.grid.cx, w * 0.006f)
            assertEquals("cy @$w", 661.8f / 540 * w, at.grid.cy, w * 0.006f)
            assertArrayEquals("par @$w", realPartners, PetMemory.allPairs(r.cards))
        }
    }

    @Test fun realScreenshotSurvivesBrightnessChange() {
        val img = real()
        for (f in listOf(0.75f, 1.2f)) {
            val px = pixels(img)
            shade(px, f)
            assertArrayEquals("lys $f", realPartners, PetMemory.allPairs(PetScanner.find(px)!!.second.cards))
        }
    }

    /** Ingen andre skærme i spillet må ligne kortene. */
    @Category(Slow::class) @Test fun otherScreensAreRejected() {
        val files = listOf("../../database/sources", "../../test-images").flatMap {
            File(it).listFiles()?.toList().orEmpty()
        }
            .filter { it.extension == "png" && "pet-memory" !in it.name }
        assumeTrue("skærmbilleder mangler", files.isNotEmpty())
        var seen = 0
        for (f in files) {
            val img = ImageIO.read(f)
            if (img.height < img.width * 3 / 2 || img.width < 400) continue
            seen++
            assertNull(f.name, PetScanner.find(pixels(img)))
        }
        println("andre skærme afvist: $seen")
        assumeTrue(seen > 0)
    }

    // ------------------------------------------------------------------ runden

    @Test fun rememberedAfterTheCountdown() {
        val run = Run()
        val look = run.see(board { true })
        assertEquals(Phase.LOOK, look.phase); assertEquals(6, look.known)
        for (i in 0 until 12) assertEquals(look.pair[i], look.pair[partners[i]])

        val play = run.see(board { false })
        assertEquals(Phase.PLAY, play.phase); assertEquals(6, play.known); assertEquals(look.pair, play.pair)
        assertEquals(-1, play.partner); assertEquals(0, play.next)

        // Et vendt kort viser makkeren; parret er fundet, når begge ligger åbne to gange.
        val one = run.see(board { it == 3 })
        assertEquals(partners[3], one.partner)
        repeat(2) { run.see(board { it == 3 || it == partners[3] }) }
        val two = run.see(board { it == 3 || it == partners[3] })
        assertEquals(setOf(3, partners[3]), two.done)

        // Parrene bliver liggende åbne, ét par ad gangen. (Alt åbent på én gang er en ny nedtælling.)
        val found = hashSetOf(3, partners[3])
        for (i in 0 until 12) if (found.add(i)) { found += partners[i]; repeat(3) { run.see(board { it in found }) } }
        assertEquals(Phase.DONE, run.see(board { true }).phase)
    }

    /** Samme plade igen midt i en runde er en ny nedtælling, ikke "alle par fundet". */
    @Test fun sameLayoutAgainIsANewRound() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        assertEquals(Phase.LOOK, List(3) { run.see(board { true }) }.last().phase)
        val s = run.see(board { false })
        assertEquals(6, s.known); assertEquals(0, s.done.size)
    }

    @Test fun removedCardsCountAsFound() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        val gone = setOf(0, partners[0])
        repeat(2) { run.see(board(gone = gone) { false }) }
        val s = run.see(board(gone = gone) { false })
        assertEquals(gone, s.done); assertEquals(6, s.known)
        val away = gone.toHashSet()
        for (i in 0 until 12) if (away.add(i)) {
            away += partners[i]
            repeat(3) { run.see(board(gone = away) { false }) }
        }
        assertEquals(Phase.DONE, run.see(board(gone = away) { false }).phase)
    }

    @Test fun learnsCardsTurnedOneAtATime() {
        val run = Run()
        assertEquals(0, run.see(board { false }).known)
        repeat(2) { run.see(board { it == 5 }) }
        run.see(board { false })
        assertEquals(0, run.memory.onReading(null).known)
        repeat(2) { run.see(board { it == partners[5] }) }
        val s = run.see(board { false })
        assertEquals(1, s.known); assertEquals(s.pair[5], s.pair[partners[5]]); assertEquals(0, s.done.size)
    }

    @Test fun popupHidesButDoesNotForget() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        assertEquals(Phase.COVERED, run.see(board(BoardStyle(dim = 0.4f)) { false }).phase)
        val s = run.see(board { false })
        assertEquals(Phase.PLAY, s.phase); assertEquals(6, s.known)
    }

    @Test fun newRoundReplacesTheOldOne() {
        val run = Run()
        val a = run.see(board { true }); run.see(board { false })
        val other = order.reversed().let { it.drop(1) + it.first() }
        val b = run.see(board(order = other) { true })
        assertEquals(Phase.LOOK, b.phase); assertEquals(0, b.done.size)
        assert(a.pair != b.pair)
        for (i in 0 until 12) for (j in 0 until 12) assertEquals(other[i] == other[j], b.pair[i] == b.pair[j])
    }

    // ------------------------------------------------------------------ fund fra gennemgangen af 0.4.0

    private val mixed = order.reversed().let { it.drop(1) + it.first() }
    private fun rightPairs(s: PetMemory.State, order: List<Int>) = (0 until 12).all { i ->
        s.pair[i] < 0 || (0 until 12).all { j -> s.pair[j] != s.pair[i] || order[i] == order[j] } }

    private fun spoilOn(px: Pixels, grid: PetGrid, card: Int) {
        for (y in (grid.y(card) - grid.cardH * 0.4f).toInt()..(grid.y(card) + grid.cardH * 0.4f).toInt())
            for (x in (grid.x(card) - grid.cardW * 0.35f).toInt()..(grid.x(card) +
                grid.cardW * 0.1f).toInt()) px.argb[y * px.width + x] = -1
    }

    /** En hvid plet over en stor del af kort [i]. */
    private fun spoil(px: Pixels, i: Int): Pixels {
        val g = PetGrid(px.width / 2f, px.height * 0.55f, px.width / 540f)
        spoilOn(px, g, i)
        return px
    }

    @Test fun oneSpoiltCardDoesNotLoseTheCountdown() {
        val run = Run()
        repeat(4) { run.see(spoil(board { true }, 5)) }
        val s = run.see(board { false })
        assertEquals(Phase.PLAY, s.phase); assertEquals(6, s.known); assertTrue(rightPairs(s, order))
    }

    @Test fun twoSpoiltCardsKeepTheOtherFourPairs() {
        val run = Run()
        repeat(4) { run.see(spoil(spoil(board { true }, 5), 4)) }
        val s = run.see(board { false })
        assertTrue("forkerte par: ${s.pair}", rightPairs(s, order)); assertEquals(4, s.known)
    }

    private fun checkSpoiltPair(img: BufferedImage, w: Int, a: Int, b: Int, wrong: MutableList<String>): Boolean {
        val px = pixels(scaled(img, w))
        val at = PetScanner.find(px)!!.first.grid
        for (i in setOf(a, b)) spoilOn(px, at, i)
        val r = PetScanner.find(px)
        if (r == null) { assertTrue("$w: kun kort $a dækket", a != b); return true }
        val s = PetMemory().onReading(r.second.cards)
        if ((0 until 12).any { s.pair[it] >= 0 && s.pair[it] != s.pair[realPartners[it]] }) wrong += "$w:$a/$b"
        else assertTrue("$w: $a/$b kender ${s.known}", s.known >= if (a == b) 4 else 3)
        return false
    }

    /** På det rigtige billede: dæk et eller to kort på skift. Der må aldrig komme et forkert par. */
    @Test fun realCountdownWithSpoiltCards() {
        val img = real()
        val clean = PetScanner.find(pixels(scaled(img, 540)))!!.second.cards
        val dist = (0 until 12).flatMap { i ->
            (i + 1 until 12).map { j -> (realPartners[i] == j) to clean[i].bestDistance(clean[j]) }
        }
        println(
            "bedste fjerdedel: ægte par højst ${dist.filter { it.first }.maxOf { it.second }}, andre mindst " +
                "${dist.filter { !it.first }.minOf { it.second }}"
        )
        var skipped = 0; val wrong = ArrayList<String>()
        val pairs = (0 until 12).flatMap { a -> (a until 12).map { b -> a to b } }
        for (w in listOf(540, 1080)) for ((a, b) in pairs) {
            if (checkSpoiltPair(img, w, a, b, wrong)) skipped++
        }
        println("dækkede kort: $skipped af 156 sprunget over, forkerte: $wrong")
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun spoiltCountdownNeverKeepsTheOldRound() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        repeat(4) { run.see(spoil(board(order = mixed) { true }, 5)) }
        val s = run.see(board(order = mixed) { false })
        assertEquals(6, s.known); assertTrue(rightPairs(s, mixed))
    }

    @Test fun oldRoundIsForgottenWhenACardIsWrong() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        val i = (0 until 12).first { mixed[it] != order[it] }
        val s = List(3) { run.see(board(order = mixed) { it == i }) }.last()
        assertEquals(-1, s.partner); assertTrue(rightPairs(s, mixed))
    }

    @Test fun movedBoardIsFoundAgain() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        val s = List(6) { run.see(board(BoardStyle(cy = 0.50f), order = mixed) { true }) }.last()
        assertEquals(Phase.LOOK, s.phase); assertTrue(rightPairs(s, mixed))
    }

    @Test fun lateStartWithRemovedPairs() {
        for (n in 1..3) {
            val gone = (0 until 12).filter { order[it] < n }.toSet()
            val run = Run()
            val s = List(3) { run.see(board(gone = gone) { false }) }.last()
            assertEquals("$n par væk", Phase.PLAY, s.phase); assertEquals(gone, s.done)
        }
    }

    @Test fun lateStartWithOpenPairs() {
        val run = Run()
        val s = List(4) { run.see(board { order[it] < 3 }) }.last()
        assertEquals(Phase.PLAY, s.phase); assertEquals(6, s.done.size)
    }

    @Test fun unknownCardAsksForANewOne() {
        val run = Run()
        run.see(board { false })
        run.see(board { it == 1 || it == 2 }); run.see(board { false })
        run.see(board { it == partners[1] || it == 4 })
        assertEquals("kort set én gang huskes", 1, run.see(board { false }).known)
        val s = run.see(board { it == 0 })
        assertEquals(-1, s.next); assertEquals(-1, s.partner)
    }

    @Test fun wrongBackIsReplaced() {
        val run = Run()
        run.see(board(order = List(12) { 0 }) { true })   // alle ens, men ikke bagsiden
        val s = List(3) { run.see(board { false }) }.last()
        assertEquals("intet husket: vent på kortene", Phase.WAITING, s.phase); assertEquals(emptySet<Int>(), s.open)
    }

    /** Lærer [pairs] par ved at vende ét kort ad gangen, altså uden en nedtælling. */
    private fun Run.turnOneAtATime(pairs: Int = 6) {
        see(board { false })
        for (m in 0 until pairs) for (i in (0 until 12).filter { order[it] == m }) {
            repeat(2) { see(board { it == i }) }
            see(board { false })
        }
    }

    /** Spillet vender et par om igen: det var ikke et par og foreslås ikke igen. De andre er urørte. */
    @Test fun pairTheGameRejectsIsNotSuggestedAgain() {
        val run = Run()
        run.turnOneAtATime()
        val pair = setOf(3, partners[3])
        val open = List(4) { run.see(board { it in pair }) }.last()
        assertEquals(pair, open.done)
        val s = List(3) { run.see(board { false }) }.last()
        assertEquals(emptySet<Int>(), s.done); assertEquals(5, s.known)
        for (i in pair) assertEquals(-1, s.pair[i])
        assertTrue(rightPairs(s, order))
        assertEquals("ny nedtælling glemmer afvisningen", 6, List(2) { run.see(board { true }) }.last().known)
    }

    /** Kortene vendes om ét ad gangen: stadig en afvisning. */
    @Test fun rejectedPairMayCloseOneCardAtATime() {
        val run = Run()
        run.turnOneAtATime()
        val pair = setOf(3, partners[3])
        repeat(4) { run.see(board { it in pair }) }
        run.see(board { it == 3 })
        val s = List(2) { run.see(board { false }) }.last()
        assertEquals(-1, s.pair[3]); assertEquals(0, s.done.size); assertEquals(5, s.known)
    }

    /** Flere fundne par vendes om på én gang: en ny runde, hvor nedtællingen ikke blev set. */
    @Test fun severalPairsClosingIsANewRound() {
        val run = Run()
        run.see(board { true }); run.see(board { false })
        val a = setOf(3, partners[3]); val b = (0 until 12).first { it !in a }.let { a + it + partners[it] }
        repeat(4) { run.see(board { it in a }) }; repeat(4) { run.see(board { it in b }) }
        val s = List(2) { run.see(board { false }) }.last()
        assertEquals(0, s.known); assertEquals(0, s.done.size); assertEquals(Phase.WAITING, s.phase)
    }

    // ------------------------------------------------------------------ fund fra optagelsen 31. december

    /** Midt i en vending ligner alle kort hinanden. Det er ikke bagsiden, og de rigtige bagsider er ikke fundne par. */
    @Test fun halfTurnedCardsAreNotTheBack() {
        for (n in 1..2) {
            val run = Run()
            run.see(board { true }); val at = run.found!!
            val thin = PetScanner.read(board(order = List(12) { 0 }) { true }, at)!!.cards
            repeat(n) { run.memory.onReading(thin) }
            val s = List(3) { run.see(board { false }) }.last()
            assertEquals("$n", emptySet<Int>(), s.done); assertEquals(6, s.known); assertEquals(Phase.PLAY, s.phase)
        }
    }

    /**
     * Begge kort er vendt: parret tæller med det samme, også når spilleren tager et andet par end det
     * foreslåede.
     */
    @Test fun pairCountsAtOnceInAnyOrder() {
        val run = Run()
        run.see(board { true }); repeat(2) { run.see(board { false }) }
        val up = HashSet<Int>()
        for (m in listOf(4, 1, 5, 0, 2, 3)) {
            up += (0 until 12).filter { order[it] == m }
            val s = run.see(board { it in up })
            assertEquals(up, s.done); assertEquals(if (up.size == 12) Phase.DONE else Phase.PLAY, s.phase)
        }
    }

    /** Runden er slut, og pladen tømmes: ingen gamle mærker eller "All pairs found", før de nye kort er set. */
    @Test fun emptiedBoardWaitsForTheNextRound() {
        for (pairs in listOf(0, 1, 6)) {
            val run = Run()
            run.see(board { true }); repeat(2) { run.see(board { false }) }
            repeat(3) { run.see(board { order[it] < pairs }) }
            val all = (0 until 12).toSet()
            assertEquals("$pairs", Phase.WAITING, List(2) { run.see(board(gone = all) { false }) }.last().phase)
            for (n in listOf(8, 4, 0)) {
                val s = run.see(board(gone = (0 until n).toSet()) { false })
                assertEquals("$pairs/$n", 0, s.known)
                assertEquals(Phase.WAITING, s.phase)
            }
            assertEquals(6, run.see(board(order = mixed) { true }).known)
        }
    }

    @Test fun nothingIsSuggestedAfterAPauseUntilACardFits() {
        val run = Run()
        run.see(board { true }); repeat(2) { run.see(board { false }) }
        run.memory.resumed()
        val s = List(3) { run.see(board { false }) }.last()
        assertTrue(s.checking); assertEquals(0, s.known); assertEquals(-1, s.next)
        // Ét kort kan passe tilfældigt; to forskellige dyr er den samme runde.
        assertTrue(List(3) { run.see(board { it == 3 }) }.last().checking)
        val two = (0 until 12).first { order[it] != order[3] }
        repeat(2) { run.see(board { it == 3 || it == two }) }
        val back = List(2) { run.see(board { it == two }) }.last()
        assertEquals(6, back.known); assertEquals(partners[two], back.partner)
        // En anden runde: glem alt og lær af det, der ligger åbent.
        run.memory.resumed()
        val i = (0 until 12).first { mixed[it] != order[it] }
        val new = List(5) { run.see(board(order = mixed) { it == i }) }.last()
        assertEquals(0, new.known); assertEquals(false, new.checking)
        // En hel nedtælling afslutter altid tjekket.
        run.memory.resumed()
        assertEquals(6, List(2) { run.see(board(order = mixed) { true }) }.last().known)
    }

    /**
     * Hurtige tryk efter en pause: begge kort i det samme par ses på én gang. Det er nok, også før andre
     * par er fundet.
     */
    @Test fun onePairIsEnoughAfterAPause() {
        val run = Run()
        run.see(board { true }); repeat(2) { run.see(board { false }) }
        run.memory.resumed()
        repeat(2) { run.see(board { false }) }
        val s = List(4) { run.see(board { it == 3 || it == partners[3] }) }.last()
        assertEquals(false, s.checking); assertEquals(6, s.known); assertEquals(setOf(3, partners[3]), s.done)
    }

    /** Et par fra før pausen siger intet om runden: det lå der også, da vi gik. */
    @Test fun anOldPairIsNotEnoughAfterAPause() {
        val run = Run()
        run.see(board { true }); repeat(2) { run.see(board { false }) }
        repeat(3) { run.see(board { it == 3 || it == partners[3] }) }
        run.memory.resumed()
        assertTrue(List(4) { run.see(board { it == 3 || it == partners[3] }) }.last().checking)
    }

    /** Grænsen er 4 s: først derefter kan en ny runde være begyndt. */
    @Test fun cardsOutOfSightAreCheckedOnlyAfterFourSeconds() {
        val m = PetMemory()
        assertEquals(false, m.seen(1_000L))             // første gang: der er intet at tjekke
        assertEquals(false, m.seen(5_000L))             // præcis 4 s
        assertTrue(m.seen(9_001L))                      // 1 ms over
        assertEquals(false, m.seen(9_400L))             // kun én gang pr. fravær
    }

    /** To runder (spil og øvelse) må ikke arve hinandens tid. */
    @Test fun eachMemoryKeepsItsOwnTime() {
        val game = PetMemory(); val practice = PetMemory()
        game.seen(1_000L)
        assertEquals(false, practice.seen(60_000L))
        assertEquals(false, practice.seen(60_400L))
        assertTrue(game.seen(60_800L))
    }

    /** Låst skærm eller svigtende billeder: runden tjekkes, også når der er gået under 4 s. */
    @Test fun doubtChecksTheRoundOnce() {
        val run = Run()
        run.memory.seen(1_000L)
        run.see(board { true }); repeat(2) { run.see(board { false }) }
        run.memory.doubt()
        assertTrue(run.memory.seen(1_500L))
        val s = run.see(board { false })
        assertTrue(s.checking); assertEquals(0, s.known)
        assertEquals(false, run.memory.seen(1_900L))
    }

    @Test fun pairNumbersStayPut() {
        val run = Run()
        run.see(board { false })
        repeat(2) { run.see(board { it == 5 || it == partners[5] }) }
        val before = run.see(board { false }).pair[5]
        repeat(2) { run.see(board { it == 0 || it == partners[0] }) }
        val s = run.see(board { false })
        assertEquals(2, s.known); assertEquals(before, s.pair[5])
    }

    /** Andre skærme under en runde på det rigtige billede: hjælpen skal væk. */
    @Category(Slow::class) @Test fun otherScreensHideTheMarks() {
        val img = real()
        val files = listOf("../../database/sources", "../../test-images").flatMap {
            File(it).listFiles()?.toList().orEmpty()
        }
            .filter { it.extension == "png" && "pet-memory" !in it.name }
        val screens = files.mapNotNull { f ->
            ImageIO.read(f).takeIf { it.width >= 400 && it.height >= it.width * 1.9 }?.let {
                f.name to pixels(scaled(it, 540))
            } }
        assumeTrue("skærmbilleder mangler", screens.isNotEmpty())
        fun play(open: Set<Int>): Pixels {
            val c = scaled(img, 540); val g = c.createGraphics()
            for (i in 0 until 12) if (i !in open) {
                val x = (270 + (i % 4 - 1.5) * 106).toInt(); val y = (661.5 + (i / 4 - 1) * 125).toInt()
                g.color = Color(0x3b2f63)
                g.fillRect(x - 38, y - 46, 76, 93)
                g.color = Color(0xd9b45a)
                g.fillOval(x - 20, y - 20, 40, 40)
            }
            g.dispose(); return pixels(c)
        }
        val firsts = (0 until 12).filter { it < realPartners[it] }
        for (n in listOf(0, 3, 5, 6)) for ((name, px) in screens) {
            val run = Run()
            run.see(play((0 until 12).toSet())); run.see(play(emptySet()))
            val open = firsts.take(n).flatMap { listOf(it, realPartners[it]) }.toSet()
            repeat(3) { run.see(play(open)) }
            assertEquals("$n par, $name", Phase.COVERED, List(4) { run.see(px) }.last().phase)
        }
        println("skærme, der skjuler hjælpen: ${screens.size}")
    }

    @Test fun worksOnOtherThemesAndScreens() {
        for (panel in listOf(
            0xBCAD96,
            0x20242C,
            0xE8E4F0,
            0x35506B
        )) for ((w, h) in listOf(1080 to 2404, 1440 to 3120, 1080 to 1920))
            for (cy in listOf(0.45f, 0.62f)) {
                val f = PetScanner.find(board(BoardStyle(w = w, h = h, panel = panel, cy = cy)) { true })
                assertNotNull("${Integer.toHexString(panel)} $w×$h $cy", f)
                assertArrayEquals(partners, PetMemory.allPairs(f!!.second.cards))
                assertEquals(h * cy, f.first.grid.cy, w * 0.01f)
            }
    }
}
