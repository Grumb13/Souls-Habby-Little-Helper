package dev.grumb13.soulshelper.game

import kotlin.math.abs

/** Kortenes faste pladser i Find a Hero, fundet i ét billede. Pladserne tælles række for række. */
data class HeroTable(val xs: List<Float>, val ys: List<Float>, val cardW: Float, val cardH: Float) {
    val size get() = xs.size
}

/**
 * Læser Find a Hero (3, 4 eller 6 kort på et ensfarvet bord). Ren Kotlin.
 * Bordets farve er næsten ens overalt, så kortene er de store, lige store ting, der ikke er bord.
 */
object HeroScanner {
    class Found(val table: HeroTable, /** Pladsen med den gule kant, eller -1. */ val hero: Int)

    /** Genbrugte buffere til [find], så løbende søgning under SEEK ikke allokerer 600 KB hvert 100 ms. */
    class Scratch {
        internal var seen = BooleanArray(0)
        internal var stack = IntArray(0)
    }

    fun find(px: Pixels, scratch: Scratch? = null): Found? {
        val w = px.width; val h = px.height
        val y0 = (h * SCAN_TOP_FRAC).toInt(); val y1 = (h * SCAN_BOTTOM_FRAC).toInt()
        val x0 = (w * SCAN_LEFT_FRAC).toInt(); val x1 = (w * SCAN_RIGHT_FRAC).toInt()
        val effW = minOf(w.toFloat(), h * SCREEN_ASPECT_W / SCREEN_ASPECT_H)
        val minW = (effW * CARD_MIN_W_FRAC).toInt(); val maxW = (effW * CARD_MAX_W_FRAC).toInt()
        val bounds = ScanBounds(x0, y0, x1, y1)
        val boxes = readBoxes(px, bounds, minW, maxW, scratch)
        val t = if (boxes == null) null else {
            // Kortets inderramme kan ligne et kort for sig.
            boxes.removeAll { a -> boxes.any { it !== a && covers(it, a) } }
            if (boxes.size < 2) null else {
                val cw = boxes.map { it.w }.sorted()[(boxes.size - 1) / 2].toFloat()
                val ch = boxes.map { it.h }.sorted()[(boxes.size - 1) / 2].toFloat()
                // Den gule kant gør ét kort lidt større end de andre. Resten (fx nedtællingens tal) er ikke kort.
                val at = boxes.filter {
                    abs(it.w - cw) <= cw * SIZE_TOLERANCE && abs(it.h - ch) <= ch * SIZE_TOLERANCE
                }.map { it.x + x0 to it.y + y0 }
                GridFit(px, cw, ch, effW).table(at)
            }
        }
        return if (t == null || !clearBelow(px, t)) null else {
            val gold = List(t.size) { goldEdge(px, t, it) }
            val best = gold.indices.maxByOrNull { gold[it] } ?: return null
            val second = gold.filterIndexed { i, _ -> i != best }.max()
            Found(t, if (gold[best] > GOLD_BEST_MIN && second < GOLD_SECOND_MAX) best else -1)
        }
    }

    /** Kortstore ting, der ikke er bord. Null, når der slet ikke er noget bord. */
    private fun readBoxes(px: Pixels, b: ScanBounds, minW: Int, maxW: Int, scratch: Scratch?): MutableList<Box>? {
        val out = IntArray(BOX_FIELDS * MAX_BOXES)
        val n = if (Native.on && b.x1 > b.x0 && b.y1 > b.y0) {
            Native.boxes(px.argb, px.width, px.height, b.x0, b.y0, b.x1, b.y1, minW, maxW, out)
        } else NATIVE_FALLBACK
        return when (n) {
            -1 -> null   // intet bord
            NATIVE_FALLBACK -> boxes(px, b, minW, maxW, scratch)
            else -> MutableList(n) {
                Box(
                    out[it * BOX_FIELDS], out[it * BOX_FIELDS + BOX_FIELD_TOP],
                    out[it * BOX_FIELDS + BOX_FIELD_RIGHT], out[it * BOX_FIELDS + BOX_FIELD_BOTTOM]
                )
            }
        }
    }

