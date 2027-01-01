package dev.grumb13.soulshelper.game

/**
 * Søgningen bag [SweetGift.solve]: gennemgangen af 0..2 bytter og vurderingen af hver stilling.
 * Samme rækkefølge som Rust-udgaven, også når flere planer har samme værdi.
 */
internal object SweetGiftSolver {
    private const val MAX_PAIR_SWAPS = SweetGift.CELLS * (SweetGift.CELLS - 1) / 2
    private const val EVAL_PICK_SHIFT = 48
    private const val EVAL_PRIMARY_SHIFT = 32
    private const val EVAL_SECONDARY_SHIFT = 20
    private const val EVAL_SWAPS_SHIFT = 12
    private const val SECOND_SWAP_FROM_INDEX = 3
    private const val SECOND_SWAP_TO_INDEX = 4
    /** Felttypen for et favoritfelt. */
    private const val TILE_FAVORITE = 3

    /** Tæller over 36 for P(>= 1 guldfelt) – brugt som tie-breaker ved ens E[Gold] (lavere varians). */
    fun goldSpread36(
        rowGroups: List<Int>,
        colGroups: List<Int>,
        rowCounts: IntArray,
        colCounts: IntArray,
        golds: Long
    ): Int =
        SweetGift.gateScore36(rowGroups, colGroups, rowCounts, colCounts, golds)

    fun tileType(gates: Long, golds: Long, i: Int, fav: Int): Int {
        val b = SweetGift.bit(i)
        return when {
            i == fav -> TILE_FAVORITE
            (gates and b) != 0L -> 2
            (golds and b) != 0L -> 1
            else -> 0
        }
    }

    /**
     * Lægger det vigtigste felt (favorit > GATE > GOLD > NORMAL) som [SweetGift.Swap.from], så pilen peger fra
     * præmie til målfelt.
     */
    fun orientSwap(a: Int, b: Int, gates: Long, golds: Long, fav: Int): SweetGift.Swap =
        if (tileType(gates, golds, a, fav) >= tileType(gates, golds, b, fav))
            SweetGift.Swap(a, b)
        else SweetGift.Swap(b, a)

    fun swapBits(mask: Long, a: Int, b: Int): Long {
        val ba = (mask ushr a) and 1L
        val bb = (mask ushr b) and 1L
        if (ba == bb) return mask
        return mask xor (1L shl a) xor (1L shl b)
    }

