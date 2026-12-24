package dev.grumb13.soulshelper.game

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Aflæser brættet, den aktuelle blok og Hold. Ren farvelogik, ingen ML. */
object Detector {
    /**
     * [hold] er null både ved tom Hold og ved en blok, der ikke kunne genkendes. [holdUnknown]
     * skelner: true = der ER blokfarve i Hold, men ingen form passede. En ukendt Hold må aldrig
     * behandles som tom (så ville løseren sige "læg i Hold", og et tryk bytter i stedet).
     */
    data class Result(val mask: Int, val current: Shape?, val hold: Shape?, val holdUnknown: Boolean = false) {
        /** Kort tekst til log og til at se, om to scanninger er ens. */
        val key: String get() = buildString {
            for (r in 0 until Board.N) {
                for (c in 0 until Board.N) append(if (mask and Board.bit(r, c) != 0) '#' else '.')
                append('/')
            }
            append(" current=").append(current?.name).append(" hold=").append(if (holdUnknown) "?" else hold?.name)
        }
    }

    /** Andel blokfarvede pixels i Hold-boksen, over hvilken Hold regnes som fyldt (tom Hold: 0). */
    private const val HOLD_FILLED = 0.03f

    // Uvendt kløverfelt: middelfarve (118, 89, 64), lille spredning (målt).
    private const val UR = 118.0
    private const val UG = 89.0
    private const val UB = 64.0

    // Aktuel blok og Hold i referencebilledets koordinater (540 px bredt).
    private const val CUR_L = 205f; private const val CUR_T = 880f; private const val CUR_R = 335f; private const val CUR_B = 980f
    private const val HOLD_L = 97f; private const val HOLD_T = 888f; private const val HOLD_R = 178f; private const val HOLD_B = 968f

    fun read(px: Pixels, g: BoardGrid): Result {
        var mask = 0
        val half = (g.tileSize * 0.3f).toInt()
        for (r in 0 until Board.N) for (c in 0 until Board.N) {
            val x = g.cx(c).toInt()
            val y = g.cy(r).toInt()
            if (!isUnflipped(px, x - half, y - half, x + half, y + half)) mask = mask or Board.bit(r, c)
        }
        val cur = readShape(px, g.refX(CUR_L), g.refY(CUR_T), g.refX(CUR_R), g.refY(CUR_B))
        val hl = g.refX(HOLD_L); val ht = g.refY(HOLD_T); val hr = g.refX(HOLD_R); val hb = g.refY(HOLD_B)
        val hold = readShape(px, hl, ht, hr, hb, inset = 0.12f)
        val unknown = hold == null && tealFraction(px, hl, ht, hr, hb, 0.12f) >= HOLD_FILLED
        return Result(mask, cur, hold, unknown)
    }

