package dev.grumb13.soulshelper.game

import kotlin.math.abs

/**
 * Hvor pladen ligger i skærmbilledet. [cy] er midt i feltet række 3, kolonne 0; [scale] er pixels pr. referencepixel
 * (540 px bred).
 */
data class MimicGrid(val cx: Float, val cy: Float, val scale: Float) {
    fun x(i: Int) = cx + (i % Mimic.N - CENTER_OFFSET) * COL * scale
    fun y(i: Int) = cy + (i / Mimic.N - CENTER_OFFSET) * ROW * scale +
        (if (i % Mimic.N % 2 == 1) ROW / 2 * scale else 0f)

    companion object {
        const val COL = 61.4f
        const val ROW = 59f
        /** Halv bredde (spids til spids) og halv højde af et felt. */
        const val HALF_W = 40f
        const val HALF_H = 29f
        private const val CENTER_OFFSET = 3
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
        val g = place(s)
        val r = if (g == null) null else read(s, g)
        return if (g == null || r == null) null
        else Found(MimicGrid(g.cx * s.factor, g.cy * s.factor, g.scale * s.factor)) to r
    }

    /** Groft gennemløb af pladser og størrelser: bedste gitter og hvor godt det passer. */
    private fun coarse(s: SmallImage): Pair<MimicGrid, Float> {
        val k = minOf(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H) / WIDTH
        val minZoom = if (s.h < s.w * TALL_SCREEN_RATIO) WIDE_MIN_ZOOM else MIN_ZOOM
        val zooms = if (s.h < s.w * TALL_SCREEN_RATIO) WIDE_ZOOMS else ZOOMS
        val grids = Grids()
        for (z in 0..zooms) {
            var y = s.h * COARSE_Y_MIN_FRAC
            while (y < s.h * COARSE_Y_MAX_FRAC) {
                grids.add(s.w / 2f, y, k * (minZoom + z * ZOOM_STEP))
                y += 2 * k
            }
        }
        return best(s, grids, MimicGrid(s.w / 2f, s.h / 2f, k), 0f)
    }

    /** Det bedste af [grids], hvis det passer bedre end [old], der passer [fit]. */
    private fun best(s: SmallImage, grids: Grids, old: MimicGrid, fit: Float): Pair<MimicGrid, Float> {
        val i = grids.best(s, Native.MIMIC, fit) { x, y, k -> fit(s, MimicGrid(x, y, k)) }
        if (i < 0) return old to fit
        val g = grids.at.let {
            MimicGrid(it[i * GRID_STRIDE], it[i * GRID_STRIDE + 1], it[i * GRID_STRIDE + 2])
        }
        return g to fit(s, g)
    }

    /**
     * Et gitter, der ligger præcis én række forkert, passer næsten lige så godt som det rigtige. Derfor finpudses
     * både det bedste og dets to naboer, og farven tæller med: kun det rigtige har sten under alle 49 felter. Er det
     * ikke klart, hvem der vinder, læses pladen ikke.
     */
    private fun place(s: SmallImage): MimicGrid? {
        val (c, top) = coarse(s)
        if (top < MIN_FIT * TOP_FIT_FRACTION) return null
        val k = minOf(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H) / WIDTH
        val three = (-1..1).map { j ->
            val near = Grids()
            for (z in -FINE_ZOOM_RANGE..FINE_ZOOM_RANGE) for (d in -FINE_Y_RANGE..FINE_Y_RANGE) near.add(
                c.cx,
                c.cy + (j * MimicGrid.ROW * c.scale + d * k),
                c.scale * (1 + z * FINE_ZOOM_STEP)
            )
            val (b, f) = best(s, near, MimicGrid(c.cx, c.cy + j * MimicGrid.ROW * c.scale, c.scale), 0f)
            val side = Grids()
            for (d in -SIDE_OFFSET_RANGE..SIDE_OFFSET_RANGE) side.add(b.cx + d * k, b.cy, b.scale)
            val (g, t) = best(s, side, b, f)
            Triple(g, t, stones(s, g))
        }.sortedByDescending { score(it) }
        val (g, f, n) = three[0]
        return g.takeIf { f >= MIN_FIT && n >= MIN_STONES && score(three[0]) - score(three[1]) >= MARGIN }
    }

    fun read(px: Pixels, at: Found): Reading? {
        val s = px.small(WIDTH); val g = at.grid
        return read(s, MimicGrid(g.cx / s.factor, g.cy / s.factor, g.scale / s.factor))
    }

    /** Til tests. */
    fun bestFit(px: Pixels): Float = coarse(px.small(WIDTH)).second

