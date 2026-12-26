package dev.grumb13.soulshelper.game

/**
 * Mimic Capture: 7×7 sekskantede felter, hvor hver anden kolonne sidder et halvt felt lavere. Efter hver bombe hopper
 * mimic'en ét felt ad en korteste vej mod kanten. Er der flere lige korte veje, ved vi ikke, hvilken den tager.
 * Pladen er en bitmaske: bit (række × 7 + kolonne) er sat, når feltet findes endnu.
 */
object Mimic {
    const val N = 7
    const val CELLS = N * N
    const val ALL = (1L shl CELLS) - 1
    const val BOMBS = 10
    /** Så mange felter mangler, når en plade begynder (set på alle plader, vi har billeder af). */
    const val HOLES = 14

    private val near = LongArray(CELLS) { i ->
        val r = i / N; val c = i % N; val low = c % 2
        listOf(r - 1 to c, r + 1 to c, r - 1 + low to c - 1, r + low to c - 1, r - 1 + low to c + 1, r + low to c + 1)
            .filter { (y, x) -> y in 0 until N && x in 0 until N }.fold(0L) { m, (y, x) -> m or bit(y * N + x) }
    }
    val EDGE: Long = (0 until CELLS).filter { it / N == 0 || it / N == N - 1 || it % N == 0 || it % N == N - 1 }.fold(0L) { m, i -> m or bit(i) }

    fun bit(i: Int) = 1L shl i
    private inline fun each(mask: Long, f: (Int) -> Unit) { var m = mask; while (m != 0L) { f(java.lang.Long.numberOfTrailingZeros(m)); m = m and (m - 1) } }
    private fun size(m: Long) = java.lang.Long.bitCount(m)
    private fun around(m: Long): Long { var r = 0L; each(m) { r = r or near[it] }; return r }

    fun bombsLeft(open: Long) = BOMBS - (CELLS - size(open) - HOLES)

    /** De felter, mimic'en kan nå. */
    fun reach(open: Long, at: Int): Long {
        var seen = bit(at); var front = seen
        while (front != 0L) { front = around(front) and open and seen.inv(); seen = seen or front }
        return seen
    }

    /** Alle de felter, mimic'en kan finde på at hoppe til nu. 0: den er fanget. */
    fun hops(open: Long, at: Int): Long {
        var ring = EDGE and open; var seen = ring
        if (ring and bit(at) != 0L) return 0L
        while (ring != 0L) {
            if (ring and near[at] != 0L) return ring and near[at]
            ring = around(ring) and open and seen.inv(); seen = seen or ring
        }
        return 0L
    }

    /**
     * Bomb [cell]. [area]: antal felter i indhegningen. [chance]: 1 når planen holder, uanset hvilken af de lige
     * korte veje mimic'en vælger; ellers sandsynligheden, hvis den vælger tilfældigt. [bombs]: bomber planen bruger.
     */
    data class Advice(val cell: Int, val area: Int, val chance: Float, val bombs: Int, val walls: Long)

    private class Pen(val inside: Long, val walls: Long)

    /**
     * Størst mulige indhegning, der er sikker. Findes der ingen sikker, tages den med størst chance.
     * Null: mimic'en er fanget, sluppet væk, eller der er intet at gøre.
     */
    fun advise(open: Long, at: Int, bombs: Int = bombsLeft(open), cancelled: () -> Boolean = { false }): Advice? {
        if (bombs <= 0 || EDGE and bit(at) != 0L || hops(open, at) == 0L) return null
        val pens = ArrayList<Pen>()
        pens(open, bit(at), 0L, bombs, pens, cancelled)
        if (cancelled()) return null
        pens.sortWith(compareByDescending<Pen> { size(it.inside) }.thenBy { size(it.walls) })
        for (p in pens) {
            if (cancelled()) return null
            val cell = safeOrder(open, p.walls, at, HashMap(), cancelled)
            if (cell >= 0) return Advice(cell, size(p.inside), 1f, size(p.walls), p.walls)
        }
        // Adaptiv 1-træks sikker plan: ét første bombefelt, hvor hvert muligt hop bagefter har sin egen sikre indhegning.
        if (bombs > 1) adaptiveSafe(open, at, bombs, pens, cancelled)?.let { return it }
        // Ingen sikker plan: afprøv en blanding af største indhegninger og indhegninger med færrest vægge.
        val fewWalls = pens.sortedWith(compareBy<Pen> { size(it.walls) }.thenByDescending { size(it.inside) })
        val seenWalls = HashSet<Long>(TRY)
        val pool = ArrayList<Pen>(TRY)
        for (p in pens.take(TRY / 2)) if (seenWalls.add(p.walls)) pool += p
        for (p in fewWalls) {
            if (pool.size >= TRY) break
            if (seenWalls.add(p.walls)) pool += p
        }
        var best: Advice? = null
        for (p in pool) {
            if (cancelled()) return null
            val o = Odds(open, cancelled); val v = o.of(p.walls, at)
            if (cancelled()) return null
            if (v > (best?.chance ?: 0f)) best = Advice(o.first(p.walls, at), size(p.inside), v, size(p.walls), p.walls)
        }
        return best
    }