    /** Kortstore ting, der ikke er bord. Null, når der slet ikke er noget bord. */
    private fun boxes(px: Pixels, b: ScanBounds, minW: Int, maxW: Int, scratch: Scratch?): MutableList<Box>? {
        val w = px.width; val h = px.height
        val bw = b.x1 - b.x0; val bh = b.y1 - b.y0
        val size = bw * bh
        val seen = if (scratch != null) {
            if (scratch.seen.size < size) scratch.seen = BooleanArray(size)
            scratch.seen
        } else BooleanArray(size)
        val tablePx = fillTable(px, b, seen)
        if (tablePx < w * h * MIN_TABLE_FRACTION) return null
        val boxes = ArrayList<Box>()
        val stack = if (scratch != null) {
            if (scratch.stack.size < size) scratch.stack = IntArray(size)
            scratch.stack
        } else IntArray(size)
        val field = MaskField(bw, bh, seen, stack)
        for (start in 0 until size) {
            if (!seen[start]) {
                val box = Box(bw, bh, 0, 0)
                flood(field, start, box)
                if (box.w in minW..maxW && box.h * RATIO_SCALE in box.w * MIN_CARD_H_RATIO..box.w * MAX_CARD_H_RATIO) {
                    boxes += box
                }
            }
        }
        return boxes
    }

    /** Ligger helten stadig åben? Åbne kort kan være lige så ens som bagsiderne. */
    fun heroShown(px: Pixels, t: HeroTable, i: Int) = goldEdge(px, t, i) > HERO_EDGE_MIN

    /** Hvor stor en del af kanten rundt om kort [i], der er gul (0-1). */
    private fun goldEdge(px: Pixels, t: HeroTable, i: Int): Float {
        var hit = 0; var all = 0
        // Mål kun helt ude på yderkanten (ikke dybt inde i kortets inderramme, så Light-fraktionens gule ramme ikke
        // støjer).
        val from = -t.cardW * EDGE_FROM_FRAC; val to = t.cardW * EDGE_TO_FRAC
        fun probe(x: Float, y: Float, dx: Int, dy: Int) {
            all++
            var d = from
            while (d <= to) {
                val qx = (x + dx * d).toInt(); val qy = (y + dy * d).toInt()
                if (qx in 0 until px.width && qy in 0 until px.height && isGold(px[qx, qy])) { hit++; return }
                d += 1f
            }
        }
        for (k in -EDGE_SAMPLE_RANGE..EDGE_SAMPLE_RANGE) {
            val fx = t.xs[i] + k / EDGE_SAMPLE_DIVISOR * t.cardW
            val fy = t.ys[i] + k / EDGE_SAMPLE_DIVISOR * t.cardH
            probe(fx, t.ys[i] - t.cardH / 2, 0, -1); probe(fx, t.ys[i] + t.cardH / 2, 0, 1)
            probe(t.xs[i] - t.cardW / 2, fy, -1, 0); probe(t.xs[i] + t.cardW / 2, fy, 1, 0)
        }
        return hit.toFloat() / all
    }

    /** Lysstyrken midt på hver plads i forhold til bordet (1 = det bare bord), så skærmens lysstyrke er ligegyldig. */
    fun levels(px: Pixels, t: HeroTable, tableLight: Float): FloatArray = FloatArray(t.size) {
        light(
            px,
            t.xs[it] - t.cardW * LEVEL_HALF,
            t.ys[it] - t.cardH * LEVEL_HALF,
            t.xs[it] + t.cardW * LEVEL_HALF,
            t.ys[it] + t.cardH * LEVEL_HALF
        ) / tableLight
    }

    /** Bordets lysstyrke lige under kortene, hvor intet kort kommer forbi. */
    fun tableLight(px: Pixels, t: HeroTable): Float {
        val y = t.ys.max() + t.cardH * TABLE_LIGHT_OFFSET
        return light(px, t.xs.min(), y, t.xs.max(), y + maxOf(MIN_TABLE_LIGHT_SPAN, t.cardH * TABLE_LIGHT_HALF))
    }
}

