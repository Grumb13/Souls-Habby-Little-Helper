package dev.grumb13.soulshelper.game

/** Svar fra Native.mimic oversat til et råd. */
internal fun adviceFrom(out: IntArray): Mimic.Advice = Mimic.Advice(
    out[Mimic.ADVICE_CELL],
    out[Mimic.ADVICE_AREA],
    Float.fromBits(out[Mimic.ADVICE_CHANCE]),
    out[Mimic.ADVICE_BOMBS],
    (out[Mimic.ADVICE_WALLS_HI].toLong() shl Mimic.WORD_BITS) or
        (out[Mimic.ADVICE_WALLS_LO].toLong() and Mimic.WORD_MASK),
    out[Mimic.ADVICE_USUAL] != 0
)

/**
 * Den indbyggede rådgiver bag [Mimic.advise]: indhegninger, sikre planer, adaptive planer og chancen for at
 * lukke. Samme valg og samme rækkefølge som før.
 */
internal class MimicAdvisor(private val cancelled: () -> Boolean) {
    private var penIndex = 0
    private var aborted = false

    fun choose(open: Long, at: Int, bombs: Int, trust: Boolean): Mimic.Advice? {
        val pens = ArrayList<Mimic.Pen>()
        val bounds = MimicBounds(open, cancelled)
        bounds.enclosures.pens(Mimic.bit(at), 0L, bombs, pens)
        if (cancelled()) return null
        pens.sortWith(compareByDescending<Mimic.Pen> { Mimic.size(it.inside) }.thenBy { Mimic.size(it.walls) })
        return if (trust) trustFirst(open, at, bombs, pens, bounds) else untrusted(open, at, bombs, pens, bounds)
    }

    private fun trustFirst(
        open: Long,
        at: Int,
        bombs: Int,
        pens: List<Mimic.Pen>,
        bounds: MimicBounds,
    ): Mimic.Advice? {
        val u = usual(open, at, bombs, pens, bounds)
        return if (u != null) u else if (cancelled()) null else MimicGuess(cancelled).best(open, at, pens)
    }

    private fun untrusted(
        open: Long,
        at: Int,
        bombs: Int,
        pens: List<Mimic.Pen>,
        bounds: MimicBounds,
    ): Mimic.Advice? {
        val s = fixedTry(open, at, bombs, pens, bounds)
        return if (s != null) s else if (aborted) null else MimicGuess(cancelled).best(open, at, pens)
    }

    /** En indhegning, der holder, uanset hvilken af de lige korte veje mimic'en tager. */
    private fun fixedTry(
        open: Long,
        at: Int,
        bombs: Int,
        pens: List<Mimic.Pen>,
        bounds: MimicBounds,
    ): Mimic.Advice? {
        var plan: Mimic.Advice? = null
        var stop = false
        var i = 0
        while (i < pens.size && plan == null && !stop) {
            if (cancelled()) {
                stop = true
            } else {
                val p = pens[i++]
                val cell = bounds.enclosures.safeOrder(open, p.walls, at, HashMap())
                if (cell >= 0) plan = Mimic.Advice(cell, Mimic.size(p.inside), 1f, Mimic.size(p.walls), p.walls)
            }
        }
        aborted = stop
        // Ellers en adaptiv 1-træks sikker plan: ét første bombefelt, hvor hvert muligt hop bagefter har sin egen
        // sikre indhegning.
        val adaptive = plan == null && !stop && bombs > 1
        return if (adaptive) bounds.adaptiveSafe(at, bombs, pens) else plan
    }

    /**
     * Den største indhegning i [pens] (størst først), der kan nås, når mimic'en hopper, som den plejer. Blandt lige
     * store
     * vælges en, der holder uanset hvad. Få plader kan kun vindes ved at skifte plan undervejs: dem finder
     * [Mimic.Search].
     */
    private fun usual(
        open: Long,
        at: Int,
        bombs: Int,
        pens: List<Mimic.Pen>,
        bounds: MimicBounds,
    ): Mimic.Advice? {
        penIndex = 0
        aborted = false
        var plan: Mimic.Advice? = null
        while (penIndex < pens.size && !aborted && plan == null) {
            val area = Mimic.size(pens[penIndex].inside)
            plan = usualAtArea(open, at, pens, area, bounds)
        }
        return if (aborted) null else plan ?: searchPlan(open, at, bombs)
    }

