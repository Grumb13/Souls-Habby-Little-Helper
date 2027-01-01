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
    /**
     * Så mange felter mangler som regel, når en plade begynder. [MimicTracker] retter det efter spillets bombetæller.
     */
    const val HOLES = 14
    /** Rækkefølgen af siderne om et felt: op, ned, op-venstre, op-højre, ned-venstre, ned-højre. */
    internal const val SIDE_UP = 0
    internal const val SIDE_DOWN = 1
    internal const val SIDE_UP_LEFT = 2
    internal const val SIDE_UP_RIGHT = 3
    internal const val SIDE_DOWN_LEFT = 4
    internal const val SIDE_DOWN_RIGHT = 5
    internal val HIGH = intArrayOf(SIDE_UP, SIDE_DOWN, SIDE_DOWN_LEFT, SIDE_DOWN_RIGHT, SIDE_UP_LEFT, SIDE_UP_RIGHT)
    internal val LOW = intArrayOf(
        SIDE_UP, SIDE_DOWN, SIDE_UP_LEFT, SIDE_UP_RIGHT, SIDE_DOWN_LEFT, SIDE_DOWN_RIGHT
    )
    /** Er denne side også en korteste vej, tager den hellere den. */
    internal val THEN = intArrayOf(-1, SIDE_DOWN_RIGHT, SIDE_DOWN_LEFT, SIDE_UP, SIDE_DOWN, SIDE_UP_RIGHT)

    internal val near = LongArray(CELLS) { i ->
        val r = i / N; val c = i % N; val low = c % 2
        listOf(r - 1 to c, r + 1 to c, r - 1 + low to c - 1, r + low to c - 1, r - 1 + low to c + 1, r + low to c + 1)
            .filter { (y, x) -> y in 0 until N && x in 0 until N }.fold(0L) { m, (y, x) -> m or bit(y * N + x) }
    }
    val EDGE: Long = (0 until CELLS).filter {
        it / N == 0 || it / N == N - 1 || it % N == 0 || it % N == N - 1
    }.fold(0L) { m, i ->
        m or bit(i)
    }

    fun bit(i: Int) = 1L shl i
    internal inline fun each(mask: Long, f: (Int) -> Unit) {
        var m = mask
        while (m != 0L) { f(java.lang.Long.numberOfTrailingZeros(m)); m = m and (m - 1) }
    }
    internal fun size(m: Long) = java.lang.Long.bitCount(m)
    internal fun around(m: Long): Long { var r = 0L; each(m) { r = r or near[it] }; return r }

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
        var result = 0L
        if (ring and bit(at) == 0L) {
            while (ring != 0L && result == 0L) {
                if (ring and near[at] != 0L) result = ring and near[at]
                else { ring = around(ring) and open and seen.inv(); seen = seen or ring }
            }
        }
        return result
    }

    /** Kantfelterne i den orden, mimic'en foretrækker dem: nederste række, siderne nedefra, øverste række. */
    @field:Suppress("MagicNumber") // Feltnumre, ikke tal med egen betydning.
    internal val rank = IntArray(CELLS).also { r ->
        intArrayOf(
            42,
            43,
            44,
            45,
            46,
            47,
            48,
            35,
            41,
            28,
            34,
            21,
            27,
            14,
            20,
            7,
            13,
            0,
            1,
            2,
            3,
            4,
            5,
            6
        ).forEachIndexed { i, c ->
            r[c] = i
        }
    }
    /** Hvert felts naboer: op, ned, op-venstre, op-højre, ned-venstre, ned-højre. -1: uden for pladen. */
    internal val sides = Array(CELLS) { i ->
        val r = i / N; val c = i % N; val up = r - 1 + c % 2
        intArrayOf(r - 1, c, r + 1, c, up, c - 1, up, c + 1, up + 1, c - 1, up + 1, c + 1).toList().chunked(2)
            .map { (y, x) -> if (y in 0 until N && x in 0 until N) y * N + x else -1 }.toIntArray()
    }

    /**
     * Det felt, mimic'en plejer at hoppe til. Den går mod det af de nærmeste kantfelter, der står først i [rank].
     * Reglen passer med alle hop, vi har set i spillet. [MimicTracker] holder øje med, om den bliver ved med det.
     * -1: den er fanget eller står allerede på kanten.
     */
    fun jump(open: Long, at: Int): Int {
        if (EDGE and bit(at) != 0L) return -1
        return MimicPath.path(open, at)
    }

    /**
     * Bomb [cell]. [area]: antal felter i indhegningen. [chance]: 1 når planen holder; ellers sandsynligheden, hvis
     * mimic'en vælger tilfældigt mellem lige korte veje. [usual]: planen holder kun, når den hopper, som den plejer
     * ([jump]); ellers holder den, uanset hvilken af de lige korte veje den tager. [bombs]: bomber planen bruger.
     */
    data class Advice(
        val cell: Int,
        val area: Int,
        val chance: Float,
        val bombs: Int,
        val walls: Long,
        val usual: Boolean = false
    )

    internal class Pen(val inside: Long, val walls: Long)

    /**
     * Størst mulige indhegning. Med [trust] regnes der med, at mimic'en hopper, som den plejer, og så findes der en
     * plan, hver gang pladen kan vindes. Uden regnes der kun med, at den tager en korteste vej. Findes der ingen plan,
     * tages den med størst chance. Null: mimic'en er fanget, sluppet væk, eller der er intet at gøre.
     */
    fun advise(open: Long, at: Int, bombs: Int = bombsLeft(open), trust: Boolean = true, cancelled: () -> Boolean = {
        false
    }): Advice? {
        return if (bombs <= 0 || EDGE and bit(at) != 0L || hops(open, at) == 0L) {
            null
        } else nativeOrPlan(open, at, bombs, trust, cancelled)
    }

    /** Native først, når den findes; ellers den indbyggede søgning. */
    private fun nativeOrPlan(open: Long, at: Int, bombs: Int, trust: Boolean, cancelled: () -> Boolean): Advice? {
        if (!Native.on) return MimicAdvisor(cancelled).choose(open, at, bombs, trust)
        val out = IntArray(ADVICE_SIZE)
        return when (Native.mimic(open, at, bombs, trust, { cancelled() }, out)) {
            1 -> adviceFrom(out)
            0 -> null
            else -> MimicAdvisor(cancelled).choose(open, at, bombs, trust)
        }
    }

    /**
     * Prøver alle bomber i alle rækkefølger, når mimic'en hopper, som den plejer. Er der flere adskilte veje til kanten
     * end bomber, er stillingen tabt; det skærer næsten alt væk.
     */
    internal class Search(private val cancelled: () -> Boolean, private val all: Boolean = false) {
        private val seen = HashMap<Long, Int>()
        private var steps = 0
        private var limit = MAX_STEPS
        private var stopped = false

        fun plan(open: Long, at: Int, bombs: Int): Advice? {
            val first = bomb(open, at, bombs)
            return if (first < 0) null else finish(open, at, bombs, first)
        }

        private fun finish(open: Long, at: Int, bombs: Int, first: Int): Advice? {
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
            var result: Advice? = null
            var running = true
            while (running) {
                o = o and bit(b).inv(); walls = walls or bit(b); used++
                val n = jump(o, a)
                if (n < 0) {
                    result = Advice(first, size(reach(o, a)), 1f, used, walls, usual = true)
                    running = false
                } else if (EDGE and bit(n) != 0L) {
                    running = false
                } else {
                    a = n; b = bomb(o, a, bombs - used)
                    if (b < 0) running = false
                }
            }
            return result
        }

        /**
         * Feltet, der skal bombes for at vinde med [bombs] bomber. -1: kan ikke vindes, eller søgningen blev for lang.
         */
        private fun bomb(open: Long, at: Int, bombs: Int): Int {
            if (bombs == 0) return -1
            val key = open * CELLS + at
            val cached = seen[key]
            return if (cached != null) cached else compute(open, at, bombs, key)
        }

        private fun compute(open: Long, at: Int, bombs: Int, key: Long): Int {
            if (++steps > limit || cancelled()) stopped = true
            if (stopped) return -1
            val found = if (all || ways(open, at, bombs) <= bombs) firstBomb(open, at, bombs) else -1
            seen[key] = found
            return found
        }

        private fun firstBomb(open: Long, at: Int, bombs: Int): Int {
            val tries = ArrayList<Int>()
            var found = -1
            each(open and bit(at).inv()) { b ->
                if (found < 0) {
                    val o = open and bit(b).inv(); val n = jump(o, at)
                    if (n < 0) found = b
                    else if (EDGE and bit(n) == 0L) {
                        val w = ways(o, n, bombs - 1)
                        if (all || w < bombs) tries += w * TRY_CELL_BASE + b
                    }
                }
            }
            return if (found >= 0) found else nextTry(open, at, bombs, tries)
        }

        private fun nextTry(open: Long, at: Int, bombs: Int, tries: MutableList<Int>): Int {
            tries.sort()
            var found = -1
            for (t in tries) {
                val b = t % TRY_CELL_BASE; val o = open and bit(b).inv()
                if (bomb(o, jump(o, at), bombs - 1) >= 0) { found = b; break }
                if (stopped) return -1
            }
            return found
        }

        private val next = IntArray(CELLS); private val prev = IntArray(CELLS)
        private val by = IntArray(2 * CELLS); private val queue = IntArray(2 * CELLS)

        /** Antal veje til kanten uden fælles felter, højst [max] + 1: så mange bomber koster det mindst at lukke. */
        private fun ways(open: Long, at: Int, max: Int): Int {
            next.fill(-1); prev.fill(-1)
            var ends = 0L; var found = 0
            while (found <= max) {
                val hit = findPath(open, at, ends)
                if (hit < 0) break
                ends = ends or bit(hit / 2)
                rewrite(at, hit)
                found++
            }
            return found
        }

        /** Finder en vej til kanten, hvis endefelt ikke allerede er i [ends]; ellers -1. */
        private fun findPath(open: Long, at: Int, ends: Long): Int {
            // Hvert felt er delt i ind (2·felt) og ud (2·felt + 1), så to veje ikke kan bruge det samme.
            by.fill(UNVISITED)
            var head = 0; var tail = 0; var hit = -1
            fun go(to: Int, from: Int) { if (by[to] == UNVISITED) { by[to] = from; queue[tail++] = to } }
            each(near[at] and open) { if (prev[it] != at) go(2 * it, -1) }
            while (head < tail && hit < 0) {
                val s = queue[head++]; val u = s / 2; val used = prev[u] >= 0
                if (s and 1 == 0) {
                    if (!used) go(s + 1, s) else if (prev[u] != at) go(2 * prev[u] + 1, s)
                } else if (EDGE and bit(u) != 0L && ends and bit(u) == 0L) {
                    hit = s
                } else {
                    if (used) go(2 * u, s)
                    each(near[u] and open and bit(at).inv()) { if (next[u] != it) go(2 * it, s) }
                }
            }
            return hit
        }

        /** Først fjernes de stykker, den nye vej går baglæns ad, så lægges dens egne til. */
        private fun rewrite(at: Int, hit: Int) {
            var s = hit
            while (by[s] != -1) {
                val p = by[s]
                if (p and 1 == 0 && s and 1 == 1 && p / 2 != s / 2) { next[s / 2] = -1; prev[p / 2] = -1 }
                s = p
            }
            s = hit
            while (by[s] != -1) {
                val p = by[s]
                if (p and 1 == 1 && s and 1 == 0 && p / 2 != s / 2) { next[p / 2] = s / 2; prev[s / 2] = p / 2 }
                s = p
            }
            prev[s / 2] = at
        }
    }

    /** Chancen for at nå at lukke, når mimic'en vælger tilfældigt mellem lige korte veje. */
    internal class Odds(private val start: Long, private val cancelled: () -> Boolean) {
        private val seen = HashMap<Long, Float>()
        private var walls = 0L
        private var steps = 0
        fun of(left: Long, at: Int): Float { walls = left; return value(left, at) }

        private fun value(left: Long, at: Int): Float {
            if ((++steps and CANCEL_CHECK_MASK) == 0 && cancelled()) return 0f
            val open = start and (walls and left.inv()).inv()
            return when {
                EDGE and bit(at) != 0L -> 0f
                left == 0L -> if (hops(open, at) == 0L) 1f else 0f
                else -> seen.getOrPut(left * CELLS + at) {
                    var v = 0f
                    each(left and bit(at).inv()) { v = maxOf(v, after(left, at, it)) }
                    v
                }
            }
        }

        private fun after(left: Long, at: Int, b: Int): Float {
            val rest = left and bit(b).inv()
            val h = hops(start and (walls and rest.inv()).inv(), at)
            if (h == 0L) return 1f
            var sum = 0f
            each(h) { sum += value(rest, it) }
            return sum / size(h)
        }

        fun first(left: Long, at: Int): Int {
            var c = -1
            var v = -1f
            each(left and bit(at).inv()) { val a = after(left, at, it); if (a > v) { v = a; c = it } }
            return c
        }
    }

    /** Felter i Advice-out-arrayen fra Native.mimic. */
    internal const val ADVICE_CELL = 0
    internal const val ADVICE_AREA = 1
    internal const val ADVICE_CHANCE = 2
    internal const val ADVICE_BOMBS = 3
    internal const val ADVICE_WALLS_LO = 4
    internal const val ADVICE_WALLS_HI = 5
    internal const val ADVICE_USUAL = 6
    private const val ADVICE_SIZE = 7
    /** Halvdele af en 64-bit værdi: 32 bit hver, med den lave del masket. */
    internal const val WORD_BITS = 32
    internal const val WORD_MASK = 0xffffffffL
    /** Et forsøg pakkes som antal veje × 64 + felt, så færrest veje prøves først. */
    internal const val TRY_CELL_BASE = 64
    /** Felt i [previous] og [by], der endnu ikke er set i søgningen. */
    internal const val UNVISITED = -2
    /** Så mange gode kantnaboer tages med det samme uden at lede videre. */
    internal const val MIN_GOOD_EDGES = 3
    /** Afbrydelsestjek hver 256. trin i den tidsbegrænsede søgning. */
    internal const val CANCEL_CHECK_MASK = 0xff
    internal const val TRY = 400
    internal const val MAX_PENS = 60_000
    internal const val MAX_STEPS = 100_000
    internal const val MORE_STEPS = 10_000
    internal const val ADAPTIVE_BUDGET_NS = 250_000_000L
}

