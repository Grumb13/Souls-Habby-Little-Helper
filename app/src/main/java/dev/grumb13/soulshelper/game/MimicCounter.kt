package dev.grumb13.soulshelper.game

import kotlin.math.abs

/**
 * Læser antallet af bomber på den runde, sorte bombe midt over pladen. Tallet er lyst (cremefarvet, og rødt når
 * der er
 * få tilbage) på mørk bund, så den røde farvekanal er nok. Er det mindste i tvivl, svares der null.
 */
internal object MimicCounter {
    const val W = 8
    const val H = 12

    /** [s] og [g] har samme mål. */
    fun read(s: SmallImage, g: MimicGrid): Int? {
        val y = bomb(s, g)
        val all = if (y < 0) null else glyphs(s, s.w / 2f, y)
        var ok = all != null && all.isNotEmpty() && all.size <= 2
        var n = 0
        var single = false
        if (ok && all != null) {
            single = all.size == 1
            for (a in all) {
                val d = digit(a)
                if (d < 0) { ok = false; break }
                n = n * DECIMAL_BASE + d
            }
        }
        return if (ok) n.takeIf { it <= Mimic.BOMBS && single == (it < SINGLE_DIGIT_LIMIT) } else null
    }

    private fun digit(a: FloatArray): Int {
        var best = -1; var top = 1f; var second = 1f
        for (d in 0..LAST_DIGIT) {
            val v = off(a, d)
            if (v < top) { second = top; top = v; best = d } else if (v < second) second = v
        }
        return if (top > MAX_OFF || second - top < MARGIN) -1 else best
    }

    /** Hvor meget [a] afviger fra cifferet [d]: 0 er ens, 1 er modsat. */
    fun off(a: FloatArray, d: Int): Float {
        var v = 0f
        for (i in a.indices) v += abs(a[i] - (SHAPES[d][i] - '0') / SHAPE_LEVELS)
        return v / a.size
    }

    private fun unit(s: SmallImage) = minOf(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H) / REF_WIDTH
    private fun light(s: SmallImage, x: Float, y: Float, e: Float) =
        (s.mean(0, x - e, y - e, x + e, y + e) * LUM_R +
            s.mean(1, x - e, y - e, x + e, y + e) * LUM_G +
            s.mean(2, x - e, y - e, x + e, y + e) * LUM_B) / LUM_DIV

    /** Midten af bomben: en mørk skive med noget lyst på hver side, midt på skærmen over pladen. -1: ikke
     * fundet. */
    fun bomb(s: SmallImage, g: MimicGrid): Float {
        val k = unit(s); val cx = s.w / 2f
        val y0 = maxOf(BOMB_TOP_MARGIN * k, g.y(0) - BOMB_ABOVE_PLATE * k)
        val clear = IntArray(maxOf(0, ((g.y(0) - BOMB_CLEARANCE * k - y0) / k).toInt())) { n ->
            val y = y0 + n * k; var dark = 0; var out = MAX_BYTE
            for (i in 0 until RIM_POINTS step 2) {
                dark = maxOf(dark, light(s, cx + RIM[i] * k, y + RIM[i + 1] * k, 2 * k))
            }
            for (dy in intArrayOf(
                -BOMB_SIDE_Y,
                BOMB_SIDE_Y
            )) for (dx in intArrayOf(-BOMB_SIDE_X, BOMB_SIDE_X)) {
                out = minOf(out, light(s, cx + dx * k, y + dy * k, 2 * k))
            }
            if (dark < MAX_DARK) out - dark else 0
        }
        val best = clear.indices.maxByOrNull { clear[it] } ?: -1
        if (best < 0 || clear[best] < MIN_CONTRAST) return -1f
        // Den passer næsten lige godt et stykke op og ned: midten af det stykke er bombens midte.
        var a = best; var b = best
        while (a > 0 && clear[a - 1] >= MIN_CONTRAST) a--
        while (b < clear.size - 1 && clear[b + 1] >= MIN_CONTRAST) b++
        return y0 + (a + b) / 2f * k
    }