    /** Sidste udvej: søg efter en hel plan, hvor mimic'en hopper, som den plejer. */
    private fun searchPlan(open: Long, at: Int, bombs: Int): Mimic.Advice? =
        Mimic.Search(cancelled).plan(open, at, bombs)
            ?: if (cancelled()) null else Mimic.Search(cancelled, true).plan(open, at, bombs)

    /** Alle indhegninger med samme areal, til der findes en sikker eller en plan, der holder ved vanlige hop. */
    private fun usualAtArea(
        open: Long,
        at: Int,
        pens: List<Mimic.Pen>,
        area: Int,
        bounds: MimicBounds,
    ): Mimic.Advice? {
        var plan: Mimic.Advice? = null
        var cancelledNow = false
        while (penIndex < pens.size && Mimic.size(pens[penIndex].inside) == area && !cancelledNow) {
            val p = pens[penIndex++]
            val cell = usualOrder(open, p.walls, at, HashMap())
            if (cancelled()) {
                cancelledNow = true
            } else if (cell >= 0) {
                val safe = bounds.enclosures.safeOrder(open, p.walls, at, HashMap())
                if (cancelled()) cancelledNow = true
                else if (safe >= 0) return Mimic.Advice(safe, area, 1f, Mimic.size(p.walls), p.walls)
                else if (plan == null) plan = Mimic.Advice(cell, area, 1f, Mimic.size(p.walls), p.walls, usual = true)
            }
        }
        aborted = cancelledNow
        return plan
    }

    /** Som [MimicPens.safeOrder], men mimic'en hopper, som den plejer. */
    private fun usualOrder(open: Long, left: Long, at: Int, seen: HashMap<Long, Int>): Int {
        if (left == 0L || cancelled()) return -1
        val key = left * Mimic.CELLS + at
        return seen[key] ?: findUsual(open, left, at, seen, key)
    }

    private fun findUsual(open: Long, left: Long, at: Int, seen: HashMap<Long, Int>, key: Long): Int {
        var found = -1; var m = left and Mimic.bit(at).inv()
        while (m != 0L && found < 0) {
            val b = java.lang.Long.numberOfTrailingZeros(m); m = m and (m - 1)
            val o = open and Mimic.bit(b).inv(); val n = Mimic.jump(o, at)
            val rest = left and Mimic.bit(b).inv()
            if (n < 0 || Mimic.EDGE and Mimic.bit(n) == 0L && usualOrder(o, rest, n, seen) >= 0) {
                found = b
            }
        }
        seen[key] = found
        return found
    }
}

/** Ingen sikker plan: afprøv en blanding af største indhegninger og indhegninger med færrest vægge. */
internal class MimicGuess(private val cancelled: () -> Boolean) {
    private var stopped = false

    fun best(open: Long, at: Int, pens: List<Mimic.Pen>): Mimic.Advice? {
        val fewWalls = pens.sortedWith(
            compareBy<Mimic.Pen> { Mimic.size(it.walls) }.thenByDescending { Mimic.size(it.inside) }
        )
        val seenWalls = HashSet<Long>(Mimic.TRY)
        val pool = ArrayList<Mimic.Pen>(Mimic.TRY)
        for (p in pens.take(Mimic.TRY / 2)) if (seenWalls.add(p.walls)) pool += p
        for (p in fewWalls) {
            if (pool.size >= Mimic.TRY) break
            if (seenWalls.add(p.walls)) pool += p
        }
        var best: Mimic.Advice? = null
        var i = 0
        stopped = false
        while (i < pool.size && !stopped) {
            val a = candidate(open, at, pool[i++], best)
            if (a != null) best = a
        }
        return if (stopped) null else best
    }

    /** Chancen for én indhegning; [stopped] sættes, hvis søgningen afbrydes undervejs. */
    private fun candidate(open: Long, at: Int, p: Mimic.Pen, best: Mimic.Advice?): Mimic.Advice? {
        if (cancelled()) {
            stopped = true
            return null
        }
        val o = Mimic.Odds(open, cancelled); val v = o.of(p.walls, at)
        val afterOdds = cancelled()
        val raised = if (afterOdds) {
            null
        } else if (v > (best?.chance ?: 0f)) {
            Mimic.Advice(o.first(p.walls, at), Mimic.size(p.inside), v, Mimic.size(p.walls), p.walls)
        } else null
        // afbrudt midt i first(): feltet er ikke regnet færdigt
        stopped = afterOdds || cancelled()
        return raised
    }
}

