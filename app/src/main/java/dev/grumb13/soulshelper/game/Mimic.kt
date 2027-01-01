package dev.grumb13.soulshelper.game

/**
 * Mimic Capture: 7×7 sekskantede felter, hvor hver anden kolonne sidder et halvt felt lavere. Efter hver bombe hopper
 * mimic'en ét felt ad en korteste vej mod kanten. Er der flere lige korte veje, følger den en fast regel, se [jump].
 * Pladen er en bitmaske: bit (række × 7 + kolonne) er sat, når feltet findes endnu.
 */
object Mimic {
    const val N = 7
    const val CELLS = N * N
    const val ALL = (1L shl CELLS) - 1
    const val BOMBS = 10
    /** Så mange felter mangler som regel, når en plade begynder. [MimicTracker] retter det efter spillets bombetæller. */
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

    /** Kantfelterne i den orden, mimic'en foretrækker dem: nederste række, siderne nedefra, øverste række. */
    private val rank = IntArray(CELLS).also { r ->
        intArrayOf(42, 43, 44, 45, 46, 47, 48, 35, 41, 28, 34, 21, 27, 14, 20, 7, 13, 0, 1, 2, 3, 4, 5, 6).forEachIndexed { i, c -> r[c] = i }
    }
    /** Hvert felts naboer: op, ned, op-venstre, op-højre, ned-venstre, ned-højre. -1: uden for pladen. */
    private val sides = Array(CELLS) { i ->
        val r = i / N; val c = i % N; val up = r - 1 + c % 2
        intArrayOf(r - 1, c, r + 1, c, up, c - 1, up, c + 1, up + 1, c - 1, up + 1, c + 1).toList().chunked(2)
            .map { (y, x) -> if (y in 0 until N && x in 0 until N) y * N + x else -1 }.toIntArray()
    }
    private val HIGH = intArrayOf(0, 1, 4, 5, 2, 3)
    private val LOW = intArrayOf(0, 1, 2, 3, 4, 5)
    /** Er denne side også en korteste vej, tager den hellere den. */
    private val THEN = intArrayOf(-1, 5, 4, 0, 1, 3)

    /**
     * Det felt, mimic'en plejer at hoppe til. Den går mod det af de nærmeste kantfelter, der står først i [rank].
     * Reglen passer med alle hop, vi har set i spillet. [MimicTracker] holder øje med, om den bliver ved med det.
     * -1: den er fanget eller står allerede på kanten.
     */
    fun jump(open: Long, at: Int): Int {
        if (EDGE and bit(at) != 0L) return -1
        var seen = bit(at); var front = seen
        do {
            front = around(front) and open and seen.inv(); seen = seen or front
            if (front == 0L) return -1
        } while (front and EDGE == 0L)
        var goal = -1
        each(front and EDGE) { if (goal < 0 || rank[it] < rank[goal]) goal = it }
        var back = bit(goal)
        while (back and near[at] == 0L) back = around(back) and open and bit(at).inv()
        val to = back and near[at]
        if (to and (to - 1) == 0L) return java.lang.Long.numberOfTrailingZeros(to)
        val s = sides[at]
        fun free(d: Int) = d >= 0 && s[d] >= 0 && to and bit(s[d]) != 0L
        if (free(2) && free(3) && !free(0)) return s[3]
        val a = (if (at % N % 2 == 1) LOW else HIGH).first { free(it) }
        val b = THEN[a]; val c = if (b < 0) -1 else THEN[b]
        return s[if (free(c)) c else if (free(b)) b else a]
    }

    /**
     * Bomb [cell]. [area]: antal felter i indhegningen. [chance]: 1 når planen holder; ellers sandsynligheden, hvis
     * mimic'en vælger tilfældigt mellem lige korte veje. [usual]: planen holder kun, når den hopper, som den plejer
     * ([jump]); ellers holder den, uanset hvilken af de lige korte veje den tager. [bombs]: bomber planen bruger.
     */
    data class Advice(val cell: Int, val area: Int, val chance: Float, val bombs: Int, val walls: Long, val usual: Boolean = false)

    private class Pen(val inside: Long, val walls: Long)