/** Afstanden mellem de to rækker, målt i korthøjder. */
private const val ROW = 1.085f
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val BYTE_MASK = 0xff
private const val RATIO_SCALE = 100
private const val TABLE_MIN_RED = 120
private const val TABLE_G_MIN = 84
private const val TABLE_G_MAX = 95
private const val TABLE_B_MIN = 68
private const val TABLE_B_MAX = 85
private const val GOLD_MIN_RED = 205
private const val GOLD_MIN_GREEN = 140
private const val GOLD_RED_BLUE_GAP = 95
private const val SCAN_TOP_FRAC = 0.42f
private const val SCAN_BOTTOM_FRAC = 0.90f
private const val SCAN_LEFT_FRAC = 0.05f
private const val SCAN_RIGHT_FRAC = 0.95f
private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val CARD_MIN_W_FRAC = 0.14f
private const val CARD_MAX_W_FRAC = 0.30f
private const val BOX_FIELDS = 4
private const val BOX_FIELD_TOP = 1
private const val BOX_FIELD_RIGHT = 2
private const val BOX_FIELD_BOTTOM = 3
private const val NATIVE_FALLBACK = -2
private const val MAX_BOXES = 64
private const val SIZE_TOLERANCE = 0.2f
private const val GOLD_BEST_MIN = 0.6f
private const val GOLD_SECOND_MAX = 0.35f
private const val MIN_TABLE_FRACTION = 0.03f
private const val MIN_CARD_H_RATIO = 112
private const val MAX_CARD_H_RATIO = 155
private const val ROW_ALIGN = 0.12f
private const val MIN_ROW_CARDS = 2
private const val MAX_ROW_CARDS = 3
private const val PAIR_PITCH_MIN = 1.35f
private const val PAIR_PITCH_MAX = 1.7f
private const val TRIPLE_PITCH_MIN = 1.08f
private const val TRIPLE_PITCH_MAX = 1.45f
private const val ROW_SPLIT = 0.5f
private const val THREE_CARD_WIDTH_FRAC = 0.21f
private const val TOP_ROW_OFFSET = 0.78f
private const val CLEAR_ROW_RANGE = 6
private const val CLEAR_BELOW_RANGE = 9
private const val EDGE_SAMPLE_DIVISOR = 20f
private const val MIN_TABLE_HIT = 0.7f
private const val BELOW_ROW_OFFSET = 0.64f
private const val HERO_EDGE_MIN = 0.35f
private const val EDGE_FROM_FRAC = 0.01f
private const val EDGE_TO_FRAC = 0.10f
private const val EDGE_SAMPLE_RANGE = 8
private const val LEVEL_HALF = 0.2f
private const val TABLE_LIGHT_OFFSET = 0.58f
private const val MIN_TABLE_LIGHT_SPAN = 2f
private const val TABLE_LIGHT_HALF = 0.03f
private const val LUM_R = 299
private const val LUM_G = 587
private const val LUM_B = 114
private const val LUM_SCALE = 1000f

/** Bordet: varm beige. Forholdet mellem farverne holder også, når skærmen er dæmpet lidt. */
private fun isTable(p: Int): Boolean {
    val r = (p shr RED_SHIFT) and BYTE_MASK
    val g = (p shr GREEN_SHIFT) and BYTE_MASK
    val b = p and BYTE_MASK
    return r > TABLE_MIN_RED && g * RATIO_SCALE in r * TABLE_G_MIN..r * TABLE_G_MAX &&
        b * RATIO_SCALE in r * TABLE_B_MIN..r * TABLE_B_MAX
}

private fun isGold(p: Int): Boolean {
    val r = (p shr RED_SHIFT) and BYTE_MASK
    val g = (p shr GREEN_SHIFT) and BYTE_MASK
    val b = p and BYTE_MASK
    return r > GOLD_MIN_RED && g > GOLD_MIN_GREEN && r - b > GOLD_RED_BLUE_GAP && r > g
}

private class Box(var l: Int, var t: Int, var r: Int, var b: Int) {
    val w get() = r - l + 1
    val h get() = b - t + 1
    val x get() = (l + r) / 2f
    val y get() = (t + b) / 2f
}

/** Er der kun bart bord på rækken [cy] (ingen øverste række kort over nederste)? */
private fun clearRow(px: Pixels, xs: List<Float>, cy: Float, cw: Float): Boolean {
    val y = cy.toInt()
    if (y !in 0 until px.height) return false
    var hit = 0; var all = 0
    for (x in xs) for (k in -CLEAR_ROW_RANGE..CLEAR_ROW_RANGE) {
        val qx = (x + k / EDGE_SAMPLE_DIVISOR * cw).toInt()
        if (qx !in 0 until px.width) continue
        all++; if (isTable(px[qx, y])) hit++
    }
    return all > 0 && hit > all * MIN_TABLE_HIT
}

/** Under nederste række skal der være bord; ellers er det øverste række, der er set. */
private fun clearBelow(px: Pixels, t: HeroTable): Boolean {
    val y = (t.ys.max() + t.cardH * BELOW_ROW_OFFSET).toInt(); var hit = 0; var all = 0
    if (y !in 0 until px.height) return false
    for (x in t.xs.distinct()) for (k in -CLEAR_BELOW_RANGE..CLEAR_BELOW_RANGE) {
        val qx = (x + k / EDGE_SAMPLE_DIVISOR * t.cardW).toInt()
        if (qx !in 0 until px.width) continue
        all++; if (isTable(px[qx, y])) hit++
    }
    return all > 0 && hit > all * MIN_TABLE_HIT
}

private fun light(px: Pixels, l: Float, t: Float, r: Float, b: Float): Float {
    var s = 0L; var n = 0
    for (y in t.toInt().coerceAtLeast(
        0
    ) until b.toInt().coerceIn(
        1,
        px.height
    )) for (x in l.toInt().coerceAtLeast(0) until r.toInt().coerceIn(1, px.width)) {
        val p = px[x, y]
        s += LUM_R * ((p shr RED_SHIFT) and BYTE_MASK) +
            LUM_G * ((p shr GREEN_SHIFT) and BYTE_MASK) + LUM_B * (p and BYTE_MASK)
        n++
    }
    return if (n == 0) 1f else maxOf(1f, s / LUM_SCALE / n)
}