/** Indhegninger, sikre bomberækkefølger og adaptive planer over dem. */
internal class MimicBounds(private val open: Long, private val cancelled: () -> Boolean) {
    val enclosures = MimicPens(open, cancelled)
    private var deadline = 0L
    private var bestCell = -1
    private var bestArea = 0
    private var bestBombs = 0
    private var bestWalls = 0L
    private var aborted = false

    /**
     * Leder efter ét bombefelt, hvor hvert muligt Mimic-hop bagefter har en 100 % sikker fast indhegning
     * med [bombs] - 1 bomber. Finder sikre, adaptive planer, hvor to forskellige hop kræver to forskellige
     * indhegninger.
     * Blødt tidsbudget gælder kun mellem ydre kandidater, så ethvert returneret hop er 100 % garanteret på tur 2.
     */
    fun adaptiveSafe(at: Int, bombs: Int, pens: List<Mimic.Pen>): Mimic.Advice? {
        var candidates = 0L
        for (p in pens) candidates = candidates or p.walls
        candidates = candidates and Mimic.bit(at).inv()
        deadline = System.nanoTime() + Mimic.ADAPTIVE_BUDGET_NS
        bestCell = -1; bestArea = 0; bestBombs = bombs; bestWalls = 0L
        aborted = false
        Mimic.each(candidates) { b ->
            if (!aborted) {
                if (cancelled()) aborted = true else probe(open, at, bombs, b)
            }
        }
        return if (aborted || bestCell < 0) null else Mimic.Advice(bestCell, bestArea, 1f, bestBombs, bestWalls)
    }

    private fun probe(open: Long, at: Int, bombs: Int, b: Int) {
        if (System.nanoTime() > deadline) return
        val o = open and Mimic.bit(b).inv()
        val h = Mimic.hops(o, at)
        if (h and Mimic.EDGE != 0L) return
        if (h == 0L) {
            val area = Mimic.size(Mimic.reach(o, at))
            if (area > bestArea) { bestCell = b; bestArea = area; bestBombs = 1; bestWalls = Mimic.bit(b) }
        } else probeHop(o, bombs, b, h)
    }

    private fun probeHop(o: Long, bombs: Int, b: Int, h: Long) {
        var minArea = Int.MAX_VALUE; var maxBombs = 1; var ok = true
        Mimic.each(h) { n ->
            if (!aborted) {
                if (cancelled()) aborted = true
                else if (ok) {
                    val sub = fixedSafe(o, n, bombs - 1, bestArea)
                    if (sub == null) ok = false
                    else {
                        if (sub.area < minArea) minArea = sub.area
                        if (sub.bombs + 1 > maxBombs) maxBombs = sub.bombs + 1
                    }
                }
            }
        }
        if (!aborted && ok && minArea > bestArea) {
            bestCell = b; bestArea = minArea; bestBombs = maxBombs; bestWalls = Mimic.bit(b)
        }
    }

    /**
     * Største 100 % sikre faste indhegning med areal > [minArea] fra ([open], [at]) med højst [bombs] bomber, eller
     * null.
     */
    private fun fixedSafe(open: Long, at: Int, bombs: Int, minArea: Int): Mimic.Advice? {
        if (bombs <= 0 || Mimic.EDGE and Mimic.bit(at) != 0L) return null
        return if (Mimic.hops(open, at) == 0L) {
            val area = Mimic.size(Mimic.reach(open, at))
            if (area > minArea) Mimic.Advice(-1, area, 1f, 0, 0L) else null
        } else fixedPen(open, at, bombs, minArea)
    }

    private fun fixedPen(open: Long, at: Int, bombs: Int, minArea: Int): Mimic.Advice? {
        val sub = ArrayList<Mimic.Pen>()
        // [open] er pladen efter den første bombe, ikke den plade, [enclosures] er bygget på.
        val enclosures = MimicPens(open, cancelled)
        enclosures.pens(Mimic.bit(at), 0L, bombs, sub)
        if (cancelled()) return null
        sub.sortWith(compareByDescending<Mimic.Pen> { Mimic.size(it.inside) }.thenBy { Mimic.size(it.walls) })
        var plan: Mimic.Advice? = null
        var i = 0
        while (i < sub.size && plan == null) {
            if (cancelled() || Mimic.size(sub[i].inside) <= minArea) break
            val p = sub[i++]
            val cell = enclosures.safeOrder(open, p.walls, at, HashMap())
            if (cell >= 0) plan = Mimic.Advice(cell, Mimic.size(p.inside), 1f, Mimic.size(p.walls), p.walls)
        }
        return plan
    }
}

