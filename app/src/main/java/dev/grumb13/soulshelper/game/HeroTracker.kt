package dev.grumb13.soulshelper.game

/**
 * Følger heltekortet i Find a Hero. Bagsiderne er ens, men to kort bytter altid plads, og imens
 * er begge pladser tomme. Derfor er det nok at se, hvilke to pladser der blev tomme. Ren Kotlin.
 *
 * Et bytte varer kun 0,1-0,3 s, og telefonen kan tabe billeder imens. Derfor tæller hvert billede for sig: ét billede,
 * hvor netop to pladser er tomme, er nok til at kende byttet. Om et helt bytte er gået tabt, ses på antallet og takten,
 * se [HeroShuffle].
 */
class HeroTracker {
    /** COVERED: svaret er fundet, men noget (en popup, notifikationer) ligger over kortene. Svaret huskes. */
    enum class Phase { SEEK, LOOK, FLIP, SHUFFLE, PICK, COVERED }

    /** [slot]: heltens plads nu. [sure]: falsk, hvis et bytte kan være overset. */
    data class State(val phase: Phase, val slot: Int = -1, val swaps: Int = 0, val sure: Boolean = true)

    private val round = HeroShuffle({ candidate = -1 }) { table = null; findAt = -FIND_MS; candidate = -1 }
    val state get() = round.state
    var table: HeroTable? = null; private set
    /** Længste pause mellem to billeder under blandingen (ms) og antal billeder. Til fejlsøgning. */
    val maxGap get() = round.maxGap
    val frames get() = round.frames
    /** Billeder i sekundet under den seneste blanding. */
    val rate get() = round.rate
    internal val lastPair get() = round.lastPair

    private var light = 1f
    private val backs = HeroBacks()
    private var phaseAt = 0L
    private var findAt = -FIND_MS
    private var candidate = -1
    private val scratch = HeroScanner.Scratch()

    /** Ét billede taget til tiden [now] (ms). */
    fun onFrame(px: Pixels, now: Long): State {
        when (state.phase) {
            Phase.SEEK, Phase.LOOK -> look(px, now)
            Phase.FLIP -> flip(px, now)
            Phase.SHUFFLE, Phase.PICK -> round.follow(backs.empty(levels(px)), now)
            // Under et dække kan en ny runde være startet.
            Phase.COVERED -> {
                val clear = round.uncover(backs.empty(levels(px)), now)
                if (!clear && now - findAt >= FIND_MS) search(px, now)
            }
        }
        round.lastAt = now
        return state
    }

    /** Test-hjælper uden pixel-rendering: starter en runde direkte i SHUFFLE med kendte bagsideniveauer. */
    internal fun startSynthetic(cols: Int, rows: Int, hero: Int, backLevels: FloatArray, now: Long): State {
        val sz = cols * rows
        require(backLevels.size == sz && hero in 0 until sz)
        table = HeroTable(
            List(sz) { (it % cols) * SYNTH_PITCH },
            List(sz) { (it / cols) * SYNTH_PITCH },
            SYNTH_CARD_W, SYNTH_CARD_H
        )
        backs.set(backLevels)
        round.state = State(Phase.LOOK, hero)
        round.begin(sz, now)
        round.lastAt = now
        return state
    }

    /** Test-hjælper uden pixel-rendering: fodrer lysniveauer pr. plads direkte ind i runden. */
    internal fun stepLevels(levels: FloatArray, now: Long): State {
        if (state.phase == Phase.SHUFFLE || state.phase == Phase.PICK) {
            round.follow(backs.empty(levels), now)
        } else if (state.phase == Phase.COVERED) round.uncover(backs.empty(levels), now)
        round.lastAt = now
        return state
    }

    /** Bruges af HeroCapture til at springe dyre pixelkopier over i SEEK mellem FIND_MS-prøver. */
    fun wantsFrame(now: Long): Boolean = state.phase != Phase.SEEK || now - findAt >= FIND_MS

    /** Der kom intet nyt billede: så står skærmen stille. */
    fun onQuiet(now: Long): State {
        if (state.phase != Phase.FLIP) round.quiet(now)
        else if (now - phaseAt > FLIP_MS) round.reset()
        return state
    }

    private fun levels(px: Pixels) = HeroScanner.levels(px, table!!, light)

    private fun look(px: Pixels, now: Long) {
        // Under LOOK tjekkes bagsiderne på hvert billede (undgår 100 ms blindvindue mellem LOOK og første bytte).
        val begins = state.phase == Phase.LOOK &&
            !HeroScanner.heroShown(px, table!!, state.slot) &&
            backs.settled(levels(px), now)
        if (begins) round.begin(table!!.size, now)
        else if (now - findAt >= FIND_MS) search(px, now)
    }

    /** Led efter helten. Er den ikke kendt i forvejen (LOOK), skal to billeder være enige om den. */
    private fun search(px: Pixels, now: Long) {
        findAt = now
        val looking = state.phase == Phase.LOOK
        val f = HeroScanner.find(px, scratch)?.takeIf { it.hero >= 0 }
        when {
            f == null && looking -> { round.state = state.copy(phase = Phase.FLIP); phaseAt = now }
            f == null -> candidate = -1
            // Når et kort vindes, lyser det også gult et øjeblik.
            !looking && f.hero != candidate -> candidate = f.hero
            else -> found(px, f, now)
        }
    }

    private fun found(px: Pixels, f: HeroScanner.Found, now: Long) {
        table = f.table
        light = HeroScanner.tableLight(px, f.table)
        round.state = State(Phase.LOOK, f.hero)
        phaseAt = now
        backs.forget()
    }

    /** Kanten er væk: vent på, at alle kort viser bagsiden. */
    private fun flip(px: Pixels, now: Long) {
        if (backs.settled(levels(px), now)) { round.begin(table!!.size, now); return }
        // Kanten kan have været dækket et øjeblik (fx af nedtællingen).
        val searches = now - findAt >= FIND_MS
        if (searches) findAt = now
        val f = if (searches) HeroScanner.find(px, scratch)?.takeIf { it.hero >= 0 } else null
        if (f != null) found(px, f, now)
        else if (now - phaseAt > FLIP_MS) round.reset()
    }

    companion object {
        /** Antal bytter i en runde, målt i en rigtig optagelse: to runder af hver slags. 0: ukendt. */
        internal fun usualSwaps(cards: Int) = when (cards) {
            TRIO_CARDS -> TRIO_SWAPS
            QUAD_CARDS -> QUAD_SWAPS
            SIX_CARDS -> SIX_SWAPS
            else -> 0
        }
        internal const val TRIO_CARDS = 3
        private const val QUAD_CARDS = 4
        private const val SIX_CARDS = 6
        private const val TRIO_SWAPS = 9
        private const val QUAD_SWAPS = 12
        private const val SIX_SWAPS = 15
        private const val FIND_MS = 100L
        private const val FLIP_MS = 2_500L
        private const val SYNTH_PITCH = 100f
        private const val SYNTH_CARD_W = 40f
        private const val SYNTH_CARD_H = 50f
    }
}
