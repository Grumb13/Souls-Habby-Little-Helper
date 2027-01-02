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
    data class State(
        val phase: Phase,
        val pair: List<Int>,
        val done: Set<Int>,
        val open: Set<Int>,
        val next: Int,
        val partner: Int,
        val checking: Boolean = false,
    ) {
        val known: Int get() = pair.filter { it >= 0 }.distinct().size
    }

    internal val faces = arrayOfNulls<CardLook>(PetGrid.CARDS)
    internal val sure = BooleanArray(PetGrid.CARDS)      // set ens to gange; ellers må det nyeste billede erstatte det
    internal val number = IntArray(PetGrid.CARDS) { -1 } // parnumre ligger fast, når de først er vist
    internal var back: CardLook? = null
    internal var lastCommon: CardLook? = null
    internal var prev: List<CardLook>? = null
    internal var played = false                 // kortene har været vendt om, siden de blev husket
    internal val done = HashSet<Int>()          // kort, hvis par er fundet
    internal var maybeDone = emptySet<Int>()    // par set åbent i sidste aflæsning
    internal val odd = HashSet<Int>()           // kort, der viste noget andet end det, vi huskede
    internal var strangeRuns = 0
    internal var locked = false                 // alle seks par er set i nedtællingen
    internal var down = false                   // kortene er set vendt om efter nedtællingen
    internal var check = false                  // tilbage efter en pause: passer hukommelsen stadig?
    internal val confirmed = HashSet<Int>()     // fundne kort, der har ligget åbne i to aflæsninger
    internal val gone = HashSet<Int>()          // tomme pladser, der er godtaget som fjernede par
    internal var misfits = 0                    // aflæsninger i træk efter en pause, hvor et kort ikke passede
    internal var dealing = false                // pladen blev tømt: vent på, at kortene er delt ud
    // låst runde: gange et kort tydeligt viste et andet kendt dyr end det huskede
    internal var against = 0
    internal val rejected = HashSet<Pair<Int, Int>>()   // par, spillet har vendt om igen (laveste kort først)

    /** Trinnene i [onReading], i samme rækkefølge som før. */
    internal val flow = PetFlow(this)
    internal val store = PetStore(this)
    internal val marks = PetState(this)
    internal val match = PetMatch(this)
    internal val rules = PetRules(this)
    internal val judge = PetJudge(this)

    /** Værktøjet var væk (spillet minimeret, skærmen låst). Foreslå intet, før et åbent kort passer til det huskede. */
    fun resumed() { check = faces.any { it != null }; prev = null; misfits = 0 }

    private var seenAt = 0L                     // hvornår kortene sidst blev set i netop denne runde
    private var doubted = false

    /** Skærmen har været låst, eller billederne svigtede: efterprøv runden, næste gang kortene ses. */
    fun doubt() { doubted = true }

    /**
     * Kortene ses nu. [now] skal komme fra et ur, der også tæller dvale. Sandt: de var ude af syne så længe, at en ny
     * runde kan være begyndt, og det huskede bliver efterprøvet.
     */
    fun seen(now: Long): Boolean {
        val away = doubted || seenAt > 0 && now - seenAt > AWAY_MS
        seenAt = now; doubted = false
        if (away) resumed()
        return away
    }

    fun onReading(cards: List<CardLook>?): State = flow.reading(cards)

    companion object {
        /** Fra en rundes slutning til næste nedtælling går der mindst 8 s i spillet. */
        private const val AWAY_MS = 4000L
        /** Et motiv findes to gange. Fire ens giver plads til, at to dyr ligner hinanden. */
        private const val BACK_MIN = 4
        /** Så mange ens kort skal der til for at afløse en kendt bagside. */
        internal const val BACK_SWITCH = 7
        /** Så mange tydelige par uden bagsider betyder, at pladen ligger åben. */
        const val OPEN_PAIRS = 4
        internal const val MAX_STRANGE = 3
        /** Et par skal være så meget tydeligere end det næstbedste bud. */
        private const val MARGIN = 1.6f
        /**
         * Under dette er den synlige del af et dækket kort det samme motiv. Rigtigt billede: dækkede par ≤ 11,1, andre
         * ≥ 15,2.
         */
        internal const val PARTLY = 13f
        /** Over dette er det et andet dyr. Et valgt kort med guldkant ligger op til 17,3 fra det huskede. */
        internal const val OTHER = 25f
        /** Så langt fra det huskede er et kort et helt andet, også når dyret ikke kendes. */
        internal const val FOREIGN = 40f
        /** Et fundet kort ligger op til 27 fra det huskede, og så meget længere væk skal det næste dyr være. */
        internal const val FOUND = 30f
        internal const val FIT_MARGIN = 1.3f
        /** Tættere på bagsiden er et kort midt i en vending. Rigtigt billede: dyrene ligger mindst 28 fra bagsiden. */
        internal const val NEAR_BACK = 20f
        /** Så mange aflæsninger i træk skal et kort være forkert efter en pause, før runden er en anden. */
        internal const val MISFITS = 3
        /** Så mange kort i tydelige par må mangle, før en åben plade stadig er den samme runde. */
        internal const val OPEN_SLACK_CARDS = 4
        /** Så mange tomme pladser viser, at kortene er delt ud på ny. */
        internal const val NEW_ROUND_EMPTIES = 4
        /** Så mange stabile bagsider betyder, at kortene er vendt om igen. */
        internal const val ROUND_END_BACKS = 10
        /** Højst to par kan være vendt om igen på én gang. */
        internal const val MAX_LOCK_PAIR_CARDS = 4
        /** En række med så mange kendte tomme pladser er væk. */
        internal const val MIN_GONE_IN_ROW = 3
        /** Så mange kort kan højst mangle at være par i en næsten færdig plade. */
        private const val MAX_LEFTOVER_CARDS = 4

        /**
         * Makkeren til hvert kort, der tydeligt ligner præcis ét andet; ellers -1. Går alle 12 ikke op, er noget
         * dækket: så skal hele kortet passe, for to kort under samme slags effekt ligner ellers hinanden.
         */
        fun clearPairs(cards: List<CardLook>): IntArray {
            val out = IntArray(cards.size) { i -> closestClear(cards, i) }
            val pairs = IntArray(out.size) { i -> out[i].takeIf { it >= 0 && out[it] == i } ?: -1 }
            if (pairs.all { it >= 0 }) return pairs
            val whole = IntArray(pairs.size) { i ->
                pairs[i].takeIf { it >= 0 && cards[i].wholeDistance(cards[it]) < CardLook.SAME } ?: -1
            }
            // De sidste kort må også være par. Har et af dem ingen mulig makker, er et af de andre par forkert: prøv
            // næste billede.
            val rest = whole.indices.filter { whole[it] < 0 }
            if (rest.size <= MAX_LEFTOVER_CARDS && leftoverBroken(cards, rest)) whole.fill(-1)
            return whole
        }

        /** Nærmeste andet kort, når det er et tydeligt par; ellers -1. */
        private fun closestClear(cards: List<CardLook>, i: Int): Int {
            if (cards[i].flat) return -1
            var best = -1; var bd = Float.MAX_VALUE; var second = Float.MAX_VALUE
            for (j in cards.indices) if (j != i) {
                val d = cards[i].distance(cards[j])
                if (d < bd) { second = bd; bd = d; best = j } else if (d < second) second = d
            }
            return if (bd >= CardLook.SAME || second < CardLook.SAME || second < bd * MARGIN) -1 else best
        }

        /** Har et af de tilbageværende kort ingen mulig makker? */
        private fun leftoverBroken(cards: List<CardLook>, rest: List<Int>): Boolean = rest.any { i ->
            rest.none { it != i && cards[i].bestDistance(cards[it]) < PARTLY }
        }

        /** Makkeren til hvert kort, når alle 12 er seks tydelige par; ellers null. */
        fun allPairs(cards: List<CardLook>): IntArray? = clearPairs(cards).takeIf { p -> p.all { it >= 0 } }

        /** Det udseende, som mindst [min] kort deler. */
        fun commonBack(cards: List<CardLook>, min: Int = BACK_MIN): CardLook? = shared(cards.filter { !it.flat }, min)

        /** En helt ensfarvet bagside. Kun når næsten alle kort er ens, for en tom plads er også ensfarvet. */
        fun flatBack(cards: List<CardLook>): CardLook? = shared(cards, BACK_SWITCH)

        private fun shared(cards: List<CardLook>, min: Int): CardLook? =
            cards.map { c -> c to cards.count { c.same(it) } }.maxByOrNull { it.second }?.takeIf {
                it.second >= min
            }?.first
    }
}