/** Bygger indhegningerne: hver nabofelt er enten væg eller med indenfor. */
internal class MimicPens(private val open: Long, private val cancelled: () -> Boolean) {
    /**
     * Alle indhegninger omkring [inside] med højst [max] vægge: hvert nabofelt er enten væg eller med indenfor.
     * Tabsfri pruning: ved fuldt vægbudget (size(w) == max) fyldes hele indersiden direkte uden 2^k døde grene,
     * og der forgrenes først på feltet med flest åbne kant-naboer, så over-budget-grene dør nær roden.
     */
    fun pens(inside: Long, walls: Long, max: Int, out: MutableList<Mimic.Pen>) {
        if (!cancelled() && out.size < Mimic.MAX_PENS) {
            val next = Mimic.around(inside) and open and inside.inv() and walls.inv()
            val w = walls or (next and Mimic.EDGE)            // et kantfelt kan ikke være indenfor
            val wn = Mimic.size(w)
            if (wn <= max) {
                val free = next and Mimic.EDGE.inv()
                if (free == 0L) out += Mimic.Pen(inside, w)
                else if (wn == max) fillInside(inside, w, free, out)
                else split(inside, w, max, free, out)
            }
        }
    }

    /** Ved fuldt vægbudget: resten af komponenten SKAL med indenfor uden at røre kanten. */
    private fun fillInside(inside: Long, w: Long, free: Long, out: MutableList<Mimic.Pen>) {
        // Ingen vægge tilbage: resten af komponenten SKAL med indenfor uden at røre kanten.
        var cur = inside or free
        var front = free
        var ok = true
        while (front != 0L && ok) {
            val expand = Mimic.around(front) and open and cur.inv() and w.inv()
            if (expand and Mimic.EDGE != 0L) ok = false
            else { cur = cur or expand; front = expand }
        }
        if (ok) out += Mimic.Pen(cur, w)
    }

    private fun split(inside: Long, w: Long, max: Int, free: Long, out: MutableList<Mimic.Pen>) {
        // Vælg det frie felt med flest åbne kant-naboer først (giver ca. 4,5× færre rekursionsnoder).
        var bestBit = java.lang.Long.lowestOneBit(free)
        var bestEdge = -1
        var m = free
        while (m != 0L) {
            val idx = java.lang.Long.numberOfTrailingZeros(m)
            val bit = 1L shl idx
            m = m xor bit
            val e = Mimic.size(Mimic.near[idx] and open and Mimic.EDGE and w.inv())
            if (e > bestEdge) { bestEdge = e; bestBit = bit; if (e >= Mimic.MIN_GOOD_EDGES) break }
        }
        pens(inside or bestBit, w, max, out)
        pens(inside, w or bestBit, max, out)
    }

    /** Første bombe i en rækkefølge, der lukker [left], uanset hvordan mimic'en hopper. -1: findes ikke. */
    fun safeOrder(open: Long, left: Long, at: Int, seen: HashMap<Long, Int>): Int {
        if (cancelled()) return -1
        return if (left == 0L) {
            if (Mimic.hops(open, at) == 0L) 0 else -1
        } else seen.getOrPut(left * Mimic.CELLS + at) { safeFirst(open, left, at, seen) }
    }

    private fun safeFirst(open: Long, left: Long, at: Int, seen: HashMap<Long, Int>): Int {
        var found = -1
        var aborted = false
        Mimic.each(left and Mimic.bit(at).inv()) { b ->
            if (found < 0 && !aborted) {
                if (cancelled()) {
                    aborted = true
                } else {
                    val o = open and Mimic.bit(b).inv(); val rest = left and Mimic.bit(b).inv()
                    val h = Mimic.hops(o, at)
                    val ok = h and Mimic.EDGE == 0L
                    if (ok && h == 0L) found = b
                    else if (ok && allSafe(o, rest, h, seen)) found = b
                }
            }
        }
        return if (aborted) -1 else found
    }

    private fun allSafe(open: Long, left: Long, h: Long, seen: HashMap<Long, Int>): Boolean {
        var ok = true
        Mimic.each(h) { n -> if (ok && safeOrder(open, left, n, seen) < 0) ok = false }
        return ok
    }
}
