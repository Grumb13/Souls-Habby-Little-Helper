package dev.grumb13.soulshelper.game

/**
 * Husker kortene i Pet Memory. Får én aflæsning ad gangen og siger, hvilke kort der hører sammen.
 *
 * To veje til samme hukommelse:
 *  - kortene ligger åbne (nedtællingen): alle tydelige par huskes fra ét billede, også når et enkelt
 *    kort er dækket af en effekt;
 *  - kort vendes ét ad gangen: et kort huskes med det samme, men først fast efter to ens aflæsninger,
 *    så en halv vending bliver rettet.
 *
 * Motiver findes kun to gange, så et udseende på flere kort end det må være bagsiden.
 */
class PetMemory {
    enum class Phase {
        /** Intet at huske endnu. */ WAITING,
        /** Kortene ligger åbne og bliver husket. */ LOOK,
        /** Kortene er vendt om. */ PLAY,
        /** Alle par er fundet. */ DONE,
        /** Noget dækker kortene. */ COVERED,
    }

    /**
     * [pair]: parnummer 0–5 pr. kort, -1 når makkeren ikke kendes. [open]: kort, der ikke ligger med bagsiden op.
     * [next]: det par, der foreslås. [partner]: det ene kort er vendt, så dette er makkeren (ellers -1).
     */
    data class State(val phase: Phase, val pair: List<Int>, val done: Set<Int>, val open: Set<Int>, val next: Int, val partner: Int) {
        val known: Int get() = pair.filter { it >= 0 }.distinct().size
    }

    private val faces = arrayOfNulls<CardLook>(PetGrid.CARDS)
    private val sure = BooleanArray(PetGrid.CARDS)      // set ens to gange; ellers må det nyeste billede erstatte det
    private val number = IntArray(PetGrid.CARDS) { -1 } // parnumre ligger fast, når de først er vist
    private var back: CardLook? = null
    private var lastCommon: CardLook? = null
    private var prev: List<CardLook>? = null
    private var played = false                 // kortene har været vendt om, siden de blev husket
    private val done = HashSet<Int>()          // kort, hvis par er fundet
    private var maybeDone = emptySet<Int>()    // par set åbent i sidste aflæsning
    private val odd = HashSet<Int>()           // kort, der viste noget andet end det, vi huskede
    private var strangeRuns = 0
    private val rejected = HashSet<Pair<Int, Int>>()   // par, spillet har vendt om igen (laveste kort først)

    fun onReading(cards: List<CardLook>?): State {
        if (cards == null) { prev = null; return state(Phase.COVERED, emptySet(), null) }
        val last = prev
        prev = cards
        fun stable(i: Int) = last != null && last[i].same(cards[i])
        learnBack(cards)
        val b = back
        val isBack = BooleanArray(cards.size) { b != null && cards[it].same(b) }

        val seen = clearPairs(cards)
        val clear = seen.count { it >= 0 } / 2
        if (clear >= OPEN_PAIRS && isBack.none { it }) {
            // Ingen bagsider og mange tydelige par: hele pladen ligger åben. Er det en ny plade?
            val partner = partners()
            val idx = seen.indices.filter { seen[it] >= 0 }
            val moved = idx.any { partner[it] >= 0 && partner[it] != seen[it] }
            val other = idx.count { faces[it]?.sameMotif(cards[it]) == false } > idx.size / 2
            // Alt kan kun ligge åbent under spillet, når næsten alle par er fundet (og faktisk kendt).
            val restarted = played && (done.size < clear * 2 - 4 || faces.count { it != null } < clear * 2 - 4)
            if (moved || other || restarted) { forget(); played = false }
            for (i in idx) if (!sure[i]) { faces[i] = cards[i]; sure[i] = true }
            if (!played) return state(Phase.LOOK, cards.indices.toSet(), cards)
            if (clear * 2 == cards.size) { done.addAll(cards.indices); return state(Phase.DONE, cards.indices.toSet(), cards) }
        }
        if (b == null) return state(if (faces.any { it != null }) Phase.LOOK else Phase.WAITING, emptySet(), cards)

        val open = cards.indices.filterTo(HashSet()) { !isBack[it] }
        val anyBack = open.size < cards.size
        // Alle kort ligger med bagsiden op, efter at flere par var fundet: ny runde. Ét par: se closeAgain.
        if (open.isEmpty() && done.size >= 4) forget()
        closeAgain(isBack, ::stable)

        val partnerNow = partners()
        fun elsewhere(i: Int, j: Int) =
            faces.indices.any { k -> k != i && k != j && faces[k]?.sameMotif(cards[i]) == true }
        // Et kendt par, hvor begge ligger åbne og ligner hinanden (fx gråtonet eller med flueben efter match),
        // må ikke tolkes som fremmede/nye kort og slette hukommelsen.
        fun matchEffect(i: Int): Boolean {
            val j = partnerNow[i]
            return j >= 0 && j in open && !cards[i].flat && !cards[j].flat &&
                cards[i].same(cards[j]) && !elsewhere(i, j) && !elsewhere(j, i)
        }

        // Mange ukendte billeder på én gang er ikke kort, spilleren har vendt, men noget, der ligger ovenpå.
        // Undtagen tydelige par, der ligger stille: de var fundet, før vi så med.
        fun foundBefore(i: Int) = anyBack && seen[i] >= 0 && faces[i] == null && faces[seen[i]] == null && stable(i) && stable(seen[i])
        val strange = open.filter {
            !cards[it].flat && it !in done && faces[it]?.sameMotif(cards[it]) != true &&
                !foundBefore(it) && !matchEffect(it)
        }
        if (strange.size > MAX_STRANGE) {
            // Midt i vendingen efter nedtællingen ser alle kort fremmede ud i et billede eller to: blink ikke.
            val turning = !played && strangeRuns++ < 2 && faces.any { it != null }
            return state(if (turning) Phase.LOOK else Phase.COVERED, emptySet(), null)
        }
        strangeRuns = 0
        if (anyBack) played = true
        learn(cards, open, strange, ::stable)

        // Et par er fundet, når begge kort har ligget åbne (eller er væk) i to aflæsninger.
        val partner = partners()
        // Et lukket par bliver stående, til closeAgain har set det to gange; ellers ville det blive foreslået igen.
        done.removeAll { isBack[it] && (partner[it] < 0 || partner[it] !in done) }
        val both = open.filterTo(HashSet()) { partner[it] >= 0 && partner[it] in open && stable(it) && stable(partner[it]) }
        done += both intersect maybeDone
        maybeDone = both
        // Tomme pladser, mens der stadig ligger kort: kun tilføj i par (eller kendte makkere), så done aldrig bliver ulige.
        if (anyBack) {
            val flats = open.filter { it !in done && cards[it].flat && stable(it) }
            val pairFlats = flats.filter { i ->
                val p = partner[i]
                (p >= 0 && (p in done || p in flats))
            }
            if (pairFlats.isNotEmpty()) done += pairFlats
            val remFlats = flats.filter { it !in done }
            if (remFlats.size % 2 == 0) done += remFlats
        }
        return state(if (done.size == cards.size) Phase.DONE else Phase.PLAY, open, cards)
    }