    /**
     * Leder efter ét bombefelt, hvor hvert muligt Mimic-hop bagefter har en 100 % sikker fast indhegning
     * med [bombs] - 1 bomber. Finder sikre, adaptive planer, hvor to forskellige hop kræver to forskellige indhegninger.
     * Blødt tidsbudget gælder kun mellem ydre kandidater, så ethvert returneret hop er 100 % garanteret på tur 2.
     */
    private fun adaptiveSafe(open: Long, at: Int, bombs: Int, pens: List<Pen>, cancelled: () -> Boolean): Advice? {
        var candidates = 0L
        for (p in pens) candidates = candidates or p.walls
        candidates = candidates and bit(at).inv()
        val deadline = System.nanoTime() + ADAPTIVE_BUDGET_NS
        var bestCell = -1; var bestArea = 0; var bestBombs = bombs; var bestWalls = 0L
        each(candidates) { b ->
            if (cancelled()) return null
            if (bestCell >= 0 && System.nanoTime() > deadline) return@each
            val o = open and bit(b).inv()
            val h = hops(o, at)
            if (h and EDGE != 0L) return@each
            if (h == 0L) {
                val area = size(reach(o, at))
                if (area > bestArea) { bestCell = b; bestArea = area; bestBombs = 1; bestWalls = bit(b) }
                return@each
            }
            var minArea = Int.MAX_VALUE; var maxBombs = 1; var ok = true
            each(h) { n ->
                if (cancelled()) return null
                if (!ok) return@each
                val sub = bestFixedSafe(o, n, bombs - 1, bestArea, cancelled)
                if (sub == null) { ok = false; return@each }
                if (sub.area < minArea) minArea = sub.area
                if (sub.bombs + 1 > maxBombs) maxBombs = sub.bombs + 1
            }
            if (ok && minArea > bestArea) { bestCell = b; bestArea = minArea; bestBombs = maxBombs; bestWalls = bit(b) }
        }
        return if (bestCell >= 0) Advice(bestCell, bestArea, 1f, bestBombs, bestWalls) else null
    }

    /** Største 100 % sikre faste indhegning med areal > [minArea] fra ([open], [at]) med højst [bombs] bomber, eller null. */
    private fun bestFixedSafe(open: Long, at: Int, bombs: Int, minArea: Int, cancelled: () -> Boolean): Advice? {
        if (bombs <= 0 || EDGE and bit(at) != 0L) return null
        if (hops(open, at) == 0L) {
            val area = size(reach(open, at))
            return if (area > minArea) Advice(-1, area, 1f, 0, 0L) else null
        }
        val sub = ArrayList<Pen>()
        pens(open, bit(at), 0L, bombs, sub, cancelled)
        if (cancelled()) return null
        sub.sortWith(compareByDescending<Pen> { size(it.inside) }.thenBy { size(it.walls) })
        for (p in sub) {
            if (cancelled() || size(p.inside) <= minArea) return null
            val cell = safeOrder(open, p.walls, at, HashMap(), cancelled)
            if (cell >= 0) return Advice(cell, size(p.inside), 1f, size(p.walls), p.walls)
        }
        return null
    }

    /**
     * Alle indhegninger omkring [inside] med højst [max] vægge: hvert nabofelt er enten væg eller med indenfor.
     * Tabsfri pruning: ved fuldt vægbudget (size(w) == max) fyldes hele indersiden direkte uden 2^k døde grene,
     * og der forgrenes først på feltet med flest åbne kant-naboer, så over-budget-grene dør nær roden.
     */
    private fun pens(open: Long, inside: Long, walls: Long, max: Int, out: MutableList<Pen>, cancelled: () -> Boolean) {
        if (cancelled() || out.size >= MAX_PENS) return
        val next = around(inside) and open and inside.inv() and walls.inv()
        val w = walls or (next and EDGE)            // et kantfelt kan ikke være indenfor
        val wn = size(w)
        if (wn > max) return
        val free = next and EDGE.inv()
        if (free == 0L) { out += Pen(inside, w); return }
        if (wn == max) {
            // Ingen vægge tilbage: resten af komponenten SKAL med indenfor uden at røre kanten.
            var cur = inside or free
            var front = free
            while (front != 0L) {
                val expand = around(front) and open and cur.inv() and w.inv()
                if (expand and EDGE != 0L) return
                cur = cur or expand
                front = expand
            }
            out += Pen(cur, w)
            return
        }
        // Vælg det frie felt med flest åbne kant-naboer først (giver ca. 4,5× færre rekursionsnoder).
        var bestBit = java.lang.Long.lowestOneBit(free)
        var bestEdge = -1
        var m = free
        while (m != 0L) {
            val idx = java.lang.Long.numberOfTrailingZeros(m)
            val bit = 1L shl idx
            m = m xor bit
            val e = size(near[idx] and open and EDGE and w.inv())
            if (e > bestEdge) { bestEdge = e; bestBit = bit; if (e >= 3) break }
        }
        pens(open, inside or bestBit, w, max, out, cancelled)
        pens(open, inside, w or bestBit, max, out, cancelled)
    }