private class ScanBounds(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

private class MaskField(val bw: Int, val bh: Int, val seen: BooleanArray, val stack: IntArray)

private fun covers(outer: Box, inner: Box): Boolean {
    val inX = inner.x > outer.l && inner.x < outer.r
    val inY = inner.y > outer.t && inner.y < outer.b
    return inX && inY && inner.w * inner.h < outer.w * outer.h
}

private fun fillTable(px: Pixels, b: ScanBounds, seen: BooleanArray): Int {
    val bw = b.x1 - b.x0; val bh = b.y1 - b.y0
    var tablePx = 0
    for (i in 0 until bw * bh) {
        val t = isTable(px[b.x0 + i % bw, b.y0 + i / bw])
        seen[i] = t
        if (t) tablePx++
    }
    return tablePx
}

private fun flood(field: MaskField, start: Int, box: Box) {
    val bw = field.bw; val bh = field.bh; val seen = field.seen; val stack = field.stack
    var n = 0
    seen[start] = true; stack[n++] = start
    while (n > 0) {
        val i = stack[--n]; val x = i % bw; val y = i / bw
        box.l = minOf(box.l, x); box.r = maxOf(box.r, x)
        box.t = minOf(box.t, y); box.b = maxOf(box.b, y)
        if (x > 0 && !seen[i - 1]) { seen[i - 1] = true; stack[n++] = i - 1 }
        if (x < bw - 1 && !seen[i + 1]) { seen[i + 1] = true; stack[n++] = i + 1 }
        if (y > 0 && !seen[i - bw]) { seen[i - bw] = true; stack[n++] = i - bw }
        if (y < bh - 1 && !seen[i + bw]) { seen[i + bw] = true; stack[n++] = i + bw }
    }
}

private class GridFit(val px: Pixels, val cw: Float, val ch: Float, val effW: Float) {
    /**
     * Ordner kortene i 1×3, 2×2 eller 2×3 ud fra den nederste række. Nedtællingen farver bordet foroven,
     * så øverste række kan ikke altid ses, men den ligger altid lige over den nederste.
     */
    fun table(at: List<Pair<Float, Float>>): HeroTable? {
        val low = at.maxOfOrNull { it.second } ?: return null
        val row = at.filter { low - it.second < ch * ROW_ALIGN }.sortedBy { it.first }
        val x = row.map { it.first }; val y = row.map { it.second }.average().toFloat()
        val shapeOk = shapeOk(x)
        val up = at.filter { it.second < low - ch * ROW_SPLIT }
        val upRow = up.filter { abs(y - it.second - ch * ROW) <= ch * ROW_ALIGN }
        // Tre kort alene: kræv at øverste række faktisk mangler (så smalle 21:9/22:9-telefoner ikke klipper 2×3 til
        // 1×3).
        val alone = shapeOk && x.size == MAX_ROW_CARDS && upRow.isEmpty()
        val singleRow = alone &&
            (cw > effW * THREE_CARD_WIDTH_FRAC || clearRow(px, x, y - ch * TOP_ROW_OFFSET, cw))
        val y2 = if (upRow.isEmpty()) y - ch * ROW else upRow.map { it.second }.average().toFloat()
        val offsetOk = abs(y - y2 - ch * ROW) <= ch * ROW_ALIGN
        return when {
            !shapeOk -> null
            singleRow -> HeroTable(x, List(MAX_ROW_CARDS) { y }, cw, ch)
            !offsetOk -> null
            else -> HeroTable(x + x, List(x.size) { y2 } + List(x.size) { y }, cw, ch)
        }
    }

    /** Står rækken midt på skærmen med den rigtige afstand mellem to eller tre kort? */
    private fun shapeOk(x: List<Float>): Boolean {
        if (x.size !in MIN_ROW_CARDS..MAX_ROW_CARDS) return false
        val placed = abs(x.average() - px.width / 2f) <= cw * ROW_ALIGN
        val regular = x.size != MAX_ROW_CARDS || abs(x[2] - 2 * x[1] + x[0]) <= cw * ROW_ALIGN
        val pitch = (x.last() - x.first()) / (x.size - 1) / cw
        val pitchOk = if (x.size == MIN_ROW_CARDS) pitch in PAIR_PITCH_MIN..PAIR_PITCH_MAX
            else pitch in TRIPLE_PITCH_MIN..TRIPLE_PITCH_MAX
        return placed && regular && pitchOk
    }
}
