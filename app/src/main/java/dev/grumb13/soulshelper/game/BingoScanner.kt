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
        val s = px.small(WIDTH)
        val (g, f) = locate(s)
        if (f < MIN_FIT) return null
        tiles(s, g)?.let { return if (covered(s, g)) null else Found(up(g, s.factor), f) to it }
        val (n, open) = nearby(s, g, f) ?: return null
        if (covered(s, n)) return null
        return Found(up(n, s.factor), fit(s, n)) to open
    }

    /**
     * Er mange felter åbne, kan et net, der er lidt for stort, passe lige så godt som det rigtige, men så måles
     * kanterne ved siden af felterne. Derfor prøves nettene omkring det fundne. De, der kan læses, skal være enige
     * om pladen; ellers er der intet svar. Det net, hvor de lukkede felter ligner hinanden mest, vælges.
     */
    private fun nearby(s: SmallImage, c: BingoGrid, best: Float): Pair<BingoGrid, Int>? {
        val step = min(s.w.toFloat(), s.h * 9f / 16f) / 540f
        val least = maxOf(MIN_FIT, best - NEAR_FIT)
        var at: BingoGrid? = null; var open = 0; var spread = Int.MAX_VALUE
        for (dk in -6..6) for (dy in -4..4) for (dx in -2..2) {
            val g = BingoGrid(c.cx + dx * step, c.cy + dy * step, c.scale * (1 + dk * 0.01f))
            val rgb = edges(s, g)
            val o = tiles(rgb) ?: continue
            if (fit(s, g) < least) continue
            if (at != null && o != open) return null
            val d = spread(rgb, o)
            if (d < spread) { at = g; spread = d }
            open = o
        }
        return at?.let { it to open }
    }

    /** De åbne felter på en kendt plads, eller null når pladen ikke ses klart dér. */
    fun read(px: Pixels, at: Found): Int? {
        val s = px.small(WIDTH)
        val g = BingoGrid(at.grid.cx / s.factor, at.grid.cy / s.factor, at.grid.scale / s.factor)
        val f = fit(s, g)
        if (f >= MIN_FIT) tiles(s, g)?.let { return if (covered(s, g)) null else it }
        // Ligger pladen lidt ved siden af, passer nettet næsten. Nabo-nettene skal selv klare MIN_FIT.
        return if (f < NEARLY_FIT) null else nearby(s, g, f)?.takeIf { !covered(s, it.first) }?.second
    }

    /** Mangler en hel række sin over- eller underkant, ligger der noget over den (fx en mørk notifikation, der ligner åbne felter). */
    private fun covered(s: SmallImage, g: BingoGrid): Boolean {
        val k = g.scale; val r = 20 * k; val a = 24 * k; val b = 28 * k; val d = 9 * k
        var least = Int.MAX_VALUE
        for (row in 0 until Bingo.N) {
            var top = 0; var low = 0
            for (i in row * Bingo.N until (row + 1) * Bingo.N) {
                val x = g.x(i); val y = g.y(i)
                top += min(EDGE_CAP, s.diff(x - r, y - b, x + r, y - a, 0f, -d)); low += min(EDGE_CAP, s.diff(x - r, y + a, x + r, y + b, 0f, d))
            }
            least = minOf(least, top, low)
        }
        return least < ROW_EDGE * Bingo.N
    }

    /** Til tests. */
    fun bestFit(px: Pixels): Float = locate(px.small(WIDTH)).second

    private fun tiles(s: SmallImage, g: BingoGrid): Int? = tiles(edges(s, g))

    /** Farven langs hvert felts kant, uden for genstanden og antallet. */
    private fun edges(s: SmallImage, g: BingoGrid): Array<IntArray> =
        Array(Bingo.CELLS) { i ->
            val x = g.x(i); val y = g.y(i); val k = g.scale
            IntArray(3) { ch ->
                (s.mean(ch, x - 20 * k, y - 28 * k, x + 20 * k, y - 24 * k) + s.mean(ch, x - 28 * k, y - 20 * k, x - 23 * k, y + 10 * k) +
                    s.mean(ch, x + 23 * k, y - 20 * k, x + 28 * k, y + 6 * k)) / 3
            }
        }

    /** Den største farveforskel mellem et lukket felt og det midterste af dem. */
    private fun spread(rgb: Array<IntArray>, open: Int): Int {
        val closed = rgb.indices.filter { open shr it and 1 == 0 }
        if (closed.isEmpty()) return 0
        val mid = IntArray(3) { ch -> closed.map { rgb[it][ch] }.sorted()[closed.size / 2] }
        return closed.maxOf { i -> (0 until 3).sumOf { abs(rgb[i][it] - mid[it]) } }
    }

    private fun tiles(rgb: Array<IntArray>): Int? {
        val light = IntArray(Bingo.CELLS) { (rgb[it][0] * 30 + rgb[it][1] * 59 + rgb[it][2] * 11) / 100 }
        if (light.any { it in (OPEN_MAX + 1) until CLOSED_MIN }) return null
        val closed = light.indices.filter { light[it] >= CLOSED_MIN }
        if (closed.size < Bingo.CELLS - Bingo.OPENED) return null
        val open = light.indices.sumOf { if (light[it] <= OPEN_MAX) 1 shl it else 0 }
        return if (spread(rgb, open) > 3 * ALIKE) null else open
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
        var grids = Grids()
        fun tryGrid(g: BingoGrid) {
            val r = 2.6f * BingoGrid.PITCH * g.scale
            if (g.cy - r < 0 || g.cy + r > s.h || g.cx - r < 0 || g.cx + r > s.w) return
            grids.add(g.cx, g.cy, g.scale)
        }
        fun pick() {
            val i = grids.best(s, Native.BINGO, bestFit) { x, y, k -> fit(s, BingoGrid(x, y, k)) }
            if (i >= 0) { best = grids.at.let { BingoGrid(it[i * 3], it[i * 3 + 1], it[i * 3 + 2]) }; bestFit = fit(s, best) }
            grids = Grids()
        }
        var k = if (s.h < s.w * 1.85f) 0.78f else 0.86f
        while (k <= 1.121f) {
            var y = s.h * 0.35f
            while (y < s.h * 0.72f) { tryGrid(BingoGrid(s.w / 2f, y, base * k)); y += 2f * base }
            k += 0.02f
        }
        pick()
        val c = best
        for (dk in -2..2) for (dy in -4..4) for (dx in -3..3)
            tryGrid(BingoGrid(c.cx + dx * 0.5f * base, c.cy + dy * 0.5f * base, c.scale * (1 + dk * 0.005f)))
        pick()
        return best to bestFit
    }

    private fun up(g: BingoGrid, f: Int) = BingoGrid(g.cx * f, g.cy * f, g.scale * f)

    private const val WIDTH = 540f
    private const val EDGE_CAP = 40
    private const val ROW_EDGE = 12
    /** De rigtige plader giver 33–39; andre skærme højst 26. */
    private const val MIN_FIT = 29f
    /** Så meget dårligere end det bedste net må et nabo-net passe. */
    private const val NEAR_FIT = 3f
    /** Passer den kendte plads dårligere end dette, er pladen der ikke (andre skærme giver højst 26). */
    private const val NEARLY_FIT = 20f
    private const val OPEN_MAX = 95
    private const val CLOSED_MIN = 120
    private const val ALIKE = 9
}
