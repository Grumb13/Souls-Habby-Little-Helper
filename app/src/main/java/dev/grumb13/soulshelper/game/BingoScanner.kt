package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.math.min

/** Hvor bingopladen ligger i skærmbilledet. [scale] er pixels pr. referencepixel (540 px bred skærm). */
data class BingoGrid(val cx: Float, val cy: Float, val scale: Float) {
    fun x(i: Int) = cx + (i % Bingo.N - 2) * PITCH * scale
    fun y(i: Int) = cy + (i / Bingo.N - 2) * PITCH * scale
    val half get() = HALF * scale

    companion object {
        const val PITCH = 70f
        const val HALF = 32f
    }
}

/**
 * Finder og aflæser bingopladen. Ren Kotlin uden Android.
 *
 * Mønsteret på de lukkede felter skifter med temaet (græskar, blomst), så det bruges ikke: lukkede felter
 * er lyse og indbyrdes ens, åbne felter har mørk bund (grå, lilla eller rød). Er bare ét felt hverken-eller
 * (lysglimt ved bingo, Reset-vinduet), læses pladen slet ikke.
 */
object BingoScanner {
    class Found(val grid: BingoGrid, val fit: Float)

    fun find(px: Pixels): Pair<Found, Int>? {
        val s = SmallImage(px, WIDTH)
        val (g, f) = locate(s)
        if (f < MIN_FIT) return null
        val open = tiles(s, g) ?: return null
        return Found(up(g, s.factor), f) to open
    }

    /** De åbne felter på en kendt plads, eller null når pladen ikke ses klart dér. */
    fun read(px: Pixels, at: Found): Int? {
        val s = SmallImage(px, WIDTH)
        val g = BingoGrid(at.grid.cx / s.factor, at.grid.cy / s.factor, at.grid.scale / s.factor)
        return if (fit(s, g) < MIN_FIT) null else tiles(s, g)
    }

    /** Til tests. */
    fun bestFit(px: Pixels): Float = locate(SmallImage(px, WIDTH)).second

    private fun tiles(s: SmallImage, g: BingoGrid): Int? {
        // Farven langs feltets kant, uden for genstanden og antallet.
        val rgb = Array(Bingo.CELLS) { i ->
            val x = g.x(i); val y = g.y(i); val k = g.scale
            IntArray(3) { ch ->
                (s.mean(ch, x - 20 * k, y - 28 * k, x + 20 * k, y - 24 * k) + s.mean(ch, x - 28 * k, y - 20 * k, x - 23 * k, y + 10 * k) +
                    s.mean(ch, x + 23 * k, y - 20 * k, x + 28 * k, y + 6 * k)) / 3
            }
        }
        val light = IntArray(Bingo.CELLS) { (rgb[it][0] * 30 + rgb[it][1] * 59 + rgb[it][2] * 11) / 100 }
        if (light.any { it in (OPEN_MAX + 1) until CLOSED_MIN }) return null
        val closed = light.indices.filter { light[it] >= CLOSED_MIN }
        if (closed.size < Bingo.CELLS - Bingo.OPENED) return null
        val mid = IntArray(3) { ch -> closed.map { rgb[it][ch] }.sorted()[closed.size / 2] }
        if (closed.any { i -> (0 until 3).sumOf { abs(rgb[i][it] - mid[it]) } > 3 * ALIKE }) return null
        return light.indices.sumOf { if (light[it] <= OPEN_MAX) 1 shl it else 0 }
    }

    /** Gennemsnitlig farveforskel mellem felternes kanter og mellemrummet omkring dem. */
    private fun fit(s: SmallImage, g: BingoGrid): Float {
        val k = g.scale; val r = 20 * k; val a = 24 * k; val b = 28 * k; val d = 9 * k
        var sum = 0
        for (i in 0 until Bingo.CELLS) {
            val x = g.x(i); val y = g.y(i)
            sum += min(EDGE_CAP, s.diff(x - b, y - r, x - a, y + r, -d, 0f)) + min(EDGE_CAP, s.diff(x + a, y - r, x + b, y + r, d, 0f)) +
                min(EDGE_CAP, s.diff(x - r, y - b, x + r, y - a, 0f, -d)) + min(EDGE_CAP, s.diff(x - r, y + a, x + r, y + b, 0f, d))
        }
        return sum / (4f * Bingo.CELLS)
    }

    private fun locate(s: SmallImage): Pair<BingoGrid, Float> {
        val effW = min(s.w.toFloat(), s.h * 9f / 16f)
        val base = effW / 540f
        var best = BingoGrid(s.w / 2f, s.h / 2f, base); var bestFit = -1f
        fun tryGrid(g: BingoGrid) {
            val r = 2.6f * BingoGrid.PITCH * g.scale
            if (g.cy - r < 0 || g.cy + r > s.h || g.cx - r < 0 || g.cx + r > s.w) return
            val f = fit(s, g)
            if (f > bestFit) { bestFit = f; best = g }
        }
        var k = if (s.h < s.w * 1.85f) 0.78f else 0.86f
        while (k <= 1.121f) {
            var y = s.h * 0.35f
            while (y < s.h * 0.72f) { tryGrid(BingoGrid(s.w / 2f, y, base * k)); y += 2f * base }
            k += 0.02f
        }
        val c = best
        for (dk in -2..2) for (dy in -4..4) for (dx in -3..3)
            tryGrid(BingoGrid(c.cx + dx * 0.5f * base, c.cy + dy * 0.5f * base, c.scale * (1 + dk * 0.005f)))
        return best to bestFit
    }

    private fun up(g: BingoGrid, f: Int) = BingoGrid(g.cx * f, g.cy * f, g.scale * f)

    private const val WIDTH = 540f
    private const val EDGE_CAP = 40
    /** De rigtige plader giver 33–39; andre skærme højst 26. */
    private const val MIN_FIT = 29f
    private const val OPEN_MAX = 95
    private const val CLOSED_MIN = 120
    private const val ALIKE = 9
}