    /**
     * Størst mulige indhegning. Med [trust] regnes der med, at mimic'en hopper, som den plejer, og så findes der en
     * plan, hver gang pladen kan vindes. Uden regnes der kun med, at den tager en korteste vej. Findes der ingen plan,
     * tages den med størst chance. Null: mimic'en er fanget, sluppet væk, eller der er intet at gøre.
     */
    fun advise(open: Long, at: Int, bombs: Int = bombsLeft(open), trust: Boolean = true, cancelled: () -> Boolean = { false }): Advice? {
        if (bombs <= 0 || EDGE and bit(at) != 0L || hops(open, at) == 0L) return null
        if (Native.on) {
            val out = IntArray(7)
            when (Native.mimic(open, at, bombs, trust, { cancelled() }, out)) {
                1 -> return Advice(out[0], out[1], Float.fromBits(out[2]), out[3], (out[5].toLong() shl 32) or (out[4].toLong() and 0xffffffffL), out[6] != 0)
                0 -> return null
            }
        }
        val pens = ArrayList<Pen>()
        pens(open, bit(at), 0L, bombs, pens, cancelled)
        if (cancelled()) return null
        pens.sortWith(compareByDescending<Pen> { size(it.inside) }.thenBy { size(it.walls) })
        if (trust) {
            usual(open, at, bombs, pens, cancelled)?.let { return it }
            if (cancelled()) return null
        } else {
            for (p in pens) {
                if (cancelled()) return null
                val cell = safeOrder(open, p.walls, at, HashMap(), cancelled)
                if (cell >= 0) return Advice(cell, size(p.inside), 1f, size(p.walls), p.walls)
            }
            // Adaptiv 1-træks sikker plan: ét første bombefelt, hvor hvert muligt hop bagefter har sin egen sikre indhegning.
            if (bombs > 1) adaptiveSafe(open, at, bombs, pens, cancelled)?.let { return it }
        }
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
            if (cancelled()) return null   // afbrudt midt i first(): feltet er ikke regnet færdigt
        }
        return best
    }

    /**
     * Den største indhegning i [pens] (størst først), der kan nås, når mimic'en hopper, som den plejer. Blandt lige store
     * vælges en, der holder uanset hvad. Få plader kan kun vindes ved at skifte plan undervejs: dem finder [Search].
     */
    private fun usual(open: Long, at: Int, bombs: Int, pens: List<Pen>, cancelled: () -> Boolean): Advice? {
        var i = 0
        while (i < pens.size) {
            val area = size(pens[i].inside); var plan: Advice? = null
            while (i < pens.size && size(pens[i].inside) == area) {
                val p = pens[i++]
                val cell = usualOrder(open, p.walls, at, HashMap(), cancelled)
                if (cancelled()) return null
                if (cell < 0) continue
                val safe = safeOrder(open, p.walls, at, HashMap(), cancelled)
                if (cancelled()) return null
                if (safe >= 0) return Advice(safe, area, 1f, size(p.walls), p.walls)
                if (plan == null) plan = Advice(cell, area, 1f, size(p.walls), p.walls, usual = true)
            }
            if (plan != null) return plan
        }
        return Search(cancelled).plan(open, at, bombs) ?: if (cancelled()) null else Search(cancelled, true).plan(open, at, bombs)
    }

    /** Som [safeOrder], men mimic'en hopper, som den plejer. */
    private fun usualOrder(open: Long, left: Long, at: Int, seen: HashMap<Long, Int>, cancelled: () -> Boolean): Int {
        if (left == 0L || cancelled()) return -1
        val key = left * CELLS + at
        seen[key]?.let { return it }
        var found = -1; var m = left and bit(at).inv()
        while (m != 0L && found < 0) {
            val b = java.lang.Long.numberOfTrailingZeros(m); m = m and (m - 1)
            val o = open and bit(b).inv(); val n = jump(o, at)
            if (n < 0 || EDGE and bit(n) == 0L && usualOrder(o, left and bit(b).inv(), n, seen, cancelled) >= 0) found = b
        }
        seen[key] = found
        return found
    }

    /**
     * Prøver alle bomber i alle rækkefølger, når mimic'en hopper, som den plejer. Er der flere adskilte veje til kanten
     * end bomber, er stillingen tabt; det skærer næsten alt væk.
     */
    private class Search(private val cancelled: () -> Boolean, private val all: Boolean = false) {
        private val seen = HashMap<Long, Int>()
        private var steps = 0
        private var limit = MAX_STEPS
        private var stopped = false

        fun plan(open: Long, at: Int, bombs: Int): Advice? {
            val first = bomb(open, at, bombs)
            if (first < 0) return null
            var best = play(open, at, bombs, first) ?: return null
            // Der er en plan. Brug lidt mere tid på at se, om en anden første bombe giver en større indhegning.
            limit = minOf(MAX_STEPS, steps + MORE_STEPS)
            each(open and bit(at).inv()) { b ->
                if (b != first && !stopped) play(open, at, bombs, b)?.let { if (it.area > best.area) best = it }
            }
            return if (cancelled()) null else best
        }

        /** Spil planen til ende fra [first] for at se, hvor stor indhegningen bliver. Null: den bombe vinder ikke. */
        private fun play(open: Long, at: Int, bombs: Int, first: Int): Advice? {
            var o = open; var a = at; var used = 0; var walls = 0L; var b = first
            while (true) {
                o = o and bit(b).inv(); walls = walls or bit(b); used++
                val n = jump(o, a)
                if (n < 0) return Advice(first, size(reach(o, a)), 1f, used, walls, usual = true)
                if (EDGE and bit(n) != 0L) return null
                a = n; b = bomb(o, a, bombs - used)
                if (b < 0) return null
            }
        }

        /** Feltet, der skal bombes for at vinde med [bombs] bomber. -1: kan ikke vindes, eller søgningen blev for lang. */
        private fun bomb(open: Long, at: Int, bombs: Int): Int {
            if (bombs == 0) return -1
            val key = open * CELLS + at
            seen[key]?.let { return it }
            if (++steps > limit || cancelled()) stopped = true
            if (stopped) return -1
            var found = -1
            if (all || ways(open, at, bombs) <= bombs) {
                val tries = ArrayList<Int>()
                each(open and bit(at).inv()) { b ->
                    if (found >= 0) return@each
                    val o = open and bit(b).inv(); val n = jump(o, at)
                    if (n < 0) { found = b; return@each }
                    if (EDGE and bit(n) != 0L) return@each
                    val w = ways(o, n, bombs - 1)
                    if (all || w < bombs) tries += w * 64 + b
                }
                if (found < 0) {
                    tries.sort()
                    for (t in tries) {
                        val b = t % 64; val o = open and bit(b).inv()
                        if (bomb(o, jump(o, at), bombs - 1) >= 0) { found = b; break }
                        if (stopped) return -1
                    }
                }
            }
            seen[key] = found
            return found
        }

        private val next = IntArray(CELLS); private val prev = IntArray(CELLS)
        private val by = IntArray(2 * CELLS); private val queue = IntArray(2 * CELLS)

        /** Antal veje til kanten uden fælles felter, højst [max] + 1: så mange bomber koster det mindst at lukke. */
        private fun ways(open: Long, at: Int, max: Int): Int {
            next.fill(-1); prev.fill(-1)
            var ends = 0L; var found = 0
            while (found <= max) {
                // Hvert felt er delt i ind (2·felt) og ud (2·felt + 1), så to veje ikke kan bruge det samme.
                by.fill(-2)
                var head = 0; var tail = 0; var hit = -1
                fun go(to: Int, from: Int) { if (by[to] == -2) { by[to] = from; queue[tail++] = to } }
                each(near[at] and open) { if (prev[it] != at) go(2 * it, -1) }
                while (head < tail) {
                    val s = queue[head++]; val u = s / 2; val used = prev[u] >= 0
                    if (s and 1 == 0) {
                        if (!used) go(s + 1, s) else if (prev[u] != at) go(2 * prev[u] + 1, s)
                    } else {
                        if (EDGE and bit(u) != 0L && ends and bit(u) == 0L) { hit = s; break }
                        if (used) go(2 * u, s)
                        each(near[u] and open and bit(at).inv()) { if (next[u] != it) go(2 * it, s) }
                    }
                }
                if (hit < 0) break
                ends = ends or bit(hit / 2)
                // Først fjernes de stykker, den nye vej går baglæns ad, så lægges dens egne til.
                var s = hit
                while (by[s] != -1) { val p = by[s]; if (p and 1 == 0 && s and 1 == 1 && p / 2 != s / 2) { next[s / 2] = -1; prev[p / 2] = -1 }; s = p }
                s = hit
                while (by[s] != -1) { val p = by[s]; if (p and 1 == 1 && s and 1 == 0 && p / 2 != s / 2) { next[p / 2] = s / 2; prev[s / 2] = p / 2 }; s = p }
                prev[s / 2] = at
                found++
            }
            return found
        }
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
            if (System.nanoTime() > deadline) return@each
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
    private const val MAX_PENS = 60_000
    private const val MAX_STEPS = 100_000
    private const val MORE_STEPS = 10_000
    private const val ADAPTIVE_BUDGET_NS = 250_000_000L
}

