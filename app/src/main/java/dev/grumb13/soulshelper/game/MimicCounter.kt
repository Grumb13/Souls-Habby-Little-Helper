package dev.grumb13.soulshelper.game

import kotlin.math.abs

/**
 * Læser antallet af bomber på den runde, sorte bombe midt over pladen. Tallet er lyst (cremefarvet, og rødt når der er
 * få tilbage) på mørk bund, så den røde farvekanal er nok. Er det mindste i tvivl, svares der null.
 */
internal object MimicCounter {
    const val W = 8
    const val H = 12

    /** [s] og [g] har samme mål. */
    fun read(s: SmallImage, g: MimicGrid): Int? {
        val y = bomb(s, g); if (y < 0) return null
        var n = 0
        val all = glyphs(s, s.w / 2f, y)
        if (all.isEmpty() || all.size > 2) return null
        for (a in all) {
            var best = -1; var top = 1f; var second = 1f
            for (d in 0..9) { val v = off(a, d); if (v < top) { second = top; top = v; best = d } else if (v < second) second = v }
            if (top > MAX_OFF || second - top < MARGIN) return null
            n = n * 10 + best
        }
        return n.takeIf { it <= Mimic.BOMBS && (all.size == 1) == (it < 10) }
    }

    /** Hvor meget [a] afviger fra cifferet [d]: 0 er ens, 1 er modsat. */
    fun off(a: FloatArray, d: Int): Float { var v = 0f; for (i in a.indices) v += abs(a[i] - (SHAPES[d][i] - '0') / 9f); return v / a.size }

    private fun unit(s: SmallImage) = minOf(s.w.toFloat(), s.h * 9f / 16f) / 540f
    private fun light(s: SmallImage, x: Float, y: Float, e: Float) =
        (s.mean(0, x - e, y - e, x + e, y + e) * 30 + s.mean(1, x - e, y - e, x + e, y + e) * 59 + s.mean(2, x - e, y - e, x + e, y + e) * 11) / 100

    /** Midten af bomben: en mørk skive med noget lyst på hver side, midt på skærmen over pladen. -1: ikke fundet. */
    fun bomb(s: SmallImage, g: MimicGrid): Float {
        val k = unit(s); val cx = s.w / 2f
        val y0 = maxOf(40 * k, g.y(0) - 200 * k)
        val clear = IntArray(maxOf(0, ((g.y(0) - 50 * k - y0) / k).toInt())) { n ->
            val y = y0 + n * k; var dark = 0; var out = 255
            for (i in 0 until 16 step 2) dark = maxOf(dark, light(s, cx + RIM[i] * k, y + RIM[i + 1] * k, 2 * k))
            for (dy in intArrayOf(-8, 8)) for (dx in intArrayOf(-43, 43)) out = minOf(out, light(s, cx + dx * k, y + dy * k, 2 * k))
            if (dark < MAX_DARK) out - dark else 0
        }
        val best = clear.indices.maxByOrNull { clear[it] } ?: return -1f
        if (clear[best] < MIN_CONTRAST) return -1f
        // Den passer næsten lige godt et stykke op og ned: midten af det stykke er bombens midte.
        var a = best; var b = best
        while (a > 0 && clear[a - 1] >= MIN_CONTRAST) a--
        while (b < clear.size - 1 && clear[b + 1] >= MIN_CONTRAST) b++
        return y0 + (a + b) / 2f * k
    }

    /** Hvert ciffer omkring ([cx], [cy]) skaleret til [W] × [H], fra venstre. Tom: ingen klar tekst. */
    fun glyphs(s: SmallImage, cx: Float, cy: Float): List<FloatArray> {
        val k = unit(s)
        val x0 = (cx - 25 * k).toInt(); val y0 = (cy - 26 * k).toInt(); val w = (50 * k).toInt(); val h = (50 * k).toInt()
        if (x0 < 0 || y0 < 0 || x0 + w > s.w || y0 + h > s.h) return emptyList()
        val red = IntArray(w * h) { i -> val x = (x0 + i % w).toFloat(); val y = (y0 + i / w).toFloat(); s.mean(0, x, y, x + 1, y + 1) }
        val sorted = red.sortedArray(); val lo = sorted[sorted.size / 2]; val hi = sorted[sorted.size - 1 - sorted.size / 50]
        if (hi - lo < 70) return emptyList()
        val cut = (lo + hi) / 2
        val seen = BooleanArray(w * h); val out = ArrayList<Pair<Int, FloatArray>>(); val stack = IntArray(w * h)
        for (x in 0 until w) for (y in 0 until h) {
            if (seen[y * w + x] || red[y * w + x] <= cut) continue
            var l = x; var r = x; var t = y; var b = y; var n = 0
            stack[n++] = y * w + x; seen[y * w + x] = true
            while (n > 0) {
                val p = stack[--n]; val px = p % w; val py = p / w
                l = minOf(l, px); r = maxOf(r, px); t = minOf(t, py); b = maxOf(b, py)
                for (v in maxOf(0, py - 1)..minOf(h - 1, py + 1)) for (u in maxOf(0, px - 1)..minOf(w - 1, px + 1)) {
                    val q = v * w + u
                    if (!seen[q] && red[q] > cut) { seen[q] = true; stack[n++] = q }
                }
            }
            val high = b - t + 1
            // Bombens blanke genskin rører rammen, og støj er lavt. Et ciffer er 14-34 højt og ikke bredere end højt.
            if (high < 12 * k || l == 0 || r == w - 1 || t == 0 || b == h - 1) continue
            if (high !in (14 * k).toInt()..(34 * k).toInt() || r - l > high) return emptyList()
            val a = FloatArray(W * H); val mid = (l + r + 1) / 2f; val step = high / H.toFloat()
            for (i in 0 until H) for (j in 0 until W) {
                val fy = t + (i + 0.5f) * step - 0.5f; val fx = mid + (j - (W - 1) / 2f) * step - 0.5f
                val v = Math.floor(fy.toDouble()).toInt(); val u = Math.floor(fx.toDouble()).toInt()
                fun at(yy: Int, xx: Int) = if (yy in t..b && xx in l..r) ((red[yy * w + xx] - lo) / (hi - lo).toFloat()).coerceIn(0f, 1f) else 0f
                a[i * W + j] = (at(v, u) * (1 - fx + u) + at(v, u + 1) * (fx - u)) * (1 - fy + v) + (at(v + 1, u) * (1 - fx + u) + at(v + 1, u + 1) * (fx - u)) * (fy - v)
            }
            out += l to a
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    /** Punkter på bomben uden om tallet. */
    private val RIM = floatArrayOf(0f, -25f, 0f, 25f, -20f, -18f, 20f, -18f, -20f, 18f, 20f, 18f, -28f, 0f, 28f, 0f)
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
}