    /**
     * Én søgning: først 0 bytter, så 1 bytte, så 2 bytter i begge rækkefølger. [out] får
     * [antal, fra1, til1, fra2, til2].
     */
    class Search(
        private val board: SweetGift.Board,
        private val favorite: Int,
        private val effectiveGoal: SweetGift.Goal,
        private val allowCrossAxis: Boolean,
        private val out: IntArray,
    ) {
        private var bestKey = 0L
        private var bestMidKey = 0L

        fun run(budget: Int) {
            val g0 = board.gates
            val y0 = board.golds
            out[0] = 0

            // 0 bytter (udgangspunkt)
            bestKey = evalKey(g0, y0, favorite, 0)
            bestMidKey = bestKey
            val s1A = IntArray(MAX_PAIR_SWAPS)
            val s1B = IntArray(MAX_PAIR_SWAPS)
            val n1 = collectSwaps(g0, y0, favorite, s1A, s1B)

            // 1 bytte
            for (k in 0 until n1) {
                val a = s1A[k]; val b = s1B[k]
                val g1 = SweetGiftSolver.swapBits(g0, a, b)
                val y1 = SweetGiftSolver.swapBits(y0, a, b)
                val f1 = SweetGift.moved(favorite, a, b)
                val key1 = evalKey(g1, y1, f1, 1)
                if (key1 > bestKey) {
                    bestKey = key1; bestMidKey = key1
                    out[0] = 1; out[1] = a; out[2] = b
                }
            }

            // Prøv begge rækkefølger, så den bedste mellemstilling vinder ved pointlighed.
            if (budget >= 2) {
                val s2A = IntArray(MAX_PAIR_SWAPS)
                val s2B = IntArray(MAX_PAIR_SWAPS)
                for (k1 in 0 until n1) trySecond(s1A[k1], s1B[k1], s2A, s2B)
            }
        }

        /** Ét første bytte fulgt af alle mulige andet-bytter. */
        private fun trySecond(a1: Int, b1: Int, s2A: IntArray, s2B: IntArray) {
            val g1 = SweetGiftSolver.swapBits(board.gates, a1, b1)
            val y1 = SweetGiftSolver.swapBits(board.golds, a1, b1)
            val f1 = SweetGift.moved(favorite, a1, b1)
            val midKey = evalKey(g1, y1, f1, 1)
            val n2 = collectSwaps(g1, y1, f1, s2A, s2B)
            for (k2 in 0 until n2) {
                val a2 = s2A[k2]; val b2 = s2B[k2]
                if (a2 == a1 && b2 == b1) continue
                val g2 = SweetGiftSolver.swapBits(g1, a2, b2)
                val y2 = SweetGiftSolver.swapBits(y1, a2, b2)
                val f2 = SweetGift.moved(f1, a2, b2)
                val key2 = evalKey(g2, y2, f2, 2)
                if (beats(key2, midKey)) {
                    bestKey = key2; bestMidKey = midKey
                    out[0] = 2; out[1] = a1; out[2] = b1
                    out[SECOND_SWAP_FROM_INDEX] = a2; out[SECOND_SWAP_TO_INDEX] = b2
                }
            }
        }

        /** Slår [key2] den bedste plan, eller er den lige så god med en bedre mellemstilling? */
        private fun beats(key2: Long, midKey: Long): Boolean {
            if (key2 > bestKey) return true
            return key2 == bestKey && out[0] == 2 && midKey > bestMidKey
        }

        private fun evalKey(gates: Long, golds: Long, fav: Int, swapsUsed: Int): Long {
            val ga = SweetGift.gateScore36(board.rowGroups, board.colGroups, board.rowCounts, board.colCounts, gates)
            val go = SweetGift.goldScore36(board.rowCounts, board.colCounts, golds)
            val sp = SweetGiftSolver.goldSpread36(
                board.rowGroups, board.colGroups, board.rowCounts, board.colCounts, golds
            )
            val primary = if (effectiveGoal == SweetGift.Goal.GOLDEN_GATE) ga else go
            val secondary = if (effectiveGoal == SweetGift.Goal.GOLDEN_GATE) go else ga
            val pick = if (fav < 0) 0 else board.cellWeight(fav)
            // Favoritten først. Derefter: 1) primær EV/chance, 2) sekundær EV/chance, 3) færrest bytter, 4) størst
            // gold-spredning.
            return (pick.toLong() shl EVAL_PICK_SHIFT) or
                (primary.toLong() shl EVAL_PRIMARY_SHIFT) or
                (secondary.toLong() shl EVAL_SECONDARY_SHIFT) or
                ((SweetGift.MAX_SWAPS - swapsUsed).toLong() shl EVAL_SWAPS_SHIFT) or
                sp.toLong()
        }

        /**
         * Samler alle meningsfulde bytter (a < b), hvor mindst ét af felterne er GATE eller GOLD,
         * og de to felter ikke har samme type (at bytte to ens typer ændrer intet). Favoritten [fav] er sin egen
         * type.
         */
        private fun collectSwaps(gates: Long, golds: Long, fav: Int, outA: IntArray, outB: IntArray): Int {
            val important = gates or golds
            var n = 0
            var m = important
            while (m != 0L) {
                val i = java.lang.Long.numberOfTrailingZeros(m)
                m = m and (m - 1)
                val ri = i / SweetGift.N
                val ci = i % SweetGift.N
                val typeI = SweetGiftSolver.tileType(gates, golds, i, fav)
                for (j in 0 until SweetGift.CELLS) {
                    val typeJ = SweetGiftSolver.tileType(gates, golds, j, fav)
                    // Undgå dubletter når begge er vigtige (GATE <-> GOLD): kun medtag i < j.
                    val noDuplicate = typeJ == 0 || j >= i
                    if (typeJ != typeI && noDuplicate && withinAxis(j, ri, ci)) {
                        outA[n] = minOf(i, j)
                        outB[n] = maxOf(i, j)
                        n++
                    }
                }
            }
            return n
        }

        private fun withinAxis(j: Int, ri: Int, ci: Int) =
            allowCrossAxis || (j / SweetGift.N == ri || j % SweetGift.N == ci)
    }
}
