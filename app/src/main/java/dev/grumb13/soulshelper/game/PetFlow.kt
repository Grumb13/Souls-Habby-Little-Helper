package dev.grumb13.soulshelper.game

/**
 * Læsningen af ét billede i [PetMemory.onReading]: samme trin og samme rækkefølge som før, blot
 * navngivet. Al tilstand ligger stadig i [PetMemory].
 */
internal class PetFlow(private val m: PetMemory) {
    private lateinit var cards: List<CardLook>
    private lateinit var stable: (Int) -> Boolean
    private lateinit var seen: IntArray
    private lateinit var isBack: BooleanArray
    private var clear = 0
    private var anyBack = false

    fun reading(cards: List<CardLook>?): PetMemory.State {
        if (cards == null) {
            m.prev = null
            return m.marks.state(PetMemory.Phase.COVERED, emptySet(), null)
        }
        val last = m.prev
        m.prev = cards
        val stable: (Int) -> Boolean = { i -> last != null && last[i].same(cards[i]) }
        this.cards = cards
        this.stable = stable
        m.rules.cards = cards
        m.rules.stable = stable
        m.store.learnBack(cards)
        val b = m.back
        // Midt i en vending ligner alle kort hinanden uden at være bagsider. Det er hverken åbne kort eller fundne par.
        return if (b != null && PetMemory.commonBack(cards, PetMemory.BACK_SWITCH)?.same(b) == false) {
            m.store.passing()
        } else {
            this.isBack = BooleanArray(cards.size) { b != null && cards[it].same(b) }
            this.seen = PetMemory.clearPairs(cards)
            this.clear = seen.count { it >= 0 } / 2
            m.rules.seen = seen
            openOrTurned(b)
        }
    }

    /** Hele pladen ligger måske åben; ellers er kortene vendt, eller der er intet at huske endnu. */
    private fun openOrTurned(b: CardLook?): PetMemory.State {
        val openResult = if (clear >= PetMemory.OPEN_PAIRS && isBack.none { it }) openBoard() else null
        return when {
            openResult != null -> openResult
            b == null -> m.marks.state(
                if (m.faces.any { it != null }) PetMemory.Phase.LOOK else PetMemory.Phase.WAITING, emptySet(), cards
            )
            else -> afterOpen()
        }
    }

    /** Hele pladen ligger åben. Er det en ny plade? */
    private fun openBoard(): PetMemory.State? {
        val partner = m.match.partners()
        val idx = seen.indices.filter { seen[it] >= 0 }
        val moved = idx.any { partner[it] >= 0 && partner[it] != seen[it] }
        // Den færdige plade skifter udseende. Ligger alle par, hvor vi husker dem, er det den samme (tilfældigt:
        // under 1 af 3000).
        val other = idx.any {
            partner[it] != seen[it]
        } && idx.count { m.faces[it]?.sameMotif(cards[it]) == false } > idx.size / 2
        // Alle par er fundet, og et genskin dækker et af dem: det er stadig den samme færdige plade.
        if (m.done.size == cards.size && clear * 2 < cards.size) {
            return m.marks.state(PetMemory.Phase.DONE, cards.indices.toSet(), cards)
        }
        // Alt kan kun ligge åbent under spillet, når næsten alle par er fundet (og faktisk kendt).
        val restarted = m.played &&
            (m.done.size < clear * 2 - PetMemory.OPEN_SLACK_CARDS ||
                m.faces.count { it != null } < clear * 2 - PetMemory.OPEN_SLACK_CARDS)
        if (moved || other || restarted) { m.store.forget(); m.played = false }
        m.check = false   // enten passer pladen, eller også er den lige lært forfra
        // Så længe kortene ligger åbne, huskes det tydeligste billede: det første kan være taget med
        // nedtællingstallet over.
        m.judge.refreshOpen(idx)
        if (!m.played && m.match.partners().all { it >= 0 } && m.sure.all { it }) m.locked = true
        return openPhase()
    }

