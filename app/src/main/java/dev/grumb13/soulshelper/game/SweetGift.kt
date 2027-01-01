package dev.grumb13.soulshelper.game

/**
 * Sweet Gift Event – eksakt solver og rundetracker. Ren Kotlin uden Android.
 *
 * Brættet er 6×6 (36 felter) med 6 bolsjer langs toppen (kolonner) og 6 kager langs venstre kant (rækker).
 * Spillet trækker ét bolsje fra top-aksen og én kage fra venstre-aksen med sandsynlighed proportional med
 * antallet på aksen (Model B, verificeret på 21 træk i rigtige spilvideoer):
 *
 *   P(række r) = rowCount[r] / 6,   P(kolonne c) = colCount[c] / 6
 *   P(felt r, c) = (rowCount[r] * colCount[c]) / 36
 *
 * Alle heltal-scorer her regnes eksakt som tællere over 36 (ingen afrundingsfejl):
 * - Golden Gate-chance: summen af P(r, c) over *unikke* (rowGroup, colGroup)-par med mindst én Gate
 *   (to Gates i samme gruppe tæller ikke dobbelt).
 * - Guld-præmier (og 100× Epic Hero Fragments på Golden Board): forventet antal vundne guldfelter,
 *   som ved linearitet er summen af P(r, c) over alle guldfelter.
 */
object SweetGift {
    const val N = 6
    const val CELLS = N * N
    const val MAX_SWAPS = 2
    const val VALID_MASK = (1L shl CELLS) - 1L
    private const val MAX_PAIR_SWAPS = CELLS * (CELLS - 1) / 2

    fun bit(i: Int): Long = 1L shl i
    fun cell(r: Int, c: Int): Int = r * N + c
    fun row(i: Int): Int = i / N
    fun col(i: Int): Int = i % N

    enum class Goal { GOLDEN_GATE, GOLD_ITEMS }

    /** Status på bjælken under 6×6-brættet. */
    enum class BarState {
        /** "Rewards position change limit 2/2" eller "1/2" – spilleren kan åbne redigering og bytte. */
        CAN_SWAP,
        /** "Select a reward to change:" (Cancel / Complete) – redigeringstilstand er åben. */
        EDITING,
        /** "Rewards cannot be changed during drawing." – 0/2 bytter tilbage eller runden er i gang. */
        LOCKED,
    }

    /**
     * Et aflæst Sweet Gift-bræt.
     * [rowGroups] og [colGroups] er kanoniserede gruppe-id'er (0..5) for de 6 kager (rækker) og 6 bolsjer (kolonner).
     * [gates] og [golds] er disjunkte 36-bit masker over felterne 0..35.
     */
    data class Board(
        val rowGroups: List<Int>,
        val colGroups: List<Int>,
        val gates: Long,
        val golds: Long,
        val isGolden: Boolean = false,
        val bar: BarState = BarState.CAN_SWAP,
        /** Tallet i bjælken (2 eller 1), når det kunne læses. */
        val swapsLeft: Int? = null,
    ) {
        init {
            require(rowGroups.size == N) { "rowGroups skal have længde $N" }
            require(colGroups.size == N) { "colGroups skal have længde $N" }
            require(rowGroups.all { it in 0 until N }) { "rowGroups-værdier skal ligge i 0..${N - 1}" }
            require(colGroups.all { it in 0 until N }) { "colGroups-værdier skal ligge i 0..${N - 1}" }
            require((gates and VALID_MASK.inv()) == 0L) { "gates har bit uden for 0..${CELLS - 1}" }
            require((golds and VALID_MASK.inv()) == 0L) { "golds har bit uden for 0..${CELLS - 1}" }
            require((gates and golds) == 0L) { "Et felt kan ikke både være GATE og GOLD" }
        }

        val rowCounts: IntArray = IntArray(N) { r -> rowGroups.count { it == rowGroups[r] } }
        val colCounts: IntArray = IntArray(N) { c -> colGroups.count { it == colGroups[c] } }

        /** Tæller over 36 for sandsynligheden for at felt [i] vindes (1..36). */
        fun cellWeight(i: Int): Int = rowCounts[i / N] * colCounts[i % N]

        /** Eksakt sandsynlighed (0..1) for at felt [i] vindes i runden. */
        fun cellProb(i: Int): Double = cellWeight(i) / 36.0

        val gateCount: Int get() = java.lang.Long.bitCount(gates)
        val goldCount: Int get() = java.lang.Long.bitCount(golds)

        /** Samme runde/bræt (akserne og Golden Board-tilstand er uændrede). */
        fun sameAxes(other: Board): Boolean =
            isGolden == other.isGolden && rowGroups == other.rowGroups && colGroups == other.colGroups

        /** Sammenlign et ubekræftet bytte med planen uden at bruge et bytte. Et guld-guld-bytte
         * ændrer kun billedernes rækkefølge. Uden aflæste billeder bruges alene felttyperne. */
        fun preview(now: Board, swap: Swap?, cells: List<Int>?, at: List<Int>?): Preview {
            val shifted = at != null && cells != null && at != cells
            if (!shifted && gates == now.gates && golds == now.golds) return Preview.UNCHANGED
            if (swap == null) return Preview.OTHER
            val expected = withSwap(swap.from, swap.to)
            if (expected.gates != now.gates || expected.golds != now.golds) return Preview.OTHER
            if (at != null && at != cells?.map { moved(it, swap.from, swap.to) }) return Preview.OTHER
            return Preview.MATCH
        }

        /** Nyt bræt efter ombytning af felt [a] og [b]. */
        fun withSwap(a: Int, b: Int): Board = copy(
            gates = swapBits(gates, a, b),
            golds = swapBits(golds, a, b),
        )
    }

