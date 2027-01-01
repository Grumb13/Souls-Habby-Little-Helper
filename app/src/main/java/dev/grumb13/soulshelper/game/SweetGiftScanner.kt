package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Hvor Sweet Gift-brættet ligger i skærmbilledet.
 * [cx]/[cy] er midten af det 6×6 præmiegitter; [scale] er pixels pr. referencepixel (540 px bred skærm).
 */
data class SweetGiftGrid(val cx: Float, val cy: Float, val scale: Float) {
    fun x(i: Int) = cx + (i % SweetGift.N - 2.5f) * PITCH * scale
    fun y(i: Int) = cy + (i / SweetGift.N - 2.5f) * PITCH * scale
    fun candyX(c: Int) = cx + (c - 2.5f) * PITCH * scale
    val candyY get() = cy - AXIS_OFFSET * PITCH * scale
    val cookieX get() = cx - AXIS_OFFSET * PITCH * scale
    fun cookieY(r: Int) = cy + (r - 2.5f) * PITCH * scale
    val pitch get() = PITCH * scale
    val half get() = HALF * scale

    companion object {
        const val PITCH = 62.5f
        const val HALF = 28f
        const val AXIS_OFFSET = 3.55f
    }
}

/**
 * Finder og aflæser Sweet Gift Event (både normalt bræt og Golden Board). Ren Kotlin uden Android.
 *
 * Designprincipper:
 * - Gitteret findes via de 5 indre vandrette + 5 indre lodrette mørkebrune gitterlinjer (uafhængigt af
 *   om brætrammefarven er varm creme eller lysende Golden Board-guld).
 * - Akse-ikonerne (6 bolsjer i toppen, 6 kager til venstre) grupperes med 6×6 RGB-fingeraftryk uden
 *   hardcodet farvetabel, så fremtidige sæson-temaer virker automatisk.
 * - Golden Gates kendes på den varme trædør (> 62 % varme træ-pixels i feltets midte); top-præmier på
 *   den skarpe guldkant langs alle 4 indre sider.
 * - Dæmpede skærme (popups, valgte felter under redigering, træk-animation, gaveæske/bolsje hen over
 *   brættet) afvises sikkert som null.
 */
object SweetGiftScanner {
    class Found(val grid: SweetGiftGrid, val fit: Float)

    fun find(px: Pixels): Pair<Found, SweetGift.Board>? {
        val s = px.small(WIDTH)
        val (g, f) = locate(s)
        if (f < MIN_FIT) return null
        val full = up(g, s.factor)
        val board = readBoard(px, s, g, full) ?: return null
        return Found(full, f) to board
    }

    /** Aflæser et bræt på en allerede fundet plads, eller null når brættet ikke ses klart dér. */
    fun read(px: Pixels, at: Found): SweetGift.Board? {
        val s = px.small(WIDTH)
        val g = down(at.grid, s.factor)
        val (f, clear) = fitAndClear(s, g)
        if (f < MIN_FIT || clear < MIN_CLEAR_SEGS) return null
        return readBoard(px, s, g, at.grid, alreadyCheckedClear = true)
    }

    /** Er redigeringsfeltet åbent? Ses også, mens valgte felter dæmper brættet, så [read] giver null. */
    fun editing(px: Pixels, at: Found): Boolean {
        val s = px.small(WIDTH)
        return readBar(s, down(at.grid, s.factor)) == SweetGift.BarState.EDITING
    }

    /** De fire guldpræmier på et aflæst Golden Board: udklip til kortet og et groft aftryk til at følge dem med. */
    fun heroes(px: Pixels, at: SweetGiftGrid, board: SweetGift.Board): SweetHeroes {
        val s = px.small(WIDTH)
        val g = down(at, s.factor)
        val cells = (0 until SweetGift.CELLS).filter { board.golds and SweetGift.bit(it) != 0L }
        val size = (2f * PIC_HALF * at.scale).toInt().coerceIn(1, minOf(px.width, px.height))
        val pics = cells.map { i ->
            val x0 = (at.x(i) - size / 2f).toInt().coerceIn(0, px.width - size)
            val y0 = (at.y(i) - size / 2f).toInt().coerceIn(0, px.height - size)
            IntArray(size * size) { px[x0 + it % size, y0 + it / size] or (0xff shl 24) }
        }
        val step = 2f * PRINT_HALF * g.scale / PRINT_GRID
        val prints = cells.map { i ->
            val l = g.x(i) - PRINT_HALF * g.scale; val t = g.y(i) - PRINT_HALF * g.scale
            IntArray(PRINT_GRID * PRINT_GRID * 3) {
                val x = l + it / 3 % PRINT_GRID * step; val y = t + it / 3 / PRINT_GRID * step
                s.mean(it % 3, x, y, x + step, y + step)
            }
        }
        return SweetHeroes(size, pics, prints, cells)
    }