    /** Efter et åbent bræt: fortsæt i LOOK, eller er pladen helt færdig? */
    private fun openPhase(): PetMemory.State? = if (!m.played) {
        m.marks.state(PetMemory.Phase.LOOK, cards.indices.toSet(), cards)
    } else if (clear * 2 == cards.size) {
        m.done.addAll(cards.indices)
        m.confirmed.addAll(cards.indices)
        m.marks.state(PetMemory.Phase.DONE, cards.indices.toSet(), cards)
    } else null

    /** Kortene er ikke en åben plade: tomme pladser, forhåndsvisning af en ny runde, eller spillet. */
    private fun afterOpen(): PetMemory.State {
        // Fire pladser, der bliver tomme uden at være fjernede par: runden er slut, og kortene deles ud på ny.
        val empty = cards.indices.filter { cards[it].flat && stable(it) && !isBack[it] }
        m.gone += empty.filter { it in m.done }
        // Hele rækker uden kort, mens en anden række er urørt, er et vindue eller en notifikation: glem intet, og lær
        // intet.
        val facesLearned = m.faces.any { it != null }
        val rowWiped = facesLearned && m.judge.rowGone(empty.toSet())
        val untouchedRow = rowWiped && m.judge.rows().any { r -> r.none { it in empty && it !in m.gone } }
        if (untouchedRow) return m.store.passing()
        if (facesLearned && empty.count { it !in m.gone } >= PetMemory.NEW_ROUND_EMPTIES) {
            m.store.newRound(); m.dealing = true
        }
        return dealt(empty)
    }

    /** Vent på uddelingen, eller gå videre til spillet. */
    private fun dealt(empty: List<Int>): PetMemory.State {
        // Et fundet par, spillet fjerner, tømmer højst få pladser ad gangen.
        if (m.dealing) {
            if (empty.isNotEmpty()) return m.marks.state(PetMemory.Phase.WAITING, emptySet(), cards)
            m.dealing = false
        }
        val open = cards.indices.filterTo(HashSet()) { !isBack[it] }
        if (cards.indices.count { isBack[it] && stable(it) } >= PetMemory.ROUND_END_BACKS) m.down = true
        val checked = if (m.check) m.judge.checking(open, isBack) else null
        return checked ?: playOn(open)
    }

    /** Spillet er i gang: runden slut, eller et par fundet? */
    private fun playOn(open: Set<Int>): PetMemory.State {
        // Alt er vendt om, efter at et par var fundet i en låst runde: runden er slut.
        val closingRound = m.locked && open.isEmpty()
        val allStable = cards.indices.all { stable(it) }
        if (closingRound && m.confirmed.isNotEmpty() && allStable) m.store.newRound()
        if (open.isEmpty() && m.faces.all { it == null }) {
            return m.marks.state(PetMemory.Phase.WAITING, emptySet(), cards)
        }
        this.anyBack = open.size < cards.size
        m.rules.anyBack = anyBack
        m.store.closeAgain(isBack, stable)
        return strangeStep(open)
    }

    /** Ukendte billeder ovenpå brættet: er det noget, der ligger over spillet? */
    private fun strangeStep(open: Set<Int>): PetMemory.State {
        val partnerNow = m.match.partners()
        val strange = open.filter { m.rules.isStrange(it, open, partnerNow) }
        val lockedBack = m.locked && anyBack
        val wholeRow = if (lockedBack) m.judge.rows().any { r -> strange.containsAll(r) } else false
        // Mange ukendte billeder på én gang er ikke kort, spilleren har vendt, men noget, der ligger ovenpå.
        // Undtagen tydelige par, der ligger stille: de var fundet, før vi så med.
        if (strange.size > PetMemory.MAX_STRANGE && (!lockedBack || wholeRow)) return m.store.passing()
        m.strangeRuns = 0
        if (anyBack) m.played = true
        m.store.learn(cards, open, strange, stable)
        return markPairs(open)
    }

