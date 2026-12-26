package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.math.roundToInt

/** Et skærmbillede som ARGB-pixels. Ren Kotlin, så det kan testes uden Android. */
class Pixels(val width: Int, val height: Int, val argb: IntArray) {
    operator fun get(x: Int, y: Int) = argb[y * width + x]
}

/**
 * Hvor brættet ligger i ét skærmbillede. Felt (r, c) har centrum i ([x0] + c·[pitch], [y0] + r·[pitch]).
 *
 * Mål fra Marcos skærmbillede (540 px bredt): pitch 55, felt 53×53 inkl. mørk kant, hjørneradius ≈ 7,
 * felt (0,0) i (128, 591). Andre ting (aktuel blok, Hold) findes ved at regne om fra de mål via [refX]/[refY].
 */
data class BoardGrid(val x0: Float, val y0: Float, val pitch: Float) {
    val scale get() = pitch / REF_PITCH
    val tileSize get() = REF_TILE * scale
    val tileRadius get() = REF_RADIUS * scale

    fun cx(c: Int) = x0 + c * pitch
    fun cy(r: Int) = y0 + r * pitch
    fun refX(x: Float) = x0 + (x - REF_X0) * scale
    fun refY(y: Float) = y0 + (y - REF_Y0) * scale

    val left get() = cx(0) - tileSize / 2
    val top get() = cy(0) - tileSize / 2
    val right get() = cx(Board.N - 1) + tileSize / 2
    val bottom get() = cy(Board.N - 1) + tileSize / 2

    companion object {
        const val REF_X0 = 128f
        const val REF_Y0 = 591f
        const val REF_PITCH = 55f
        const val REF_TILE = 53f
        const val REF_RADIUS = 7f
    }
}

/**
 * Finder 5×5-brættet ud fra de lyse fuger mellem felterne: fugerne er lange, lige streger i brættets
 * baggrundsfarve med præcis samme afstand. En popup (Tips, belønninger) dækker brættet og sløre det,
 * så stregerne forsvinder, og så returneres null: værktøjet starter ikke på en forkert skærm.
 */
object Calibrator {
    /**
     * Brættets baggrund/fuge-farve ≈ (104, 90, 72). Farveforhold (divideret med r) gør detektionen
     * robust mod ±25 % lysstyrke, Extra Dim og farveprofiler, uden at overlappe de brune felter (122,91,65).
     */
    private fun isGap(p: Int): Boolean {
        val r = (p shr 16) and 0xff
        val g = (p shr 8) and 0xff
        val b = p and 0xff
        if (r !in 65..150 || r <= g || g <= b) return false
        val rg = (r - g).toFloat() / r
        val gb = (g - b).toFloat() / r
        val rb = (r - b).toFloat() / r
        return rg in 0.08f..0.21f && gb in 0.11f..0.25f && rb in 0.21f..0.43f
    }

    fun find(px: Pixels, minFrac: Float = MIN_RUN_FRAC): BoardGrid? {
        val w = px.width
        val h = px.height
        val effW = minOf(w, (h * 9f / 16f).toInt()).coerceAtLeast(1)
        val minLen = (effW * minFrac).toInt()
        val gapTol = maxOf(2, Math.round(effW / 270f))
        val colRuns = IntArray(w) { x -> longestRun(h, gapTol) { y -> isGap(px[x, y]) } }
        val rowRuns = IntArray(h) { y -> longestRun(w, gapTol) { x -> isGap(px[x, y]) } }
        val xs = bestFour(centers(colRuns, minLen, gapTol), effW) ?: return null
        val ys = bestFour(centers(rowRuns, minLen, gapTol), effW) ?: return null
        val px1 = (xs.last() - xs.first()) / 3f
        val py1 = (ys.last() - ys.first()) / 3f
        if (abs(px1 - py1) > px1 * 0.04f) return null
        val pitch = (px1 + py1) / 2f
        val grid = BoardGrid(xs.first() - pitch / 2f, ys.first() - pitch / 2f, pitch)
        // Felternes midte må næsten aldrig være fuge-farve (tillad op til 3 brune/gyldne præmie-midterpixels midt i runden).
        var gapCenters = 0
        for (r in 0 until Board.N) for (c in 0 until Board.N) {
            val x = grid.cx(c).roundToInt()
            val y = grid.cy(r).roundToInt()
            if (x !in 0 until w || y !in 0 until h) return null
            if (isGap(px[x, y]) && ++gapCenters > 3) return null
        }
        return grid
    }

