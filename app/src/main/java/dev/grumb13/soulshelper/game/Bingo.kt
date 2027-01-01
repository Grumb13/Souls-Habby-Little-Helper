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

    /** Spilmål: flest bingoer (standard til missioner) eller størst chance for 4-bingo hovedpræmie-kisten. */
    enum class Goal { MOST_BINGOS, CHEST_4 }

    /** Åbn [cell]; [expected] er forventet antal bingoer ([Goal.MOST_BINGOS]) eller chance for 4+ ([Goal.CHEST_4]). */
    data class Advice(val cell: Int, val expected: Float)

    /**
     * Det bedste felt at åbne. Eksakt: alle måder, resten af pladen kan gå på, regnes igennem, når spillets
     * felter er helt tilfældige. Tur 1 og samtlige 49 D4-kanoniske tur-2-brætter slås op direkte (0 ms, 0 MB);
     * tur 3 (k = 4) bruger 8 MB og derefter 4× mindre pr. tur. Null, når det ikke er spillerens tur, eller pladen er færdig.
     */
    fun advise(open: Int, goal: Goal = Goal.MOST_BINGOS, cancelled: () -> Boolean = { false }): Advice? {
        val k = Integer.bitCount(open)
        if (k >= OPENED || k % 2 != 0) return null
        if (k == 0) return Advice(CELLS / 2, if (goal == Goal.CHEST_4) FIRST_CHEST4 else FIRST)
        if (k == 2) return secondTurn(open, goal)
        if (cancelled()) return null
        val free = (0 until CELLS).filter { open shr it and 1 == 0 }
        val left = OPENED - k
        // Linjerne udtrykt i de lukkede felter. En færdig linje bliver 0 og tæller derfor altid med.
        val lines = IntArray(LINES.size) { l -> free.indices.sumOf { i -> if (LINES[l] shr free[i] and 1 == 1) 1 shl i else 0 } }
        if (Native.on) {
            val out = IntArray(free.size)
            when (Native.bingo(lines, free.size, left, goal == Goal.CHEST_4, { cancelled() }, out)) {
                1 -> return best(free) { Float.fromBits(out[it]) }
                0 -> return null
            }
        }
        val full = (1 shl free.size) - 1
        val value = FloatArray(1 shl free.size)
        for (m in full downTo 0) {
            if (m and 0x3fff == 0 && cancelled()) return null
            val j = Integer.bitCount(m)
            if (j > left) continue
            if (j == left) {
                var n = 0
                for (l in lines) if (m and l == l) n++
                value[m] = when (goal) {
                    Goal.MOST_BINGOS -> if (n <= TOP) n.toFloat() else TOP + 1e-3f * (n - TOP)
                    Goal.CHEST_4 -> (if (n >= TOP) 1f else 0f) + 1e-4f * n
                }
                continue
            }
            var rest = full and m.inv(); var sum = 0f; var best = -1f
            while (rest != 0) {
                val bit = rest and -rest
                rest = rest xor bit
                val v = value[m or bit]
                sum += v
                if (v > best) best = v
            }
            value[m] = if (j % 2 == 0) best else sum / (free.size - j)
        }
        return best(free) { value[1 shl it] }
    }

    private inline fun best(free: List<Int>, value: (Int) -> Float): Advice {
        var pick = 0
        for (i in free.indices) if (value(i) > value(pick) + 1e-7f) pick = i
        return Advice(free[pick], value(pick))
    }

    private fun d4(i: Int, sym: Int): Int {
        var r = i / N; var c = i % N
        if (sym and 1 != 0) r = N - 1 - r
        if (sym and 2 != 0) c = N - 1 - c
        if (sym and 4 != 0) { val t = r; r = c; c = t }
        return r * N + c
    }

    private fun invD4(i: Int, sym: Int): Int {
        var r = i / N; var c = i % N
        if (sym and 4 != 0) { val t = r; r = c; c = t }
        if (sym and 2 != 0) c = N - 1 - c
        if (sym and 1 != 0) r = N - 1 - r
        return r * N + c
    }

    /**
     * Eksakt opslag for samtlige 300 mulige tur-2-brætter (49 unikke under kvadratets D4-symmetri).
     * Eliminerer 32 MB-allokering og OOM-risiko helt (0 ms, 0 MB).
     */
    private fun secondTurn(open: Int, goal: Goal): Advice {
        val a = Integer.numberOfTrailingZeros(open)
        val b = Integer.numberOfTrailingZeros(open xor (1 shl a))
        var bestKey = Int.MAX_VALUE; var bestSym = 0
        for (sym in 0 until 8) {
            val x = d4(a, sym); val y = d4(b, sym)
            val key = minOf(x, y) * CELLS + maxOf(x, y)
            if (key < bestKey) { bestKey = key; bestSym = sym }
        }
        val idx = T2_KEYS.binarySearch(bestKey)
        val cells = if (goal == Goal.CHEST_4) T2_CHEST_CELL else T2_MOST_CELL
        val vals = if (goal == Goal.CHEST_4) T2_CHEST_VAL else T2_MOST_VAL
        return Advice(invD4(cells[idx], bestSym), vals[idx])
    }

    /** Værdien af en tom plade, når midten åbnes først (regnet ud over alle 2^25 stillinger). */
    const val FIRST = 3.225f
    const val FIRST_CHEST4 = 0.2627f

    private val T2_KEYS = intArrayOf(
        1, 2, 3, 4, 6, 7, 8, 9, 12, 13, 14, 18, 19, 24, 27, 28, 30, 31, 32, 33, 34, 35, 36, 37, 38,
        39, 41, 42, 43, 44, 46, 47, 48, 56, 57, 60, 61, 62, 66, 67, 72, 157, 158, 162, 163, 168, 186, 187, 192
    )
    private val T2_MOST_CELL = intArrayOf(
        12, 12, 12, 12, 12, 12, 12, 6, 6, 12, 12, 6, 18, 6, 0, 0, 12, 12, 12, 4, 12, 12, 16, 4, 12,
        12, 12, 12, 0, 12, 16, 12, 12, 12, 12, 12, 12, 0, 12, 12, 12, 12, 12, 0, 12, 0, 12, 8, 12
    )
    private val T2_MOST_VAL = floatArrayOf(
        3.1877646f, 3.1654470f, 3.1877646f, 3.2947505f, 3.3224459f, 3.1565423f, 3.2951829f, 3.1767449f, 3.3224459f, 3.1565423f,
        3.1510363f, 3.3224459f, 3.1767449f, 3.3224456f, 3.1341813f, 3.1343248f, 3.0142426f, 3.1877649f, 3.0220556f, 3.1767454f,
        3.0150549f, 3.0220559f, 3.1341813f, 3.1877649f, 3.0218718f, 3.0220559f, 3.1877646f, 3.0220556f, 3.1767454f, 3.0142426f,
        3.1343248f, 3.0218720f, 3.0080955f, 3.1565423f, 3.0937109f, 3.0107710f, 3.0144174f, 3.1654470f, 3.1565423f, 3.0937109f,
        3.0902145f, 3.1654465f, 3.2947502f, 3.3224459f, 3.1510367f, 3.3224459f, 3.0107713f, 3.1654470f, 3.0902140f
    )
    private val T2_CHEST_CELL = intArrayOf(
        12, 12, 12, 12, 12, 12, 12, 12, 6, 12, 12, 6, 12, 6, 12, 12, 12, 12, 12, 12, 12, 12, 12, 0, 12,
        12, 12, 12, 12, 12, 12, 12, 12, 12, 12, 12, 12, 0, 12, 12, 12, 12, 12, 0, 12, 0, 12, 6, 12
    )
    private val T2_CHEST_VAL = floatArrayOf(
        0.2363583f, 0.2157273f, 0.2363583f, 0.3220173f, 0.3359591f, 0.2087044f, 0.3227315f, 0.2269312f, 0.3359591f, 0.2087044f,
        0.2023221f, 0.3359591f, 0.2269312f, 0.3359591f, 0.1913194f, 0.1907924f, 0.1356482f, 0.2363583f, 0.1325627f, 0.2269312f,
        0.1385091f, 0.1325627f, 0.1913194f, 0.2363583f, 0.1362116f, 0.1325627f, 0.2363583f, 0.1325627f, 0.2269312f, 0.1356481f,
        0.1907924f, 0.1362116f, 0.1451508f, 0.2087044f, 0.1554776f, 0.1088962f, 0.1226890f, 0.2157273f, 0.2087044f, 0.1554776f,
        0.1486049f, 0.2157273f, 0.3220173f, 0.3359591f, 0.2023221f, 0.3359591f, 0.1088962f, 0.2157273f, 0.1486049f
    )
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
    val settling get() = (last >= 0 && last != state.open) || (state.phase == Phase.COVERED && runs == 1) ||
        hidden in 1 until HIDE_AFTER || state.phase == Phase.WAITING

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
        // Et træk åbner to felter. Åbner der flere på én gang, kan det være et skær, der ligner åbne felter.
        val leap = state.open != 0 && Integer.bitCount(open and state.open.inv()) > 2
        if (runs < if (shrunk || leap) 3 else 2) return state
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
