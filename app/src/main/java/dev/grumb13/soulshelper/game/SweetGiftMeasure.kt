package dev.grumb13.soulshelper.game

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val EDGE_CAP = 45
private const val SEG_MIN = 10
private const val LINE_LUM_MAX = 130
private const val FRAME_LUM_MIN = 150
private const val FRAME_RB_MIN = 25
private const val FRAME_SPREAD_MAX = 20
private const val BAR_LUM_MIN = 80   // målt: 94-104 normalt, 50-67 trykket ned
private const val BAR_COLS = 40
private const val BAR_ROWS = 9
private const val SAME_DIGIT = 0.80f
private const val OTHER_DIGIT = 0.65f
private const val MIN_OTHER_DIGIT = 0.05f
private const val LUM_R = 30
private const val LUM_G = 59
private const val LUM_B = 11
private const val LUM_DIV = 100
private const val BAR_Y_OFFSET = 3.62f
private const val BAR_Y_HALF = 9f
private const val BAR_X_START = 2.3f
private const val BAR_X_SPAN = 2f
private const val BAR_HEIGHT = 18f
private const val SWAP_X_START = 0.45f
private const val SWAP_X_END = 1.75f
private const val TOP_PERCENT = 99
private const val PERCENT = 100
private const val MIN_TEXT_CONTRAST = 30
private const val DIGIT_WIDTH_REF = 8f
private const val MIN_DIGIT_WIDTH = 5
private const val MIN_COUNTER_OFFSET = 12.5f
private const val MAX_COUNTER_OFFSET = 16f
private const val CORNER_HALF = 13f
private const val CORNER_QUADRANTS = 4
private const val BAR_HALF_WIDTH = 1.5f
private const val BAR_TOP_OFFSET = 3.68f
private const val BAR_BOTTOM_OFFSET = 4.35f
private const val BAR_MARGIN = 10f
private const val BAR_BAND_HALF = 8f
private const val EDIT_RB_MIN = 65
private const val EDIT_LUM_MAX = 120
private const val EDIT_RB_MIN_LOW = 50
private const val SWAP_LUM_DIFF_MIN = 18
private const val SWAP_LUM_MAX = 135
private const val FRAME_BACK_REACH = 4.0f
private const val FRAME_RIGHT_REACH = 3.1f
private const val FRAME_BOTTOM_REACH = 3.2f
private const val BAND_HALF = 3.2f
private const val SIDE_CENTER = 6.5f
private const val SIDE_HALF = 1.8f
private const val SEG_HALF = 16f
private const val SEGMENT_RANGE = 2
private const val GAP_SEGMENT_DIVISOR = 60f
private const val LOCKED_MIN = -14
private const val LOCKED_MAX = 8
private val LOCKED_DIFF = LOCKED_MIN..LOCKED_MAX

internal object SweetGiftMeasure {
    private class DigitSpan(val a: Int, val dw: Int)

    /**
     * Måler rammen i det tomme hjørne over kage 0 og til venstre for bolsje 0.
     * Returnerer middelfarven [r, g, b], eller null hvis hjørnet er mørkt, ujævnt eller ikke varmt creme/guld.
     */
    internal fun cornerFrame(s: SmallImage, g: SweetGiftGrid): IntArray? {
        val x = g.cookieX
        val y = g.candyY
        val d = CORNER_HALF * g.scale
        val outside = x - d < 0 || y - d < 0 || x + d > s.w || y + d > s.h
        if (outside) return null
        val r = s.mean(0, x - d, y - d, x + d, y + d)
        val gr = s.mean(1, x - d, y - d, x + d, y + d)
        val b = s.mean(2, x - d, y - d, x + d, y + d)
        val lum = (r * LUM_R + gr * LUM_G +
            b * LUM_B) / LUM_DIV
        val badColor = lum < FRAME_LUM_MIN || r < gr || gr < b || r - b < FRAME_RB_MIN
        return if (badColor) {
            null
        } else {
            // Hjørnet skal være glat (ingen tekst, kort eller mønster på tværs af kvadranterne).
            val q = IntArray(CORNER_QUADRANTS) { qi ->
                val lx = if (qi % 2 == 0) x - d else x
                val ly = if (qi / 2 == 0) y - d else y
                (s.mean(0, lx, ly, lx + d, ly + d) * LUM_R +
                    s.mean(1, lx, ly, lx + d, ly + d) * LUM_G +
                    s.mean(2, lx, ly, lx + d, ly + d) * LUM_B) / LUM_DIV
            }
            if (q.max() - q.min() > FRAME_SPREAD_MAX) null else intArrayOf(r, gr, b)
        }
    }

