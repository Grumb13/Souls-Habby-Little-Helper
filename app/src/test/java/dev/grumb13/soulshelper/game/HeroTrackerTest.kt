package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Random

/** Find a Hero på tegnede kort: bordets, bagsidens og den gule kants farver er målt i en rigtig optagelse. */
class HeroTrackerTest {
    private val w = 360; private val h = 801
    private val slots = mapOf(
        3 to listOf(86f to 531f, 180f to 531f, 273f to 531f),
        4 to listOf(127f to 485f, 233f to 485f, 127f to 586f, 233f to 586f),
        6 to listOf(90f to 485f, 180f to 485f, 270f to 485f, 90f to 586f, 180f to 586f, 270f to 586f))

    private class Card(var x: Float, var y: Float, val hero: Boolean)

    private fun rgb(r: Int, g: Int, b: Int, dim: Float) =
        ((r * dim).toInt() shl 16) or ((g * dim).toInt() shl 8) or (b * dim).toInt()

    private fun draw(cards: List<Card>, open: Boolean, dim: Float): Pixels {
        val a = IntArray(w * h) { rgb(70, 50, 38, dim) }
        fun box(l: Float, t: Float, r: Float, b: Float, c: Int) {
            for (y in t.toInt() until b.toInt()) for (x in l.toInt() until r.toInt()) a[y * w + x] = c
        }
        box(24f, 425f, 336f, 652f, rgb(188, 169, 145, dim))
        val cw = if (cards.size == 3) 80f else 70f; val ch = if (cards.size == 3) 104f else 90f
        for (c in cards) {
            if (open && c.hero)
                box(c.x - cw / 2 - 3, c.y - ch / 2 - 3, c.x + cw / 2 + 3, c.y + ch / 2 + 3, rgb(253, 210, 85, dim))
            box(
                c.x - cw / 2,
                c.y - ch / 2,
                c.x + cw / 2,
                c.y + ch / 2,
                if (open) rgb(60, 110, 120, dim) else rgb(80, 68, 57, dim)
            )
        }
        return Pixels(w, h, a)
    }

    /** Spiller én runde og giver (sporerens svar, heltens rigtige plads). */
    private fun round(
        n: Int,
        seed: Long,
        dim: Float = 1f,
        frameMs: Long = 16,
        drop: LongRange? = null
    ): Pair<HeroTracker.State, Int> {
        val rnd = Random(seed); val at = slots[n]!!; val tr = HeroTracker(); var now = 1000L
        val first = rnd.nextInt(n)
        val cards = at.mapIndexed { i, (x, y) -> Card(x, y, i == first) }
        val order = cards.toMutableList()
        fun show(open: Boolean) {
            if (drop == null || now !in drop) tr.onFrame(draw(cards, open, dim), now)
            now += frameMs
        }
        repeat(30) { show(true) }
        assertEquals(HeroTracker.State(HeroTracker.Phase.LOOK, first), tr.state)
        repeat(20) { show(false) }
        assertEquals(HeroTracker.Phase.SHUFFLE, tr.state.phase)
        repeat(n * 2 + 3) {
            val i = rnd.nextInt(n); val j = (i + 1 + rnd.nextInt(n - 1)) % n
            val a = order[i]; val b = order[j]; val ms = 180f + rnd.nextInt(80); var t = 0f
            while (t < ms) {
                val f = t / ms
                a.x = at[i].first + (at[j].first - at[i].first) * f
                a.y = at[i].second + (at[j].second - at[i].second) * f
                b.x = at[j].first + (at[i].first - at[j].first) * f
                b.y = at[j].second + (at[i].second - at[j].second) * f
                show(false); t += frameMs
            }
            a.x = at[j].first; a.y = at[j].second; b.x = at[i].first; b.y = at[i].second; order[i] = b; order[j] = a
            repeat(1 + rnd.nextInt(4)) { show(false) }
        }
        repeat(50) { show(false) }
        return tr.state to order.indexOfFirst { it.hero }
    }

    @Test fun followsTheHero() {
        for (n in listOf(3, 4, 6)) for (seed in 1L..8L) for (dim in listOf(1f, 0.85f)) {
            val (st, slot) = round(n, seed, dim)
            assertEquals("$n kort, seed $seed", HeroTracker.State(HeroTracker.Phase.PICK, slot, n * 2 + 3), st)
        }
    }

    @Test fun saysSoWhenPicturesAreMissing() {
        for (n in listOf(3, 6)) assertFalse(round(n, 3, drop = 1900L..2180L).first.sure)
    }

    /** Seks kort på plads 0-5, helten flyttet fra 1 til 4, og svaret er klar. */
    private class Answered {
        val back = FloatArray(6) { 0.44f }
        val tr = HeroTracker()
        var now = 1000L
        val answer = HeroTracker.State(HeroTracker.Phase.PICK, 4, 1)
        fun show(ms: Long, level: (Int) -> Float) {
            val end = now + ms
            while (now < end) { now += 16; tr.stepLevels(FloatArray(6, level), now) }
        }
        init {
            tr.startSynthetic(3, 2, 1, back, now)
            show(200) { back[it] }
            show(200) { if (it == 1 || it == 4) 0.95f else back[it] }
            show(700) { back[it] }
            assertEquals(answer, tr.state)
        }
    }

    @Test fun remembersTheAnswerUnderAPopup() {
        for (popup in listOf(0.15f, 0.75f)) for (ms in listOf(400L, 60_000L)) {
            val a = Answered()
            a.show(ms) { popup }
            assertEquals(HeroTracker.State(HeroTracker.Phase.COVERED, 4, 1), a.tr.state)
            a.show(100) { a.back[it] }
            assertEquals("popup $popup i $ms ms", a.answer, a.tr.state)
        }
    }

    /** Står popup'en helt stille, kommer der ingen nye billeder. */
    @Test fun remembersTheAnswerUnderAStillPopup() {
        val a = Answered()
        a.show(16) { 0.15f }
        assertEquals(HeroTracker.Phase.COVERED, a.tr.onQuiet(a.now + 5_000).phase)
        a.now += 5_000
        a.show(100) { a.back[it] }
        assertEquals(a.answer, a.tr.state)
    }

    @Test fun startsOverWhenThePlayerPicks() {
        val a = Answered()
        a.show(2_000) { if (it == 4) 0.7f else a.back[it] }
        assertEquals(HeroTracker.Phase.SEEK, a.tr.state.phase)
        // Også når resten af kortene vendes lige efter valget.
        val b = Answered()
        b.show(400) { if (it == 4) 0.7f else b.back[it] }
        b.show(2_000) { 0.7f }
        assertEquals(HeroTracker.Phase.SEEK, b.tr.state.phase)
    }

    @Test fun ignoresOtherScreens() {
        val tr = HeroTracker()
        for (c in listOf(0x202020, 0xBCA991, 0xFFD255)) repeat(20) {
            tr.onFrame(Pixels(w, h, IntArray(w * h) { c }), it * 100L)
        }
        assertEquals(HeroTracker.Phase.SEEK, tr.state.phase)
    }
}
