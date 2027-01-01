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
 * Mål fra et skærmbillede (540 px bredt): pitch 55, felt 53×53 inkl. mørk kant, hjørneradius ≈ 7,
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
    fun find(px: Pixels, minFrac: Float = MIN_RUN_FRAC): BoardGrid? {
        val w = px.width
        val h = px.height
        val effW = minOf(w, (h * SCREEN_ASPECT_W / SCREEN_ASPECT_H).toInt()).coerceAtLeast(1)
        val minLen = (effW * minFrac).toInt()
        val gapTol = maxOf(2, Math.round(effW / SMALL_TARGET_WIDTH))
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
            if (abs(a.pitch - b.pitch) > a.pitch * PITCH_TOLERANCE) continue
            val pitch = (a.pitch + b.pitch) / 2f
            val g = BoardGrid(a.first - pitch / 2f, b.first - pitch / 2f, pitch)
            val s = score(px, g)
            if (s > bestScore && centersFree(px, g)) { bestScore = s; best = g }
        }
        return best?.takeIf { sits(px, it) }
    }

    /**
     * Felternes midte må næsten aldrig være fuge-farve (tillad op til 3 brune/gyldne præmie-midterpixels midt i
     * runden).
     */
    private fun centersFree(px: Pixels, grid: BoardGrid): Boolean {
        var gapCenters = 0
        var ok = true
        for (t in 0 until Board.N * Board.N) {
            val x = grid.cx(t % Board.N).roundToInt()
            val y = grid.cy(t / Board.N).roundToInt()
            var bad = x !in 0 until px.width || y !in 0 until px.height
            if (!bad) bad = isGap(px[x, y]) && ++gapCenters > MAX_GAP_CENTERS
            if (bad) { ok = false; break }
        }
        return ok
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
     * Ligger noget hen over en hel række eller kolonne (fx spillets besked "You can proceed to the next round")? Svaret
     * er det
     * største antal fugestykker, der mangler mellem felterne i samme række eller kolonne. Målt: højst 3 under
     * forhåndsvisning og
     * animationer, 4 når rækken er dækket.
     */
    internal fun coveredPieces(px: Pixels, g: BoardGrid): Int {
        var worst = 0
        for (side in 0..1) for (line in 0 until Board.N) {
            worst = maxOf(worst, CalibratorLines.gapPiecesMissing(px, g, side, line))
        }
        return worst
    }

    private fun mostlyFree(px: Pixels, g: BoardGrid): Boolean {
        val hit = IntArray(SEGMENTS); val total = IntArray(SEGMENTS)
        val step = (g.pitch / SEGMENT_STEP_DIVISOR).coerceAtLeast(1f)
        val len = g.bottom - g.top
        for (k in 1 until Board.N) {
            val gx = (g.x0 + (k - HALF_TILE) * g.pitch).roundToInt()
            val gy = (g.y0 + (k - HALF_TILE) * g.pitch).roundToInt()
            // Gå langs fugen, men spring over krydsene, hvor felternes runde hjørner gør fugen bredere.
            var u = g.tileRadius
            while (u < len - g.tileRadius) {
                val y = (g.top + u).toInt()
                val x = (g.left + u).toInt()
                val half = if (u < len / HALF_SEGMENTS) 0 else 1
                val sv = (k - 1) * SEGMENTS_PER_GAP + half
                val sh = (k - 1) * SEGMENTS_PER_GAP + 2 + half
                val vertical = CalibratorLines.gapSample(px, gx, y)
                val horizontal = CalibratorLines.gapSample(px, x, gy)
                total[sv] += (vertical + 1).coerceAtMost(1); hit[sv] += maxOf(0, vertical)
                total[sh] += (horizontal + 1).coerceAtMost(1); hit[sh] += maxOf(0, horizontal)
                u += step
            }
        }
        val all = total.sum(); val hits = hit.sum()
        val freeSegments = (0 until SEGMENTS).count { total[it] > 0 && hit[it] * HALF_DIVISOR >= total[it] }
        return all > 0 && hits * HALF_DIVISOR >= all && freeSegments >= MIN_FREE_SEGMENTS
    }

    /**
     * Strengere end [verify]: brættets fire yderkanter skal også ses. Et gitter præcis ét felt forskudt rammer stadig
     * nok fuger til [verify], så det her kræves, før en kalibrering gemmes eller genbruges.
     */
    fun sits(px: Pixels, g: BoardGrid): Boolean = verify(px, g) && !goesOn(px, g) && listOf(0, Board.N).all { k ->
        // Kanten er kun få pixels bred og regnes ud fra de indre fuger, så den må ligge en anelse ved siden af.
        val slack = maxOf(1, (g.pitch * EDGE_SLACK_FRAC).roundToInt())
        val gx = (g.x0 + (k - HALF_TILE) * g.pitch).roundToInt()
        val gy = (g.y0 + (k - HALF_TILE) * g.pitch).roundToInt()
        fun at(x: Int, y: Int) = x in 0 until px.width && y in 0 until px.height && isGap(px[x, y])
        fun seen(gap: (Float, Int) -> Boolean) = intArrayOf(-slack, 0, slack).any { d ->
            (0 until EDGE_POINTS).count { gap((it + SAMPLE_HALF) / EDGE_POINTS, d) } >=
                EDGE_POINTS * EDGE_SEEN
        }
        seen { u, d ->
            at(gx + d, (g.top + (g.bottom - g.top) * u).toInt())
        } && seen { u, d -> at((g.left + (g.right - g.left) * u).toInt(), gy + d) }
    }

    /**
     * Løber fugerne videre lige uden for kanten? Så er det et udsnit af et større bræt (Sweet Gift er 6×6 i næsten
     * samme farve). Lucky Puzzle har altid et stykke fri baggrund uden for rammen. Er begge sider af fugen i samme
     * farve, er det en ensfarvet baggrund og ikke en fuge. Målt på optagelserne: Lucky Puzzle 0 af 4, Sweet Gift mindst
     * 2.
     */
    private fun goesOn(px: Pixels, g: BoardGrid): Boolean {
        for (side in intArrayOf(-1, 1)) {
            var down = 0; var across = 0
            // Fra 0,15 til 0,35 felt uden for kanten.
            val from = (Board.N - 1) / CENTER_DIVISOR + side * (Board.N / CENTER_DIVISOR + EDGE_OUTSIDE_FRAC)
            val step = side * EDGE_STEP_FRAC
            for (k in 1 until Board.N) {
                val line = (k - HALF_TILE) * g.pitch
                val lineX = (g.x0 + line).roundToInt().toFloat()
                if (CalibratorLines.runCounts(px, AxisScan(lineX, g.y0, from, step, g.pitch), true)) down++
                val lineY = (g.y0 + line).roundToInt().toFloat()
                if (CalibratorLines.runCounts(px, AxisScan(lineY, g.x0, from, step, g.pitch), false)) across++
            }
            if (maxOf(down, across) >= MIN_SIDE_RUNS) return true
        }
        return false
    }
    /**
     * Hvor stor en del af alle 12 linjer (8 fuger og 4 kanter) der ses. Et gitter ét felt forskudt mister en kant og
     * enden af fugerne på tværs.
     */
    private fun score(px: Pixels, g: BoardGrid): Float {
        var hits = 0
        for (k in 0..Board.N) {
            val gx = (g.x0 + (k - HALF_TILE) * g.pitch).roundToInt()
            val gy = (g.y0 + (k - HALF_TILE) * g.pitch).roundToInt()
            for (i in 0 until EDGE_POINTS) {
                val x = (g.left + (g.right - g.left) * (i + SAMPLE_HALF) / EDGE_POINTS).toInt()
                val y = (g.top + (g.bottom - g.top) * (i + SAMPLE_HALF) / EDGE_POINTS).toInt()
                if (gx in 0 until px.width && y in 0 until px.height && isGap(px[gx, y])) hits++
                if (x in 0 until px.width && gy in 0 until px.height && isGap(px[x, gy])) hits++
            }
        }
        return hits / (TWO_F * (Board.N + 1) * EDGE_POINTS)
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

    /**
     * Alle steder, hvor mindst tre af de fire indre fuger og begge kanter passer med samme afstand. Andre linjer
     * må gerne ligge imellem: paneler under brættet giver lodrette streger i samme farve (SOULS51: kun 6 af 417
     * billeder blev fundet, da de fire skulle følge lige efter hinanden).
     */
    private fun lattices(all: List<Line>, width: Int): List<Lattice> {
        val thin = all.filter { it.to - it.from < width * THIN }
        val out = LinkedHashMap<Pair<Int, Int>, Lattice>()
        val search = LatticeSearch(all, thin, out, width)
        for (i in thin.indices) for (j in i + 1 until thin.size) for (m in 1..LAST_GAP_INDEX) {
            search.run(i, j, m)
        }
        return out.values.toList()
    }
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
/** En fuge er omkring 0,4 % af billedbredden. */
private const val THIN = 0.02f
/** Lucky Puzzle: 0,102 af billedbredden. Magic Bingo ligner, men har 0,130. */
private const val MAX_PITCH = 0.118f
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val BYTE_MASK = 0xff
private const val GAP_R_MIN = 65
private const val GAP_R_MAX = 150
private const val GAP_RG_MIN = 0.08f
private const val GAP_RG_MAX = 0.21f
private const val GAP_GB_MIN = 0.11f
private const val GAP_GB_MAX = 0.25f
private const val GAP_RB_MIN = 0.21f
private const val GAP_RB_MAX = 0.43f
private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val SMALL_TARGET_WIDTH = 270f
private const val PITCH_TOLERANCE = 0.04f
private const val MAX_GAP_CENTERS = 3
private const val HALF_TILE = 0.5f
private const val SAMPLE_HALF = 0.5f
private const val PIECE_START = -0.3f
private const val PIECE_SPAN = 0.6f
private const val SEGMENT_STEP_DIVISOR = 6f
private const val SEGMENTS_PER_GAP = 4
private const val EDGE_SLACK_FRAC = 0.03f
private const val ASIDE_FRACTION = 0.25f
private const val MIN_SEEN_POINTS = 3
private const val CENTER_DIVISOR = 2f
private const val EDGE_OUTSIDE_FRAC = 0.15f
private const val EDGE_STEP_FRAC = 0.05f
private const val MIN_LATTICE_PITCH = 0.07f
private const val LAST_GAP_INDEX = 3
private const val PITCH_FIT_TOL = 0.03f
private const val EDGE_PITCH_TOL = 0.2f
private const val HALF_DIVISOR = 2
private const val HALF_SEGMENTS = 2
private const val MIN_NARROW_POINTS = 2
private const val MIN_SIDE_RUNS = 2
private const val TWO_F = 2f
private const val MIN_LATTICE_MATCHES = 3
private const val LATTICE_END_INDEX = 4
private const val PITCH_SCALE = 2

/**
 * Brættets baggrund/fuge-farve ≈ (104, 90, 72). Farveforhold (divideret med r) gør detektionen
 * robust mod ±25 % lysstyrke, Extra Dim og farveprofiler, uden at overlappe de brune felter (122,91,65).
 */
private fun isGap(p: Int): Boolean {
    val r = (p shr RED_SHIFT) and BYTE_MASK
    val g = (p shr GREEN_SHIFT) and BYTE_MASK
    val b = p and BYTE_MASK
    if (r !in GAP_R_MIN..GAP_R_MAX || r <= g || g <= b) return false
    val rg = (r - g).toFloat() / r
    val gb = (g - b).toFloat() / r
    val rb = (r - b).toFloat() / r
    return rg in GAP_RG_MIN..GAP_RG_MAX && gb in GAP_GB_MIN..GAP_GB_MAX &&
        rb in GAP_RB_MIN..GAP_RB_MAX
}

/** Længste sammenhængende stræk, hvor små huller på op til [maxMiss] px tolereres (antialiasing). */
private inline fun longestRun(n: Int, maxMiss: Int, hit: (Int) -> Boolean): Int {
    var best = 0
    var cur = 0
    var miss = 0
    for (i in 0 until n) {
        if (hit(i)) {
            cur += 1 + miss
            miss = 0
        } else if (cur > 0 && miss < maxMiss) miss++ else { cur = 0; miss = 0 }
        if (cur > best) best = cur
    }
    return best
}

/** En gruppe af nabo-linjer, der er lange nok. En fuge er smal; et panel i samme farve er bredt. */
private class Line(val from: Int, val to: Int) {
    val mid get() = (from + to) / 2f
    fun near(at: Float, slack: Float) = at >= from - slack && at <= to + slack
}

/** Hvor de fire indre fuger kan ligge på den ene led: den første fuge og afstanden. */
private data class Lattice(val first: Float, val pitch: Float)

/** Punkterne i forlængelse af en fuge: [line] på tværs, og [from] + n × [step] felter langs den fra [origin]. */
private class AxisScan(val line: Float, val origin: Float, val from: Float, val step: Float, val pitch: Float)

private object CalibratorLines {
    /** -1 uden for billedet, ellers 1 når punktet har fugens farve, og 0 når det ikke har. */
    fun gapSample(px: Pixels, x: Int, y: Int): Int {
        if (x !in 0 until px.width || y !in 0 until px.height) return -1
        return if (isGap(px[x, y])) 1 else 0
    }

    /** Har punktet eller en af dets to naboer på tværs af fugen fugens farve? */
    private fun pieceHit(px: Pixels, x: Int, y: Int, side: Int): Boolean {
        for (d in -1..1) {
            val xx = if (side == 0) x + d else x
            val yy = if (side == 0) y else y + d
            if (xx in 0 until px.width && yy in 0 until px.height && isGap(px[xx, yy])) return true
        }
        return false
    }

    /** Hvor mange af fugestykkerne langs én række eller søjle, der ikke kan ses. */
    fun gapPiecesMissing(px: Pixels, g: BoardGrid, side: Int, line: Int): Int {
        var gone = 0
        for (k in 1 until Board.N) {
            val gap = (k - HALF_TILE) * g.pitch
            var hit = 0
            for (i in 0 until PIECE_POINTS) {
                val along = (line + PIECE_START + PIECE_SPAN * i / (PIECE_POINTS - 1)) * g.pitch
                val x = (g.x0 + if (side == 0) gap else along).roundToInt()
                val y = (g.y0 + if (side == 0) along else gap).roundToInt()
                if (pieceHit(px, x, y, side)) hit++
            }
            if (hit * HALF_DIVISOR < PIECE_POINTS) gone++
        }
        return gone
    }

    private fun gapPoint(px: Pixels, x: Float, y: Float): Boolean {
        val insideX = x >= 0 && x < px.width
        val insideY = y >= 0 && y < px.height
        return insideX && insideY && isGap(px[x.toInt(), y.toInt()])
    }

    private fun runAt(px: Pixels, line: Float, at: Float, d: Float, down: Boolean): Boolean =
        if (down) gapPoint(px, line + d, at) else gapPoint(px, at, line + d)

    /** Løber fugen videre her, og er den smal (en anden farve på mindst én side)? */
    fun runCounts(px: Pixels, scan: AxisScan, down: Boolean): Boolean {
        val aside = scan.pitch * ASIDE_FRACTION
        var seen = 0; var narrow = 0
        for (i in 0 until NEXT_POINTS) {
            val at = scan.origin + (scan.from + scan.step * i) * scan.pitch
            if (!runAt(px, scan.line, at, 0f, down)) continue
            seen++
            if (!runAt(px, scan.line, at, -aside, down) || !runAt(px, scan.line, at, aside, down)) narrow++
        }
        return seen >= MIN_SEEN_POINTS && narrow >= MIN_NARROW_POINTS
    }
}

/** Passer mindst tre af de fire indre fuger? */
private fun latticeHasSupport(all: List<Line>, first: Float, d: Float): Boolean =
    (0..LAST_GAP_INDEX).count { k -> all.any { it.near(first + k * d, d * PITCH_FIT_TOL) } } >= MIN_LATTICE_MATCHES

/** Er begge kanter der? */
private fun latticeHasEdges(all: List<Line>, first: Float, d: Float): Boolean =
    all.any { it.near(first - d, d * EDGE_PITCH_TOL) } &&
        all.any { it.near(first + LATTICE_END_INDEX * d, d * EDGE_PITCH_TOL) }

/** Retter ind efter alle de smalle fuger, der passer. */
private fun refinedLattice(thin: List<Line>, first: Float, d: Float): Lattice {
    var n = 0; var sk = 0f; var sm = 0f; var skk = 0f; var skm = 0f
    for (k in 0..LAST_GAP_INDEX) {
        val at = thin.map { it.mid }.minBy { abs(it - first - k * d) }
        if (abs(at - first - k * d) > d * PITCH_FIT_TOL) continue
        n++; sk += k; sm += at - first; skk += k * k; skm += k * (at - first)
    }
    val pitch = (n * skm - sk * sm) / (n * skk - sk * sk)
    return Lattice(first + (sm - pitch * sk) / n, pitch)
}

private class LatticeSearch(
    val all: List<Line>,
    val thin: List<Line>,
    val out: MutableMap<Pair<Int, Int>, Lattice>,
    val width: Int
) {
    fun run(i: Int, j: Int, m: Int) {
        val d = (thin[j].mid - thin[i].mid) / m
        if (d < width * MIN_LATTICE_PITCH || d > width * MAX_PITCH) return
        for (s in 0..LAST_GAP_INDEX - m) {
            val first = thin[i].mid - s * d
            if (latticeHasSupport(all, first, d) && latticeHasEdges(all, first, d)) {
                val fit = refinedLattice(thin, first, d)
                out.putIfAbsent(fit.first.roundToInt() to (fit.pitch * PITCH_SCALE).roundToInt(), fit)
            }
        }
    }
}