    /** Læser bjælken under 6×6-brættet: brun pille (CAN_SWAP), stort brunt felt (EDITING),
     * eller bar bund (LOCKED). */
    internal fun readBar(s: SmallImage, g: SweetGiftGrid): SweetGift.BarState? {
        val p = g.pitch
        val k = g.scale
        val bx0 = g.cx - BAR_HALF_WIDTH * p
        val bx1 = g.cx + BAR_HALF_WIDTH * p
        val y1 = g.cy + BAR_TOP_OFFSET * p
        val y2 = g.cy + BAR_BOTTOM_OFFSET * p
        // bjælken kan ikke ses: gæt ikke på, om der må byttes
        if (y2 + BAR_MARGIN * k > s.h) return null

        val r1 = s.mean(0, bx0, y1 - BAR_BAND_HALF * k, bx1, y1 + BAR_BAND_HALF * k)
        val g1 = s.mean(1, bx0, y1 - BAR_BAND_HALF * k, bx1, y1 + BAR_BAND_HALF * k)
        val b1 = s.mean(2, bx0, y1 - BAR_BAND_HALF * k, bx1, y1 + BAR_BAND_HALF * k)
        val lum1 = (r1 * LUM_R + g1 * LUM_G +
            b1 * LUM_B) / LUM_DIV

        val r2 = s.mean(0, bx0, y2 - BAR_MARGIN * k, bx1, y2 + BAR_MARGIN * k)
        val g2 = s.mean(1, bx0, y2 - BAR_MARGIN * k, bx1, y2 + BAR_MARGIN * k)
        val b2 = s.mean(2, bx0, y2 - BAR_MARGIN * k, bx1, y2 + BAR_MARGIN * k)
        val lum2 = (r2 * LUM_R + g2 * LUM_G +
            b2 * LUM_B) / LUM_DIV

        return when {
            (r1 - b1) > EDIT_RB_MIN &&
                lum2 < EDIT_LUM_MAX && (r2 - b2) > EDIT_RB_MIN_LOW ->
                SweetGift.BarState.EDITING
            lum2 - lum1 > SWAP_LUM_DIFF_MIN ->
                if (lum1 < SWAP_LUM_MAX) SweetGift.BarState.CAN_SWAP else null
            // Målt: låst -6, kan bytte 38-50. Alt derimellem (et skær, en overgang) er tvivl, ikke låst.
            lum2 - lum1 in LOCKED_DIFF -> SweetGift.BarState.LOCKED
            else -> null
        }
    }

