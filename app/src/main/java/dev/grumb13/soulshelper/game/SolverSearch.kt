package dev.grumb13.soulshelper.game

/**
 * Tabelsøgningen bag [Solver]: de lovlige placeringer, deres forventede rest og reserven uden
 * tabel. Samme rækkefølge og samme udregninger, som da de stod i [Solver].
 */
internal object SolverSearch {
    /** Så tæt på hinanden regnes to træk for lige gode (under tabellens afrunding, 1/8192). */
    const val TIE = 5e-5f
    private const val GAIN_WEIGHT = 1000
    private const val FREE_ANCHOR_SCORE = 100
    private const val LINE_SCORE = 10

    /** Prisen for Flip All her, eller uendeligt når den ikke er tilladt. */
    fun flipCost(mask: Int, target: Int, holdUnknown: Boolean): Float {
        val allowFlip =
            target == Board.CELLS && Board.isPossible(mask) && (!holdUnknown || Board.count(mask) >= Board.CELLS - 1)
        return if (allowFlip) LuckyTable.flipCost(Board.count(mask)) else Float.POSITIVE_INFINITY
    }

    /**
     * Forventet rest efter et træk. Kan brættet ikke nås i spillet (fejlaflæst felt), bruges den
     * del, der kan ([Board.core]); de uforklarede felter regnes som uvendte. Det er et forsigtigt
     * skøn: flere vendte felter er aldrig værre. [hold] null = ukendt: gennemsnit over de 5 former.
     */
    fun value(table: LuckyTable, after: Int, hold: Shape?): Float? {
        if (hold != null) {
            // core(after) == after for ethvert muligt bræt, og alle mulige bræt står i tabellen.
            // For et umuligt bræt tæller de uforklarede felter ikke med (heller ikke mod målet).
            return table.w(Board.core(after), hold)
        }
        return averageValue(table, after)
    }

    /** Gennemsnit over de 5 former; null hvis én af dem ikke findes (ukendt Hold). */
    private fun averageValue(table: LuckyTable, after: Int): Float? {
        var sum = 0f
        for (h in Shape.entries) {
            val w = value(table, after, h) ?: return null
            sum += w
        }
        return sum / Shape.entries.size
    }

    /**
     * Laveste forventede rest ifølge tabellen, som selv tæller linjer, ekstra felter og prikkens felt
     * med. Først findes den laveste værdi, så vælges blandt de træk, der er lige så gode: prikken på et
     * uvendt felt, flere nye felter nu, aktuel blok (sparer et tryk).
     */
    fun optimal(mask: Int, current: Shape, hold: Shape?, table: LuckyTable): Suggestion.Place? {
        table.prepare(Board.core(mask))
        val moves = collectPlaces(mask, current, hold, table)
        val least = moves?.minOfOrNull { it.movesLeft!! } ?: return null
        return moves.filter { it.movesLeft!! <= least + TIE }
            .maxWith(compareBy({ freeAnchor(mask, it.row, it.col) }, { it.gain }, { !it.useHold }))
    }

    /** Alle lovlige placeringer med deres forventede rest; null hvis en rest ikke står i tabellen. */
    private fun collectPlaces(
        mask: Int, current: Shape, hold: Shape?, table: LuckyTable,
    ): ArrayList<Suggestion.Place>? {
        val moves = ArrayList<Suggestion.Place>()
        val options = if (hold == null) listOf(false to current) else listOf(false to current, true to hold)
        for ((useHold, shape) in options) {
            val holdAfter = if (useHold) current else hold
            for (cell in 0 until Board.CELLS) {
                val r = cell / Board.N
                val c = cell % Board.N
                if (!Board.isValid(mask, shape, r, c)) continue
                val after = Board.place(mask, shape, r, c)
                val rest = value(table, after, holdAfter) ?: return null
                val cost = 1f + rest + if (freeAnchor(mask, r, c)) 0f else table.dotCost
                moves += Suggestion.Place(
                    useHold,
                    shape,
                    r,
                    c,
                    after and mask.inv(),
                    Board.count(after) - Board.count(mask),
                    cost
                )
            }
        }
        return moves
    }

    /** Er feltet, spilleren skal trykke på, endnu ikke vendt? (Om spillet godtager et vendt felt, er ikke afprøvet.) */
    private fun freeAnchor(mask: Int, r: Int, c: Int) = mask and Board.bit(r, c) == 0

    /** En placering af [current], der når [target] med det samme (flest belønninger), ellers null. */
    fun finishNow(mask: Int, current: Shape, target: Int): Suggestion.Place? {
        val wins = ArrayList<Suggestion.Place>()
        for (cell in 0 until Board.CELLS) {
            val r = cell / Board.N
            val c = cell % Board.N
            if (!Board.isValid(mask, current, r, c)) continue
            val after = Board.place(mask, current, r, c)
            if (Board.count(Board.core(after)) >= target) wins += Suggestion.Place(
                false,
                current,
                r,
                c,
                after and mask.inv(),
                Board.count(after) - Board.count(mask),
                1f
            )
        }
        return wins.maxWithOrNull(compareBy({
            freeAnchor(mask, it.row, it.col)
        }, { Board.fullLines(mask or it.newCells) }, { it.gain }))
    }

    /** Reserve uden tabel (eller ved en fejlaflæst, umulig stilling): flest nye felter nu. */
    fun greedy(mask: Int, current: Shape, hold: Shape?): Suggestion {
        var best: Suggestion.Place? = null
        var bestScore = Int.MIN_VALUE
        val options = if (hold == null) listOf(false to current) else listOf(false to current, true to hold)
        for ((useHold, shape) in options) {
            for (cell in 0 until Board.CELLS) {
                val r = cell / Board.N
                val c = cell % Board.N
                if (!Board.isValid(mask, shape, r, c)) continue
                val after = Board.place(mask, shape, r, c)
                val gain = Board.count(after) - Board.count(mask)
                // Flest nye felter først, så prikken på et uvendt felt, så fuldførte linjer, så hellere den aktuelle
                // blok.
                val score = gain * GAIN_WEIGHT +
                    (if (freeAnchor(mask, r, c)) FREE_ANCHOR_SCORE else 0) +
                    Board.fullLines(after) * LINE_SCORE +
                    if (useHold) 0 else 1
                if (score > bestScore) {
                    bestScore = score
                    best = Suggestion.Place(useHold, shape, r, c, after and mask.inv(), gain)
                }
            }
        }
        // Ingen lovlig placering kan kun ske på et fuldt bræt; under målet er det en fejlaflæsning.
        return best ?: if (Board.count(mask) == Board.CELLS) Suggestion.Done else Suggestion.NoBlock
    }
}
