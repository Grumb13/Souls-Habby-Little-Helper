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
        val t = tiles(s, g)
        return if (t != null) {
            if (covered(s, g)) null else Found(up(g, s.factor), f) to t
        } else {
            val near = nearby(s, g, f)
            if (near == null || covered(s, near.first)) null
            else Found(up(near.first, s.factor), fit(s, near.first)) to near.second
        }
    }

    /**
     * Er mange felter åbne, kan et net, der er lidt for stort, passe lige så godt som det rigtige, men så måles
     * kanterne ved siden af felterne. Derfor prøves nettene omkring det fundne. De, der kan læses, skal være enige
     * om pladen; ellers er der intet svar. Det net, hvor de lukkede felter ligner hinanden mest, vælges.
     */
    private fun nearby(s: SmallImage, c: BingoGrid, best: Float): Pair<BingoGrid, Int>? {
        val step = min(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H) / WIDTH
        val least = maxOf(MIN_FIT, best - NEAR_FIT)
        var at: BingoGrid? = null; var open = 0; var spread = Int.MAX_VALUE
        val nx = NEAR_X_RANGE * 2 + 1; val ny = NEAR_Y_RANGE * 2 + 1; val nz = NEAR_ZOOM_RANGE * 2 + 1
        for (t in 0 until nx * ny * nz) {
            val dx = t % nx - NEAR_X_RANGE
            val dy = (t / nx) % ny - NEAR_Y_RANGE
            val dk = t / (nx * ny) - NEAR_ZOOM_RANGE
            val g = BingoGrid(c.cx + dx * step, c.cy + dy * step, c.scale * (1 + dk * NEAR_ZOOM_STEP))
            val rgb = edges(s, g)
            val o = tiles(rgb)
            if (o != null && fit(s, g) >= least) {
                if (at != null && o != open) return null
                val d = spread(rgb, o)
                if (d < spread) { at = g; spread = d }
                open = o
            }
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

    /** Til tests. */
    fun bestFit(px: Pixels): Float = locate(px.small(WIDTH)).second

    private fun tiles(s: SmallImage, g: BingoGrid): Int? = tiles(edges(s, g))

    /** Farven langs hvert felts kant, uden for genstanden og antallet. */
    private fun edges(s: SmallImage, g: BingoGrid): Array<IntArray> =
        Array(Bingo.CELLS) { i ->
            val x = g.x(i); val y = g.y(i); val k = g.scale
            IntArray(CHANNELS) { ch ->
                (s.mean(
                    ch,
                    x - TILE_HALF_W * k,
                    y - TILE_HALF_H * k,
                    x + TILE_HALF_W * k,
                    y - TILE_INNER_H * k
                ) + s.mean(
                    ch, x - TILE_HALF_H * k, y - TILE_HALF_W * k,
                    x - TILE_SIDE_EDGE * k, y + TILE_SIDE_LOW * k
                ) +
                    s.mean(
                        ch, x + TILE_SIDE_EDGE * k, y - TILE_HALF_W * k,
                        x + TILE_HALF_H * k, y + TILE_SIDE_TOP * k
                    )) / CHANNELS
            }
        }

    /** Den største farveforskel mellem et lukket felt og det midterste af dem. */
    private fun spread(rgb: Array<IntArray>, open: Int): Int {
        val closed = rgb.indices.filter { open shr it and 1 == 0 }
        if (closed.isEmpty()) return 0
        val mid = IntArray(CHANNELS) { ch -> closed.map { rgb[it][ch] }.sorted()[closed.size / 2] }
        return closed.maxOf { i -> (0 until CHANNELS).sumOf { abs(rgb[i][it] - mid[it]) } }
    }

    private fun tiles(rgb: Array<IntArray>): Int? {
        val light = IntArray(Bingo.CELLS) {
            (rgb[it][0] * LUM_R + rgb[it][1] * LUM_G + rgb[it][2] * LUM_B) / LUM_DIV
        }
        val closed = light.indices.filter { light[it] >= CLOSED_MIN }
        return if (light.any { it in (OPEN_MAX + 1) until CLOSED_MIN }) null
        else if (closed.size < Bingo.CELLS - Bingo.OPENED) null
        else {
            val open = light.indices.sumOf { if (light[it] <= OPEN_MAX) 1 shl it else 0 }
            if (spread(rgb, open) > ALIKE_FACTOR * ALIKE) null else open
        }
    }

    /** Gennemsnitlig farveforskel mellem felternes kanter og mellemrummet omkring dem. */
    private fun fit(s: SmallImage, g: BingoGrid): Float {
        val k = g.scale; val r = TILE_HALF_W * k; val a = TILE_INNER_H * k
        val b = TILE_HALF_H * k; val d = TILE_EDGE_SHIFT * k
        var sum = 0
        for (i in 0 until Bingo.CELLS) {
            val x = g.x(i); val y = g.y(i)
            sum += min(
                EDGE_CAP,
                s.diff(x - b, y - r, x - a, y + r, -d, 0f)
            ) + min(EDGE_CAP, s.diff(x + a, y - r, x + b, y + r, d, 0f)) +
                min(EDGE_CAP, s.diff(x - r, y - b, x + r, y - a, 0f, -d)) + min(
                    EDGE_CAP,
                    s.diff(x - r, y + a, x + r, y + b, 0f, d)
                )
        }
        return sum / (EDGE_COUNT_F * Bingo.CELLS)
    }

    private fun locate(s: SmallImage): Pair<BingoGrid, Float> {
        val effW = min(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H)
        val base = effW / WIDTH
        var best = BingoGrid(s.w / 2f, s.h / 2f, base); var bestFit = -1f
        var grids = Grids()
        fun tryGrid(g: BingoGrid) {
            if (inside(s, g)) grids.add(g.cx, g.cy, g.scale)
        }
        fun pick() {
            val i = grids.best(s, Native.BINGO, bestFit) { x, y, k -> fit(s, BingoGrid(x, y, k)) }
            if (i >= 0) {
                best = grids.at.let { BingoGrid(it[i * CHANNELS], it[i * CHANNELS + 1], it[i * CHANNELS + 2]) }
                bestFit = fit(s, best)
            }
            grids = Grids()
        }
        var k = if (s.h < s.w * TALL_SCREEN_RATIO) SHORT_SCREEN_ZOOM else TALL_SCREEN_ZOOM
        while (k <= MAX_ZOOM) {
            var y = s.h * GRID_Y_MIN_FRAC
            while (y < s.h * GRID_Y_MAX_FRAC) {
                tryGrid(BingoGrid(s.w / 2f, y, base * k)); y += GRID_Y_STEP * base
            }
            k += ZOOM_STEP
        }
        pick()
        val c = best
        for (dk in -FINE_Z_RANGE..FINE_Z_RANGE) for (dy in -FINE_Y_RANGE..FINE_Y_RANGE)
            for (dx in -FINE_X_RANGE..FINE_X_RANGE)
                tryGrid(BingoGrid(
                    c.cx + dx * FINE_STEP * base, c.cy + dy * FINE_STEP * base,
                    c.scale * (1 + dk * FINE_ZOOM_STEP)
                ))
        pick()
        return best to bestFit
    }
}

private const val WIDTH = 540f
private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val CHANNELS = 3
private const val NEAR_ZOOM_RANGE = 6
private const val NEAR_Y_RANGE = 4
private const val NEAR_X_RANGE = 2
private const val NEAR_ZOOM_STEP = 0.01f
private const val TILE_HALF_W = 20f
private const val TILE_HALF_H = 28f
private const val TILE_INNER_H = 24f
private const val TILE_EDGE_SHIFT = 9f
private const val TILE_SIDE_EDGE = 23f
private const val TILE_SIDE_LOW = 10f
private const val TILE_SIDE_TOP = 6f
private const val LUM_R = 30
private const val LUM_G = 59
private const val LUM_B = 11
private const val LUM_DIV = 100
private const val ALIKE_FACTOR = 3
private const val EDGE_COUNT_F = 4f
private const val BOUND_MARGIN = 2.6f
private const val TALL_SCREEN_RATIO = 1.85f
private const val SHORT_SCREEN_ZOOM = 0.78f
private const val TALL_SCREEN_ZOOM = 0.86f
private const val MAX_ZOOM = 1.121f
private const val GRID_Y_MIN_FRAC = 0.35f
private const val GRID_Y_MAX_FRAC = 0.72f
private const val GRID_Y_STEP = 2f
private const val ZOOM_STEP = 0.02f
private const val FINE_Z_RANGE = 2
private const val FINE_Y_RANGE = 4
private const val FINE_X_RANGE = 3
private const val FINE_STEP = 0.5f
private const val FINE_ZOOM_STEP = 0.005f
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

/** Er hele pladen inden for billedet? */
private fun inside(s: SmallImage, g: BingoGrid): Boolean {
    val r = BOUND_MARGIN * BingoGrid.PITCH * g.scale
    if (g.cy - r < 0 || g.cy + r > s.h) return false
    return g.cx - r >= 0 && g.cx + r <= s.w
}

private fun up(g: BingoGrid, f: Int) = BingoGrid(g.cx * f, g.cy * f, g.scale * f)

/**
 * Mangler en hel række sin over- eller underkant, ligger der noget over den (fx en mørk notifikation, der ligner
 * åbne felter).
 */
private fun covered(s: SmallImage, g: BingoGrid): Boolean {
    val k = g.scale; val r = TILE_HALF_W * k; val a = TILE_INNER_H * k
    val b = TILE_HALF_H * k; val d = TILE_EDGE_SHIFT * k
    var least = Int.MAX_VALUE
    for (row in 0 until Bingo.N) {
        var top = 0; var low = 0
        for (i in row * Bingo.N until (row + 1) * Bingo.N) {
            val x = g.x(i); val y = g.y(i)
            top += min(EDGE_CAP, s.diff(x - r, y - b, x + r, y - a, 0f, -d))
            low += min(EDGE_CAP, s.diff(x - r, y + a, x + r, y + b, 0f, d))
        }
        least = minOf(least, top, low)
    }
    return least < ROW_EDGE * Bingo.N
}