    /** Til tests. */
    fun bestFit(px: Pixels): Float = locate(px.small(WIDTH)).second

    private fun readBoard(
        px: Pixels,
        s: SmallImage,
        g: SweetGiftGrid,
        full: SweetGiftGrid,
        alreadyCheckedClear: Boolean = false,
    ): SweetGift.Board? {
        if (!alreadyCheckedClear && fitAndClear(s, g).second < MIN_CLEAR_SEGS) return null
        // 1. Tjek den tomme øverste-venstre hjørneramme (-1, -1): lys, varm, ensartet (afviser popups/andre spil).
        val corner = cornerFrame(s, g) ?: return null
        val isGolden = (corner[0] - corner[2]) > GOLDEN_RB_MIN && corner[0] > GOLDEN_R_MIN

        // 2. Aflæs og grupper de 6 top-bolsjer og 6 venstre-kager.
        val candies = Array(SweetGift.N) { c -> iconPatch(s, g.candyX(c), g.candyY, g.scale) }
        val cookies = Array(SweetGift.N) { r -> iconPatch(s, g.cookieX, g.cookieY(r), g.scale) }
        if (candies.any { isFlat(it) } || cookies.any { isFlat(it) }) return null
        // Under træk-animation bliver 5 kolonner/rækker mørklagt mens 1 lyser op – afvis hvis én akse er ujævnt dæmpet.
        if (hasDimmedAxisHighlight(s, g)) return null

        val colGroups = clusterIcons(candies) ?: return null
        val rowGroups = clusterIcons(cookies) ?: return null

        // 3. Klassificér alle 36 felter på fuld opløsning.
        //    Tjek guldkant FØR trædør (og spring trædør helt over på Golden Board), så varme helteportrætter
        //    eller guldkister aldrig kan fejllæses som Golden Gates.
        var gates = 0L
        var golds = 0L
        for (i in 0 until SweetGift.CELLS) {
            val tx = full.x(i); val ty = full.y(i)
            if (isGoldTile(px, tx, ty, full.pitch)) {
                golds = golds or SweetGift.bit(i)
            } else if (!isGolden && woodDoorFraction(px, tx, ty, full.pitch) >= GATE_WOOD_MIN) {
                gates = gates or SweetGift.bit(i)
            }
        }

        val gateCount = java.lang.Long.bitCount(gates)
        val goldCount = java.lang.Long.bitCount(golds)
        // Alle brætter har præcis 4 guldpræmier, og 2 Gates (0 på Golden Board). Færre betyder, at et skær dækker en kant,
        // eller at et felt er på vej et andet sted hen. Så ville planen være forkert; næste billede er bedre.
        if (goldCount != GOLDS || gateCount != (if (isGolden) 0 else 2)) return null

        // 4. Læs statusbjælken under brættet (CAN_SWAP / EDITING / LOCKED).
        val bar = readBar(s, g) ?: return null

        return SweetGift.Board(
            rowGroups = rowGroups,
            colGroups = colGroups,
            gates = gates,
            golds = golds,
            isGolden = isGolden,
            bar = bar,
            swapsLeft = if (bar == SweetGift.BarState.CAN_SWAP) readSwaps(px, full) else null,
        )
    }

    /**
     * Tallet i "2/2" eller "1/2" i bjælken. Nævneren er altid 2, så tælleren sammenlignes med den:
     * ens = 2 tilbage, forskellig = 1. Null, når teksten ikke kan ses klart. Kræver ingen gemte ciffer-billeder.
     */
    private fun readSwaps(px: Pixels, g: SweetGiftGrid): Int? {
        val c = swapLikeness(px, g) ?: return null
        return if (c >= SAME_DIGIT) 2 else if (c in MIN_OTHER_DIGIT..OTHER_DIGIT) 1 else null
    }