    /** Ét konkret bytte mellem felt [from] (vigtigste felt der flyttes) og [to] (målplads). */
    data class Swap(val from: Int, val to: Int)

    enum class Preview { UNCHANGED, MATCH, OTHER }

    /**
     * Optimal bytteplan for et bræt.
     * [swaps] har længde 0..[MAX_SWAPS] og er altid ordnet så [nextSwap] giver størst umiddelbar gevinst
     * allerede efter ét bytte (sikkert også hvis spilleren kun har 1/2 bytte tilbage).
     * [hotMask] markerer felterne med brættets højeste vinderchance (til diskret overlay-fremhævning).
     */
    data class Plan(
        val swaps: List<Swap>,
        val effectiveGoal: Goal,
        val gateBefore: Double,
        val gateAfter: Double,
        val goldBefore: Double,
        val goldAfter: Double,
        val hotMask: Long,
        /** Chancen for favoritten før og efter; null uden favorit. */
        val pickBefore: Double? = null,
        val pickAfter: Double? = null,
    ) {
        val nextSwap: Swap? get() = swaps.firstOrNull()
        val ready: Boolean get() = swaps.isEmpty()
    }

    /** Kanoniserer 6 gruppe-id'er til 0, 1, 2, ... i rækkefølge efter første forekomst. */
    fun canonicalize(raw: IntArray): List<Int> {
        require(raw.size == N)
        val map = HashMap<Int, Int>(N)
        var next = 0
        return List(N) { i -> map.getOrPut(raw[i]) { next++ } }
    }

    /** Tæller over 36 for P(>= 1 Golden Gate) – disjunkte (rowGroup, colGroup)-par summeres eksakt. */
    fun gateScore36(rowGroups: List<Int>, colGroups: List<Int>, rowCounts: IntArray, colCounts: IntArray, gates: Long): Int {
        var mask = gates
        var seenPairs = 0L
        var sum = 0
        while (mask != 0L) {
            val i = java.lang.Long.numberOfTrailingZeros(mask)
            mask = mask and (mask - 1)
            val r = i / N
            val c = i % N
            val pairBit = 1L shl (rowGroups[r] * N + colGroups[c])
            if ((seenPairs and pairBit) == 0L) {
                seenPairs = seenPairs or pairBit
                sum += rowCounts[r] * colCounts[c]
            }
        }
        return sum
    }

    /** Tæller over 36 for E[antal vundne guldfelter]. */
    fun goldScore36(rowCounts: IntArray, colCounts: IntArray, golds: Long): Int {
        var mask = golds
        var sum = 0
        while (mask != 0L) {
            val i = java.lang.Long.numberOfTrailingZeros(mask)
            mask = mask and (mask - 1)
            sum += rowCounts[i / N] * colCounts[i % N]
        }
        return sum
    }

