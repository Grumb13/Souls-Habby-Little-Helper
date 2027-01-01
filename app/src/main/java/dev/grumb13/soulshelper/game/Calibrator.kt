package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.math.roundToInt

/** Et skærmbillede som ARGB-pixels. Ren Kotlin, så det kan testes uden Android. */
class Pixels(val width: Int, val height: Int, val argb: IntArray, private val room: PictureRoom? = null) {
    internal fun small(target: Float = 270f) = room?.small(this, target) ?: SmallImage(this, target)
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
        val colRuns = IntArray(w); val rowRuns = IntArray(h)
        if (!Native.on || !Native.gapRuns(px.argb, w, h, gapTol, colRuns, rowRuns)) {
            for (x in 0 until w) colRuns[x] = longestRun(h, gapTol) { y -> isGap(px[x, y]) }
            for (y in 0 until h) rowRuns[y] = longestRun(w, gapTol) { x -> isGap(px[x, y]) }
        }
        val xs = lattices(lines(colRuns, minLen, gapTol), effW)
        val ys = lattices(lines(rowRuns, minLen, gapTol), effW)
        var best: BoardGrid? = null
        var bestScore = 0f
        for (a in xs) for (b in ys) {
            if (abs(a.pitch - b.pitch) > a.pitch * 0.04f) continue
            val pitch = (a.pitch + b.pitch) / 2f
            val g = BoardGrid(a.first - pitch / 2f, b.first - pitch / 2f, pitch)
            val s = score(px, g)
            if (s > bestScore && centersFree(px, g)) { bestScore = s; best = g }
        }
        return best?.takeIf { sits(px, it) }
    }

    /** Felternes midte må næsten aldrig være fuge-farve (tillad op til 3 brune/gyldne præmie-midterpixels midt i runden). */
    private fun centersFree(px: Pixels, grid: BoardGrid): Boolean {
        var gapCenters = 0
        for (r in 0 until Board.N) for (c in 0 until Board.N) {
            val x = grid.cx(c).roundToInt()
            val y = grid.cy(r).roundToInt()
            if (x !in 0 until px.width || y !in 0 until px.height) return false
            if (isGap(px[x, y]) && ++gapCenters > 3) return false
        }
        return true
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
    fun verify(px: Pixels, g: BoardGrid): Boolean = mostlyFree(px, g) && coveredPieces(px, g) < Board.N - 1

    /**
     * Ligger noget hen over en hel række eller kolonne (fx spillets besked "You can proceed to the next round")? Svaret er det
     * største antal fugestykker, der mangler mellem felterne i samme række eller kolonne. Målt: højst 3 under forhåndsvisning og
     * animationer, 4 når rækken er dækket.
     */
    internal fun coveredPieces(px: Pixels, g: BoardGrid): Int {
        var worst = 0
        for (side in 0..1) for (line in 0 until Board.N) {
            var gone = 0
            for (k in 1 until Board.N) {
                val gap = (k - 0.5f) * g.pitch
                var hit = 0
                for (i in 0 until PIECE_POINTS) {
                    val along = (line - 0.3f + 0.6f * i / (PIECE_POINTS - 1)) * g.pitch
                    val x = (g.x0 + if (side == 0) gap else along).roundToInt(); val y = (g.y0 + if (side == 0) along else gap).roundToInt()
                    if ((-1..1).any { d -> val xx = if (side == 0) x + d else x; val yy = if (side == 0) y else y + d; xx in 0 until px.width && yy in 0 until px.height && isGap(px[xx, yy]) }) hit++
                }
                if (hit * 2 < PIECE_POINTS) gone++
            }
            worst = maxOf(worst, gone)
        }
        return worst
    }

    private fun mostlyFree(px: Pixels, g: BoardGrid): Boolean {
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
    fun sits(px: Pixels, g: BoardGrid): Boolean = verify(px, g) && !goesOn(px, g) && listOf(0, Board.N).all { k ->
        // Kanten er kun få pixels bred og regnes ud fra de indre fuger, så den må ligge en anelse ved siden af.
        val slack = maxOf(1, (g.pitch * 0.03f).roundToInt())
        val gx = (g.x0 + (k - 0.5f) * g.pitch).roundToInt()
        val gy = (g.y0 + (k - 0.5f) * g.pitch).roundToInt()
        fun at(x: Int, y: Int) = x in 0 until px.width && y in 0 until px.height && isGap(px[x, y])
        fun seen(gap: (Float, Int) -> Boolean) = intArrayOf(-slack, 0, slack).any { d ->
            (0 until EDGE_POINTS).count { gap((it + 0.5f) / EDGE_POINTS, d) } >= EDGE_POINTS * EDGE_SEEN
        }
        seen { u, d -> at(gx + d, (g.top + (g.bottom - g.top) * u).toInt()) } && seen { u, d -> at((g.left + (g.right - g.left) * u).toInt(), gy + d) }
    }

    /**
     * Løber fugerne videre lige uden for kanten? Så er det et udsnit af et større bræt (Sweet Gift er 6×6 i næsten
     * samme farve). Lucky Puzzle har altid et stykke fri baggrund uden for rammen. Er begge sider af fugen i samme
     * farve, er det en ensfarvet baggrund og ikke en fuge. Målt på optagelserne: Lucky Puzzle 0 af 4, Sweet Gift mindst 2.
     */
    private fun goesOn(px: Pixels, g: BoardGrid): Boolean {
        fun gap(x: Float, y: Float) = x >= 0 && y >= 0 && x < px.width && y < px.height && isGap(px[x.toInt(), y.toInt()])
        val aside = g.pitch * 0.25f
        fun runsOn(line: Float, out: (Int) -> Float, down: Boolean): Boolean {
            var seen = 0; var narrow = 0
            for (i in 0 until NEXT_POINTS) {
                fun at(d: Float) = if (down) gap(line + d, out(i)) else gap(out(i), line + d)
                if (!at(0f)) continue
                seen++
                if (!at(-aside) || !at(aside)) narrow++
            }
            return seen >= 3 && narrow >= 2
        }
        for (side in intArrayOf(-1, 1)) {
            var down = 0; var across = 0
            // Fra 0,15 til 0,35 felt uden for kanten.
            val from = (Board.N - 1) / 2f + side * (Board.N / 2f + 0.15f)
            for (k in 1 until Board.N) {
                val line = (k - 0.5f) * g.pitch
                if (runsOn((g.x0 + line).roundToInt().toFloat(), { g.y0 + (from + side * 0.05f * it) * g.pitch }, true)) down++
                if (runsOn((g.y0 + line).roundToInt().toFloat(), { g.x0 + (from + side * 0.05f * it) * g.pitch }, false)) across++
            }
            if (maxOf(down, across) >= 2) return true
        }
        return false
    }

    private const val NEXT_POINTS = 5
    private const val PIECE_POINTS = 13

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

    /** Hvor stor en del af alle 12 linjer (8 fuger og 4 kanter) der ses. Et gitter ét felt forskudt mister en kant og enden af fugerne på tværs. */
    private fun score(px: Pixels, g: BoardGrid): Float {
        var hits = 0
        for (k in 0..Board.N) {
            val gx = (g.x0 + (k - 0.5f) * g.pitch).roundToInt()
            val gy = (g.y0 + (k - 0.5f) * g.pitch).roundToInt()
            for (i in 0 until EDGE_POINTS) {
                val x = (g.left + (g.right - g.left) * (i + 0.5f) / EDGE_POINTS).toInt()
                val y = (g.top + (g.bottom - g.top) * (i + 0.5f) / EDGE_POINTS).toInt()
                if (gx in 0 until px.width && y in 0 until px.height && isGap(px[gx, y])) hits++
                if (x in 0 until px.width && gy in 0 until px.height && isGap(px[x, gy])) hits++
            }
        }
        return hits / (2f * (Board.N + 1) * EDGE_POINTS)
    }

    /** En gruppe af nabo-linjer, der er lange nok. En fuge er smal; et panel i samme farve er bredt. */
    private class Line(val from: Int, val to: Int) {
        val mid get() = (from + to) / 2f
        fun near(at: Float, slack: Float) = at >= from - slack && at <= to + slack
    }

    private fun lines(runs: IntArray, minLen: Int, mergeDist: Int): List<Line> {
        val out = ArrayList<Line>()
        var start = -1
        var last = -1
        for (i in runs.indices) {
            if (runs[i] < minLen) continue
            if (start >= 0 && i - last <= mergeDist) last = i else {
                if (start >= 0) out.add(Line(start, last))
                start = i; last = i
            }
        }
        if (start >= 0) out.add(Line(start, last))
        return out
    }

    /** Hvor de fire indre fuger kan ligge på den ene led: den første fuge og afstanden. */
    private data class Lattice(val first: Float, val pitch: Float)

    /**
     * Alle steder, hvor mindst tre af de fire indre fuger og begge kanter passer med samme afstand. Andre linjer
     * må gerne ligge imellem: paneler under brættet giver lodrette streger i samme farve (SOULS51: kun 6 af 417
     * billeder blev fundet, da de fire skulle følge lige efter hinanden).
     */
    private fun lattices(all: List<Line>, width: Int): List<Lattice> {
        val thin = all.filter { it.to - it.from < width * THIN }
        val out = LinkedHashMap<Pair<Int, Int>, Lattice>()
        for (i in thin.indices) for (j in i + 1 until thin.size) for (m in 1..3) {
            val d = (thin[j].mid - thin[i].mid) / m
            if (d < width * 0.07f || d > width * MAX_PITCH) continue
            for (s in 0..3 - m) {
                val first = thin[i].mid - s * d
                if ((0..3).count { k -> all.any { it.near(first + k * d, d * 0.03f) } } < 3) continue
                if (!all.any { it.near(first - d, d * 0.2f) } || !all.any { it.near(first + 4 * d, d * 0.2f) }) continue
                // Ret ind efter alle de smalle fuger, der passer.
                var n = 0; var sk = 0f; var sm = 0f; var skk = 0f; var skm = 0f
                for (k in 0..3) {
                    val at = thin.map { it.mid }.minBy { abs(it - first - k * d) }
                    if (abs(at - first - k * d) > d * 0.03f) continue
                    n++; sk += k; sm += at - first; skk += k * k; skm += k * (at - first)
                }
                val pitch = (n * skm - sk * sm) / (n * skk - sk * sk)
                val fit = Lattice(first + (sm - pitch * sk) / n, pitch)
                out.putIfAbsent(fit.first.roundToInt() to (fit.pitch * 2).roundToInt(), fit)
            }
        }
        return out.values.toList()
    }

    /** En fuge er omkring 0,4 % af billedbredden. */
    private const val THIN = 0.02f
    /** Lucky Puzzle: 0,102 af billedbredden. Magic Bingo ligner, men har 0,130. */
    private const val MAX_PITCH = 0.118f
}