    /** Bjælkens egen lysstyrke, målt i venstre halvdel, hvor skæret fra et tryk på tallet ikke når hen. */
    internal fun barLum(px: Pixels, g: SweetGiftGrid): Int {
        val y0 = g.cy + 3.62f * g.pitch - 9f * g.scale
        val v = IntArray(BAR_COLS * BAR_ROWS) { i ->
            val x = (g.cx - (2.3f - 2f * (i % BAR_COLS) / BAR_COLS) * g.pitch).toInt().coerceIn(0, px.width - 1)
            val y = (y0 + 18f * g.scale * (i / BAR_COLS) / (BAR_ROWS - 1)).toInt().coerceIn(0, px.height - 1)
            val p = px[x, y]
            ((p shr 16 and 0xff) * 30 + (p shr 8 and 0xff) * 59 + (p and 0xff) * 11) / 100
        }
        v.sort()
        return v[v.size / 2]
    }

    /** Hvor ens tæller og nævner er (-1..1). */
    internal fun swapLikeness(px: Pixels, g: SweetGiftGrid): Float? {
        val k = g.scale
        val x0 = (g.cx + 0.45f * g.pitch).toInt(); val x1 = (g.cx + 1.75f * g.pitch).toInt()
        val y0 = (g.cy + 3.62f * g.pitch - 9f * k).toInt(); val y1 = (g.cy + 3.62f * g.pitch + 9f * k).toInt()
        if (x0 < 0 || y0 < 0 || x1 <= x0 || y1 <= y0 || x1 > px.width || y1 > px.height) return null
        val w = x1 - x0; val h = y1 - y0
        val lum = IntArray(w * h) { i ->
            val p = px[x0 + i % w, y0 + i / w]
            ((p shr 16 and 0xff) * 30 + (p shr 8 and 0xff) * 59 + (p and 0xff) * 11) / 100
        }
        val sorted = lum.sortedArray()
        val back = sorted[sorted.size / 2]; val top = sorted[sorted.size * 99 / 100]
        if (top - back < 30 || barLum(px, g) < BAR_LUM_MIN) return null   // trykket ned: et skær ligger over tallet
        val lit = back + (top - back) / 2
        val right = (w - 1 downTo 0).firstOrNull { x -> (0 until h).count { lum[it * w + x] > lit } >= 2 } ?: return null
        if (right == w - 1) return null
        val dw = (8f * k).toInt()
        val a = right - dw + 1
        if (dw < 5 || a - (16f * k).toInt() < 0) return null
        // Tælleren ligger ca. 14 referencepixels til venstre; prøv lidt til begge sider.
        var best = -1f
        var found = false
        for (d in (12.5f * k).toInt()..(16f * k).toInt()) {
            var sa = 0f; var sb = 0f; var aa = 0f; var bb = 0f; var ab = 0f
            for (y in 0 until h) for (x in 0 until dw) {
                val u = lum[y * w + a + x].toFloat(); val v = lum[y * w + a + x - d].toFloat()
                sa += u; sb += v; aa += u * u; bb += v * v; ab += u * v
            }
            val n = (h * dw).toFloat()
            val va = aa - sa * sa / n; val vb = bb - sb * sb / n
            if (va > 0 && vb > 0) { best = max(best, (ab - sa * sb / n) / sqrt(va * vb)); found = true }
        }
        return if (found) best else null
    }

