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

    /** Bordet: varm beige. Forholdet mellem farverne holder også, når skærmen er dæmpet lidt. */
    private fun isTable(p: Int): Boolean {
        val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
        return r > 120 && g * 100 in r * 84..r * 95 && b * 100 in r * 68..r * 85
    }

    private fun isGold(p: Int): Boolean {
        val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
        return r > 205 && g > 140 && r - b > 95 && r > g
    }

    private class Box(var l: Int, var t: Int, var r: Int, var b: Int) {
        val w get() = r - l + 1
        val h get() = b - t + 1
        val x get() = (l + r) / 2f
        val y get() = (t + b) / 2f
    }

    fun find(px: Pixels, scratch: Scratch? = null): Found? {
        val w = px.width; val h = px.height
        val y0 = (h * 0.42f).toInt(); val y1 = (h * 0.90f).toInt()
        val x0 = (w * 0.05f).toInt(); val x1 = (w * 0.95f).toInt()
        val effW = minOf(w.toFloat(), h * 9f / 16f)
        val minW = (effW * 0.14f).toInt(); val maxW = (effW * 0.30f).toInt()
        val out = IntArray(4 * 64)
        val n = if (Native.on && x1 > x0 && y1 > y0) Native.boxes(px.argb, w, h, x0, y0, x1, y1, minW, maxW, out) else -2
        val boxes = when (n) {
            -1 -> return null   // intet bord
            -2 -> boxes(px, x0, y0, x1, y1, minW, maxW, scratch) ?: return null
            else -> MutableList(n) { Box(out[it * 4], out[it * 4 + 1], out[it * 4 + 2], out[it * 4 + 3]) }
        }
        // Kortets inderramme kan ligne et kort for sig.
        boxes.removeAll { a -> boxes.any { it !== a && a.x > it.l && a.x < it.r && a.y > it.t && a.y < it.b && a.w * a.h < it.w * it.h } }
        if (boxes.size < 2) return null
        val cw = boxes.map { it.w }.sorted()[(boxes.size - 1) / 2].toFloat()
        val ch = boxes.map { it.h }.sorted()[(boxes.size - 1) / 2].toFloat()
        // Den gule kant gør ét kort lidt større end de andre. Resten (fx nedtællingens tal) er ikke kort.
        val t = grid(px, boxes.filter { abs(it.w - cw) <= cw * 0.2f && abs(it.h - ch) <= ch * 0.2f }.map { it.x + x0 to it.y + y0 }, cw, ch, w, effW) ?: return null
        if (!clearBelow(px, t)) return null
        val gold = List(t.size) { goldEdge(px, t, it) }
        val best = gold.indices.maxByOrNull { gold[it] }!!
        val second = gold.filterIndexed { i, _ -> i != best }.max()
        return Found(t, if (gold[best] > 0.6f && second < 0.35f) best else -1)
    }

    /** Kortstore ting, der ikke er bord. Null, når der slet ikke er noget bord. */
    private fun boxes(px: Pixels, x0: Int, y0: Int, x1: Int, y1: Int, minW: Int, maxW: Int, scratch: Scratch?): MutableList<Box>? {
        val w = px.width; val h = px.height
        val bw = x1 - x0; val bh = y1 - y0
        val size = bw * bh
        val seen = if (scratch != null) {
            if (scratch.seen.size < size) scratch.seen = BooleanArray(size)
            scratch.seen
        } else BooleanArray(size)
        var tablePx = 0
        for (i in 0 until size) {
            val t = isTable(px[x0 + i % bw, y0 + i / bw])
            seen[i] = t
            if (t) tablePx++
        }
        if (tablePx < w * h * 0.03f) return null
        val boxes = ArrayList<Box>()
        val stack = if (scratch != null) {
            if (scratch.stack.size < size) scratch.stack = IntArray(size)
            scratch.stack
        } else IntArray(size)
        for (start in 0 until size) {
            if (seen[start]) continue
            val box = Box(bw, bh, 0, 0); var n = 0
            seen[start] = true; stack[n++] = start
            while (n > 0) {
                val i = stack[--n]; val x = i % bw; val y = i / bw
                if (x < box.l) box.l = x; if (x > box.r) box.r = x
                if (y < box.t) box.t = y; if (y > box.b) box.b = y
                if (x > 0 && !seen[i - 1]) { seen[i - 1] = true; stack[n++] = i - 1 }
                if (x < bw - 1 && !seen[i + 1]) { seen[i + 1] = true; stack[n++] = i + 1 }
                if (y > 0 && !seen[i - bw]) { seen[i - bw] = true; stack[n++] = i - bw }
                if (y < bh - 1 && !seen[i + bw]) { seen[i + bw] = true; stack[n++] = i + bw }
            }
            if (box.w in minW..maxW && box.h * 100 in box.w * 112..box.w * 155) boxes += box
        }
        return boxes
    }

    /**
     * Ordner kortene i 1×3, 2×2 eller 2×3 ud fra den nederste række. Nedtællingen farver bordet foroven,
     * så øverste række kan ikke altid ses, men den ligger altid lige over den nederste.
     */
    private fun grid(px: Pixels, at: List<Pair<Float, Float>>, cw: Float, ch: Float, w: Int, effW: Float): HeroTable? {
        val low = at.maxOfOrNull { it.second } ?: return null
        val row = at.filter { low - it.second < ch * 0.12f }.sortedBy { it.first }
        val x = row.map { it.first }; val y = row.map { it.second }.average().toFloat()
        if (x.size !in 2..3 || abs(x.average() - w / 2f) > cw * 0.12f) return null
        val pitch = (x.last() - x.first()) / (x.size - 1) / cw
        if (x.size == 3 && abs(x[2] - 2 * x[1] + x[0]) > cw * 0.12f) return null
        if (if (x.size == 2) pitch !in 1.35f..1.7f else pitch !in 1.08f..1.45f) return null
        val up = at.filter { it.second < low - ch * 0.5f }
        val upRow = up.filter { abs(y - it.second - ch * ROW) <= ch * 0.12f }
        // Tre kort alene: kræv at øverste række faktisk mangler (så smalle 21:9/22:9-telefoner ikke klipper 2×3 til 1×3).
        if (x.size == 3 && upRow.isEmpty() && (cw > effW * 0.21f || clearRow(px, x, y - ch * 0.78f, cw))) return HeroTable(x, List(3) { y }, cw, ch)
        val y2 = if (upRow.isEmpty()) y - ch * ROW else upRow.map { it.second }.average().toFloat()
        if (abs(y - y2 - ch * ROW) > ch * 0.12f) return null
        return HeroTable(x + x, List(x.size) { y2 } + List(x.size) { y }, cw, ch)
    }

    /** Er der kun bart bord på rækken [cy] (ingen øverste række kort over nederste)? */
    private fun clearRow(px: Pixels, xs: List<Float>, cy: Float, cw: Float): Boolean {
        val y = cy.toInt()
        if (y !in 0 until px.height) return false
        var hit = 0; var all = 0
        for (x in xs) for (k in -6..6) {
            val qx = (x + k / 20f * cw).toInt()
            if (qx !in 0 until px.width) continue
            all++; if (isTable(px[qx, y])) hit++
        }
        return all > 0 && hit > all * 0.7f
    }

    /** Under nederste række skal der være bord; ellers er det øverste række, der er set. */
    private fun clearBelow(px: Pixels, t: HeroTable): Boolean {
        val y = (t.ys.max() + t.cardH * 0.64f).toInt(); var hit = 0; var all = 0
        if (y !in 0 until px.height) return false
        for (x in t.xs.distinct()) for (k in -9..9) {
            val qx = (x + k / 20f * t.cardW).toInt()
            if (qx !in 0 until px.width) continue
            all++; if (isTable(px[qx, y])) hit++
        }
        return all > 0 && hit > all * 0.7f
    }

    /** Ligger helten stadig åben? Åbne kort kan være lige så ens som bagsiderne. */
    fun heroShown(px: Pixels, t: HeroTable, i: Int) = goldEdge(px, t, i) > 0.35f

    /** Hvor stor en del af kanten rundt om kort [i], der er gul (0-1). */
    private fun goldEdge(px: Pixels, t: HeroTable, i: Int): Float {
        var hit = 0; var all = 0
        // Mål kun helt ude på yderkanten (ikke dybt inde i kortets inderramme, så Light-fraktionens gule ramme ikke støjer).
        val from = -t.cardW * 0.01f; val to = t.cardW * 0.10f
        fun probe(x: Float, y: Float, dx: Int, dy: Int) {
            all++
            var d = from
            while (d <= to) {
                val qx = (x + dx * d).toInt(); val qy = (y + dy * d).toInt()
                if (qx in 0 until px.width && qy in 0 until px.height && isGold(px[qx, qy])) { hit++; return }
                d += 1f
            }
        }
        for (k in -8..8) {
            val fx = t.xs[i] + k / 20f * t.cardW; val fy = t.ys[i] + k / 20f * t.cardH
            probe(fx, t.ys[i] - t.cardH / 2, 0, -1); probe(fx, t.ys[i] + t.cardH / 2, 0, 1)
            probe(t.xs[i] - t.cardW / 2, fy, -1, 0); probe(t.xs[i] + t.cardW / 2, fy, 1, 0)
        }
        return hit.toFloat() / all
    }

    /** Lysstyrken midt på hver plads i forhold til bordet (1 = det bare bord), så skærmens lysstyrke er ligegyldig. */
    fun levels(px: Pixels, t: HeroTable, tableLight: Float): FloatArray = FloatArray(t.size) {
        light(px, t.xs[it] - t.cardW * 0.2f, t.ys[it] - t.cardH * 0.2f, t.xs[it] + t.cardW * 0.2f, t.ys[it] + t.cardH * 0.2f) / tableLight
    }

    /** Bordets lysstyrke lige under kortene, hvor intet kort kommer forbi. */
    fun tableLight(px: Pixels, t: HeroTable): Float {
        val y = t.ys.max() + t.cardH * 0.58f
        return light(px, t.xs.min(), y, t.xs.max(), y + maxOf(2f, t.cardH * 0.03f))
    }

    private fun light(px: Pixels, l: Float, t: Float, r: Float, b: Float): Float {
        var s = 0L; var n = 0
        for (y in t.toInt().coerceAtLeast(0) until b.toInt().coerceIn(1, px.height)) for (x in l.toInt().coerceAtLeast(0) until r.toInt().coerceIn(1, px.width)) {
            val p = px[x, y]; s += 299 * ((p shr 16) and 0xff) + 587 * ((p shr 8) and 0xff) + 114 * (p and 0xff); n++
        }
        return if (n == 0) 1f else maxOf(1f, s / 1000f / n)
    }

    /** Afstanden mellem de to rækker, målt i korthøjder. */
    private const val ROW = 1.085f
}