/** Hopreglen: hvilken side mimic'en vælger, når flere veje er lige korte. */
internal object MimicPath {
    fun path(open: Long, at: Int): Int {
        val front = edgeFronts(open, at)
        val goal = goal(front)
        if (goal < 0) return -1
        val to = nearest(at, goal, open)
        return if (to and (to - 1) == 0L) java.lang.Long.numberOfTrailingZeros(to) else pickSide(at, to)
    }

    /** De yderste felter på den korteste vej til kanten; 0 hvis kanten ikke kan nås. */
    private fun edgeFronts(open: Long, at: Int): Long {
        var seen = Mimic.bit(at); var front = seen
        do {
            front = Mimic.around(front) and open and seen.inv(); seen = seen or front
            if (front == 0L) return 0L
        } while (front and Mimic.EDGE == 0L)
        return front
    }

    private fun goal(front: Long): Int {
        var goal = -1
        Mimic.each(front and Mimic.EDGE) { if (goal < 0 || Mimic.rank[it] < Mimic.rank[goal]) goal = it }
        return goal
    }

    private fun nearest(at: Int, goal: Int, open: Long): Long {
        var back = Mimic.bit(goal)
        while (back and Mimic.near[at] == 0L) back = Mimic.around(back) and open and Mimic.bit(at).inv()
        return back and Mimic.near[at]
    }