    /**
     * Hurtigt tjek under kørsel: ligger brættet stadig dér, og er det frit? Vi kigger på de 8 indre fuger.
     * En popup slører og mørkner dem. En gennemsigtig blok-forhåndsvisning dækker kun nogle af dem.
     *
     * Hver fuge deles i en første og en anden halvdel (16 stykker). Et stykke er frit, når mindst
     * halvdelen af dets prøver ligner fugen. Kræver 10 af 16 frie stykker og i alt mindst halvdelen:
     * en forhåndsvisning (et kryds/2×2 lidt større end et felt dræber 4-6 stykker) går igennem,
     * et halvt dækket bræt (ca. 8 frie) og popups (0 frie) ikke.
     */
    fun verify(px: Pixels, g: BoardGrid): Boolean {
        val hit = IntArray(SEGMENTS); val total = IntArray(SEGMENTS)
        val step = (g.pitch / 6f).coerceAtLeast(1f)
        val len = g.bottom - g.top
        for (k in 1 until Board.N) {
            val gx = (g.x0 + (k - 0.5f) * g.pitch).roundToInt()
            val gy = (g.y0 + (k - 0.5f) * g.pitch).roundToInt()
            // Gå langs fugen, men spring over krydsene, hvor felternes runde hjørner gør fugen bredere.
            var u = g.tileRadius
            while (u < len - g.tileRadius) {
                val y = (g.top + u).toInt()
                val x = (g.left + u).toInt()
                val half = if (u < len / 2) 0 else 1
                val sv = (k - 1) * 4 + half; val sh = (k - 1) * 4 + 2 + half
                if (gx in 0 until px.width && y in 0 until px.height) { total[sv]++; if (isGap(px[gx, y])) hit[sv]++ }
                if (x in 0 until px.width && gy in 0 until px.height) { total[sh]++; if (isGap(px[x, gy])) hit[sh]++ }
                u += step
            }
        }
        val all = total.sum(); val hits = hit.sum()
        val freeSegments = (0 until SEGMENTS).count { total[it] > 0 && hit[it] * 2 >= total[it] }
        return all > 0 && hits * 2 >= all && freeSegments >= MIN_FREE_SEGMENTS
    }

    /**
     * Strengere end [verify]: brættets fire yderkanter skal også ses. Et gitter præcis ét felt forskudt rammer stadig
     * nok fuger til [verify], så det her kræves, før en kalibrering gemmes eller genbruges.
     */
    fun sits(px: Pixels, g: BoardGrid): Boolean = verify(px, g) && listOf(0, Board.N).all { k ->
        val gx = (g.x0 + (k - 0.5f) * g.pitch).toInt()
        val gy = (g.y0 + (k - 0.5f) * g.pitch).toInt()
        fun seen(gap: (Float) -> Boolean) = (0 until EDGE_POINTS).count { gap((it + 0.5f) / EDGE_POINTS) } >= EDGE_POINTS * EDGE_SEEN
        fun at(x: Int, y: Int) = x in 0 until px.width && y in 0 until px.height && isGap(px[x, y])
        seen { at(gx, (g.top + (g.bottom - g.top) * it).toInt()) } && seen { at((g.left + (g.right - g.left) * it).toInt(), gy) }
    }

    /** En fuge skal være en ubrudt streg så lang (andel af billedbredden). 0,40 fandt brættet på 50 af 141
     *  billeder fra en rigtig optagelse (glimmer og komprimering bryder fugerne), 0,20 på 102, uden fejlfund. */
    private const val MIN_RUN_FRAC = 0.20f
    private const val SEGMENTS = 16
    private const val MIN_FREE_SEGMENTS = 10
    private const val EDGE_POINTS = 100
    /** Målt på seks skærmbilleder: de rigtige kanter giver 52-100 %, linjen ét felt udenfor højst 27 %. */
    private const val EDGE_SEEN = 0.4f

    /** Længste sammenhængende stræk, hvor små huller på op til [maxMiss] px tolereres (antialiasing). */
    private inline fun longestRun(n: Int, maxMiss: Int, hit: (Int) -> Boolean): Int {
        var best = 0
        var cur = 0
        var miss = 0
        for (i in 0 until n) {
            if (hit(i)) { cur += 1 + miss; miss = 0 } else if (cur > 0 && miss < maxMiss) miss++ else { cur = 0; miss = 0 }
            if (cur > best) best = cur
        }
        return best
    }

    /** Midten af hver gruppe af nabo-linjer, der er lange nok. */
    private fun centers(runs: IntArray, minLen: Int, mergeDist: Int): List<Float> {
        val out = ArrayList<Float>()
        var start = -1
        var last = -1
        for (i in runs.indices) {
            if (runs[i] < minLen) continue
            if (start >= 0 && i - last <= mergeDist) last = i else {
                if (start >= 0) out.add((start + last) / 2f)
                start = i; last = i
            }
        }
        if (start >= 0) out.add((start + last) / 2f)
        return out
    }

    /**
     * De 4 indre fuger: 4 på hinanden følgende linjer med (næsten) samme afstand, OG en kant (brættets
     * ramme) cirka én afstand før og efter. Rammen har samme farve, så uden det krav kan valget
     * forskydes én række.
     */
    private fun bestFour(lines: List<Float>, width: Int): List<Float>? {
        var best: List<Float>? = null
        var bestDev = Float.MAX_VALUE
        for (i in 1..lines.size - 5) {
            val q = lines.subList(i, i + 4)
            val d = (q[3] - q[0]) / 3f
            if (d < width * 0.07f || d > width * 0.15f) continue
            val before = q[0] - lines[i - 1]
            val after = lines[i + 4] - q[3]
            if (before !in d * 0.85f..d * 1.2f || after !in d * 0.85f..d * 1.2f) continue
            val dev = (0 until 3).maxOf { abs(q[it + 1] - q[it] - d) } / d
            if (dev < bestDev) { bestDev = dev; best = q }
        }
        return if (bestDev <= 0.03f) best else null
    }
}