    /**
     * Et fundet par bliver ikke vendt om. Sker det for ét par (stabilt), var det ikke et par: foreslå det ikke igen.
     * Sker det for flere på én gang, er det en ny runde.
     */
    private fun closeAgain(isBack: BooleanArray, stable: (Int) -> Boolean) {
        val partner = partners()
        val closed = done.filter { isBack[it] && stable(it) && partner[it] >= 0 }
            .map { minOf(it, partner[it]) to maxOf(it, partner[it]) }.toSet()
        if (closed.size > 1) { forget(); return }
        for (p in closed) { rejected += p; done -= p.first; done -= p.second; maybeDone = emptySet() }
    }

    /** Husk de kort, der ligger åbne, og opdag, når hukommelsen er fra en anden plade. */
    private fun learn(cards: List<CardLook>, open: Set<Int>, strange: List<Int>, stable: (Int) -> Boolean) {
        if (strange.size > 2) return           // spilleren kan kun have to kort vendt
        for (i in open) {
            if (i in done || cards[i].flat) continue
            if (faces[i] == null || !sure[i]) { faces[i] = cards[i]; sure[i] = stable(i); continue }
            if (i !in strange || !stable(i)) continue
            // Et kendt motiv på en forkert plads, eller to kort, der ikke passer: det er en ny plade.
            odd += i
            val elsewhere = faces.indices.any { it != i && faces[it]?.sameMotif(cards[i]) == true }
            if (elsewhere || odd.size >= 2) {
                forget()
                for (j in open) if (!cards[j].flat) { faces[j] = cards[j]; sure[j] = stable(j) }
                return
            }
        }
    }

    private fun forget() {
        faces.fill(null); sure.fill(false); number.fill(-1)
        done.clear(); odd.clear(); rejected.clear(); maybeDone = emptySet()
    }

    /** Den første bagside godtages straks; en forkert (fx midt i en vending) afløses, når en anden ses to gange. */
    private fun learnBack(cards: List<CardLook>) {
        val b = back
        if (b == null) { back = commonBack(cards) ?: flatBack(cards); return }
        val c = commonBack(cards, BACK_SWITCH)
        if (c != null && lastCommon?.same(c) == true && cards.none { it.same(b) }) back = c
        lastCommon = c
    }