    /** De fundne par, de tomme pladser og den færdige plade. */
    private fun markPairs(open: Set<Int>): PetMemory.State {
        // Et par er fundet, når begge kort har ligget åbne (eller er væk) i to aflæsninger.
        val partner = m.match.partners()
        // Et lukket par bliver stående, til closeAgain har set det to gange; ellers ville det blive foreslået igen.
        m.done.removeAll { isBack[it] && (partner[it] < 0 || partner[it] !in m.done) }
        val both = m.judge.bothOpen(open, partner, stable)
        val before = m.done.toSet()
        m.done += both intersect m.maybeDone
        m.confirmed += both intersect m.maybeDone
        // Låst runde: vent ikke på genskinnet over parret. Lægges kortene om igen, retter closeAgain det. Højst to par
        // ad gangen, for så hurtigt trykker ingen: flere på én gang er noget, der ligger ovenpå.
        if (m.locked && m.down) m.done += m.judge.lockedPairs(open, partner)
        m.maybeDone = both
        // Tomme pladser, mens der stadig ligger kort: kun tilføj i par (eller kendte makkere), så done aldrig bliver
        // ulige.
        if (anyBack && !m.locked) m.done += m.judge.flatPairs(open, partner, stable)
        m.gone += m.done.filter { it !in before && cards[it].flat }
        return m.marks.state(
            if (m.done.size == cards.size) PetMemory.Phase.DONE else PetMemory.Phase.PLAY, open, cards
        )
    }
}

/** Bogholderiet: runder, glemsel, den lærte bagside og hvad der ellers skal huskes af de åbne kort. */
internal class PetStore(private val m: PetMemory) {
    private var restarted = false

    /**
     * Et fundet par bliver ikke vendt om. Sker det for ét par (stabilt), var det ikke et par: foreslå det ikke igen.
     * Sker det for flere på én gang, er det en ny runde.
     */
    fun closeAgain(isBack: BooleanArray, stable: (Int) -> Boolean) {
        val partner = m.match.partners()
        val closed = m.done.filter { isBack[it] && stable(it) && partner[it] >= 0 }
            .map { minOf(it, partner[it]) to maxOf(it, partner[it]) }.toSet()
        if (closed.count { it.first in m.confirmed } > 1) { newRound(); return }
        for (p in closed) {
            if (!m.locked || p.first in m.confirmed) m.rejected += p
            for (i in listOf(p.first, p.second)) { m.confirmed -= i; m.done -= i }
            m.maybeDone = emptySet()
        }
    }

    /** Husk de kort, der ligger åbne, og opdag, når hukommelsen er fra en anden plade. */
    fun learn(cards: List<CardLook>, open: Set<Int>, strange: List<Int>, stable: (Int) -> Boolean) {
        if (m.locked) {
            learnLocked(cards, open, stable)
        } else if (strange.size <= 2) {           // spilleren kan kun have to kort vendt
            restarted = false
            for (i in open) {
                learnOne(cards, open, i, strange, stable)
                if (restarted) return
            }
        }
    }

    /** Lær ét åbent kort (eller start forfra, når pladen er en anden). */
    private fun learnOne(cards: List<CardLook>, open: Set<Int>, i: Int, strange: List<Int>, stable: (Int) -> Boolean) {
        val nearBack = m.back?.let { it.distance(cards[i]) < PetMemory.NEAR_BACK } == true
        if (i in m.done || cards[i].flat || nearBack) return
        if (m.faces[i] == null || !m.sure[i]) {
            m.faces[i] = cards[i]; m.sure[i] = stable(i)
            return
        }
        if (i in strange && stable(i)) oddCard(cards, open, i, stable)
    }

    /** Et kendt motiv på en forkert plads, eller to kort, der ikke passer: det er en ny plade. */
    private fun oddCard(cards: List<CardLook>, open: Set<Int>, i: Int, stable: (Int) -> Boolean) {
        m.odd += i
        val elsewhere = m.faces.indices.any { it != i && m.faces[it]?.sameMotif(cards[i]) == true }
        if (elsewhere || m.odd.size >= 2) {
            startOver(cards, open, stable)
            restarted = true
        }
    }

    /** Låst runde: kun et kort, der to gange i alt tydeligt viser et andet kendt dyr, kan vælte den. */
    private fun learnLocked(cards: List<CardLook>, open: Set<Int>, stable: (Int) -> Boolean) {
        val partner = m.match.partners()
        for (i in open) {
            if (i in m.done || cards[i].flat || !stable(i)) continue
            val own = m.faces[i]!!.distance(cards[i])
            val better = m.faces.indices.any {
                it != i && it != partner[i] && m.faces[it]!!.distance(cards[i]) < PetMemory.PARTLY
            }
            if (own > PetMemory.OTHER && better) m.against++
        }
        if (m.against >= 2) startOver(cards, open, stable)
    }