    /** Første bombe i en rækkefølge, der lukker [left], uanset hvordan mimic'en hopper. -1: findes ikke. */
    private fun safeOrder(open: Long, left: Long, at: Int, seen: HashMap<Long, Int>, cancelled: () -> Boolean): Int {
        if (cancelled()) return -1
        if (left == 0L) return if (hops(open, at) == 0L) 0 else -1
        return seen.getOrPut(left * CELLS + at) {
            each(left and bit(at).inv()) { b ->
                if (cancelled()) return@getOrPut -1
                val o = open and bit(b).inv(); val rest = left and bit(b).inv()
                val h = hops(o, at)
                var ok = h and EDGE == 0L
                if (ok && h == 0L) return@getOrPut b
                if (ok) each(h) { n -> if (ok && safeOrder(o, rest, n, seen, cancelled) < 0) ok = false }
                if (ok) return@getOrPut b
            }
            -1
        }
    }

    /** Chancen for at nå at lukke, når mimic'en vælger tilfældigt mellem lige korte veje. */
    private class Odds(private val start: Long, private val cancelled: () -> Boolean) {
        private val seen = HashMap<Long, Float>()
        private var walls = 0L
        private var steps = 0
        fun of(left: Long, at: Int): Float { walls = left; return value(left, at) }

        private fun value(left: Long, at: Int): Float {
            if ((++steps and 0xff) == 0 && cancelled()) return 0f
            val open = start and (walls and left.inv()).inv()
            if (EDGE and bit(at) != 0L) return 0f
            if (left == 0L) return if (hops(open, at) == 0L) 1f else 0f
            return seen.getOrPut(left * CELLS + at) { var v = 0f; each(left and bit(at).inv()) { v = maxOf(v, after(left, at, it)) }; v }
        }

        private fun after(left: Long, at: Int, b: Int): Float {
            val rest = left and bit(b).inv()
            val h = hops(start and (walls and rest.inv()).inv(), at)
            if (h == 0L) return 1f
            var sum = 0f
            each(h) { sum += value(rest, it) }
            return sum / size(h)
        }

        fun first(left: Long, at: Int): Int { var c = -1; var v = -1f; each(left and bit(at).inv()) { val a = after(left, at, it); if (a > v) { v = a; c = it } }; return c }
    }

    private const val TRY = 400
    private const val MAX_PENS = 25_000
    private const val ADAPTIVE_BUDGET_NS = 250_000_000L
}

/**
 * Følger en plade over flere skærmbilleder. En aflæsning skal ses to gange i træk. Efter en bombe står mimic'en et
 * øjeblik, før den hopper; indtil da er fasen MOVING, så rådet altid gælder feltet, den ender på.
 */
class MimicTracker {
    enum class Phase { WAITING, PLAY, MOVING, CAUGHT, ESCAPED, NO_BOMBS, COVERED }
    data class State(val phase: Phase, val open: Long, val at: Int)

    var state = State(Phase.WAITING, 0L, -1); private set
    /** En ny aflæsning er set, men ikke bekræftet endnu. */
    val settling get() = seen > 0
    private var next: MimicScanner.Reading? = null
    private var seen = 0
    private var unclear = 0
    private var still = 0
    private var from = -1   // hvor mimic'en stod, da bomben sprang

    fun onReading(r: MimicScanner.Reading?): State {
        if (r == null) {
            next = null; seen = 0
            if (++unclear >= HIDE_AFTER && state.phase != Phase.WAITING) state = state.copy(phase = Phase.COVERED)
            return state
        }
        unclear = 0
        if (r == next) seen++ else { next = r; seen = 1 }
        val known = r.open == state.open && r.at == state.at
        if (known && state.phase != Phase.COVERED && state.phase != Phase.MOVING) { seen = 0; return state }
        // Felter kommer kun tilbage på en ny plade.
        val back = state.open != 0L && r.open and state.open.inv() != 0L
        if (seen < if (back) 3 else 2) return state
        if (back) from = -1 else if (state.open != 0L && r.open != state.open) { from = state.at; still = 0 }
        val stuck = Mimic.hops(r.open, r.at) == 0L
        val edge = Mimic.EDGE and Mimic.bit(r.at) != 0L
        val phase = when {
            edge -> Phase.ESCAPED
            stuck -> Phase.CAUGHT
            r.at == from && ++still < WAIT_HOP -> Phase.MOVING
            Mimic.bombsLeft(r.open) <= 0 -> Phase.NO_BOMBS
            else -> Phase.PLAY
        }
        if (phase != Phase.MOVING) { from = -1; seen = 0 }
        state = State(phase, r.open, r.at)
        return state
    }

    private companion object {
        const val HIDE_AFTER = 2
        /** Hopper den slet ikke, fortsætter vi efter så mange billeder i stedet for at hænge. */
        const val WAIT_HOP = 8
    }
}