    /**
     * Måler rammen i det tomme hjørne over kage 0 og til venstre for bolsje 0.
     * Returnerer middelfarven [r, g, b], eller null hvis hjørnet er mørkt, ujævnt eller ikke varmt creme/guld.
     */
    private fun cornerFrame(s: SmallImage, g: SweetGiftGrid): IntArray? {
        val x = g.cookieX
        val y = g.candyY
        val d = 13f * g.scale
        if (x - d < 0 || y - d < 0 || x + d > s.w || y + d > s.h) return null
        val r = s.mean(0, x - d, y - d, x + d, y + d)
        val gr = s.mean(1, x - d, y - d, x + d, y + d)
        val b = s.mean(2, x - d, y - d, x + d, y + d)
        val lum = (r * 30 + gr * 59 + b * 11) / 100
        if (lum < FRAME_LUM_MIN || r < gr || gr < b || r - b < FRAME_RB_MIN) return null
        // Hjørnet skal være glat (ingen tekst, kort eller mønster på tværs af kvadranterne).
        val q = IntArray(4) { qi ->
            val lx = if (qi % 2 == 0) x - d else x
            val ly = if (qi / 2 == 0) y - d else y
            (s.mean(0, lx, ly, lx + d, ly + d) * 30 +
                s.mean(1, lx, ly, lx + d, ly + d) * 59 +
                s.mean(2, lx, ly, lx + d, ly + d) * 11) / 100
        }
        if (q.max() - q.min() > FRAME_SPREAD_MAX) return null
        return intArrayOf(r, gr, b)
    }

    /**
     * Under træk-animation har spillet en kraftig lys pink/hvid markering rundt om en hel kolonne eller række,
     * mens resten af brættet dæmpes. Vi opdager det ved at sammenligne den øverste mørke gitterlinje lige over
     * hver kolonne (og venstre linje for hver række): i rolig tilstand er den mørkebrun hele vejen hen.
     */
    private fun hasDimmedAxisHighlight(s: SmallImage, g: SweetGiftGrid): Boolean {
        val k = g.scale
        val p = g.pitch
        val topLineY = g.cy - 3f * p
        val leftLineX = g.cx - 3f * p
        var minTop = 255; var maxTop = 0
        var minLeft = 255; var maxLeft = 0
        for (i in 0 until SweetGift.N) {
            val cx = g.x(i)
            val tl = lum(s, cx - 18 * k, topLineY - 2 * k, cx + 18 * k, topLineY + 2 * k)
            if (tl < minTop) minTop = tl
            if (tl > maxTop) maxTop = tl
            val cy = g.y(i * SweetGift.N)
            val ll = lum(s, leftLineX - 2 * k, cy - 18 * k, leftLineX + 2 * k, cy + 18 * k)
            if (ll < minLeft) minLeft = ll
            if (ll > maxLeft) maxLeft = ll
        }
        // Hvis 1 kolonne/række har en hvid/pink ramme (lys > 170) mens andre er mørkebrune (< 105), er vi midt i et træk!
        return (maxTop - minTop > 65 && maxTop > 165) || (maxLeft - minLeft > 65 && maxLeft > 165)
    }

    /** Læser bjælken under 6×6-brættet: brun pille (CAN_SWAP), stort brunt felt (EDITING), eller bar bund (LOCKED). */
    private fun readBar(s: SmallImage, g: SweetGiftGrid): SweetGift.BarState? {
        val p = g.pitch
        val k = g.scale
        val bx0 = g.cx - 1.5f * p
        val bx1 = g.cx + 1.5f * p
        val y1 = g.cy + 3.68f * p
        val y2 = g.cy + 4.35f * p
        if (y2 + 10 * k > s.h) return null   // bjælken kan ikke ses: gæt ikke på, om der må byttes

        val r1 = s.mean(0, bx0, y1 - 8 * k, bx1, y1 + 8 * k)
        val g1 = s.mean(1, bx0, y1 - 8 * k, bx1, y1 + 8 * k)
        val b1 = s.mean(2, bx0, y1 - 8 * k, bx1, y1 + 8 * k)
        val lum1 = (r1 * 30 + g1 * 59 + b1 * 11) / 100

        val r2 = s.mean(0, bx0, y2 - 10 * k, bx1, y2 + 10 * k)
        val g2 = s.mean(1, bx0, y2 - 10 * k, bx1, y2 + 10 * k)
        val b2 = s.mean(2, bx0, y2 - 10 * k, bx1, y2 + 10 * k)
        val lum2 = (r2 * 30 + g2 * 59 + b2 * 11) / 100

        return when {
            (r1 - b1) > 65 && lum2 < 120 && (r2 - b2) > 50 -> SweetGift.BarState.EDITING
            lum2 - lum1 > 18 -> if (lum1 < 135) SweetGift.BarState.CAN_SWAP else null
            // Målt: låst -6, kan bytte 38-50. Alt derimellem (et skær, en overgang) er tvivl, ikke låst.
            lum2 - lum1 in LOCKED_DIFF -> SweetGift.BarState.LOCKED
            else -> null
        }
    }