    /** Hukommelsen var fra en anden plade: behold kun det, der ligger åbent nu. */
    fun startOver(cards: List<CardLook>, open: Set<Int>, stable: (Int) -> Boolean) {
        forget()
        for (j in open) if (!cards[j].flat) { m.faces[j] = cards[j]; m.sure[j] = stable(j) }
    }

    fun newRound() { forget(); m.played = false; m.check = false }

    fun forget() {
        m.faces.fill(null); m.sure.fill(false); m.number.fill(-1)
        m.done.clear(); m.confirmed.clear(); m.gone.clear(); m.odd.clear(); m.rejected.clear()
        m.maybeDone = emptySet()
        m.locked = false; m.down = false; m.against = 0
    }

    /** Intet at lære af dette billede. Lige efter nedtællingen er det kortene, der vendes: blink ikke. */
    fun passing(): PetMemory.State {
        val turning = !m.played && m.strangeRuns++ < 2 && m.faces.any { it != null }
        return m.marks.state(if (turning) PetMemory.Phase.LOOK else PetMemory.Phase.COVERED, emptySet(), null)
    }

    /** Den første bagside godtages straks; en forkert (fx midt i en vending) afløses, når en anden ses to gange. */
    fun learnBack(cards: List<CardLook>) {
        val b = m.back
        if (b == null) { m.back = PetMemory.commonBack(cards) ?: PetMemory.flatBack(cards); return }
        val c = PetMemory.commonBack(cards, PetMemory.BACK_SWITCH)
        if (c != null && m.lastCommon?.same(c) == true && cards.none { it.same(b) }) m.back = c
        m.lastCommon = c
    }
}

/** Tilstanden, der gives videre: parnumre, forslag og makker. */
internal class PetState(private val m: PetMemory) {
    fun state(phase: PetMemory.Phase, open: Set<Int>, cards: List<CardLook>?): PetMemory.State {
        val partner = m.match.partners()
        refreshNumbers(partner)
        // Ét åbent kort med kendt makker: vis makkeren. Ukendt makker: foreslå intet par, det koster et forkert tryk.
        val turned = turnedCards(phase, open, cards)
        val to = partnerTo(turned, open, partner)
        val next = nextPair(turned, to, partner)
        return if (m.check) PetMemory.State(phase, List(PetGrid.CARDS) {
            -1
        }, m.done.toSet(), open, -1, -1, true) else PetMemory.State(
            phase, m.number.toList(), m.done.toSet(), open, next, to
        )
    }

    private fun refreshNumbers(partner: IntArray) {
        for (i in m.number.indices) if (partner[i] < 0 || m.number[partner[i]] != m.number[i]) m.number[i] = -1
        for (i in m.number.indices) if (partner[i] > i && (m.number[i] < 0 || m.number[partner[i]] < 0)) {
            val n = (0 until PetGrid.CARDS).first { it !in m.number }
            m.number[i] = n; m.number[partner[i]] = n
        }
    }

    private fun turnedCards(phase: PetMemory.Phase, open: Set<Int>, cards: List<CardLook>?): List<Int> =
        if (phase == PetMemory.Phase.PLAY) open.filter { it !in m.done && cards?.get(it)?.flat != true }
        else emptyList()

    private fun partnerTo(turned: List<Int>, open: Set<Int>, partner: IntArray): Int {
        val single = turned.filter { partner[it] >= 0 && partner[it] !in open }
        return if (single.size == 1) partner[single[0]] else -1
    }

    private fun nextPair(turned: List<Int>, to: Int, partner: IntArray): Int = when {
        to >= 0 -> m.number[to]
        turned.size == 1 && partner[turned[0]] < 0 -> -1
        else -> m.number.indices.filter { m.number[it] >= 0 && it !in m.done }
            .minOfOrNull { m.number[it] } ?: -1
    }
}

