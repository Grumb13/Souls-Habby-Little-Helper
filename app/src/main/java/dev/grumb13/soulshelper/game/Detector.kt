package dev.grumb13.soulshelper.game

import kotlin.math.roundToInt

/** Aflæser brættet, den aktuelle blok og Hold. Ren farvelogik, ingen ML. */
object Detector {
    /**
     * [hold] er null både ved tom Hold og ved en blok, der ikke kunne genkendes. [holdUnknown]
     * skelner: true = der ER blokfarve i Hold, men ingen form passede. En ukendt Hold må aldrig
     * behandles som tom (så ville løseren sige "læg i Hold", og et tryk bytter i stedet).
     */
    data class Result(val mask: Int, val current: Shape?, val hold: Shape?, val holdUnknown: Boolean = false, val preview: Int = 0) {
        /**
         * Spillets forhåndsvisning er fremme (et felt er valgt, Cancel/Choose vises): felterne er
         * malet grønne og blok-boksene er skjult. Brættet må ikke aflæses i den tilstand.
         */
        val isPreview: Boolean get() = preview != 0 && current == null
        /** Kort tekst til log og til at se, om to scanninger er ens. */
        val key: String get() = buildString {
            for (r in 0 until Board.N) {
                for (c in 0 until Board.N) append(if (mask and Board.bit(r, c) != 0) '#' else '.')
                append('/')
            }
            append(" current=").append(current?.name).append(" hold=").append(if (holdUnknown) "?" else hold?.name)
            if (preview != 0) append(" preview=").append(Integer.bitCount(preview))
        }
    }

    /** Andel blokfarvede pixels i Hold-boksen, over hvilken Hold regnes som fyldt (tom Hold: 0). */
    private const val HOLD_FILLED = 0.03f

    // Klassificering pr. felt ud fra andele af pixels i midterboksen (0,3 × feltstørrelse):
    //  - forhåndsvisning: grønt dominerer (spillets grønne felt ca. (66,170,146), neon/stjerne i cellen
    //    ændrer ikke andelen); vendte ikoner med grønne motiver når højst ca. 0,48.
    //  - uvendt felt: brunt kløverfelt (ca. (122,91,65)) dækker hele boksen, også når gnister/linje-
    //    glimmer lysner det; farveforholdene er skala-invariante, så lysstyrke/fade ikke flytter dem.
    //  - appens egen markering (blågrå (112,114,137) + evt. hvid tryk-ring): neutral, ikke vendt.
    //  - alt andet: vendt felt (ikon med høj farvespredning; også vasket/bleget af glimmer).
    private const val GREEN_FRAC = 0.50f
    private const val BROWN_FRAC = 0.45f
    private const val HIGHLIGHT_FRAC = 0.50f
    private const val HIGHLIGHT_ANY = 0.15f
    private const val WHITE_ANY = 0.20f

    // Aktuel blok og Hold i referencebilledets koordinater (540 px bredt).
    private const val CUR_L = 205f; private const val CUR_T = 880f; private const val CUR_R = 335f; private const val CUR_B = 980f
    private const val HOLD_L = 97f; private const val HOLD_T = 888f; private const val HOLD_R = 178f; private const val HOLD_B = 968f

    fun read(px: Pixels, g: BoardGrid): Result {
        var mask = 0; var preview = 0
        val half = (g.tileSize * 0.3f).toInt()
        val hl = g.refX(HOLD_L); val ht = g.refY(HOLD_T); val hr = g.refX(HOLD_R); val hb = g.refY(HOLD_B)
        val fast = if (Native.on) fast(px, g, half) else null
        for (r in 0 until Board.N) for (c in 0 until Board.N) {
            val x = g.cx(c).toInt()
            val y = g.cy(r).toInt()
            when (if (fast != null) fast[r * Board.N + c] else classify(px, x - half, y - half, x + half, y + half)) {
                2 -> preview = preview or Board.bit(r, c)
                1 -> mask = mask or Board.bit(r, c)
                else -> {}
            }
        }
        val cur = if (fast != null) Shape.entries.getOrNull(fast[25]) else readShape(px, g.refX(CUR_L), g.refY(CUR_T), g.refX(CUR_R), g.refY(CUR_B))
        // Når en aktuel blok ses i bakken, er ingen forhåndsvisning åben: et meget grønt vendt ikon er stadig vendt (mask).
        if (cur != null && preview != 0) { mask = mask or preview; preview = 0 }
        val hold = if (fast != null) Shape.entries.getOrNull(fast[26]) else readShape(px, hl, ht, hr, hb, inset = 0.12f)
        val unknown = if (fast != null) fast[27] != 0 else hold == null && tealFraction(px, hl, ht, hr, hb, 0.12f) >= HOLD_FILLED
        return Result(mask, cur, hold, unknown, preview)
    }