    /** Andel blokfarvede pixels i boksen (med [inset] ind fra kanten). */
    fun tealFraction(px: Pixels, l: Float, t: Float, r: Float, b: Float, inset: Float): Float {
        val ix = (r - l) * inset; val iy = (b - t) * inset
        val x0 = (l + ix).toInt().coerceAtLeast(0); val y0 = (t + iy).toInt().coerceAtLeast(0)
        val x1 = (r - ix).toInt().coerceAtMost(px.width); val y1 = (b - iy).toInt().coerceAtMost(px.height)
        if (x1 <= x0 || y1 <= y0) return 0f
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) if (isTeal(px[x, y])) n++
        return n.toFloat() / ((x1 - x0) * (y1 - y0))
    }

    private fun isUnflipped(px: Pixels, x0: Int, y0: Int, x1: Int, y1: Int): Boolean {
        var n = 0
        var sr = 0.0; var sg = 0.0; var sb = 0.0
        for (y in y0.coerceAtLeast(0) until y1.coerceAtMost(px.height))
            for (x in x0.coerceAtLeast(0) until x1.coerceAtMost(px.width)) {
                val p = px[x, y]
                sr += (p shr 16) and 0xff; sg += (p shr 8) and 0xff; sb += p and 0xff; n++
            }
        if (n == 0) return false
        val mr = sr / n; val mg = sg / n; val mb = sb / n
        var v = 0.0
        for (y in y0.coerceAtLeast(0) until y1.coerceAtMost(px.height))
            for (x in x0.coerceAtLeast(0) until x1.coerceAtMost(px.width)) {
                val p = px[x, y]
                val a = ((p shr 16) and 0xff) - mr; val b = ((p shr 8) and 0xff) - mg; val c = (p and 0xff) - mb
                v += a * a + b * b + c * c
            }
        val dist = sqrt((mr - UR) * (mr - UR) + (mg - UG) * (mg - UG) + (mb - UB) * (mb - UB))
        return dist < 25 && sqrt(v / n) < 25
    }

    /**
     * Blokfarve. Den aktuelle blok er lys turkis (~63,224,197); blokken i Hold er tegnet mørkere og
     * mindre (~86,148,143). Derfor en relativ test (grøn og blå klart over rød) i stedet for en fast
     * lysstyrke: den gamle "g > 150" missede Hold-blokken, så Hold altid så tom ud.
     * Spillets turkis har grøn ≥ blå; appens egen cyan (Ui.CYAN 51,211,238) har blå klart over grøn
     * og tælles derfor ikke, hvis vores overlay skulle komme med på et skærmbillede.
     */
    private fun isTeal(p: Int): Boolean {
        val r = (p shr 16) and 0xff
        val g = (p shr 8) and 0xff
        val b = p and 0xff
        return g - r > 35 && b - r > 30 && g > 90 && b - g < 12
    }

    /** Meget lyse eller mørke pixels (glimt på blokken, vores egen prik) siger intet om cellen. */
    private fun isUnknown(p: Int): Boolean {
        val s = ((p shr 16) and 0xff) + ((p shr 8) and 0xff) + (p and 0xff)
        return s > 600 || s < 150
    }

    /**
     * Find blokken i boksen og match den mod de 5 former. Skala-uafhængig: for hver form lægges
     * dens gitter (fx 3×2 for T) over blokkens omrids, og hver celle tjekkes for blokfarve.
     * Cellestørrelsen kommer fra omridset, så den virker både på den store aktuelle blok og den
     * lille i Hold.
     */
    fun readShape(px: Pixels, l: Float, t: Float, r: Float, b: Float, inset: Float = 0f): Shape? {
        // [inset]: andel ind fra kanten, så en ramme (Hold-boksens, eller vores egen ring på et
        // system-skærmbillede) ikke tæller med i blokkens omrids.
        val ix = (r - l) * inset; val iy = (b - t) * inset
        val x0 = (l + ix).toInt().coerceAtLeast(0); val y0 = (t + iy).toInt().coerceAtLeast(0)
        val x1 = (r - ix).toInt().coerceAtMost(px.width); val y1 = (b - iy).toInt().coerceAtMost(px.height)
        if (x1 - x0 < 6 || y1 - y0 < 6) return null
        val colHits = IntArray(x1 - x0); val rowHits = IntArray(y1 - y0); var n = 0
        for (y in y0 until y1) for (x in x0 until x1) if (isTeal(px[x, y])) { colHits[x - x0]++; rowHits[y - y0]++; n++ }
        // Støj (kantpixels, et hjørne af en ramme): en kolonne/række tæller først med, når den har
        // en fjerdedel så mange blokpixels som den fyldigste.
        val minCol = maxOf(2, colHits.max() / 4); val minRow = maxOf(2, rowHits.max() / 4)
        val cx0 = colHits.indexOfFirst { it >= minCol }; val cx1 = colHits.indexOfLast { it >= minCol }
        val ry0 = rowHits.indexOfFirst { it >= minRow }; val ry1 = rowHits.indexOfLast { it >= minRow }
        if (cx0 < 0 || ry0 < 0) return null
        val bw = (cx1 - cx0 + 1).toFloat(); val bh = (ry1 - ry0 + 1).toFloat()
        val boxSide = minOf(x1 - x0, y1 - y0).toFloat()
        if (bw < boxSide * 0.15f || bh < boxSide * 0.08f || n < bw * bh * 0.3f) return null

        var best: Shape? = null; var bestScore = 0f
        for (shape in Shape.entries) {
            val cols = shape.pattern.maxOf { it.second } + 1
            val rows = shape.pattern.maxOf { it.first } + 1
            val cw = bw / cols; val ch = bh / rows
            if (maxOf(cw, ch) / minOf(cw, ch) > 1.4f) continue      // cellerne skal være kvadratiske
            var score = 0f
            for (rr in 0 until rows) for (cc in 0 until cols) {
                var teal = 0; var known = 0; var all = 0
                val sx = x0 + cx0 + cc * cw; val sy = y0 + ry0 + rr * ch
                for (y in (sy + ch * 0.2f).toInt() until (sy + ch * 0.8f).toInt())
                    for (x in (sx + cw * 0.2f).toInt() until (sx + cw * 0.8f).toInt()) {
                        val p = px[x, y]
                        all++
                        if (isUnknown(p)) continue
                        known++; if (isTeal(p)) teal++
                    }
                // Mest dækket (glimt, eller vores prik på et system-skærmbillede): cellen er neutral.
                val frac = if (known * 10 < all * 4) 0.5f else teal.toFloat() / known
                score += if ((rr to cc) in shape.pattern) frac else 1f - frac
            }
            score /= rows * cols
            if (score > bestScore) { bestScore = score; best = shape }
        }
        return if (bestScore >= 0.7f) best else null
    }
}