    /**
     * Samlet gitter-pasning og antal klare mørke segmenter (60 indre grænsesegmenter) i ét gennemløb.
     */
    internal fun fitAndClear(s: SmallImage, g: SweetGiftGrid): Pair<Float, Int> {
        val p = g.pitch
        val k = g.scale
        // Hele rammen (inkl. top-bolsjer, venstre-kager og yderkanter) skal ligge inden for billedet.
        val outside = g.cx - FRAME_BACK_REACH * p < 0 ||
            g.cx + FRAME_RIGHT_REACH * p > s.w ||
            g.cy - FRAME_BACK_REACH * p < 0 ||
            g.cy + FRAME_BOTTOM_REACH * p > s.h
        if (outside) return 0f to 0

        val band = BAND_HALF * k   // halv bredde af de to mørke nabokanter + fuge
        val side = SIDE_CENTER * k   // centrum af feltets lyse indre kant på hver side
        val bw = SIDE_HALF * k     // halv bredde af lys-prøven
        val seg = SEG_HALF * k     // halv længde af hvert feltsegment (undgår hjørnekryds)
        var sum = 0
        var clear = 0

        // 5 indre lodrette linjer × 6 rækker
        for (c in -SEGMENT_RANGE..SEGMENT_RANGE) {
            val lx = g.cx + c * p
            for (r in 0 until SweetGift.N) {
                val cy = g.cy + (r - SweetGiftGrid.GRID_CENTER) * p
                val dark = lum(s, lx - band, cy - seg, lx + band, cy + seg)
                val left = lum(s, lx - side - bw, cy - seg, lx - side + bw, cy + seg)
                val right = lum(s, lx + side - bw, cy - seg, lx + side + bw, cy + seg)
                val contrast = max(0, min(left, right) - dark)
                sum += min(EDGE_CAP, contrast)
                if (contrast >= SEG_MIN && dark < LINE_LUM_MAX) clear++
            }
        }
        // 5 indre vandrette linjer × 6 kolonner
        for (r in -SEGMENT_RANGE..SEGMENT_RANGE) {
            val ly = g.cy + r * p
            for (c in 0 until SweetGift.N) {
                val cx = g.cx + (c - SweetGiftGrid.GRID_CENTER) * p
                val dark = lum(s, cx - seg, ly - band, cx + seg, ly + band)
                val top = lum(s, cx - seg, ly - side - bw, cx + seg, ly - side + bw)
                val bot = lum(s, cx - seg, ly + side - bw, cx + seg, ly + side + bw)
                val contrast = max(0, min(top, bot) - dark)
                sum += min(EDGE_CAP, contrast)
                if (contrast >= SEG_MIN && dark < LINE_LUM_MAX) clear++
            }
        }
        return (sum / GAP_SEGMENT_DIVISOR) to clear
    }

    /** Bjælkens egen lysstyrke, målt i venstre halvdel, hvor skæret fra et tryk på tallet ikke når hen. */
    internal fun barLum(px: Pixels, g: SweetGiftGrid): Int {
        val y0 = g.cy + BAR_Y_OFFSET * g.pitch - BAR_Y_HALF * g.scale
        val v = IntArray(BAR_COLS * BAR_ROWS) { i ->
            val x = (g.cx - (BAR_X_START -
                BAR_X_SPAN * (i % BAR_COLS) /
                BAR_COLS) * g.pitch)
                .toInt().coerceIn(0, px.width - 1)
            val y = (y0 + BAR_HEIGHT * g.scale *
                (i / BAR_COLS) / (BAR_ROWS - 1))
                .toInt().coerceIn(0, px.height - 1)
            val p = px[x, y]
            ((p shr SweetGiftScanner.RED_SHIFT and SweetGiftScanner.BYTE_MASK) * LUM_R +
                (p shr SweetGiftScanner.GREEN_SHIFT and SweetGiftScanner.BYTE_MASK) * LUM_G +
                (p and SweetGiftScanner.BYTE_MASK) * LUM_B) / LUM_DIV
        }
        v.sort()
        return v[v.size / 2]
    }

    /**
     * Tallet i "2/2" eller "1/2" i bjælken. Nævneren er altid 2, så tælleren sammenlignes med den:
     * ens = 2 tilbage, forskellig = 1. Null, når teksten ikke kan ses klart. Kræver ingen gemte ciffer-billeder.
     */
    internal fun readSwaps(px: Pixels, g: SweetGiftGrid): Int? {
        val c = swapLikeness(px, g) ?: return null
        return if (c >= SAME_DIGIT) {
            2
        } else if (c in MIN_OTHER_DIGIT..OTHER_DIGIT) {
            1
        } else {
            null
        }
    }

