package dev.grumb13.soulshelper.game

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
private const val CUR_L = 205f; private const val CUR_T =
    880f; private const val CUR_R = 335f; private const val CUR_B = 980f
private const val HOLD_L =
    97f; private const val HOLD_T = 888f; private const val HOLD_R = 178f; private const val HOLD_B = 968f

private const val TILE_SAMPLE_HALF_FRAC = 0.3f
private const val HOLD_INSET = 0.12f
private const val TILE_COORDS = 4
private const val OUT_CURRENT_SHAPE = 25
private const val OUT_HOLD_SHAPE = 26
private const val OUT_HOLD_UNKNOWN = 27
private const val OUT_FIELDS = 28

private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val BYTE_MASK = 0xff
private const val BROWN_RG_MIN = 0.17f
private const val BROWN_RG_MAX = 0.36f
private const val BROWN_GB_MIN = 0.12f
private const val BROWN_GB_MAX = 0.32f
private const val BROWN_RB_MIN = 0.35f
private const val BROWN_RB_MAX = 0.62f
private const val GREEN_MIN_SHARE = 0.30f
private const val GREEN_BLUE_SLACK = 0.05f
private const val HIGHLIGHT_BR_MIN = 0.10f
private const val HIGHLIGHT_BG_MIN = 0.08f
private const val HIGHLIGHT_BG_MAX = 0.27f
private const val HIGHLIGHT_RG_MAX = 0.10f
private const val HIGHLIGHT_SPAN_MAX = 0.30f
private const val WHITE_MIN = 200
private const val TEAL_RED_MIN_GAP = 35
private const val TEAL_BLUE_MIN_GAP = 30
private const val TEAL_MIN_GREEN = 90
private const val TEAL_MAX_BLUE_OVER_GREEN = 12
private const val UNKNOWN_SUM_HIGH = 600
private const val UNKNOWN_SUM_LOW = 150
private const val MIN_SHAPE_BOX = 6
private const val EDGE_HIT_DIVISOR = 4
private const val MIN_SHAPE_WIDTH_FRAC = 0.15f
private const val MIN_SHAPE_HEIGHT_FRAC = 0.08f
private const val MIN_SHAPE_FILL = 0.3f
private const val MAX_CELL_ASPECT = 1.4f
private const val CELL_SAMPLE_START = 0.2f
private const val CELL_SAMPLE_END = 0.8f
private const val RATIO_SCALE = 10
private const val MIN_KNOWN_RATIO = 4
private const val NEUTRAL_FRACTION = 0.5f
private const val MIN_SHAPE_SCORE = 0.7f
private const val MIN_SCORE_LEAD = 0.05f
private const val BROWN_HIT = 1
private const val GREEN_HIT = 2
private const val HIGHLIGHT_HIT = 4
private const val WHITE_HIT = 8
private const val BROWN_HIT_POS = 0
private const val GREEN_HIT_POS = 1
private const val HIGHLIGHT_HIT_POS = 2
private const val WHITE_HIT_POS = 3
private const val MASK_PACK_SHIFT = 32