    private fun pickSide(at: Int, to: Long): Int {
        val s = Mimic.sides[at]
        fun free(d: Int) = d >= 0 && s[d] >= 0 && to and Mimic.bit(s[d]) != 0L
        if (free(Mimic.SIDE_UP_LEFT) && free(Mimic.SIDE_UP_RIGHT) && !free(Mimic.SIDE_UP)) {
            return s[Mimic.SIDE_UP_RIGHT]
        }
        val a = (if (at % Mimic.N % 2 == 1) Mimic.LOW else Mimic.HIGH).first { free(it) }
        val b = Mimic.THEN[a]; val c = if (b < 0) -1 else Mimic.THEN[b]
        return s[if (free(c)) c else if (free(b)) b else a]
    }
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
    /**
     * Hop på denne plade, der fulgte [Mimic.jump], og hop, der ikke gjorde. Efter det første af dem stoler vi ikke på
     * reglen mere.
     */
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
        if (r != null) return reading(r)
        next = null; seen = 0
        if (++unclear >= HIDE_AFTER && state.phase != Phase.WAITING) state = state.copy(phase = Phase.COVERED)
        return state
    }

    /** En læsbar plade: den tæller først, når den samme aflæsning er set nok gange i træk. */
    private fun reading(r: MimicScanner.Reading): State {
        unclear = 0
        if (r.open == next?.open && r.at == next?.at) seen++ else { next = r; seen = 1 }
        val recount = recount(r)
        val known = r.open == state.open && r.at == state.at && !recount
        if (known && state.phase != Phase.COVERED && state.phase != Phase.MOVING) { seen = 0; return state }
        // Felter kommer kun tilbage på en ny plade.
        val back = state.open != 0L && r.open and state.open.inv() != 0L
        // En bombe fjerner ét felt. Mangler der flere på én gang, skal det også ses en gang mere.
        val leap = java.lang.Long.bitCount(state.open and r.open.inv()) > 1
        return if (!recount && seen < if (back || leap) CHANGE_CONFIRM_RUNS else 2) state else move(r, back)
    }

    /** Bekræftet ændring: husk hvad der skete med bomben og hoppet, og find fasen. */
    private fun move(r: MimicScanner.Reading, back: Boolean): State {
        if (back || state.open == 0L) {
            from = -1
            asUsual = 0
            unusual = 0
            start = startOf(r) ?: maxOf(Mimic.HOLES - maxOf(0, Mimic.bombsLeft(r.open) - Mimic.BOMBS), 0)
            odd = 0
        } else if (r.open != state.open) {
            from = state.at
            still = 0
            single = state.phase != Phase.MOVING && java.lang.Long.bitCount(state.open xor r.open) == 1
        }
        countHop(r)
        return settle(r)
    }

    /** Var hoppet fra bombefeltet det, [Mimic.jump] ville gætte? */
    private fun countHop(r: MimicScanner.Reading) {
        val valid = from >= 0 && r.at != from && single
        if (valid && Mimic.hops(r.open, from) and Mimic.bit(r.at) != 0L) {
            if (Mimic.jump(r.open, from) == r.at) asUsual++ else unusual++
        }
    }

    private fun settle(r: MimicScanner.Reading): State {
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
        val sameBoard = s != null && s != start && r.open == state.open
        val ready = sameBoard && r.at == state.at && state.phase != Phase.MOVING
        if (!ready) { odd = 0; return false }
        odd++
        val done = odd >= RECOUNT
        if (done) {
            start = s ?: start
            odd = 0
        }
        return done
    }

    private companion object {
        const val HIDE_AFTER = 2
        /** Hopper den slet ikke, fortsætter vi efter så mange billeder i stedet for at hænge. */
        const val WAIT_HOP = 8
        const val RECOUNT = 5
        const val CHANGE_CONFIRM_RUNS = 3
    }
}