    /** Hvert ciffer omkring ([cx], [cy]) skaleret til [W] × [H], fra venstre. Tom: ingen klar tekst. */
    fun glyphs(s: SmallImage, cx: Float, cy: Float): List<FloatArray> {
        val k = unit(s)
        val x0 = (cx - GLYPH_HALF_W * k).toInt()
        val y0 = (cy - GLYPH_TOP * k).toInt()
        val w = (GLYPH_W * k).toInt()
        val h = (GLYPH_H * k).toInt()
        val fitsX = x0 >= 0 && x0 + w <= s.w
        val fitsY = y0 >= 0 && y0 + h <= s.h
        if (!fitsX || !fitsY) return emptyList()
        val red = IntArray(w * h) { i ->
            val x = (x0 + i % w).toFloat()
            val y = (y0 + i / w).toFloat()
            s.mean(0, x, y, x + 1, y + 1)
        }
        val sorted = red.sortedArray()
        val lo = sorted[sorted.size / 2]
        val hi = sorted[sorted.size - 1 - sorted.size / HIGHLIGHT_DIVISOR]
        return if (hi - lo >= MIN_GLYPH_CONTRAST) GlyphScan(red, w, h, lo, hi).components(k) else emptyList()
    }

    /** Punkter på bomben uden om tallet. */
    private val RIM = floatArrayOf(
        0f, -RIM_CARDINAL_Y, 0f, RIM_CARDINAL_Y,
        -RIM_DIAGONAL_X, -RIM_DIAGONAL_Y, RIM_DIAGONAL_X, -RIM_DIAGONAL_Y,
        -RIM_DIAGONAL_X, RIM_DIAGONAL_Y, RIM_DIAGONAL_X, RIM_DIAGONAL_Y,
        -RIM_CARDINAL_X, 0f, RIM_CARDINAL_X, 0f
    )
}

private const val RIM_CARDINAL_Y = 25f
private const val RIM_DIAGONAL_X = 20f
private const val RIM_DIAGONAL_Y = 18f
private const val RIM_CARDINAL_X = 28f
private const val LAST_DIGIT = 9
private const val DECIMAL_BASE = 10
private const val SINGLE_DIGIT_LIMIT = 10
private const val SHAPE_LEVELS = 9f
private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val REF_WIDTH = 540f
private const val LUM_R = 30
private const val LUM_G = 59
private const val LUM_B = 11
private const val LUM_DIV = 100
private const val BOMB_TOP_MARGIN = 40f
private const val BOMB_ABOVE_PLATE = 200f
private const val BOMB_CLEARANCE = 50f
private const val MAX_BYTE = 255
private const val RIM_POINTS = 16
private const val BOMB_SIDE_Y = 8
private const val BOMB_SIDE_X = 43
private const val GLYPH_HALF_W = 25f
private const val GLYPH_TOP = 26f
private const val GLYPH_W = 50f
private const val GLYPH_H = 50f
private const val HIGHLIGHT_DIVISOR = 50
private const val MIN_GLYPH_CONTRAST = 70
private const val MIN_GLYPH_HEIGHT = 12f
private const val MIN_GLYPH_HEIGHT_PX = 14f
private const val MAX_GLYPH_HEIGHT_PX = 34f
private const val SAMPLE_HALF = 0.5f
private const val MAX_DARK = 115
private const val MIN_CONTRAST = 25
private const val MAX_OFF = 0.16f
private const val MARGIN = 0.04f

/** Spillets cifre 0-9, middel af en optaget runde: lysheden 0-9 i hvert af de 8 × 12 felter. */
private val SHAPES = arrayOf(
    "036776303775578367300286861000688500105885001058850010588500005885000067683003863885687203677531",
    "001378200258993003856930012049400000494000004940000049400000493000004930000049300000494000003830",
    "036776303765588345210396011103950110078311103851100376210028721002771000278200006997676447877774",
    "135675203655696112101783001107831012387101478941002468710000139400010176110014855876687225777631",
    "000048400002861000178200004941100386146217820682584006828721279399888998555548960000069200000572",
    "278888833863334139300000393100004956763149877883362113870000017800000068321003877876688326788630",
    "014677511686567239510020682000007746762089877973893103878710017886000078682002862885588203688630",
    "778888875555568800000396000006930000287100005940000187100004940000188100003950000078200002861000",
    "025775201885587249300494492002953961169306977961178668726830038677000177782002873986578303788630",
    "025775202886688268200386870001688700006978200288388558980367747800111177010014942765797125788620",
)