    /** Tæller over 36 for P(>= 1 guldfelt) – brugt som tie-breaker ved ens E[Gold] (lavere varians). */
    private fun goldSpread36(rowGroups: List<Int>, colGroups: List<Int>, rowCounts: IntArray, colCounts: IntArray, golds: Long): Int =
        gateScore36(rowGroups, colGroups, rowCounts, colCounts, golds)

    /** Bitmaske over alle felter, der opnår brættets højeste sandsynlighed. */
    fun hotCells(board: Board): Long {
        var maxW = 0
        for (i in 0 until CELLS) maxW = maxOf(maxW, board.cellWeight(i))
        var mask = 0L
        for (i in 0 until CELLS) if (board.cellWeight(i) == maxW) mask = mask or bit(i)
        return mask
    }

    /**
     * Finder eksakt optimal bytteplan på 0..[maxSwaps] bytter (< 1 ms, nul heap-allokering i søgningen).
     * Skifter automatisk til [Goal.GOLD_ITEMS], når brættet er et Golden Board eller ikke har nogen Gates.
     * [allowCrossAxis] styrer, om bytter må gå frit over hele 6×6-brættet (standard) eller kun inden for samme række/kolonne.
     * [favorite] er guldfeltet med den præmie, spilleren helst vil have (-1 = ingen). Dens chance går forud for alt andet.
     */
    fun solve(
        board: Board,
        maxSwaps: Int = MAX_SWAPS,
        goal: Goal = Goal.GOLDEN_GATE,
        allowCrossAxis: Boolean = true,
        favorite: Int = -1,
    ): Plan {
        require(favorite == -1 || favorite in 0 until CELLS && board.golds and bit(favorite) != 0L) { "Favoritten skal ligge på et guldfelt" }
        val effectiveGoal = if (board.isGolden || board.gates == 0L) Goal.GOLD_ITEMS else goal
        val rg = board.rowGroups
        val cg = board.colGroups
        val rc = board.rowCounts
        val cc = board.colCounts
        val hot = hotCells(board)

        val g0 = board.gates
        val y0 = board.golds
        val gate0 = gateScore36(rg, cg, rc, cc, g0)
        val gold0 = goldScore36(rc, cc, y0)
        val budget = if (board.bar == BarState.LOCKED) 0 else maxSwaps.coerceIn(0, MAX_SWAPS)

        // Begge motorer leverer [antal, fra1, til1, fra2, til2]. Afspil kun vinderplanen,
        // så favorit, visningsrækkefølge og slutscore altid beregnes på samme måde.
        val moves = IntArray(1 + 2 * MAX_SWAPS)
        if (budget > 0) {
            val solved = Native.on && Native.sweet(
                (rg + cg).toIntArray(), g0, y0, favorite, effectiveGoal == Goal.GOLD_ITEMS,
                budget, allowCrossAxis, moves
            ) == 1
            if (!solved) search(board, favorite, effectiveGoal, budget, allowCrossAxis, moves)
        }
        var bestG = g0
        var bestY = y0
        var bestF = favorite
        val swaps = List(moves[0]) { i ->
            val from = moves[2 * i + 1]
            val to = moves[2 * i + 2]
            val swap = orientSwap(from, to, bestG, bestY, bestF)
            bestG = swapBits(bestG, from, to)
            bestY = swapBits(bestY, from, to)
            bestF = moved(bestF, from, to)
            swap
        }

        return Plan(
            swaps = swaps,
            effectiveGoal = effectiveGoal,
            gateBefore = gate0 / 36.0,
            gateAfter = gateScore36(rg, cg, rc, cc, bestG) / 36.0,
            goldBefore = gold0 / 36.0,
            goldAfter = goldScore36(rc, cc, bestY) / 36.0,
            hotMask = hot,
            pickBefore = if (favorite < 0) null else board.cellProb(favorite),
            pickAfter = if (bestF < 0) null else board.cellProb(bestF),
        )
    }

