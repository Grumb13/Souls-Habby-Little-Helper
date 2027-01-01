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
 *
 * Er alle seks par set i nedtællingen, er runden låst ([locked]): så kan et enkelt mærkeligt billede (genskin,
 * et kort midt i en vending) ikke slette noget, og et par tæller som fundet, så snart begge kort er vendt,
 * uanset i hvilken rækkefølge og hvor hurtigt spilleren tager dem.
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
     * [checking]: tilbage efter en pause, og det er ikke set endnu, om det er den samme runde. Så foreslås intet.
     */
    data class State(val phase: Phase, val pair: List<Int>, val done: Set<Int>, val open: Set<Int>, val next: Int, val partner: Int,
                     val checking: Boolean = false) {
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
    private var locked = false                 // alle seks par er set i nedtællingen
    private var down = false                   // kortene er set vendt om efter nedtællingen
    private var check = false                  // tilbage efter en pause: passer hukommelsen stadig?
    private val confirmed = HashSet<Int>()     // fundne kort, der har ligget åbne i to aflæsninger
    private val gone = HashSet<Int>()          // tomme pladser, der er godtaget som fjernede par
    private var misfits = 0                    // aflæsninger i træk efter en pause, hvor et kort ikke passede
    private var dealing = false                // pladen blev tømt: vent på, at kortene er delt ud
    private var against = 0                    // låst runde: gange et kort tydeligt viste et andet kendt dyr end det huskede
    private val rejected = HashSet<Pair<Int, Int>>()   // par, spillet har vendt om igen (laveste kort først)

    /** Værktøjet var væk (spillet minimeret, skærmen låst). Foreslå intet, før et åbent kort passer til det huskede. */
    fun resumed() { check = faces.any { it != null }; prev = null; misfits = 0 }

    fun onReading(cards: List<CardLook>?): State {
        if (cards == null) { prev = null; return state(Phase.COVERED, emptySet(), null) }
        val last = prev
        prev = cards
        fun stable(i: Int) = last != null && last[i].same(cards[i])
        learnBack(cards)
        val b = back
        // Midt i en vending ligner alle kort hinanden uden at være bagsider. Det er hverken åbne kort eller fundne par.
        if (b != null && commonBack(cards, BACK_SWITCH)?.same(b) == false) return passing()
        val isBack = BooleanArray(cards.size) { b != null && cards[it].same(b) }

        val seen = clearPairs(cards)
        val clear = seen.count { it >= 0 } / 2
        if (clear >= OPEN_PAIRS && isBack.none { it }) {
            // Ingen bagsider og mange tydelige par: hele pladen ligger åben. Er det en ny plade?
            val partner = partners()
            val idx = seen.indices.filter { seen[it] >= 0 }
            val moved = idx.any { partner[it] >= 0 && partner[it] != seen[it] }
            // Den færdige plade skifter udseende. Ligger alle par, hvor vi husker dem, er det den samme (tilfældigt: under 1 af 3000).
            val other = idx.any { partner[it] != seen[it] } && idx.count { faces[it]?.sameMotif(cards[it]) == false } > idx.size / 2
            // Alle par er fundet, og et genskin dækker et af dem: det er stadig den samme færdige plade.
            if (done.size == cards.size && clear * 2 < cards.size) return state(Phase.DONE, cards.indices.toSet(), cards)
            // Alt kan kun ligge åbent under spillet, når næsten alle par er fundet (og faktisk kendt).
            val restarted = played && (done.size < clear * 2 - 4 || faces.count { it != null } < clear * 2 - 4)
            if (moved || other || restarted) { forget(); played = false }
            check = false   // enten passer pladen, eller også er den lige lært forfra
            // Så længe kortene ligger åbne, huskes det tydeligste billede: det første kan være taget med nedtællingstallet over.
            val clearer = idx.filter { i -> val a = faces[i]; val b2 = faces[seen[i]]
                !sure[i] || (!played && a != null && b2 != null && cards[i].wholeDistance(cards[seen[i]]) < a.wholeDistance(b2)) }
            for (i in clearer) { faces[i] = cards[i]; sure[i] = true }
            if (!played && partners().all { it >= 0 } && sure.all { it }) locked = true
            if (!played) return state(Phase.LOOK, cards.indices.toSet(), cards)
            if (clear * 2 == cards.size) { done.addAll(cards.indices); confirmed.addAll(cards.indices); return state(Phase.DONE, cards.indices.toSet(), cards) }
        }
        if (b == null) return state(if (faces.any { it != null }) Phase.LOOK else Phase.WAITING, emptySet(), cards)

        // Fire pladser, der bliver tomme uden at være fjernede par: runden er slut, og kortene deles ud på ny.
        val empty = cards.indices.filter { cards[it].flat && stable(it) && !isBack[it] }
        gone += empty.filter { it in done }
        // Hele rækker uden kort, mens en anden række er urørt, er et vindue eller en notifikation: glem intet, og lær intet.
        if (faces.any { it != null } && rowGone(empty.toSet()) && rows().any { r -> r.none { it in empty && it !in gone } }) return passing()
        if (faces.any { it != null } && empty.count { it !in gone } >= 4) { newRound(); dealing = true }
        // Et fundet par, spillet fjerner, tømmer højst få pladser ad gangen.
        if (dealing) { if (empty.isNotEmpty()) return state(Phase.WAITING, emptySet(), cards); dealing = false }
        val open = cards.indices.filterTo(HashSet()) { !isBack[it] }
        if (cards.indices.count { isBack[it] && stable(it) } >= 10) down = true
        if (check) {
            // Fundne kort ser varigt anderledes ud (19-26 fra det huskede), så spørg, hvilket husket dyr kortet ligner mest.
            val mate = partners()
            val still = open.filter { !cards[it].flat && stable(it) && faces[it] != null }
            fun own(i: Int) = faces[i]!!.distance(cards[i])
            fun next(i: Int) = faces.indices.filter { it != i && it != mate[i] && faces[it] != null }.minOfOrNull { faces[it]!!.distance(cards[i]) } ?: Float.MAX_VALUE
            val misfit = still.any { val d = own(it); d > OTHER && (d > FOREIGN || next(it) < d) }
            misfits = if (misfit) misfits + 1 else 0
            // Ét dyr kan ligge på samme plads i to runder; to forskellige gør det næppe. Et helt nyt par, der ligger, hvor
            // vi husker det, er også nok: det sker kun i ca. 1,5 % af tilfældene i en anden runde.
            val like = still.filter { val d = own(it); d < FOUND && next(it) > d * FIT_MARGIN }
            val fits = like.map { if (mate[it] >= 0) minOf(it, mate[it]) else it }.toSet()
            val newPair = like.any { it !in done && mate[it] in like && mate[it] !in done }
            when {
                open.isEmpty() -> if (done.isNotEmpty()) newRound()   // fundne kort bliver liggende åbne
                misfit -> if (misfits >= MISFITS) newRound()   // ét billede kan være genskin
                (fits.size >= 2 || newPair) && done.none { isBack[it] } -> check = false
            }
            // Lær intet imens: et kort fra en ny runde ville ellers passe til sig selv i næste billede.
            if (check) return state(Phase.PLAY, open, cards)
        }
        // Alt er vendt om, efter at et par var fundet i en låst runde: runden er slut.
        if (locked && open.isEmpty() && confirmed.isNotEmpty() && cards.indices.all { stable(it) }) newRound()
        if (open.isEmpty() && faces.all { it == null }) return state(Phase.WAITING, emptySet(), cards)
        val anyBack = open.size < cards.size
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
        if (strange.size > MAX_STRANGE && (!(locked && anyBack) || rows().any { r -> strange.containsAll(r) })) {
            return passing()
        }
        strangeRuns = 0
        if (anyBack) played = true
        learn(cards, open, strange, ::stable)

        // Et par er fundet, når begge kort har ligget åbne (eller er væk) i to aflæsninger.
        val partner = partners()
        // Et lukket par bliver stående, til closeAgain har set det to gange; ellers ville det blive foreslået igen.
        done.removeAll { isBack[it] && (partner[it] < 0 || partner[it] !in done) }
        val both = open.filterTo(HashSet()) { partner[it] >= 0 && partner[it] in open && stable(it) && stable(partner[it]) }
        val before = done.toSet()
        done += both intersect maybeDone
        confirmed += both intersect maybeDone
        // Låst runde: vent ikke på genskinnet over parret. Lægges kortene om igen, retter closeAgain det. Højst to par
        // ad gangen, for så hurtigt trykker ingen: flere på én gang er noget, der ligger ovenpå.
        if (locked && down) open.filter { it !in done && partner[it] >= 0 && partner[it] in open }.let { if (it.size <= 4) done += it }
        maybeDone = both
        // Tomme pladser, mens der stadig ligger kort: kun tilføj i par (eller kendte makkere), så done aldrig bliver ulige.
        if (anyBack && !locked) {
            val flats = open.filter { it !in done && cards[it].flat && stable(it) }
            val pairFlats = flats.filter { i ->
                val p = partner[i]
                (p >= 0 && (p in done || p in flats))
            }
            if (pairFlats.isNotEmpty()) done += pairFlats
            val remFlats = flats.filter { it !in done }
            if (remFlats.size % 2 == 0) done += remFlats
        }
        gone += done.filter { it !in before && cards[it].flat }
        return state(if (done.size == cards.size) Phase.DONE else Phase.PLAY, open, cards)
    }

    private fun rows() = faces.indices.chunked(PetGrid.COLS)

    /** Er en hel række tom, uden at det kan være fundne par? */
    private fun rowGone(empty: Set<Int>) = rows().any { r -> empty.containsAll(r) && r.count { it !in done } >= 3 }

    /**
     * Et fundet par bliver ikke vendt om. Sker det for ét par (stabilt), var det ikke et par: foreslå det ikke igen.
     * Sker det for flere på én gang, er det en ny runde.
     */
    private fun closeAgain(isBack: BooleanArray, stable: (Int) -> Boolean) {
        val partner = partners()
        val closed = done.filter { isBack[it] && stable(it) && partner[it] >= 0 }
            .map { minOf(it, partner[it]) to maxOf(it, partner[it]) }.toSet()
        if (closed.count { it.first in confirmed } > 1) { newRound(); return }
        for (p in closed) {
            if (!locked || p.first in confirmed) rejected += p
            for (i in listOf(p.first, p.second)) { confirmed -= i; done -= i }
            maybeDone = emptySet()
        }
    }

    /** Husk de kort, der ligger åbne, og opdag, når hukommelsen er fra en anden plade. */
    private fun learn(cards: List<CardLook>, open: Set<Int>, strange: List<Int>, stable: (Int) -> Boolean) {
        if (locked) {
            // Kun et kort, der to gange i alt tydeligt viser et andet kendt dyr, kan vælte en låst runde.
            val partner = partners()
            for (i in open) {
                if (i in done || cards[i].flat || !stable(i)) continue
                val own = faces[i]!!.distance(cards[i])
                if (own > OTHER && faces.indices.any { it != i && it != partner[i] && faces[it]!!.distance(cards[i]) < PARTLY }) against++
            }
            if (against >= 2) startOver(cards, open, stable)
            return
        }
        if (strange.size > 2) return           // spilleren kan kun have to kort vendt
        for (i in open) {
            if (i in done || cards[i].flat || back?.let { it.distance(cards[i]) < NEAR_BACK } == true) continue
            if (faces[i] == null || !sure[i]) { faces[i] = cards[i]; sure[i] = stable(i); continue }
            if (i !in strange || !stable(i)) continue
            // Et kendt motiv på en forkert plads, eller to kort, der ikke passer: det er en ny plade.
            odd += i
            val elsewhere = faces.indices.any { it != i && faces[it]?.sameMotif(cards[i]) == true }
            if (elsewhere || odd.size >= 2) {
                startOver(cards, open, stable)
                return
            }
        }
    }

    /** Hukommelsen var fra en anden plade: behold kun det, der ligger åbent nu. */
    private fun startOver(cards: List<CardLook>, open: Set<Int>, stable: (Int) -> Boolean) {
        forget()
        for (j in open) if (!cards[j].flat) { faces[j] = cards[j]; sure[j] = stable(j) }
    }

    private fun newRound() { forget(); played = false; check = false }

    private fun forget() {
        faces.fill(null); sure.fill(false); number.fill(-1)
        done.clear(); confirmed.clear(); gone.clear(); odd.clear(); rejected.clear(); maybeDone = emptySet()
        locked = false; down = false; against = 0
    }

    /** Intet at lære af dette billede. Lige efter nedtællingen er det kortene, der vendes: blink ikke. */
    private fun passing(): State {
        val turning = !played && strangeRuns++ < 2 && faces.any { it != null }
        return state(if (turning) Phase.LOOK else Phase.COVERED, emptySet(), null)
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
        return if (check) State(phase, List(PetGrid.CARDS) { -1 }, done.toSet(), open, -1, -1, true) else State(phase, number.toList(), done.toSet(), open, next, to)
    }

    /** Makkeren til hvert husket kort (-1: ukendt). Er kun to kort tilbage, hører de sammen. */
    private fun partners(): IntArray {
        // Et fundet kort har sin makker blandt de fundne, også når et nyt kort bliver læst midt i en vending og ligner det.
        fun no(i: Int, j: Int) = (i in done) != (j in done) || (minOf(i, j) to maxOf(i, j)) in rejected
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
        /** Over dette er det et andet dyr. Et valgt kort med guldkant ligger op til 17,3 fra det huskede. */
        private const val OTHER = 25f
        /** Så langt fra det huskede er et kort et helt andet, også når dyret ikke kendes. */
        private const val FOREIGN = 40f
        /** Et fundet kort ligger op til 27 fra det huskede, og så meget længere væk skal det næste dyr være. */
        private const val FOUND = 30f
        private const val FIT_MARGIN = 1.3f
        /** Tættere på bagsiden er et kort midt i en vending. Rigtigt billede: dyrene ligger mindst 28 fra bagsiden. */
        private const val NEAR_BACK = 20f
        /** Så mange aflæsninger i træk skal et kort være forkert efter en pause, før runden er en anden. */
        private const val MISFITS = 3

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