    /** 6×6 RGB-fingeraftryk af et bolsje eller en kage (±15 referencepixels omkring centrum). */
    private fun iconPatch(s: SmallImage, cx: Float, cy: Float, scale: Float): IntArray {
        val half = ICON_HALF * scale
        val step = (2f * half) / ICON_GRID
        val l = cx - half
        val t = cy - half
        val out = IntArray(ICON_GRID * ICON_GRID * 3)
        var idx = 0
        for (r in 0 until ICON_GRID) {
            val y0 = t + r * step
            val y1 = y0 + step
            for (c in 0 until ICON_GRID) {
                val x0 = l + c * step
                val x1 = x0 + step
                out[idx++] = s.mean(0, x0, y0, x1, y1)
                out[idx++] = s.mean(1, x0, y0, x1, y1)
                out[idx++] = s.mean(2, x0, y0, x1, y1)
            }
        }
        return out
    }

    private fun isFlat(patch: IntArray): Boolean {
        val cells = ICON_GRID * ICON_GRID
        for (ch in 0 until 3) {
            var sum = 0
            for (i in 0 until cells) sum += patch[i * 3 + ch]
            val mean = sum / cells
            var varied = 0
            for (i in 0 until cells) if (abs(patch[i * 3 + ch] - mean) > 16) varied++
            if (varied > cells / 6) return false
        }
        return true
    }

    private fun patchDist(a: IntArray, b: IntArray): Float {
        var sum = 0
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum.toFloat() / a.size
    }