    private fun Board.evalKey(effectiveGoal: Goal, gates: Long, golds: Long, fav: Int, swapsUsed: Int): Long {
        val ga = gateScore36(rowGroups, colGroups, rowCounts, colCounts, gates)
        val go = goldScore36(rowCounts, colCounts, golds)
        val sp = goldSpread36(rowGroups, colGroups, rowCounts, colCounts, golds)
        val primary = if (effectiveGoal == Goal.GOLDEN_GATE) ga else go
        val secondary = if (effectiveGoal == Goal.GOLDEN_GATE) go else ga
        val pick = if (fav < 0) 0 else cellWeight(fav)
        // Favoritten først. Derefter: 1) primær EV/chance, 2) sekundær EV/chance, 3) færrest bytter, 4) størst gold-spredning.
        return (pick.toLong() shl 48) or
            (primary.toLong() shl 32) or
            (secondary.toLong() shl 20) or
            ((MAX_SWAPS - swapsUsed).toLong() shl 12) or
            sp.toLong()
    }

    /** Kotlin-reserven følger Rusts søgerækkefølge, også når flere planer har samme værdi. */
    private fun search(board: Board, favorite: Int, effectiveGoal: Goal, budget: Int, allowCrossAxis: Boolean, out: IntArray) {
        val g0 = board.gates
        val y0 = board.golds
        out[0] = 0

        // 0 bytter (udgangspunkt)
        var bestKey = board.evalKey(effectiveGoal, g0, y0, favorite, 0)
        var bestMidKey = bestKey
        val s1A = IntArray(MAX_PAIR_SWAPS)
        val s1B = IntArray(MAX_PAIR_SWAPS)
        val n1 = collectSwaps(g0, y0, favorite, allowCrossAxis, s1A, s1B)

        // 1 bytte
        for (k in 0 until n1) {
            val a = s1A[k]; val b = s1B[k]
            val g1 = swapBits(g0, a, b)
            val y1 = swapBits(y0, a, b)
            val f1 = moved(favorite, a, b)
            val key1 = board.evalKey(effectiveGoal, g1, y1, f1, 1)
            if (key1 > bestKey) {
                bestKey = key1; bestMidKey = key1
                out[0] = 1; out[1] = a; out[2] = b
            }
        }

        // Prøv begge rækkefølger, så den bedste mellemstilling vinder ved pointlighed.
        if (budget >= 2) {
            val s2A = IntArray(MAX_PAIR_SWAPS)
            val s2B = IntArray(MAX_PAIR_SWAPS)
            for (k1 in 0 until n1) {
                val a1 = s1A[k1]; val b1 = s1B[k1]
                val g1 = swapBits(g0, a1, b1)
                val y1 = swapBits(y0, a1, b1)
                val f1 = moved(favorite, a1, b1)
                val midKey = board.evalKey(effectiveGoal, g1, y1, f1, 1)
                val n2 = collectSwaps(g1, y1, f1, allowCrossAxis, s2A, s2B)
                for (k2 in 0 until n2) {
                    val a2 = s2A[k2]; val b2 = s2B[k2]
                    if (a2 == a1 && b2 == b1) continue
                    val g2 = swapBits(g1, a2, b2)
                    val y2 = swapBits(y1, a2, b2)
                    val f2 = moved(f1, a2, b2)
                    val key2 = board.evalKey(effectiveGoal, g2, y2, f2, 2)
                    if (key2 > bestKey || (key2 == bestKey && out[0] == 2 && midKey > bestMidKey)) {
                        bestKey = key2; bestMidKey = midKey
                        out[0] = 2; out[1] = a1; out[2] = b1; out[3] = a2; out[4] = b2
                    }
                }
            }
        }
    }

    /**
     * Samler alle meningsfulde bytter (a < b), hvor mindst ét af felterne er GATE eller GOLD,
     * og de to felter ikke har samme type (at bytte to ens typer ændrer intet). Favoritten [fav] er sin egen type.
     */
    private fun collectSwaps(gates: Long, golds: Long, fav: Int, allowCrossAxis: Boolean, outA: IntArray, outB: IntArray): Int {
        val important = gates or golds
        var n = 0
        var m = important
        while (m != 0L) {
            val i = java.lang.Long.numberOfTrailingZeros(m)
            m = m and (m - 1)
            val ri = i / N
            val ci = i % N
            val typeI = tileType(gates, golds, i, fav)
            for (j in 0 until CELLS) {
                if (j == i) continue
                if (!allowCrossAxis && (j / N != ri && j % N != ci)) continue
                val typeJ = tileType(gates, golds, j, fav)
                if (typeJ == typeI) continue
                // Undgå dubletter når begge er vigtige (GATE <-> GOLD): kun medtag i < j.
                if (typeJ != 0 && j < i) continue
                outA[n] = minOf(i, j)
                outB[n] = maxOf(i, j)
                n++
            }
        }
        return n
    }