/**
 * Følger en plade over flere skærmbilleder. En aflæsning skal ses to gange i træk. Efter en bombe står mimic'en et
 * øjeblik, før den hopper; indtil da er fasen MOVING, så rådet altid gælder feltet, den ender på.
 */
class MimicTracker {
    enum class Phase { WAITING, PLAY, MOVING, CAUGHT, ESCAPED, NO_BOMBS, COVERED }
    data class State(val phase: Phase, val open: Long, val at: Int, val bombs: Int = Mimic.bombsLeft(open))

    var state = State(Phase.WAITING, 0L, -1); private set
    /** En ny aflæsning er set, men ikke bekræftet endnu. */
    val settling get() = seen > 0
    /** Hop på denne plade, der fulgte [Mimic.jump], og hop, der ikke gjorde. Efter det første af dem stoler vi ikke på reglen mere. */
    var asUsual = 0; private set
    var unusual = 0; private set
    val trust get() = unusual == 0

    private var next: MimicScanner.Reading? = null
    private var seen = 0
    private var unclear = 0
    private var still = 0
    private var from = -1   // hvor mimic'en stod, da bomben sprang
    private var single = false   // der er sprunget præcis én bombe siden da
    /** Så mange felter manglede, da pladen begyndte: huller og bomber giver altid det samme tilsammen. */
    private var start = Mimic.HOLES
    private var odd = 0