private class GlyphBox(val l: Int, val r: Int, val t: Int, val b: Int) {
    val high get() = b - t + 1
}

private class Glyph(val l: Int, val arr: FloatArray)

/** Noget, der ikke kan være et ciffer: så læses tallet slet ikke. */
private val BAD_GLYPH = Glyph(-1, FloatArray(0))

/** Finder sammenhængende lyse figurer og skalerer dem til samme mål som [SHAPES]. */
private class GlyphScan(val red: IntArray, val w: Int, val h: Int, val lo: Int, val hi: Int) {
    private val cut = (lo + hi) / 2
    private val stack = IntArray(w * h)

    fun components(k: Float): List<FloatArray> {
        val seen = BooleanArray(w * h)
        val out = ArrayList<Pair<Int, FloatArray>>()
        for (t in 0 until w * h) {
            val x = t / h; val y = t % h
            val start = y * w + x
            val unused = !seen[start] && red[start] > cut
            if (unused) {
                val g = take(start, seen, k)
                if (g === BAD_GLYPH) return emptyList()
                if (g != null) out += g.l to g.arr
            }
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    private fun take(start: Int, seen: BooleanArray, k: Float): Glyph? {
        val box = component(start, seen)
        // Bombens blanke genskin rører rammen, og støj er lavt. Et ciffer er 14-34 højt og ikke bredere end højt.
        val xBorder = box.l == 0 || box.r == w - 1
        val yBorder = box.t == 0 || box.b == h - 1
        val valid = box.high >= MIN_GLYPH_HEIGHT * k && !(xBorder || yBorder)
        if (!valid) return null
        val bad = box.high < (MIN_GLYPH_HEIGHT_PX * k).toInt() ||
            box.high > (MAX_GLYPH_HEIGHT_PX * k).toInt() || box.r - box.l > box.high
        return if (bad) BAD_GLYPH else Glyph(box.l, raster(box))
    }

    private fun component(start: Int, seen: BooleanArray): GlyphBox {
        var n = 0
        stack[n++] = start; seen[start] = true
        var l = start % w; var r = l; var top = start / w; var b = top
        while (n > 0) {
            val p = stack[--n]; val x = p % w; val y = p / w
            l = minOf(l, x); r = maxOf(r, x); top = minOf(top, y); b = maxOf(b, y)
            for (k in 0 until NEIGHBORS) {
                val ny = y + k / NEIGHBORS_ROW - 1
                val nx = x + k % NEIGHBORS_ROW - 1
                val inField = ny in 0 until h && nx in 0 until w
                val q = if (inField) ny * w + nx else -1
                if (q >= 0 && !seen[q] && red[q] > cut) { seen[q] = true; stack[n++] = q }
            }
        }
        return GlyphBox(l, r, top, b)
    }

    private fun raster(box: GlyphBox): FloatArray {
        val a = FloatArray(MimicCounter.W * MimicCounter.H)
        val mid = (box.l + box.r + 1) / 2f
        val step = box.high / MimicCounter.H.toFloat()
        for (i in 0 until MimicCounter.H) for (j in 0 until MimicCounter.W) {
            val fy = box.t + (i + SAMPLE_HALF) * step - SAMPLE_HALF
            val fx = mid + (j - (MimicCounter.W - 1) / 2f) * step - SAMPLE_HALF
            val v = Math.floor(fy.toDouble()).toInt(); val u = Math.floor(fx.toDouble()).toInt()
            a[i * MimicCounter.W + j] =
                (sample(box, v, u) * (1 - fx + u) + sample(box, v, u + 1) * (fx - u)) * (1 - fy + v) +
                (sample(box, v + 1, u) * (1 - fx + u) + sample(box, v + 1, u + 1) * (fx - u)) * (fy - v)
        }
        return a
    }

    private fun sample(box: GlyphBox, yy: Int, xx: Int): Float =
        if (yy in box.t..box.b && xx in box.l..box.r)
            ((red[yy * w + xx] - lo) / (hi - lo).toFloat()).coerceIn(0f, 1f)
        else 0f
}

private const val NEIGHBORS = 9
private const val NEIGHBORS_ROW = 3