/** Aflæser brættet, den aktuelle blok og Hold. Ren farvelogik, ingen ML. */
object Detector {
    /**
     * [hold] er null både ved tom Hold og ved en blok, der ikke kunne genkendes. [holdUnknown]
     * skelner: true = der ER blokfarve i Hold, men ingen form passede. En ukendt Hold må aldrig
     * behandles som tom (så ville løseren sige "læg i Hold", og et tryk bytter i stedet).
     */
    data class Result(
        val mask: Int,
        val current: Shape?,
        val hold: Shape?,
        val holdUnknown: Boolean = false,
        val preview: Int = 0
    ) {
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

    fun read(px: Pixels, g: BoardGrid): Result {
        val half = (g.tileSize * TILE_SAMPLE_HALF_FRAC).toInt()
        val hl = g.refX(HOLD_L); val ht = g.refY(HOLD_T); val hr = g.refX(HOLD_R); val hb = g.refY(HOLD_B)
        val fast = if (Native.on) fast(px, g, half) else null
        val packed = readTiles(px, g, half, fast)
        var mask = (packed shr MASK_PACK_SHIFT).toInt()
        var preview = packed.toInt()
        val cur = if (fast != null) Shape.entries.getOrNull(fast[OUT_CURRENT_SHAPE])
            else readShape(px, g.refX(CUR_L), g.refY(CUR_T), g.refX(CUR_R), g.refY(CUR_B))
        // Når en aktuel blok ses i bakken, er ingen forhåndsvisning åben: et meget grønt vendt ikon er stadig vendt
        // (mask).
        if (cur != null && preview != 0) { mask = mask or preview; preview = 0 }
        val hold = if (fast != null) Shape.entries.getOrNull(fast[OUT_HOLD_SHAPE])
            else readShape(px, hl, ht, hr, hb, inset = HOLD_INSET)
        val unknown =
            if (fast != null) fast[OUT_HOLD_UNKNOWN] != 0 else
                hold == null && tealFraction(px, hl, ht, hr, hb, HOLD_INSET) >= HOLD_FILLED
        return Result(mask, cur, hold, unknown, preview)
    }

    /** Alle pixelløkkerne i ét kald: 25 felter, aktuel form, form i Hold og ukendt Hold (lucky.rs). Null: afvist. */
    private fun fast(px: Pixels, g: BoardGrid, half: Int): IntArray? {
        val tiles = IntArray(TILE_COORDS * Board.CELLS) { i ->
            val t = i / TILE_COORDS
            val at = if (i % 2 == 0) g.cx(t % Board.N) else g.cy(t / Board.N)
            at.toInt() + if (i % TILE_COORDS < 2) -half else half
        }
        val trays = floatArrayOf(
            g.refX(CUR_L),
            g.refY(CUR_T),
            g.refX(CUR_R),
            g.refY(CUR_B),
            0f,
            g.refX(HOLD_L),
            g.refY(HOLD_T),
            g.refX(HOLD_R),
            g.refY(HOLD_B),
            HOLD_INSET
        )
        val out = IntArray(OUT_FIELDS)
        return out.takeIf { Native.luckyRead(px.argb, px.width, px.height, tiles, trays, out) }
    }

    /** Andel blokfarvede pixels i boksen (med [inset] ind fra kanten). */
    // Offentlig signatur bruges af tests; parameterlisten kan ikke slås sammen.
    @Suppress("LongParameterList")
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
     * Find blokken i boksen og match den mod de 5 former. Skala-uafhængig: for hver form lægges
     * dens gitter (fx 3×2 for T) over blokkens omrids, og hver celle tjekkes for blokfarve.
     * Cellestørrelsen kommer fra omridset, så den virker både på den store aktuelle blok og den
     * lille i Hold.
     */
    // Offentlig signatur bruges af tests; parameterlisten kan ikke slås sammen.
    @Suppress("LongParameterList")
    fun readShape(px: Pixels, l: Float, t: Float, r: Float, b: Float, inset: Float = 0f): Shape? {
        // [inset]: andel ind fra kanten, så en ramme (Hold-boksens, eller vores egen ring på et
        // system-skærmbillede) ikke tæller med i blokkens omrids.
        val ix = (r - l) * inset; val iy = (b - t) * inset
        val x0 = (l + ix).toInt().coerceAtLeast(0); val y0 = (t + iy).toInt().coerceAtLeast(0)
        val x1 = (r - ix).toInt().coerceAtMost(px.width); val y1 = (b - iy).toInt().coerceAtMost(px.height)
        if (x1 - x0 < MIN_SHAPE_BOX || y1 - y0 < MIN_SHAPE_BOX) return null
        val search = ShapeSearch(px, x0, y0, x1, y1)
        val colHits = IntArray(x1 - x0); val rowHits = IntArray(y1 - y0)
        val n = search.hits(colHits, rowHits)
        // Støj (kantpixels, et hjørne af en ramme): en kolonne/række tæller først med, når den har
        // en fjerdedel så mange blokpixels som den fyldigste.
        val minCol = maxOf(2, colHits.max() / EDGE_HIT_DIVISOR)
        val minRow = maxOf(2, rowHits.max() / EDGE_HIT_DIVISOR)
        val cx0 = colHits.indexOfFirst { it >= minCol }; val cx1 = colHits.indexOfLast { it >= minCol }
        val ry0 = rowHits.indexOfFirst { it >= minRow }; val ry1 = rowHits.indexOfLast { it >= minRow }
        val bw = (cx1 - cx0 + 1).toFloat(); val bh = (ry1 - ry0 + 1).toFloat()
        val boxSide = minOf(x1 - x0, y1 - y0).toFloat()
        val found = cx0 >= 0 && ry0 >= 0
        val sized = bw >= boxSide * MIN_SHAPE_WIDTH_FRAC && bh >= boxSide * MIN_SHAPE_HEIGHT_FRAC &&
            n >= bw * bh * MIN_SHAPE_FILL
        return if (found && sized) search.pick(cx0, ry0, bw, bh) else null
    }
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
        val bits = pixelClass(px[x, y])
        n++
        brown += (bits shr BROWN_HIT_POS) and 1
        green += (bits shr GREEN_HIT_POS) and 1
        hl += (bits shr HIGHLIGHT_HIT_POS) and 1
        white += (bits shr WHITE_HIT_POS) and 1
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

/** Hvilke af de fire farvegrupper pixelen hører til (ét bit for hver). */
private fun pixelClass(p: Int): Int {
    val r = (p shr RED_SHIFT) and BYTE_MASK
    val g = (p shr GREEN_SHIFT) and BYTE_MASK
    val b = p and BYTE_MASK
    var bits = 0
    if (isBrownPixel(r, g, b)) bits = bits or BROWN_HIT
    if (isGreenPixel(r, g, b)) bits = bits or GREEN_HIT
    if (isHighlightPixel(r, g, b)) bits = bits or HIGHLIGHT_HIT
    if (minOf(r, g, b) > WHITE_MIN) bits = bits or WHITE_HIT
    return bits
}

private fun isBrownPixel(r: Int, g: Int, b: Int): Boolean {
    if (!(r >= g && g >= b && r > 0)) return false
    val rg = (r - g).toFloat() / r
    val gb = (g - b).toFloat() / r
    val rb = (r - b).toFloat() / r
    return rg in BROWN_RG_MIN..BROWN_RG_MAX && gb in BROWN_GB_MIN..BROWN_GB_MAX &&
        rb in BROWN_RB_MIN..BROWN_RB_MAX
}

private fun isGreenPixel(r: Int, g: Int, b: Int): Boolean =
    g > r && (g - r).toFloat() / g >= GREEN_MIN_SHARE && g >= b - GREEN_BLUE_SLACK * g

private fun isHighlightPixel(r: Int, g: Int, b: Int): Boolean {
    if (b <= 0) return false
    val br = (b - r).toFloat() / b; val bg = (b - g).toFloat() / b
    val rg = (if (r >= g) r - g else g - r).toFloat() / b
    val span = (b - minOf(r, g, b)).toFloat() / b
    return if (br >= HIGHLIGHT_BR_MIN && bg in HIGHLIGHT_BG_MIN..HIGHLIGHT_BG_MAX &&
        rg <= HIGHLIGHT_RG_MAX) span <= HIGHLIGHT_SPAN_MAX else false
}

/**
 * Blokfarve. Den aktuelle blok er lys turkis (~63,224,197); blokken i Hold er tegnet mørkere og
 * mindre (~86,148,143). Derfor en relativ test (grøn og blå klart over rød) i stedet for en fast
 * lysstyrke: den gamle "g > 150" missede Hold-blokken, så Hold altid så tom ud.
 * Spillets turkis har grøn ≥ blå; appens egen cyan (Ui.CYAN 51,211,238) har blå klart over grøn
 * og tælles derfor ikke, hvis vores overlay skulle komme med på et skærmbillede.
 */
private fun isTeal(p: Int): Boolean {
    val r = (p shr RED_SHIFT) and BYTE_MASK
    val g = (p shr GREEN_SHIFT) and BYTE_MASK
    val b = p and BYTE_MASK
    return g - r > TEAL_RED_MIN_GAP && b - r > TEAL_BLUE_MIN_GAP &&
        g > TEAL_MIN_GREEN && b - g < TEAL_MAX_BLUE_OVER_GREEN
}

/** Meget lyse eller mørke pixels (glimt på blokken, vores egen prik) siger intet om cellen. */
private fun isUnknown(p: Int): Boolean {
    val s = ((p shr RED_SHIFT) and BYTE_MASK) + ((p shr GREEN_SHIFT) and BYTE_MASK) + (p and BYTE_MASK)
    return s > UNKNOWN_SUM_HIGH || s < UNKNOWN_SUM_LOW
}

/** Vendte felter i de øverste 32 bit og forhåndsvisningen i de nederste. */
private fun readTiles(px: Pixels, g: BoardGrid, half: Int, fast: IntArray?): Long {
    var mask = 0; var preview = 0
    for (t in 0 until Board.CELLS) {
        val x = g.cx(t % Board.N).toInt()
        val y = g.cy(t / Board.N).toInt()
        when (if (fast != null) fast[t] else classify(px, x - half, y - half, x + half, y + half)) {
            2 -> preview = preview or Board.bit(t / Board.N, t % Board.N)
            1 -> mask = mask or Board.bit(t / Board.N, t % Board.N)
            else -> {}
        }
    }
    return (mask.toLong() shl MASK_PACK_SHIFT) or preview.toLong()
}

/** Søger en blok i boksen [x0], [y0] til [x1], [y1]. */
private class ShapeSearch(val px: Pixels, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    fun hits(colHits: IntArray, rowHits: IntArray): Int {
        val width = x1 - x0; val height = y1 - y0
        var n = 0
        for (t in 0 until width * height) {
            val x = x0 + t % width
            val y = y0 + t / width
            if (isTeal(px[x, y])) {
                colHits[x - x0]++
                rowHits[y - y0]++
                n++
            }
        }
        return n
    }

    /** Hvor godt [shape] passer på omridset (0-1), eller -1 når cellerne ikke bliver kvadratiske. */
    fun score(cx0: Int, ry0: Int, bw: Float, bh: Float, shape: Shape): Float {
        val cols = shape.pattern.maxOf { it.second } + 1
        val rows = shape.pattern.maxOf { it.first } + 1
        val cw = bw / cols; val ch = bh / rows
        if (maxOf(cw, ch) / minOf(cw, ch) > MAX_CELL_ASPECT) return -1f      // cellerne skal være kvadratiske
        var score = 0f
        for (rr in 0 until rows) for (cc in 0 until cols) {
            val sx = x0 + cx0 + cc * cw; val sy = y0 + ry0 + rr * ch
            val frac = cellFraction(sx, sy, cw, ch)
            score += if ((rr to cc) in shape.pattern) frac else 1f - frac
        }
        return score / (rows * cols)
    }

    private fun cellFraction(sx: Float, sy: Float, cw: Float, ch: Float): Float {
        val xStart = (sx + cw * CELL_SAMPLE_START).toInt()
        val xEnd = (sx + cw * CELL_SAMPLE_END).toInt()
        val yStart = (sy + ch * CELL_SAMPLE_START).toInt()
        val yEnd = (sy + ch * CELL_SAMPLE_END).toInt()
        val width = xEnd - xStart
        var teal = 0; var known = 0; var all = 0
        for (t in 0 until width * (yEnd - yStart)) {
            val x = xStart + t % width
            val y = yStart + t / width
            val p = px[x, y]
            all++
            if (!isUnknown(p)) {
                known++
                if (isTeal(p)) teal++
            }
        }
        // Mest dækket (glimt, eller vores prik på et system-skærmbillede): cellen er neutral.
        return if (known == 0 || known * RATIO_SCALE < all * MIN_KNOWN_RATIO) NEUTRAL_FRACTION
            else teal.toFloat() / known
    }

    fun pick(cx0: Int, ry0: Int, bw: Float, bh: Float): Shape? {
        var best: Shape? = null; var bestScore = 0f; var secondScore = 0f
        for (shape in Shape.entries) {
            val score = score(cx0, ry0, bw, bh, shape)
            if (score < 0f) continue
            if (score > bestScore) { secondScore = bestScore; bestScore = score; best = shape }
            else if (score > secondScore) secondScore = score
        }
        return if (bestScore >= MIN_SHAPE_SCORE && bestScore - secondScore >= MIN_SCORE_LEAD) best else null
    }
}