    private fun tileType(gates: Long, golds: Long, i: Int, fav: Int): Int {
        val b = bit(i)
        return when {
            i == fav -> 3
            (gates and b) != 0L -> 2
            (golds and b) != 0L -> 1
            else -> 0
        }
    }

    /** Lægger det vigtigste felt (favorit > GATE > GOLD > NORMAL) som [Swap.from], så pilen peger fra præmie til målfelt. */
    private fun orientSwap(a: Int, b: Int, gates: Long, golds: Long, fav: Int): Swap =
        if (tileType(gates, golds, a, fav) >= tileType(gates, golds, b, fav)) Swap(a, b) else Swap(b, a)

    /** Hvor felt [i] ligger efter byttet af [a] og [b]. */
    fun moved(i: Int, a: Int, b: Int): Int = if (i == a) b else if (i == b) a else i

    private fun swapBits(mask: Long, a: Int, b: Int): Long {
        val ba = (mask ushr a) and 1L
        val bb = (mask ushr b) and 1L
        if (ba == bb) return mask
        return mask xor (1L shl a) xor (1L shl b)
    }
}

/**
 * De fire guldpræmier på et Golden Board: billedet, spilleren vælger på, og hvor de ligger nu. Appen kender ikke
 * heltene ved navn. Den følger kun de fire billeder i denne ene runde, så nye helte kræver ingen opdatering.
 */
class SweetHeroes(val size: Int, val pics: List<IntArray>, private val prints: List<IntArray>, cells: List<Int>) {
    /** Feltet, hvert billede ligger på, i samme rækkefølge som [pics]. */
    var cells = cells
        private set
    /** Det valgte billede, eller -1 for Any. */
    var pick = -1
        private set
    /** Har spilleren svaret? */
    var asked = false
        private set

    val pickCell get() = if (pick < 0) -1 else cells[pick]

    fun choose(i: Int) { require(i in -1 until pics.size); pick = i; asked = true }
    fun askAgain() { asked = false }
    fun moveTo(at: List<Int>) { require(at.size == pics.size); cells = at }

    /**
     * Hvor de samme fire billeder ligger i [now], eller null når det er andre billeder. Alle måder at parre dem på prøves
     * samlet, så et skær over ét billede ikke kan bytte om på dem. Ligner to hinanden, regnes de for at ligge stille.
     */
    fun locate(now: SweetHeroes): List<Int>? {
        val n = prints.size
        if (now.prints.size != n) return null
        val cost = Array(n) { a -> FloatArray(n) { b -> dist(prints[a], now.prints[b]) + if (cells[a] == now.cells[b]) 0f else MOVE } }
        var best = Float.MAX_VALUE; var at: List<Int>? = null
        val order = IntArray(n)
        fun go(a: Int, used: Int, sum: Float) {
            if (sum >= best) return
            if (a == n) { best = sum; at = order.map { now.cells[it] }; return }
            for (b in 0 until n) if (used and (1 shl b) == 0) { order[a] = b; go(a + 1, used or (1 shl b), sum + cost[a][b]) }
        }
        go(0, 0, 0f)
        return at?.takeIf { best / n <= SAME }
    }

    companion object {
        private const val MOVE = 2f
        private const val SAME = 30f
        internal fun dist(a: IntArray, b: IntArray): Float { var s = 0; for (i in a.indices) s += kotlin.math.abs(a[i] - b[i]); return s.toFloat() / a.size }
    }
}

/**
 * Holder styr på resterende bytter (2 → 1 → 0) på tværs af skærmbilleder for en aktiv Sweet Gift-runde.
 * Kaldes fra HelperService med hvert gyldigt [SweetGift.Board] fra [SweetGiftScanner].
 */
class SweetGiftTracker {
    /** Så mange ens billeder i træk skal der til. Et bytte flytter to felter; ændrer mere sig, kan det være et skær. */
    fun need(board: SweetGift.Board): Int {
        val b = lastBoard ?: return 2
        val moved = java.lang.Long.bitCount((b.gates xor board.gates) or (b.golds xor board.golds))
        return if (b.sameAxes(board) && moved <= 2) 2 else 3
    }

