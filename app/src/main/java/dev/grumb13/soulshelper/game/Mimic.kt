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