    private fun state(phase: Phase, open: Set<Int>, cards: List<CardLook>?): State {
        val partner = partners()
        for (i in number.indices) if (partner[i] < 0 || number[partner[i]] != number[i]) number[i] = -1
        for (i in number.indices) if (partner[i] > i && (number[i] < 0 || number[partner[i]] < 0)) {
            val n = (0 until PetGrid.CARDS).first { it !in number }
            number[i] = n; number[partner[i]] = n
        }
        // Ét åbent kort med kendt makker: vis makkeren. Ukendt makker: foreslå intet par, det koster et forkert tryk.
        val turned = if (phase == Phase.PLAY) open.filter { it !in done && cards?.get(it)?.flat != true } else emptyList()
        val single = turned.filter { partner[it] >= 0 && partner[it] !in open }
        val to = if (single.size == 1) partner[single[0]] else -1
        val next = when {
            to >= 0 -> number[to]
            turned.size == 1 && partner[turned[0]] < 0 -> -1
            else -> number.indices.filter { number[it] >= 0 && it !in done }.minOfOrNull { number[it] } ?: -1
        }
        return State(phase, number.toList(), done.toSet(), open, next, to)
    }

    /** Makkeren til hvert husket kort (-1: ukendt). Er kun to kort tilbage, hører de sammen. */
    private fun partners(): IntArray {
        fun no(i: Int, j: Int) = (minOf(i, j) to maxOf(i, j)) in rejected
        val best = IntArray(faces.size) { i ->
            val a = faces[i] ?: return@IntArray -1
            var at = -1; var bd = CardLook.SAME
            for (j in faces.indices) if (j != i && !no(i, j)) { val d = faces[j]?.distance(a) ?: continue; if (d < bd) { bd = d; at = j } }
            at
        }
        val out = IntArray(best.size) { i -> best[i].takeIf { it >= 0 && best[it] == i } ?: -1 }
        val rest = out.indices.filter { out[it] < 0 && it !in done }
        if (rest.size == 2 && !no(rest[0], rest[1])) { out[rest[0]] = rest[1]; out[rest[1]] = rest[0] }
        return out
    }

    companion object {
        /** Et motiv findes to gange. Fire ens giver plads til, at to dyr ligner hinanden. */
        private const val BACK_MIN = 4
        /** Så mange ens kort skal der til for at afløse en kendt bagside. */
        private const val BACK_SWITCH = 7
        /** Så mange tydelige par uden bagsider betyder, at pladen ligger åben. */
        const val OPEN_PAIRS = 4
        private const val MAX_STRANGE = 3
        /** Et par skal være så meget tydeligere end det næstbedste bud. */
        private const val MARGIN = 1.6f
        /** Under dette er den synlige del af et dækket kort det samme motiv. Rigtigt billede: dækkede par ≤ 11,1, andre ≥ 15,2. */
        private const val PARTLY = 13f

        /**
         * Makkeren til hvert kort, der tydeligt ligner præcis ét andet; ellers -1. Går alle 12 ikke op, er noget
         * dækket: så skal hele kortet passe, for to kort under samme slags effekt ligner ellers hinanden.
         */
        fun clearPairs(cards: List<CardLook>): IntArray {
            val out = IntArray(cards.size) { i ->
                if (cards[i].flat) return@IntArray -1
                var best = -1; var bd = Float.MAX_VALUE; var second = Float.MAX_VALUE
                for (j in cards.indices) if (j != i) {
                    val d = cards[i].distance(cards[j])
                    if (d < bd) { second = bd; bd = d; best = j } else if (d < second) second = d
                }
                if (bd >= CardLook.SAME || second < CardLook.SAME || second < bd * MARGIN) -1 else best
            }
            val pairs = IntArray(out.size) { i -> out[i].takeIf { it >= 0 && out[it] == i } ?: -1 }
            if (pairs.all { it >= 0 }) return pairs
            val whole = IntArray(pairs.size) { i -> pairs[i].takeIf { it >= 0 && cards[i].wholeDistance(cards[it]) < CardLook.SAME } ?: -1 }
            // De sidste kort må også være par. Har et af dem ingen mulig makker, er et af de andre par forkert: prøv næste billede.
            val rest = whole.indices.filter { whole[it] < 0 }
            if (rest.size <= 4 && rest.any { i -> rest.none { it != i && cards[i].bestDistance(cards[it]) < PARTLY } }) whole.fill(-1)
            return whole
        }

        /** Makkeren til hvert kort, når alle 12 er seks tydelige par; ellers null. */
        fun allPairs(cards: List<CardLook>): IntArray? = clearPairs(cards).takeIf { p -> p.all { it >= 0 } }

        /** Det udseende, som mindst [min] kort deler. */
        fun commonBack(cards: List<CardLook>, min: Int = BACK_MIN): CardLook? = shared(cards.filter { !it.flat }, min)

        /** En helt ensfarvet bagside. Kun når næsten alle kort er ens, for en tom plads er også ensfarvet. */
        fun flatBack(cards: List<CardLook>): CardLook? = shared(cards, BACK_SWITCH)

        private fun shared(cards: List<CardLook>, min: Int): CardLook? =
            cards.map { c -> c to cards.count { c.same(it) } }.maxByOrNull { it.second }?.takeIf { it.second >= min }?.first
    }
}