    var swapsLeft: Int = SweetGift.MAX_SWAPS
        private set
    /** Er [swapsLeft] set på skærmen i denne runde? Startes der midt i et bytte, er tallet skjult, og så er det kun et gæt. */
    var counted = false
        private set
    /** Brættet og antallet af bytter, planen gælder for. Huskes her, så en pause midt i et bytte ikke gør det ugemte bræt til udgangspunktet. */
    var planned: Pair<SweetGift.Board, Int>? = null
    /** Præmierne på det aktuelle Golden Board og spillerens valg. Huskes her, så valget overlever en pause. */
    var heroes: SweetHeroes? = null
    private var lastBoard: SweetGift.Board? = null
    private var committedGates: Long = 0L
    private var committedGolds: Long = 0L
    private var pendingBoard: SweetGift.Board? = null
    private var pendingRuns: Int = 0
    /** Det sidst aflæste antal bytter; gælder først, når det er læst to gange. */
    private var lastRead: Int? = null

    fun reset() {
        lastRead = null; planned = null; heroes = null
        counted = false
        swapsLeft = SweetGift.MAX_SWAPS
        lastBoard = null
        committedGates = 0L
        committedGolds = 0L
        pendingBoard = null
        pendingRuns = 0
    }

    /**
     * Kræver 2 ens aflæsninger i træk (som BingoTracker/MimicTracker) før en tilstandsændring bekræftes,
     * så et 1-frame glimt aldrig brænder et bytte eller låser runden.
     */
    fun onReading(board: SweetGift.Board?): Int {
        if (board == null) { pendingBoard = null; pendingRuns = 0; return swapsLeft }
        // Tallet bekræftes for sig: flimrer det, må det hverken holde brættet tilbage eller selv slå igennem.
        val read = board.swapsLeft
        val sure = if (lastBoard == null || read == lastRead) read else null
        if (read != null) lastRead = read
        val key = board.copy(swapsLeft = null)
        if (key == pendingBoard) pendingRuns++ else { pendingBoard = key; pendingRuns = 1 }
        if (lastBoard == null || pendingRuns >= 2) return update(board.copy(swapsLeft = sure))
        return swapsLeft
    }

    /**
     * Opdaterer tilstand ud fra nyt bekræftet bræt og returnerer estimerede resterende bytter (0..2).
     * [shifted]: to guldpræmier har byttet plads. Det er også et bytte, selv om brættet ser ens ud.
     */
    fun update(board: SweetGift.Board, shifted: Boolean = false): Int {
        val prev = lastBoard
        if (prev == null || !board.sameAxes(prev)) counted = false
        if (board.swapsLeft != null || board.bar == SweetGift.BarState.LOCKED) counted = true
        if (prev == null || !board.sameAxes(prev)) {
            swapsLeft = if (board.bar == SweetGift.BarState.LOCKED) 0 else SweetGift.MAX_SWAPS
            committedGates = board.gates
            committedGolds = board.golds
        } else if (board.bar == SweetGift.BarState.LOCKED) {
            swapsLeft = 0
            committedGates = board.gates
            committedGolds = board.golds
        } else if (prev.bar == SweetGift.BarState.LOCKED || swapsLeft == 0) {
            // Låst op igen (ny runde med samme akser, eller forbigående fejllæsning): genopret mindst 1 / MAX_SWAPS.
            swapsLeft = SweetGift.MAX_SWAPS
            committedGates = board.gates
            committedGolds = board.golds
        } else if (board.bar == SweetGift.BarState.CAN_SWAP) {
            // Tæl kun et bytte når brættet faktisk er ændret i forhold til sidst bekræftede CAN_SWAP-tilstand
            // (så EDITING -> Cancel tilbage til samme bræt aldrig brænder et bytte).
            if (shifted || board.gates != committedGates || board.golds != committedGolds) {
                swapsLeft = (swapsLeft - 1).coerceAtLeast(1)
                committedGates = board.gates
                committedGolds = board.golds
            }
        }
        // Det, der står på skærmen, slår vores egen optælling (fx startet midt i en runde eller fortrudt bytte).
        if (board.bar == SweetGift.BarState.CAN_SWAP) board.swapsLeft?.let { swapsLeft = it.coerceIn(0, SweetGift.MAX_SWAPS) }
        lastBoard = board
        return swapsLeft
    }
}