    /** Hvor ens tæller og nævner er (-1..1). */
    internal fun swapLikeness(px: Pixels, g: SweetGiftGrid): Float? {
        val k = g.scale
        val x0 = (g.cx + SWAP_X_START * g.pitch).toInt()
        val x1 = (g.cx + SWAP_X_END * g.pitch).toInt()
        val y0 = (g.cy + BAR_Y_OFFSET * g.pitch - BAR_Y_HALF * k).toInt()
        val y1 = (g.cy + BAR_Y_OFFSET * g.pitch + BAR_Y_HALF * k).toInt()
        val badBounds = x0 < 0 || y0 < 0 || x1 <= x0 || y1 <= y0 || x1 > px.width || y1 > px.height
        if (badBounds) return null
        val w = x1 - x0; val h = y1 - y0
        val lum = IntArray(w * h) { i ->
            val p = px[x0 + i % w, y0 + i / w]
            ((p shr SweetGiftScanner.RED_SHIFT and SweetGiftScanner.BYTE_MASK) * LUM_R +
                (p shr SweetGiftScanner.GREEN_SHIFT and SweetGiftScanner.BYTE_MASK) * LUM_G +
                (p and SweetGiftScanner.BYTE_MASK) * LUM_B) / LUM_DIV
        }
        val sorted = lum.sortedArray()
        val back = sorted[sorted.size / 2]
        val top = sorted[sorted.size * TOP_PERCENT / PERCENT]
        // trykket ned: et skær ligger over tallet
        val pressed = top - back < MIN_TEXT_CONTRAST || barLum(px, g) < BAR_LUM_MIN
        return if (pressed) {
            null
        } else {
            val lit = back + (top - back) / 2
            digitRight(lum, w, h, lit, k)?.let { bestCorrelation(lum, w, h, k, it) }
        }
    }

    private fun digitRight(lum: IntArray, w: Int, h: Int, lit: Int, k: Float): DigitSpan? {
        val right = (w - 1 downTo 0).firstOrNull { x ->
            (0 until h).count { lum[it * w + x] > lit } >= 2
        }
        if (right == null || right == w - 1) return null
        val dw = (DIGIT_WIDTH_REF * k).toInt()
        val a = right - dw + 1
        val badDigit = dw < MIN_DIGIT_WIDTH ||
            a - (MAX_COUNTER_OFFSET * k).toInt() < 0
        return if (badDigit) null else DigitSpan(a, dw)
    }

    private fun bestCorrelation(lum: IntArray, w: Int, h: Int, k: Float, span: DigitSpan): Float? {
        // Tælleren ligger ca. 14 referencepixels til venstre; prøv lidt til begge sider.
        var best = -1f
        var found = false
        val lo = (MIN_COUNTER_OFFSET * k).toInt()
        val hi = (MAX_COUNTER_OFFSET * k).toInt()
        for (d in lo..hi) {
            var sa = 0f; var sb = 0f; var aa = 0f; var bb = 0f; var ab = 0f
            for (y in 0 until h) for (x in 0 until span.dw) {
                val u = lum[y * w + span.a + x].toFloat(); val v = lum[y * w + span.a + x - d].toFloat()
                sa += u; sb += v; aa += u * u; bb += v * v; ab += u * v
            }
            val n = (h * span.dw).toFloat()
            val va = aa - sa * sa / n; val vb = bb - sb * sb / n
            if (va > 0 && vb > 0) {
                best = max(best, (ab - sa * sb / n) / sqrt(va * vb))
                found = true
            }
        }
        return if (found) best else null
    }

    internal fun lum(s: SmallImage, l: Float, t: Float, r: Float, b: Float): Int =
        (s.mean(0, l, t, r, b) * LUM_R + s.mean(1, l, t, r, b) * LUM_G +
            s.mean(2, l, t, r, b) * LUM_B) / LUM_DIV

    internal fun fit(s: SmallImage, g: SweetGiftGrid): Float = fitAndClear(s, g).first
}
