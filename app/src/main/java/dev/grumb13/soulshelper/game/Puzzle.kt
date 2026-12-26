package dev.grumb13.soulshelper.game

/** De 5 blokformer. Offsets er (række, kolonne) i forhold til det trykkede felt (spillets Tips). */
enum class Shape(val label: String, val offsets: List<Pair<Int, Int>>) {
    H3("3-line", listOf(0 to -1, 0 to 0, 0 to 1)),
    L("L", listOf(0 to 0, 0 to 1, 1 to 0)),
    O("2×2", listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1)),
    T("T", listOf(0 to -1, 0 to 0, 0 to 1, 1 to 0)),
    PLUS("Cross", listOf(-1 to 0, 0 to -1, 0 to 0, 0 to 1, 1 to 0));

    /** Formens celler flyttet op i øverste venstre hjørne (bruges til genkendelse og tegning). */
    val pattern: Set<Pair<Int, Int>> by lazy {
        val minR = offsets.minOf { it.first }
        val minC = offsets.minOf { it.second }
        offsets.map { (it.first - minR) to (it.second - minC) }.toSet()
    }
}

/** Brættet som 25-bit maske; bit r*5+c sat = vendt. */
object Board {
    const val N = 5
    const val CELLS = N * N

    fun bit(r: Int, c: Int) = 1 shl (r * N + c)

    /** Felter blokken dækker på brættet. Dele udenfor brættet tæller ikke. */
    fun cover(shape: Shape, r: Int, c: Int): Int {
        var m = 0
        for ((dr, dc) in shape.offsets) {
            val rr = r + dr
            val cc = c + dc
            if (rr in 0 until N && cc in 0 until N) m = m or bit(rr, cc)
        }
        return m
    }

    /** Spillet tillader kun placeringer, der vender mindst ét nyt felt. */
    fun isValid(mask: Int, shape: Shape, r: Int, c: Int) = cover(shape, r, c) and mask.inv() != 0

    fun place(mask: Int, shape: Shape, r: Int, c: Int): Int = mask or cover(shape, r, c)

    /** Alle 125 placeringers felter (5 former × 25 trykfelter). */
    private val allCovers: IntArray by lazy {
        IntArray(Shape.entries.size * CELLS) { i -> cover(Shape.entries[i / CELLS], (i % CELLS) / N, (i % CELLS) % N) }
    }

    /**
     * Den største del af [mask], som rigtige placeringer kan have lavet: foreningen af alle
     * placeringer, der ligger helt inden for [mask]. Et bræt kan nås i spillet, netop når
     * `core(mask) == mask`. Ellers er mindst ét felt fejlaflæst (fx et enkelt vendt felt i midten).
     */
    fun core(mask: Int): Int {
        var m = 0
        for (c in allCovers) if (c and mask == c) m = m or c
        return m
    }

    fun isPossible(mask: Int) = core(mask) == mask

    fun count(mask: Int) = Integer.bitCount(mask)

    private fun lineMask(i: Int, row: Boolean): Int {
        var m = 0
        for (k in 0 until N) m = m or if (row) bit(i, k) else bit(k, i)
        return m
    }

    fun fullLines(mask: Int): Int {
        var n = 0
        for (i in 0 until N) {
            if (mask and lineMask(i, true) == lineMask(i, true)) n++
            if (mask and lineMask(i, false) == lineMask(i, false)) n++
        }
        return n
    }
}

/** Forslag fra løseren. */
sealed interface Suggestion {
    /**
     * Placér [shape] med det trykkede felt i ([row], [col]). [useHold]: tryk først Hold (bytter).
     * [movesLeft]: forventet antal placeringer til målet inkl. denne, eller null (ingen tabel).
     */
    data class Place(val useHold: Boolean, val shape: Shape, val row: Int, val col: Int, val newCells: Int, val gain: Int, val movesLeft: Float? = null) : Suggestion
    data class PutInHold(val shape: Shape) : Suggestion
    /** Kun mål 25, når kisten er hentet: Flip All er billigere end at lægge flere blokke. [tickets]: forventet pris. */
    data class FlipAll(val tickets: Int) : Suggestion
    data object Done : Suggestion
    data object NoBlock : Suggestion
}