/** Makkerne: hvem hører sammen med hvem. */
internal class PetMatch(private val m: PetMemory) {
    /** Makkeren til hvert husket kort (-1: ukendt). Er kun to kort tilbage, hører de sammen. */
    fun partners(): IntArray {
        // Et fundet kort har sin makker blandt de fundne, også når et nyt kort bliver læst midt i en vending og ligner
        // det.
        val best = IntArray(m.faces.size) { i -> closest(i) }
        val out = IntArray(best.size) { i -> best[i].takeIf { it >= 0 && best[it] == i } ?: -1 }
        val rest = out.indices.filter { out[it] < 0 && it !in m.done }
        if (rest.size == 2 && !no(rest[0], rest[1])) { out[rest[0]] = rest[1]; out[rest[1]] = rest[0] }
        return out
    }

    private fun closest(i: Int): Int {
        val a = m.faces[i] ?: return -1
        var at = -1; var bd = CardLook.SAME
        for (j in m.faces.indices) if (j != i && !no(i, j)) {
            val d = m.faces[j]?.distance(a) ?: continue
            if (d < bd) { bd = d; at = j }
        }
        return at
    }

    private fun no(i: Int, j: Int) = (i in m.done) != (j in m.done) || (minOf(i, j) to maxOf(i, j)) in m.rejected
}

/** Sammenligningerne på kortene i én aflæsning: ligner de hinanden, og er de nogen, vi kender? */
internal class PetRules(private val m: PetMemory) {
    internal var cards: List<CardLook> = emptyList()
    internal var stable: (Int) -> Boolean = { false }
    internal var seen: IntArray = IntArray(0)
    internal var anyBack = false

    fun elsewhere(i: Int, j: Int) =
        m.faces.indices.any { k -> k != i && k != j && m.faces[k]?.sameMotif(cards[i]) == true }

    /**
     * Et kendt par, hvor begge ligger åbne og ligner hinanden (fx gråtonet eller med flueben efter match),
     * må ikke tolkes som fremmede/nye kort og slette hukommelsen.
     */
    fun matchEffect(i: Int, open: Set<Int>, partnerNow: IntArray): Boolean {
        val j = partnerNow[i]
        if (j < 0 || j !in open) return false
        return visibleKnown(i, j) && !elsewhere(i, j) && !elsewhere(j, i)
    }

    private fun visibleKnown(i: Int, j: Int) =
        !cards[i].flat && !cards[j].flat && cards[i].same(cards[j])

    /**
     * Mange ukendte billeder på én gang er ikke kort, spilleren har vendt, men noget, der ligger ovenpå.
     * Undtagen tydelige par, der ligger stille: de var fundet, før vi så med.
     */
    fun isStrange(i: Int, open: Set<Int>, partnerNow: IntArray): Boolean {
        val known = cards[i].flat || i in m.done || m.faces[i]?.sameMotif(cards[i]) == true
        return !known && !foundBefore(i) && !matchEffect(i, open, partnerNow)
    }

    private fun foundBefore(i: Int): Boolean {
        val j = seen[i]
        if (!anyBack || j < 0) return false   // uden makker er der intet kort at slå op
        return m.faces[i] == null && m.faces[j] == null && stable(i) && stable(j)
    }

    fun own(i: Int): Float = m.faces[i]!!.distance(cards[i])

    fun next(i: Int, mate: IntArray): Float =
        m.faces.indices.filter { it != i && it != mate[i] && m.faces[it] != null }.minOfOrNull {
            m.faces[it]!!.distance(cards[i])
        } ?: Float.MAX_VALUE

    fun stillOpen(open: Set<Int>): List<Int> =
        open.filter { !cards[it].flat && stable(it) && m.faces[it] != null }

    fun anyMisfit(still: List<Int>, mate: IntArray): Boolean = still.any {
        val d = own(it)
        d > PetMemory.OTHER && (d > PetMemory.FOREIGN || next(it, mate) < d)
    }

    fun likeFound(still: List<Int>, mate: IntArray): List<Int> = still.filter {
        val d = own(it)
        d < PetMemory.FOUND && next(it, mate) > d * PetMemory.FIT_MARGIN
    }
}

/** Rækkerne, billederne og tilbagekomsten efter en pause. */
internal class PetJudge(private val m: PetMemory) {
    fun rows() = m.faces.indices.chunked(PetGrid.COLS)