    private fun read(s: SmallImage, g: MimicGrid): Reading? {
        val ok = fit(s, g) >= MIN_FIT && stones(s, g) >= MIN_STONES
        val at = if (ok) mimic(s, g) else -1
        val open = if (at >= 0) readOpen(s, g, at) else null
        val left = if (open != null) Mimic.bombsLeft(open) else 0
        val counted = if (open != null) MimicCounter.read(s, g)?.takeIf { it - left in -SPREAD..SPREAD } else null
        // En plade begynder med omkring 14 huller. Tælleren afgør, præcis hvor mange det var; giver den ikke mening,
        // tæller den ikke.
        val leftOk = left in -SPREAD..Mimic.BOMBS + SPREAD && (counted != null || left >= 0)
        return if (open != null && leftOk) Reading(open, at, counted) else null
    }

    /**
     * Antal feltsider (ud af 98) med stenens farve (lys eller mørk): svagt varm grå. Himmel, vand og ramme har en anden
     * tone.
     */
    private fun stones(s: SmallImage, g: MimicGrid): Int = (0 until Mimic.CELLS).sumOf { i ->
        val k = g.scale; val y = g.y(i)
        intArrayOf(-STONE_SIDE_OFFSET, STONE_SIDE_OFFSET).count { dx ->
            val x = g.x(i) + dx * k
            fun ch(c: Int) = s.mean(
                c, x - STONE_HALF_W * k, y - STONE_HALF_H * k,
                x + STONE_HALF_W * k, y + STONE_HALF_H * k
            )
            val r = ch(0); val gr = ch(1); val b = ch(2)
            r - gr in 1..STONE_RG_MAX && gr - b in 2..STONE_GB_MAX
        }
    }

