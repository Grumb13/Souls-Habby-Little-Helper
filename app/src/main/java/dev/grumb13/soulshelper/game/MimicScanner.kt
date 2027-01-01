package dev.grumb13.soulshelper.game

import kotlin.math.abs

/** Hvor pladen ligger i skærmbilledet. [cy] er midt i feltet række 3, kolonne 0; [scale] er pixels pr. referencepixel (540 px bred). */
data class MimicGrid(val cx: Float, val cy: Float, val scale: Float) {
    fun x(i: Int) = cx + (i % Mimic.N - 3) * COL * scale
    fun y(i: Int) = cy + (i / Mimic.N - 3) * ROW * scale + (if (i % Mimic.N % 2 == 1) ROW / 2 * scale else 0f)

    companion object {
        const val COL = 61.4f
        const val ROW = 59f
        /** Halv bredde (spids til spids) og halv højde af et felt. */
        const val HALF_W = 40f
        const val HALF_H = 29f
    }
}

/**
 * Finder og aflæser pladen. Felter er lyse sten (evt. med mos eller blade), huller er mørke. Der måles i felternes
 * venstre og højre side, så genstande, mimic'en har tabt midt på et felt, ikke forstyrrer.
 */
object MimicScanner {
    /** [counted]: bomber tilbage ifølge spillets egen tæller. Null: den kunne ikke læses. */
    data class Reading(val open: Long, val at: Int, val counted: Int? = null)
    class Found(val grid: MimicGrid)

    fun find(px: Pixels): Pair<Found, Reading>? {
        val s = px.small(WIDTH)
        val g = place(s) ?: return null
        val r = read(s, g) ?: return null
        return Found(MimicGrid(g.cx * s.factor, g.cy * s.factor, g.scale * s.factor)) to r
    }

    /** Groft gennemløb af pladser og størrelser: bedste gitter og hvor godt det passer. */
    private fun coarse(s: SmallImage): Pair<MimicGrid, Float> {
        val k = minOf(s.w.toFloat(), s.h * 9f / 16f) / 540f
        val minZoom = if (s.h < s.w * 1.85f) 0.72f else MIN_ZOOM
        val zooms = if (s.h < s.w * 1.85f) 19 else ZOOMS
        val grids = Grids()
        for (z in 0..zooms) {
            var y = s.h * 0.38f
            while (y < s.h * 0.72f) {
                grids.add(s.w / 2f, y, k * (minZoom + z * 0.02f))
                y += 2 * k
            }
        }
        return best(s, grids, MimicGrid(s.w / 2f, s.h / 2f, k), 0f)
    }

    /** Det bedste af [grids], hvis det passer bedre end [old], der passer [fit]. */
    private fun best(s: SmallImage, grids: Grids, old: MimicGrid, fit: Float): Pair<MimicGrid, Float> {
        val i = grids.best(s, Native.MIMIC, fit) { x, y, k -> fit(s, MimicGrid(x, y, k)) }
        if (i < 0) return old to fit
        val g = grids.at.let { MimicGrid(it[i * 3], it[i * 3 + 1], it[i * 3 + 2]) }
        return g to fit(s, g)
    }

    /**
     * Et gitter, der ligger præcis én række forkert, passer næsten lige så godt som det rigtige. Derfor finpudses
     * både det bedste og dets to naboer, og farven tæller med: kun det rigtige har sten under alle 49 felter. Er det
     * ikke klart, hvem der vinder, læses pladen ikke.
     */
    private fun place(s: SmallImage): MimicGrid? {
        val (c, top) = coarse(s)
        if (top < MIN_FIT * 0.8f) return null
        val k = minOf(s.w.toFloat(), s.h * 9f / 16f) / 540f
        val three = (-1..1).map { j ->
            val near = Grids()
            for (z in -4..4) for (d in -7..7) near.add(c.cx, c.cy + (j * MimicGrid.ROW * c.scale + d * k), c.scale * (1 + z * 0.01f))
            val (b, f) = best(s, near, MimicGrid(c.cx, c.cy + j * MimicGrid.ROW * c.scale, c.scale), 0f)
            val side = Grids()
            for (d in -4..4) side.add(b.cx + d * k, b.cy, b.scale)
            val (g, t) = best(s, side, b, f)
            Triple(g, t, stones(s, g))
        }.sortedByDescending { score(it) }
        val (g, f, n) = three[0]
        return g.takeIf { f >= MIN_FIT && n >= MIN_STONES && score(three[0]) - score(three[1]) >= MARGIN }
    }

    private fun score(t: Triple<MimicGrid, Float, Int>) = t.third + 2 * t.second

    fun read(px: Pixels, at: Found): Reading? {
        val s = px.small(WIDTH); val g = at.grid
        return read(s, MimicGrid(g.cx / s.factor, g.cy / s.factor, g.scale / s.factor))
    }

    /** Til tests. */
    fun bestFit(px: Pixels): Float = coarse(px.small(WIDTH)).second

    private fun light(s: SmallImage, x0: Float, y0: Float, x1: Float, y1: Float) =
        (s.mean(0, x0, y0, x1, y1) * 30 + s.mean(1, x0, y0, x1, y1) * 59 + s.mean(2, x0, y0, x1, y1) * 11) / 100