    fun onReading(r: MimicScanner.Reading?): State {
        if (r == null) {
            next = null; seen = 0
            if (++unclear >= HIDE_AFTER && state.phase != Phase.WAITING) state = state.copy(phase = Phase.COVERED)
            return state
        }
        unclear = 0
        if (r.open == next?.open && r.at == next?.at) seen++ else { next = r; seen = 1 }
        val recount = recount(r)
        val known = r.open == state.open && r.at == state.at && !recount
        if (known && state.phase != Phase.COVERED && state.phase != Phase.MOVING) { seen = 0; return state }
        // Felter kommer kun tilbage på en ny plade.
        val back = state.open != 0L && r.open and state.open.inv() != 0L
        // En bombe fjerner ét felt. Mangler der flere på én gang, skal det også ses en gang mere.
        val leap = java.lang.Long.bitCount(state.open and r.open.inv()) > 1
        if (!recount && seen < if (back || leap) 3 else 2) return state
        if (back || state.open == 0L) { from = -1; asUsual = 0; unusual = 0; start = startOf(r) ?: maxOf(Mimic.HOLES - maxOf(0, Mimic.bombsLeft(r.open) - Mimic.BOMBS), 0); odd = 0 }
        else if (r.open != state.open) { from = state.at; still = 0; single = state.phase != Phase.MOVING && java.lang.Long.bitCount(state.open xor r.open) == 1 }
        if (from >= 0 && r.at != from && single && Mimic.hops(r.open, from) and Mimic.bit(r.at) != 0L) {
            if (Mimic.jump(r.open, from) == r.at) asUsual++ else unusual++
        }
        val stuck = Mimic.hops(r.open, r.at) == 0L
        val edge = Mimic.EDGE and Mimic.bit(r.at) != 0L
        val bombs = bombs(r.open)
        val phase = when {
            edge -> Phase.ESCAPED
            stuck -> Phase.CAUGHT
            r.at == from && ++still < WAIT_HOP -> Phase.MOVING
            bombs <= 0 -> Phase.NO_BOMBS
            else -> Phase.PLAY
        }
        if (phase != Phase.MOVING) { from = -1; seen = 0 }
        state = State(phase, r.open, r.at, bombs)
        return state
    }

    private fun bombs(open: Long) = Mimic.bombsLeft(open) + start - Mimic.HOLES

    /** Antal huller ved start ifølge spillets tæller, hvis den kunne læses. */
    private fun startOf(r: MimicScanner.Reading) = r.counted?.let { Mimic.HOLES - Mimic.bombsLeft(r.open) + it }

    /**
     * Tælleren og hullet skifter ikke helt samtidig, når en bombe springer. Derfor skal tælleren være uenig mange gange
     * i træk, før vi retter os efter den. True: antallet af bomber er lige blevet rettet.
     */
    private fun recount(r: MimicScanner.Reading): Boolean {
        val s = startOf(r)
        if (s == null || s == start || r.open != state.open || r.at != state.at || state.phase == Phase.MOVING) { odd = 0; return false }
        if (++odd < RECOUNT) return false
        start = s; odd = 0
        return true
    }

    private companion object {
        const val HIDE_AFTER = 2
        /** Hopper den slet ikke, fortsætter vi efter så mange billeder i stedet for at hænge. */
        const val WAIT_HOP = 8
        const val RECOUNT = 5
    }
}