/**
 * Løseren. Mål: nå [target] vendte felter på så få placeringer som muligt i gennemsnit (alle
 * placeringer koster det samme).
 *
 * Med [table] er den optimal: hvert lovligt træk (aktuel blok eller blokken i Hold, alle 25 felter)
 * vurderes efter den forventede rest fra tabellen, som regner alle fremtidige blokke igennem til målet.
 * Det kan betyde at vende færre felter nu for at undgå akavede enkeltfelter senere. Koster to træk det
 * samme, vinder det, der i sidste ende giver flest linjer og felter. Regnet ud (PolicyValueTest):
 * 5,51 placeringer og 4,4 hele linjer til 20/25, og 7,56 til 25/25, hvor Flip All tager resten, når
 * det er billigere (7,64 uden).
 *
 * Hold-reglen: en tom Hold fyldes straks. Det er gratis og giver to blokke at vælge imellem
 * (alt man kan med en tom Hold, kan man også bagefter, plus mere).
 *
 * Løseren har ingen hukommelse: forslaget afhænger kun af det aflæste bræt, den aktuelle blok og
 * Hold. Derfor virker den lige godt fra starten, midt i en runde og efter et forkert tryk.
 */
object Solver {
    /**
     * [holdUnknown]: der er en blok i Hold, men den kunne ikke aflæses. Så foreslås aldrig "læg i
     * Hold" (et tryk ville bytte), og kun den aktuelle blok bruges; Hold-blokken regnes som en
     * tilfældig form, når resten vurderes.
     *
     * Trækkene skal være lovlige på det AFLÆSTE bræt (dækker mindst ét felt, der ses som uvendt),
     * så spillet godtager dem, selv om et andet felt er fejlaflæst. Kun vurderingen bruger
     * [Board.core], når brættet er umuligt.
     */
    fun suggest(mask: Int, current: Shape?, hold: Shape?, target: Int, table: LuckyTable? = null,
                holdUnknown: Boolean = false): Suggestion {
        // Et umuligt bræt (fejlaflæst felt) må ikke udløse "færdig" alene på det tal.
        if (Board.count(mask) >= target && (Board.isPossible(mask) || Board.count(Board.core(mask)) >= target)) return Suggestion.Done
        if (current == null) return Suggestion.NoBlock
        // Ét felt mangler: Flip All (0,8) er altid billigere end den billigste placering (1).
        // Ved ukendt Hold undertrykkes Flip All under 24/25, da den ulæste Hold-blok kan være billigere.
        val allowFlip = target == Board.CELLS && Board.isPossible(mask) && (!holdUnknown || Board.count(mask) >= Board.CELLS - 1)
        val flip = if (allowFlip) LuckyTable.flipCost(Board.count(mask)) else Float.POSITIVE_INFINITY
        if (flip < 1f) return flipAll(mask)
        val t = table?.takeIf { it.target == target }
        if (hold == null && !holdUnknown) {
            // Når den aktuelle blok når målet nu, er et tryk på Hold først bare et ekstra tryk.
            finishNow(mask, current, target)?.let { return it }
            // Ved 20..23/25 med tom Hold: hvis selv et gratis træk fra Hold i snit ikke slår Flip All, så spring PutInHold over.
            if (t != null && flip.isFinite()) {
                t.prepare(Board.core(mask))
                val holdEv = t.w(Board.core(mask), current)
                if (holdEv != null && flip <= holdEv + TIE) return flipAll(mask)
            }
            return Suggestion.PutInHold(current)
        }
        if (t != null) optimal(mask, current, hold, t)?.let { return if (flip < it.movesLeft!! - TIE) flipAll(mask) else it }
        return greedy(mask, current, hold)
    }

    private fun flipAll(mask: Int) = Suggestion.FlipAll(LuckyTable.FLIP_TICKETS * (Board.CELLS - Board.count(mask)))

    /** Så tæt på hinanden regnes to træk for lige gode (under tabellens afrunding, 1/8192). */
    private const val TIE = 5e-5f