    /**
     * Grupperer 6 ikoner med union-find ved [ICON_SAME] og tjekker, at grupperingen er konsistent
     * (ingen sammenkædede par i samme gruppe må være klart forskellige).
     */
    private fun clusterIcons(patches: Array<IntArray>): List<Int>? {
        val parent = IntArray(SweetGift.N) { it }
        fun find(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) { parent[cur] = parent[parent[cur]]; cur = parent[cur] }
            return cur
        }
        for (i in 0 until SweetGift.N) for (j in i + 1 until SweetGift.N) {
            if (patchDist(patches[i], patches[j]) < ICON_SAME) {
                val ri = find(i); val rj = find(j)
                if (ri != rj) parent[rj] = ri
            }
        }
        val roots = IntArray(SweetGift.N) { find(it) }
        // Sikkerhedstjek mod transitiv fejl-kædning og tvivlsomme glimt på skillegrænsen.
        for (i in 0 until SweetGift.N) for (j in i + 1 until SweetGift.N) {
            val d = patchDist(patches[i], patches[j])
            if (roots[i] == roots[j] && d > ICON_MAX_INTRA) return null
            if (roots[i] != roots[j] && d < ICON_MIN_INTER) return null
        }
        return SweetGift.canonicalize(roots)
    }

    /** Andel af feltets midte der har Golden Gates varme trædør-farve (0..1). */
    private fun woodDoorFraction(px: Pixels, cx: Float, cy: Float, pitch: Float): Float {
        val rad = pitch * 0.28f
        val step = (2f * rad) / 10f
        var hit = 0; var all = 0
        for (ry in 0..10) {
            val y = (cy - rad + ry * step).toInt()
            if (y !in 0 until px.height) continue
            for (rx in 0..10) {
                val x = (cx - rad + rx * step).toInt()
                if (x !in 0 until px.width) continue
                val p = px[x, y]
                val r = (p shr 16) and 0xff
                val g = (p shr 8) and 0xff
                val b = p and 0xff
                all++
                if (r in 140..240 && r - g in 22..80 && g - b in 30..95) hit++
            }
        }
        return if (all == 0) 0f else hit.toFloat() / all
    }

    /**
     * Er feltet en guld-indrammet top-præmie? Kræver skarp guldkant på mindst 3 af 4 sider individuelt
     * samt samlet dækning >= [GOLD_EDGE_MIN], så gule/orange normal-ikoner mod 1–2 kanter aldrig slår ud.
     */
    private fun isGoldTile(px: Pixels, cx: Float, cy: Float, pitch: Float): Boolean {
        val d0 = pitch * 0.385f
        val d1 = pitch * 0.435f
        val span = pitch * 0.28f
        val sideHit = IntArray(4)
        val sideAll = IntArray(4)
        fun sample(side: Int, x: Float, y: Float) {
            val ix = x.toInt(); val iy = y.toInt()
            if (ix !in 0 until px.width || iy !in 0 until px.height) return
            val p = px[ix, iy]
            val r = (p shr 16) and 0xff
            val g = (p shr 8) and 0xff
            val b = p and 0xff
            sideAll[side]++
            if (r > 180 && g > 140 && r - b > 75 && g - b > 42) sideHit[side]++
        }
        for (t in 0..2) {
            val d = d0 + (d1 - d0) * (t / 2f)
            for (u in -4..4) {
                val off = span * (u / 4f)
                sample(0, cx + off, cy - d)
                sample(1, cx + off, cy + d)
                sample(2, cx - d, cy + off)
                sample(3, cx + d, cy + off)
            }
        }
        var totalHit = 0; var totalAll = 0; var sides = 0
        for (s in 0 until 4) {
            totalHit += sideHit[s]; totalAll += sideAll[s]
            if (sideAll[s] > 0 && sideHit[s].toFloat() / sideAll[s] >= GOLD_SIDE_MIN) sides++
        }
        return totalAll > 0 && sides >= 3 && totalHit.toFloat() / totalAll >= GOLD_EDGE_MIN
    }

    private fun lum(s: SmallImage, l: Float, t: Float, r: Float, b: Float): Int =
        (s.mean(0, l, t, r, b) * 30 + s.mean(1, l, t, r, b) * 59 + s.mean(2, l, t, r, b) * 11) / 100

    /**
     * Samlet gitter-pasning og antal klare mørke segmenter (60 indre grænsesegmenter) i ét gennemløb.
     */
    private fun fitAndClear(s: SmallImage, g: SweetGiftGrid): Pair<Float, Int> {
        val p = g.pitch
        val k = g.scale
        // Hele rammen (inkl. top-bolsjer, venstre-kager og yderkanter) skal ligge inden for billedet.
        if (g.cx - 4.0f * p < 0 || g.cx + 3.1f * p > s.w || g.cy - 4.0f * p < 0 || g.cy + 3.2f * p > s.h) return 0f to 0

        val band = 3.2f * k   // halv bredde af de to mørke nabokanter + fuge
        val side = 6.5f * k   // centrum af feltets lyse indre kant på hver side
        val bw = 1.8f * k     // halv bredde af lys-prøven
        val seg = 16f * k     // halv længde af hvert feltsegment (undgår hjørnekryds)
        var sum = 0
        var clear = 0

        // 5 indre lodrette linjer × 6 rækker
        for (c in -2..2) {
            val lx = g.cx + c * p
            for (r in 0 until SweetGift.N) {
                val cy = g.cy + (r - 2.5f) * p
                val dark = lum(s, lx - band, cy - seg, lx + band, cy + seg)
                val left = lum(s, lx - side - bw, cy - seg, lx - side + bw, cy + seg)
                val right = lum(s, lx + side - bw, cy - seg, lx + side + bw, cy + seg)
                val contrast = max(0, min(left, right) - dark)
                sum += min(EDGE_CAP, contrast)
                if (contrast >= SEG_MIN && dark < LINE_LUM_MAX) clear++
            }
        }
        // 5 indre vandrette linjer × 6 kolonner
        for (r in -2..2) {
            val ly = g.cy + r * p
            for (c in 0 until SweetGift.N) {
                val cx = g.cx + (c - 2.5f) * p
                val dark = lum(s, cx - seg, ly - band, cx + seg, ly + band)
                val top = lum(s, cx - seg, ly - side - bw, cx + seg, ly - side + bw)
                val bot = lum(s, cx - seg, ly + side - bw, cx + seg, ly + side + bw)
                val contrast = max(0, min(top, bot) - dark)
                sum += min(EDGE_CAP, contrast)
                if (contrast >= SEG_MIN && dark < LINE_LUM_MAX) clear++
            }
        }
        return (sum / 60f) to clear
    }

    private fun fit(s: SmallImage, g: SweetGiftGrid): Float = fitAndClear(s, g).first

    private fun locate(s: SmallImage): Pair<SweetGiftGrid, Float> {
        // Skala relativt til effW = min(w, h * 9/16) (uændret på 16:9..23:9 portræt, tåler foldables/tablets).
        val effW = min(s.w.toFloat(), s.h * 9f / 16f)
        val base = effW / WIDTH
        fun cxFor(sc: Float) = s.w * 0.5f + 0.566f * SweetGiftGrid.PITCH * sc
        var best = SweetGiftGrid(cxFor(base), s.h * 0.50f, base)
        var bestFit = -1f
        var grids = Grids()

        fun tryGrid(g: SweetGiftGrid) = grids.add(g.cx, g.cy, g.scale)
        fun pick() {
            val i = grids.best(s, Native.SWEET, bestFit) { x, y, k -> fit(s, SweetGiftGrid(x, y, k)) }
            if (i >= 0) { best = grids.at.let { SweetGiftGrid(it[i * 3], it[i * 3 + 1], it[i * 3 + 2]) }; bestFit = fit(s, best) }
            grids = Grids()
        }

        // Grov søgning (udvidet nedad på korte/brede skærme som 16:9, tablets og foldables).
        var k = if (s.h < s.w * 1.85f) 0.62f else 0.82f
        while (k <= 1.121f) {
            val sc = base * k
            val cx0 = cxFor(sc)
            var y = s.h * 0.36f
            while (y <= s.h * 0.64f) {
                tryGrid(SweetGiftGrid(cx0, y, sc))
                y += 3f * base
            }
            k += 0.02f
        }
        // Fin-søgning i x, y og skala (0,5 px opløsning).
        pick()
        val c = best
        for (dk in -3..3) for (dy in -6..6) for (dx in -8..8) {
            tryGrid(SweetGiftGrid(c.cx + dx * 0.75f * base, c.cy + dy * 0.75f * base, c.scale * (1f + dk * 0.005f)))
        }
        pick()
        val c2 = best
        for (dk in -2..2) for (dy in -3..3) for (dx in -3..3) {
            tryGrid(SweetGiftGrid(c2.cx + dx * 0.35f * base, c2.cy + dy * 0.35f * base, c2.scale * (1f + dk * 0.002f)))
        }
        pick()
        return best to bestFit
    }

    private fun up(g: SweetGiftGrid, f: Int) = SweetGiftGrid(g.cx * f, g.cy * f, g.scale * f)
    private fun down(g: SweetGiftGrid, f: Int) = SweetGiftGrid(g.cx / f, g.cy / f, g.scale / f)

    private const val WIDTH = 540f
    private const val EDGE_CAP = 45
    private const val SEG_MIN = 10
    private const val LINE_LUM_MAX = 130
    private const val MIN_CLEAR_SEGS = 48
    private const val MIN_FIT = 18f

    private const val FRAME_LUM_MIN = 150
    private const val FRAME_RB_MIN = 25
    private const val FRAME_SPREAD_MAX = 20
    private const val GOLDEN_RB_MIN = 78
    private const val GOLDEN_R_MIN = 220

    private const val PIC_HALF = 27f       // med guldkanten
    private const val PRINT_HALF = 20f     // kun billedet inden for kanten
    private const val PRINT_GRID = 8

    private const val ICON_HALF = 15f
    private const val ICON_GRID = 6
    private const val ICON_SAME = 21f
    private const val ICON_MAX_INTRA = 26f
    private const val ICON_MIN_INTER = 23.5f

    private const val GOLDS = 4
    private val LOCKED_DIFF = -14..8
    private const val BAR_LUM_MIN = 80   // målt: 94-104 normalt, 50-67 trykket ned
    private const val BAR_COLS = 40
    private const val BAR_ROWS = 9
    private const val SAME_DIGIT = 0.80f
    private const val OTHER_DIGIT = 0.65f
    private const val MIN_OTHER_DIGIT = 0.05f

    private const val GATE_WOOD_MIN = 0.62f
    private const val GOLD_SIDE_MIN = 0.15f
    private const val GOLD_EDGE_MIN = 0.18f
}