    /** Lysheden i feltets to sider. */
    private fun shade(s: SmallImage, g: MimicGrid, i: Int): Int {
        val x = g.x(i); val y = g.y(i); val k = g.scale
        return (light(s, x - 32 * k, y - 5 * k, x - 24 * k, y + 5 * k) + light(s, x + 24 * k, y - 5 * k, x + 32 * k, y + 5 * k)) / 2
    }

    private fun read(s: SmallImage, g: MimicGrid): Reading? {
        if (fit(s, g) < MIN_FIT || stones(s, g) < MIN_STONES) return null
        val at = mimic(s, g)
        if (at < 0) return null
        var open = Mimic.bit(at)
        for (i in 0 until Mimic.CELLS) if (i != at) {
            val l = shade(s, g, i)
            if (l in DARK..LIGHT) return null
            if (l > LIGHT) open = open or Mimic.bit(i)
        }
        // En plade begynder med omkring 14 huller. Tælleren afgør, præcis hvor mange det var; giver den ikke mening, tæller den ikke.
        val left = Mimic.bombsLeft(open)
        val counted = MimicCounter.read(s, g)?.takeIf { it - left in -SPREAD..SPREAD }
        return Reading(open, at, counted).takeIf { left in -SPREAD..Mimic.BOMBS + SPREAD && (counted != null || left >= 0) }
    }

    /** Antal feltsider (ud af 98) med stenens farve (lys eller mørk): svagt varm grå. Himmel, vand og ramme har en anden tone. */
    private fun stones(s: SmallImage, g: MimicGrid): Int = (0 until Mimic.CELLS).sumOf { i ->
        val k = g.scale; val y = g.y(i)
        intArrayOf(-28, 28).count { dx ->
            val x = g.x(i) + dx * k
            fun ch(c: Int) = s.mean(c, x - 4 * k, y - 5 * k, x + 4 * k, y + 5 * k)
            val r = ch(0); val gr = ch(1); val b = ch(2)
            r - gr in 1..18 && gr - b in 2..35
        }
    }

    /** Feltet med mimic'en: guldmaske med rødt. Der skal være præcis én. */
    private fun mimic(s: SmallImage, g: MimicGrid): Int {
        var best = -1; var a = 0; var b = 0
        val faces = IntArray(2 * Mimic.CELLS)
        val fast = Native.on && s.mimicFaces(g, faces)
        for (i in 0 until Mimic.CELLS) {
            var gold = faces[2 * i]; var red = faces[2 * i + 1]
            if (!fast) for (dy in -9..9) for (dx in -8..8) {
                val x = g.x(i) + dx * 3 * g.scale; val y = g.y(i) + (dy * 2 - 14) * g.scale
                val r = s.mean(0, x, y, x + 1, y + 1); val gr = s.mean(1, x, y, x + 1, y + 1); val bl = s.mean(2, x, y, x + 1, y + 1)
                if (r > 170 && r > bl + 60 && r > gr + 18) gold++
                if (r > 130 && gr < 95 && bl < 95 && r > gr + 55) red++
            }
            val v = if (red >= 8) gold + red else 0
            if (v > a) { b = a; a = v; best = i } else if (v > b) b = v
        }
        return if (a >= MASK && b * 2 < a) best else -1
    }

    /**
     * Hvor godt gitteret passer: over og under hvert felt er der en streg, der er mørkere end feltet, og uden for
     * pladen er der ingen felter. Det sidste skiller to gitre, der er forskudt præcis én række.
     */
    private fun fit(s: SmallImage, g: MimicGrid): Float {
        val k = g.scale
        if (g.y(0) - 40 * k < 0 || g.y(Mimic.CELLS - 2) + 60 * k > s.h) return 0f
        var sum = 0f
        for (i in 0 until Mimic.CELLS) sum += edge(s, g.x(i), g.y(i), k, -1)
        for (c in 0 until Mimic.N) {
            sum -= edge(s, g.x(c), g.y(c) - MimicGrid.ROW * k, k, -1)
            sum -= edge(s, g.x(c), g.y(Mimic.CELLS - Mimic.N + c) + MimicGrid.ROW * k, k, 1)
        }
        return sum / Mimic.CELLS
    }

    /** Forskellen mellem feltets flade og stregen over ([up] = -1) eller under ([up] = 1) det. */
    private fun edge(s: SmallImage, x: Float, y: Float, k: Float, up: Int): Float {
        var sum = 0f
        for (side in intArrayOf(-1, 1)) {
            val m = x + side * 14 * k
            val face = light(s, m - 6 * k, y + (up * 20 - 3) * k, m + 6 * k, y + (up * 20 + 3) * k)
            val line = light(s, m - 6 * k, y + (up * 29.2f - 1.2f) * k, m + 6 * k, y + (up * 29.2f + 1.2f) * k)
            sum += minOf(CAP, abs(face - line))
        }
        return sum / 2
    }

    private const val WIDTH = 540f
    private const val CAP = 60
    private const val MIN_FIT = 28f
    /** De rigtige plader har 87–97 af 98; samme plade én række forskudt højst 92, så [MARGIN] afgør resten. */
    private const val MIN_STONES = 84
    private const val MARGIN = 2.5f
    private const val MIN_ZOOM = 0.84f
    private const val ZOOMS = 13
    private const val DARK = 108
    private const val LIGHT = 124
    private const val MASK = 60
    private const val SPREAD = 4
}