    /** Er en hel række tom, uden at det kan være fundne par? */
    fun rowGone(empty: Set<Int>) = rows().any {
        r -> empty.containsAll(r) && r.count { it !in m.done } >= PetMemory.MIN_GONE_IN_ROW
    }

    /** Gem det tydeligste billede for hvert åbent par (det første kan være taget med nedtællingstallet over). */
    fun refreshOpen(idx: List<Int>) {
        val clearer = idx.filter { i ->
            val a = m.faces[i]; val b2 = m.faces[m.rules.seen[i]]
            !m.sure[i] || clearerImage(i, a, b2)
        }
        for (i in clearer) { m.faces[i] = m.rules.cards[i]; m.sure[i] = true }
    }

    /** Er det nye billede tydeligere end det huskede, mens pladen endnu ikke er spillet? */
    private fun clearerImage(i: Int, a: CardLook?, b2: CardLook?): Boolean {
        if (m.played || a == null || b2 == null) return false
        val cards = m.rules.cards
        return cards[i].wholeDistance(cards[m.rules.seen[i]]) < a.wholeDistance(b2)
    }

    /** Åbne par, hvor begge kort ligger åbne. */
    fun bothOpen(open: Set<Int>, partner: IntArray, stable: (Int) -> Boolean): Set<Int> = open.filterTo(HashSet()) {
        val paired = partner[it] >= 0 && partner[it] in open
        paired && stable(it) && stable(partner[it])
    }

    /** Låst runde, kortene vendt om: de åbne par tælles som fundet (højst to par ad gangen). */
    fun lockedPairs(open: Set<Int>, partner: IntArray): List<Int> {
        val found = open.filter { it !in m.done && partner[it] >= 0 && partner[it] in open }
        return if (found.size <= PetMemory.MAX_LOCK_PAIR_CARDS) found else emptyList()
    }

    /** Tomme pladser, mens der stadig ligger kort: kun i par (eller med kendte makkere), så done forbliver lige. */
    fun flatPairs(open: Set<Int>, partner: IntArray, stable: (Int) -> Boolean): List<Int> {
        val cards = m.rules.cards
        val flats = open.filter { it !in m.done && cards[it].flat && stable(it) }
        val pairFlats = flats.filter { i ->
            val p = partner[i]
            (p >= 0 && (p in m.done || p in flats))
        }
        val remFlats = flats.filter { it !in m.done && it !in pairFlats }
        return pairFlats + if (remFlats.size % 2 == 0) remFlats else emptyList()
    }

    /** Tilbage efter en pause: passer hukommelsen stadig? */
    fun checking(open: Set<Int>, isBack: BooleanArray): PetMemory.State? {
        // Fundne kort ser varigt anderledes ud (19-26 fra det huskede), så spørg, hvilket husket dyr kortet ligner
        // mest.
        val mate = m.match.partners()
        val still = m.rules.stillOpen(open)
        val misfit = m.rules.anyMisfit(still, mate)
        m.misfits = if (misfit) m.misfits + 1 else 0
        // Ét dyr kan ligge på samme plads i to runder; to forskellige gør det næppe. Et helt nyt par, der ligger,
        // hvor
        // vi husker det, er også nok: det sker kun i ca. 1,5 % af tilfældene i en anden runde.
        val like = m.rules.likeFound(still, mate)
        val fits = like.map { if (mate[it] >= 0) minOf(it, mate[it]) else it }.toSet()
        val newPair = like.any { it !in m.done && mate[it] in like && mate[it] !in m.done }
        when {
            open.isEmpty() -> if (m.done.isNotEmpty()) m.store.newRound()   // fundne kort bliver liggende åbne
            misfit -> if (m.misfits >= PetMemory.MISFITS) m.store.newRound()   // ét billede kan være genskin
            (fits.size >= 2 || newPair) && m.done.none { isBack[it] } -> m.check = false
        }
        // Lær intet imens: et kort fra en ny runde ville ellers passe til sig selv i næste billede.
        if (m.check) return m.marks.state(PetMemory.Phase.PLAY, open, m.rules.cards)
        return null
    }
}
