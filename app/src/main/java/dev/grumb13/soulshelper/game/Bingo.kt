package dev.grumb13.soulshelper.game

/**
 * Magic Bingo: 5×5 felter og 8 ture. I hver tur åbner spilleren ét felt, og spillet åbner et tilfældigt bagefter.
 * Pladen er en bitmaske: bit (række × 5 + kolonne) er sat, når feltet er åbent.
 */
object Bingo {
    const val N = 5
    const val CELLS = N * N
    const val TURNS = 8
    const val OPENED = 2 * TURNS
    /** Der er præmier for 1–4 bingoer; flere tæller ikke. */
    const val TOP = 4

    /** 5 rækker, 5 kolonner og 2 diagonaler. */
    val LINES: IntArray = (0 until N).flatMap { i ->
        listOf((0 until N).sumOf { 1 shl (i * N + it) }, (0 until N).sumOf { 1 shl (it * N + i) })
    }.plus((0 until N).sumOf { 1 shl (it * (N + 1)) }).plus((0 until N).sumOf { 1 shl ((it + 1) * (N - 1)) }).toIntArray()

    fun bingos(open: Int): Int = LINES.count { open and it == it }

    /** Åbn [cell]; [expected] er det antal bingoer (højst [TOP]), man i snit ender med ved bedste spil. */
    data class Advice(val cell: Int, val expected: Float)

    /**
     * Det bedste felt at åbne. Eksakt: alle måder, resten af pladen kan gå på, regnes igennem, når spillets
     * felter er helt tilfældige. Tager længst med 2 åbne felter (2^23 stillinger, 32 MB); derefter 4 gange
     * mindre pr. tur. Null, når det ikke er spillerens tur, eller pladen er færdig.
     */
    fun advise(open: Int): Advice? {
        val k = Integer.bitCount(open)
        if (k >= OPENED || k % 2 != 0) return null
        if (k == 0) return Advice(CELLS / 2, FIRST)     // 2^25 stillinger er for meget på en telefon; svaret er altid midten
        val free = (0 until CELLS).filter { open shr it and 1 == 0 }
        val left = OPENED - k
        // Linjerne udtrykt i de lukkede felter. En færdig linje bliver 0 og tæller derfor altid med.
        val lines = IntArray(LINES.size) { l -> free.indices.sumOf { i -> if (LINES[l] shr free[i] and 1 == 1) 1 shl i else 0 } }
        val full = (1 shl free.size) - 1
        val value = FloatArray(1 shl free.size)
        for (m in full downTo 0) {
            val j = Integer.bitCount(m)
            if (j > left) continue
            if (j == left) {
                var n = 0
                for (l in lines) if (m and l == l) n++
                value[m] = minOf(n, TOP).toFloat()
                continue
            }
            var rest = full and m.inv(); var sum = 0f; var best = 0f
            while (rest != 0) {
                val bit = rest and -rest
                rest = rest xor bit
                val v = value[m or bit]
                sum += v
                if (v > best) best = v
            }
            value[m] = if (j % 2 == 0) best else sum / (free.size - j)
        }
        var pick = 0
        for (i in free.indices) if (value[1 shl i] > value[1 shl pick]) pick = i
        return Advice(free[pick], value[1 shl pick])
    }

    /** Værdien af en tom plade, når midten åbnes først (regnet ud én gang over alle 2^25 stillinger). */
    const val FIRST = 3.225f
}

/**
 * Følger pladen fra billede til billede. En aflæsning gælder først, når den er set to gange i træk,
 * så en vende-animation ikke giver et forkert råd.
 */
class BingoTracker {
    enum class Phase { WAITING, PLAY, TURNING, DONE, COVERED }
    data class State(val phase: Phase, val open: Int)

    var state = State(Phase.WAITING, 0); private set
    private var last = -1
    private var runs = 0
    private var hidden = 0

    /** Ny aflæsning er på vej, men ikke bekræftet endnu: tag næste billede hurtigt. */
    val settling get() = last != state.open || hidden in 1 until HIDE_AFTER || state.phase == Phase.WAITING

    /** [open]: de åbne felter, eller null når pladen ikke kan ses klart. */
    fun onReading(open: Int?): State {
        if (open == null || Integer.bitCount(open) > Bingo.OPENED) {
            last = -1; runs = 0
            if (++hidden >= HIDE_AFTER) state = State(Phase.COVERED, state.open)
            return state
        }
        hidden = 0
        if (open == last) runs++ else { last = open; runs = 1 }
        // Åbne felter lukker sig kun ved Reset, og så er pladen tom. Alt andet skal ses en gang mere.
        val shrunk = open != 0 && state.open and open.inv() != 0
        if (runs < if (shrunk) 3 else 2) return state
        val n = Integer.bitCount(open)
        state = State(when {
            n == Bingo.OPENED -> Phase.DONE
            n % 2 != 0 -> Phase.TURNING          // spilleren har åbnet sit felt; spillets eget mangler
            else -> Phase.PLAY
        }, open)
        return state
    }

    private companion object { const val HIDE_AFTER = 2 }
}