    /** Alle pixelløkkerne i ét kald: 25 felter, aktuel form, form i Hold og ukendt Hold (lucky.rs). Null: afvist. */
    private fun fast(px: Pixels, g: BoardGrid, half: Int): IntArray? {
        val tiles = IntArray(4 * Board.CELLS) { i ->
            val t = i / 4
            val at = if (i % 2 == 0) g.cx(t % Board.N) else g.cy(t / Board.N)
            at.toInt() + if (i % 4 < 2) -half else half
        }
        val trays = floatArrayOf(g.refX(CUR_L), g.refY(CUR_T), g.refX(CUR_R), g.refY(CUR_B), 0f, g.refX(HOLD_L), g.refY(HOLD_T), g.refX(HOLD_R), g.refY(HOLD_B), 0.12f)
        val out = IntArray(28)
        return out.takeIf { Native.luckyRead(px.argb, px.width, px.height, tiles, trays, out) }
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

    /**
     * Klassificerer midterboksen: 2 = forhåndsvisning, 1 = vendt felt, 0 = uvendt/neutralt.
     * Alle tests er farveforhold (divideret med kanalværdi), så de tåler lysstyrkeændringer og fade.
     */
    private fun classify(px: Pixels, x0: Int, y0: Int, x1: Int, y1: Int): Int {
        val ax0 = x0.coerceAtLeast(0); val ay0 = y0.coerceAtLeast(0)
        val ax1 = x1.coerceAtMost(px.width); val ay1 = y1.coerceAtMost(px.height)
        var n = 0; var brown = 0; var green = 0; var hl = 0; var white = 0
        for (y in ay0 until ay1) for (x in ax0 until ax1) {
            val p = px[x, y]
            val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
            n++
            if (r >= g && g >= b && r > 0) {
                val rg = (r - g).toFloat() / r
                val gb = (g - b).toFloat() / r
                val rb = (r - b).toFloat() / r
                if (rg in 0.17f..0.36f && gb in 0.12f..0.32f && rb in 0.35f..0.62f) brown++
            }
            if (g > r && (g - r).toFloat() / g >= 0.30f && g >= b - 0.05f * g) green++
            if (b > 0) {
                val br = (b - r).toFloat() / b; val bg = (b - g).toFloat() / b
                val rg = (if (r >= g) r - g else g - r).toFloat() / b
                val span = (b - minOf(r, g, b)).toFloat() / b
                if (br >= 0.10f && bg in 0.08f..0.27f && rg <= 0.10f && span <= 0.30f) hl++
            }
            if (minOf(r, g, b) > 200) white++
        }
        if (n == 0) return 0
        val bf = brown.toFloat() / n; val gf = green.toFloat() / n
        val hf = hl.toFloat() / n; val wf = white.toFloat() / n
        return when {
            gf >= GREEN_FRAC -> 2
            bf >= BROWN_FRAC -> 0
            hf >= HIGHLIGHT_FRAC || (hf >= HIGHLIGHT_ANY && wf >= WHITE_ANY) -> 0
            else -> 1
        }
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

        var best: Shape? = null; var bestScore = 0f; var secondScore = 0f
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
                val frac = if (known == 0 || known * 10 < all * 4) 0.5f else teal.toFloat() / known
                score += if ((rr to cc) in shape.pattern) frac else 1f - frac
            }
            score /= rows * cols
            if (score > bestScore) { secondScore = bestScore; bestScore = score; best = shape }
            else if (score > secondScore) secondScore = score
        }
        return if (bestScore >= 0.7f && bestScore - secondScore >= 0.05f) best else null
    }
}