    /** Feltet med mimic'en: guldmaske med rødt. Der skal være præcis én. */
    private fun mimic(s: SmallImage, g: MimicGrid): Int {
        var best = -1; var a = 0; var b = 0
        val faces = IntArray(2 * Mimic.CELLS)
        val fast = Native.on && s.mimicFaces(g, faces)
        for (i in 0 until Mimic.CELLS) {
            val counts = faceCounts(s, g, faces, fast, i)
            val gold = counts shr FACE_GOLD_SHIFT
            val red = counts and FACE_RED_MASK
            val v = if (red >= MIN_RED_PIXELS) gold + red else 0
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
        if (g.y(0) - FIT_TOP_MARGIN * k < 0 || g.y(Mimic.CELLS - 2) + FIT_BOTTOM_MARGIN * k > s.h) return 0f
        var sum = 0f
        for (i in 0 until Mimic.CELLS) sum += edge(s, g.x(i), g.y(i), k, -1)
        for (c in 0 until Mimic.N) {
            sum -= edge(s, g.x(c), g.y(c) - MimicGrid.ROW * k, k, -1)
            sum -= edge(s, g.x(c), g.y(Mimic.CELLS - Mimic.N + c) + MimicGrid.ROW * k, k, 1)
        }
        return sum / Mimic.CELLS
    }
}

private const val WIDTH = 540f
private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val TALL_SCREEN_RATIO = 1.85f
private const val WIDE_MIN_ZOOM = 0.72f
private const val WIDE_ZOOMS = 19
private const val COARSE_Y_MIN_FRAC = 0.38f
private const val COARSE_Y_MAX_FRAC = 0.72f
private const val ZOOM_STEP = 0.02f
private const val GRID_STRIDE = 3
private const val TOP_FIT_FRACTION = 0.8f
private const val FINE_ZOOM_RANGE = 4
private const val FINE_Y_RANGE = 7
private const val FINE_ZOOM_STEP = 0.01f
private const val SIDE_OFFSET_RANGE = 4
private const val LUM_R = 30
private const val LUM_G = 59
private const val LUM_B = 11
private const val LUM_DIV = 100
private const val SHADE_OUTER = 32f
private const val SHADE_INNER = 24f
private const val SHADE_HALF_H = 5f
private const val STONE_SIDE_OFFSET = 28
private const val STONE_HALF_W = 4f
private const val STONE_HALF_H = 5f
private const val STONE_RG_MAX = 18
private const val STONE_GB_MAX = 35
private const val FACE_Y_RANGE = 9
private const val FACE_X_RANGE = 8
private const val FACE_X_STEP = 3
private const val FACE_Y_BIAS = 14
private const val GOLD_MIN_RED = 170
private const val GOLD_RED_OVER_BLUE = 60
private const val GOLD_RED_OVER_GREEN = 18
private const val RED_MIN_RED = 130
private const val RED_MAX_GREEN = 95
private const val RED_MAX_BLUE = 95
private const val RED_OVER_GREEN = 55
private const val MIN_RED_PIXELS = 8
private const val FIT_TOP_MARGIN = 40f
private const val FIT_BOTTOM_MARGIN = 60f
private const val EDGE_SIDE_OFFSET = 14
private const val EDGE_HALF_WIDTH = 6
private const val EDGE_FACE_OFFSET = 20
private const val EDGE_FACE_HALF = 3
private const val EDGE_LINE_OFFSET = 29.2f
private const val EDGE_LINE_HALF = 1.2f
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

private fun light(s: SmallImage, x0: Float, y0: Float, x1: Float, y1: Float) =
    (s.mean(0, x0, y0, x1, y1) * LUM_R + s.mean(1, x0, y0, x1, y1) * LUM_G +
        s.mean(2, x0, y0, x1, y1) * LUM_B) / LUM_DIV

/** Lysheden i feltets to sider. */
private fun shade(s: SmallImage, g: MimicGrid, i: Int): Int {
    val x = g.x(i); val y = g.y(i); val k = g.scale
    return (light(s, x - SHADE_OUTER * k, y - SHADE_HALF_H * k, x - SHADE_INNER * k, y + SHADE_HALF_H * k) +
        light(s, x + SHADE_INNER * k, y - SHADE_HALF_H * k, x + SHADE_OUTER * k, y + SHADE_HALF_H * k)) / 2
}

/** Forskellen mellem feltets flade og stregen over ([up] = -1) eller under ([up] = 1) det. */
private fun edge(s: SmallImage, x: Float, y: Float, k: Float, up: Int): Float {
    var sum = 0f
    for (side in intArrayOf(-1, 1)) {
        val m = x + side * EDGE_SIDE_OFFSET * k
        val face = light(
            s, m - EDGE_HALF_WIDTH * k, y + (up * EDGE_FACE_OFFSET - EDGE_FACE_HALF) * k,
            m + EDGE_HALF_WIDTH * k, y + (up * EDGE_FACE_OFFSET + EDGE_FACE_HALF) * k
        )
        val line = light(
            s, m - EDGE_HALF_WIDTH * k, y + (up * EDGE_LINE_OFFSET - EDGE_LINE_HALF) * k,
            m + EDGE_HALF_WIDTH * k, y + (up * EDGE_LINE_OFFSET + EDGE_LINE_HALF) * k
        )
        sum += minOf(CAP, abs(face - line))
    }
    return sum / 2
}

/** De åbne felter, eller null når et felt hverken er klart lyst eller mørkt. */
private fun readOpen(s: SmallImage, g: MimicGrid, at: Int): Long? {
    var open = Mimic.bit(at)
    for (i in 0 until Mimic.CELLS) if (i != at) {
        val l = shade(s, g, i)
        if (l in DARK..LIGHT) return null
        if (l > LIGHT) open = open or Mimic.bit(i)
    }
    return open
}

/** Antal guldpixels (øverste 16 bit) og røde pixels (nederste 16) i felt [i]. */
private fun faceCounts(s: SmallImage, g: MimicGrid, faces: IntArray, fast: Boolean, i: Int): Int {
    var gold = faces[2 * i]; var red = faces[2 * i + 1]
    if (fast) return (gold shl FACE_GOLD_SHIFT) or red
    val nx = FACE_X_RANGE * 2 + 1; val ny = FACE_Y_RANGE * 2 + 1
    for (t in 0 until nx * ny) {
        val dx = t % nx - FACE_X_RANGE
        val dy = t / nx - FACE_Y_RANGE
        val x = g.x(i) + dx * FACE_X_STEP * g.scale
        val y = g.y(i) + (dy * 2 - FACE_Y_BIAS) * g.scale
        val r = s.mean(0, x, y, x + 1, y + 1)
        val gr = s.mean(1, x, y, x + 1, y + 1)
        val bl = s.mean(2, x, y, x + 1, y + 1)
        if (r > GOLD_MIN_RED && r > bl + GOLD_RED_OVER_BLUE && r > gr + GOLD_RED_OVER_GREEN) gold++
        if (isRed(r, gr, bl)) red++
    }
    return (gold shl FACE_GOLD_SHIFT) or red
}

private fun isRed(r: Int, gr: Int, bl: Int): Boolean {
    if (r <= RED_MIN_RED || gr >= RED_MAX_GREEN || bl >= RED_MAX_BLUE) return false
    return r > gr + RED_OVER_GREEN
}

private const val FACE_GOLD_SHIFT = 16
private const val FACE_RED_MASK = 0xFFFF

private fun score(t: Triple<MimicGrid, Float, Int>) = t.third + 2 * t.second