    /**
     * Forventet rest efter et træk. Kan brættet ikke nås i spillet (fejlaflæst felt), bruges den
     * del, der kan ([Board.core]); de uforklarede felter regnes som uvendte. Det er et forsigtigt
     * skøn: flere vendte felter er aldrig værre. [hold] null = ukendt: gennemsnit over de 5 former.
     */
    private fun value(table: LuckyTable, after: Int, hold: Shape?): Float? {
        if (hold == null) {
            var sum = 0f
            for (h in Shape.entries) sum += value(table, after, h) ?: return null
            return sum / Shape.entries.size
        }
        // core(after) == after for ethvert muligt bræt, og alle mulige bræt står i tabellen.
        // For et umuligt bræt tæller de uforklarede felter ikke med (heller ikke mod målet).
        return table.w(Board.core(after), hold)
    }

    /**
     * Laveste forventede rest ifølge tabellen, som selv tæller linjer, ekstra felter og prikkens felt
     * med. Først findes den laveste værdi, så vælges blandt de træk, der er lige så gode: prikken på et
     * uvendt felt, flere nye felter nu, aktuel blok (sparer et tryk).
     */
    private fun optimal(mask: Int, current: Shape, hold: Shape?, table: LuckyTable): Suggestion.Place? {
        table.prepare(Board.core(mask))
        val moves = ArrayList<Suggestion.Place>()
        val options = if (hold == null) listOf(false to current) else listOf(false to current, true to hold)
        for ((useHold, shape) in options) {
            val holdAfter = if (useHold) current else hold
            for (r in 0 until Board.N) for (c in 0 until Board.N) {
                if (!Board.isValid(mask, shape, r, c)) continue
                val after = Board.place(mask, shape, r, c)
                val rest = value(table, after, holdAfter) ?: return null
                val cost = 1f + rest + if (freeAnchor(mask, r, c)) 0f else table.dotCost
                moves += Suggestion.Place(useHold, shape, r, c, after and mask.inv(), Board.count(after) - Board.count(mask), cost)
            }
        }
        val least = moves.minOfOrNull { it.movesLeft!! } ?: return null
        return moves.filter { it.movesLeft!! <= least + TIE }
            .maxWith(compareBy({ freeAnchor(mask, it.row, it.col) }, { it.gain }, { !it.useHold }))
    }

    /** Er feltet, spilleren skal trykke på, endnu ikke vendt? (Om spillet godtager et vendt felt, er ikke afprøvet.) */
    private fun freeAnchor(mask: Int, r: Int, c: Int) = mask and Board.bit(r, c) == 0

    /** En placering af [current], der når [target] med det samme (flest belønninger), ellers null. */
    private fun finishNow(mask: Int, current: Shape, target: Int): Suggestion.Place? {
        val wins = ArrayList<Suggestion.Place>()
        for (r in 0 until Board.N) for (c in 0 until Board.N) {
            if (!Board.isValid(mask, current, r, c)) continue
            val after = Board.place(mask, current, r, c)
            if (Board.count(Board.core(after)) < target) continue
            wins += Suggestion.Place(false, current, r, c, after and mask.inv(), Board.count(after) - Board.count(mask), 1f)
        }
        return wins.maxWithOrNull(compareBy({ freeAnchor(mask, it.row, it.col) }, { Board.fullLines(mask or it.newCells) }, { it.gain }))
    }

    /** Reserve uden tabel (eller ved en fejlaflæst, umulig stilling): flest nye felter nu. */
    private fun greedy(mask: Int, current: Shape, hold: Shape?): Suggestion {
        var best: Suggestion.Place? = null
        var bestScore = Int.MIN_VALUE
        val options = if (hold == null) listOf(false to current) else listOf(false to current, true to hold)
        for ((useHold, shape) in options) {
            for (r in 0 until Board.N) for (c in 0 until Board.N) {
                if (!Board.isValid(mask, shape, r, c)) continue
                val after = Board.place(mask, shape, r, c)
                val gain = Board.count(after) - Board.count(mask)
                // Flest nye felter først, så prikken på et uvendt felt, så fuldførte linjer, så hellere den aktuelle blok.
                val score = gain * 1000 + (if (freeAnchor(mask, r, c)) 100 else 0) + Board.fullLines(after) * 10 + if (useHold) 0 else 1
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
