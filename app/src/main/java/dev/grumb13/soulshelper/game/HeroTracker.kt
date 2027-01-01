package dev.grumb13.soulshelper.game

import kotlin.math.abs

/**
 * Følger heltekortet i Find a Hero. Bagsiderne er ens, men to kort bytter altid plads, og imens
 * er begge pladser tomme. Derfor er det nok at se, hvilke to pladser der blev tomme. Ren Kotlin.
 *
 * Et bytte varer kun 0,1-0,3 s, og telefonen kan tabe billeder imens. Derfor tæller hvert billede for sig: ét billede,
 * hvor netop to pladser er tomme, er nok til at kende byttet. Om et helt bytte er gået tabt, ses på antallet og takten,
 * se [certain].
 */
class HeroTracker {
    /** COVERED: svaret er fundet, men noget (en popup, notifikationer) ligger over kortene. Svaret huskes. */
    enum class Phase { SEEK, LOOK, FLIP, SHUFFLE, PICK, COVERED }

    /** [slot]: heltens plads nu. [sure]: falsk, hvis et bytte kan være overset. */
    data class State(val phase: Phase, val slot: Int = -1, val swaps: Int = 0, val sure: Boolean = true)

    var state = State(Phase.SEEK); private set
    var table: HeroTable? = null; private set
    /** Længste pause mellem to billeder under blandingen (ms) og antal billeder. Til fejlsøgning. */
    var maxGap = 0L; private set
    var frames = 0; private set

    private var beginAt = 0L
    /** Billeder i sekundet under den seneste blanding. */
    val rate get() = if (lastAt > beginAt) (frames * 1000L / (lastAt - beginAt)).toInt() else 0

    private var light = 1f
    private var peak = FloatArray(0)
    /** Byttet, der er i gang: de to pladser, hvornår det er set første og sidste gang, og hvor tomme de er blevet igen. */
    internal var lastPair: Pair<Int, Int>? = null; private set
    private var pairA = -1
    private var pairB = -1
    private var pairFrom = 0L
    private var pairTo = 0L
    private var low = 1f
    /** Hvert afsluttet bytte: set fra og til. */
    private val from = ArrayList<Long>()
    private val to = ArrayList<Long>()
    /** Et billede kunne ikke forklares med ét bytte. */
    private var mixed = false
    private var back = FloatArray(0)
    private var backAt = 0L
    private var moving = false
    private var movedAt = 0L
    private var lastAt = 0L
    private var stillAt = 0L
    private var phaseAt = 0L
    private var findAt = -FIND_MS
    private var candidate = -1
    // Under PICK: siden hvornår alle pladser / kun nogle af dem har set forkerte ud, og om spilleren har vendt et kort.
    private var allAt = 0L
    private var fewAt = 0L
    private var picked = false
    // Under PICK: siden hvornår bordet har set tomt ud, og om noget har dækket alle kort på én gang.
    private var goneAt = 0L
    private var flash = false
    private val scratch = HeroScanner.Scratch()

    /** Ét billede taget til tiden [now] (ms). */
    fun onFrame(px: Pixels, now: Long): State {
        when (state.phase) {
            Phase.SEEK, Phase.LOOK -> look(px, now)
            Phase.FLIP -> flip(px, now)
            Phase.SHUFFLE, Phase.PICK -> follow(empty(HeroScanner.levels(px, table!!, light)), now)
            Phase.COVERED -> if (!uncover(empty(HeroScanner.levels(px, table!!, light)), now)) newRound(px, now)
        }
        lastAt = now
        return state
    }

    /** Test-hjælper uden pixel-rendering: starter en runde direkte i SHUFFLE med kendte bagsideniveauer. */
    internal fun startSynthetic(cols: Int, rows: Int, hero: Int, backLevels: FloatArray, now: Long): State {
        val sz = cols * rows
        require(backLevels.size == sz && hero in 0 until sz)
        table = HeroTable(List(sz) { (it % cols) * 100f }, List(sz) { (it / cols) * 100f }, 40f, 50f)
        back = backLevels.copyOf()
        state = State(Phase.LOOK, hero)
        begin(now)
        lastAt = now
        return state
    }

    /** Test-hjælper uden pixel-rendering: fodrer lysniveauer pr. plads direkte ind i follow(). */
    internal fun stepLevels(levels: FloatArray, now: Long): State {
        if (state.phase == Phase.SHUFFLE || state.phase == Phase.PICK) {
            follow(empty(levels), now)
        } else if (state.phase == Phase.COVERED) uncover(empty(levels), now)
        lastAt = now
        return state
    }

    /** Bruges af HeroCapture til at springe dyre pixelkopier over i SEEK mellem FIND_MS-prøver. */
    fun wantsFrame(now: Long): Boolean = state.phase != Phase.SEEK || now - findAt >= FIND_MS

    /** Der kom intet nyt billede: så står skærmen stille. Halve bevægelser opgives efter lidt tid. */
    fun onQuiet(now: Long): State {
        when (state.phase) {
            Phase.FLIP -> if (now - phaseAt > FLIP_MS) reset()
            Phase.SHUFFLE -> {
                if (moving && now - movedAt > STUCK_MS) reset()
                else if (!moving && state.swaps > 0 && now - stillAt >= rest()) state = state.copy(phase = Phase.PICK, sure = certain())
            }
            Phase.PICK -> if (goneAt > 0L && now - goneAt >= GONE_MS) reset()
                else if (!cover(now) && moving && now - movedAt > LONG_MS) reset()
            else -> {}
        }
        return state
    }

    /** Alle kort ser forkerte ud på én gang: noget ligger over dem. Vender spilleren et kort, er det kun ét. */
    private fun cover(now: Long): Boolean {
        if (state.phase != Phase.PICK || picked || allAt == 0L || now - allAt < COVER_MS) return false
        state = state.copy(phase = Phase.COVERED)
        candidate = -1
        return true
    }

    /** Sandt, når dækket er afklaret: kortene ligger der igen, som de gjorde, eller bordet er tomt. */
    private fun uncover(e: FloatArray, now: Long): Boolean {
        if (gone(e)) { if (goneAt == 0L) goneAt = now; if (now - goneAt < GONE_MS) return false; reset(); return true }
        goneAt = 0L
        if (e.any { abs(it) >= MOVED }) return false
        peak.fill(0f); pairA = -1; flash = false
        moving = false; stillAt = now; allAt = 0L; fewAt = 0L; picked = false
        state = state.copy(phase = Phase.PICK)
        return true
    }

    /** Under et dække kan en ny runde være startet: to billeder skal være enige om helten. */
    private fun newRound(px: Pixels, now: Long) {
        if (now - findAt < FIND_MS) return
        findAt = now
        val f = HeroScanner.find(px, scratch)
        if (f == null || f.hero < 0) { candidate = -1; return }
        if (f.hero != candidate) { candidate = f.hero; return }
        table = f.table; light = HeroScanner.tableLight(px, f.table)
        state = State(Phase.LOOK, f.hero); phaseAt = now; back = FloatArray(0)
    }

    private fun look(px: Pixels, now: Long) {
        // Under LOOK tjekkes allBacks på hvert billede (undgår 100 ms blindvindue mellem LOOK og første bytte).
        if (state.phase == Phase.LOOK && !HeroScanner.heroShown(px, table!!, state.slot) && allBacks(HeroScanner.levels(px, table!!, light), now)) {
            begin(now); return
        }
        if (now - findAt < FIND_MS) return
        findAt = now
        val f = HeroScanner.find(px, scratch)
        if (f != null && f.hero >= 0) {
            // To billeder skal være enige: når et kort vindes, lyser det også gult et øjeblik.
            if (state.phase == Phase.SEEK && f.hero != candidate) { candidate = f.hero; return }
            table = f.table; light = HeroScanner.tableLight(px, f.table)
            state = State(Phase.LOOK, f.hero); phaseAt = now; back = FloatArray(0)
        } else if (state.phase == Phase.SEEK) candidate = -1
        else if (state.phase == Phase.LOOK) { state = state.copy(phase = Phase.FLIP); phaseAt = now }
    }

    /** Kanten er væk: vent på, at alle kort viser bagsiden. */
    private fun flip(px: Pixels, now: Long) {
        if (allBacks(HeroScanner.levels(px, table!!, light), now)) { begin(now); return }
        // Kanten kan have været dækket et øjeblik (fx af nedtællingen).
        if (now - findAt >= FIND_MS) {
            findAt = now
            HeroScanner.find(px, scratch)?.takeIf { it.hero >= 0 }?.let { table = it.table; light = HeroScanner.tableLight(px, it.table); state = State(Phase.LOOK, it.hero); phaseAt = now; back = FloatArray(0); return }
        }
        if (now - phaseAt > FLIP_MS) reset()
    }

    /**
     * Bagsiderne er ens, så alle pladser er lige mørke og står stille lidt. Hvor mørke de er, måles i
     * hver runde: det varierer lidt med telefonens farver.
     */
    private fun allBacks(l: FloatArray, now: Long): Boolean {
        val same = l.max() - l.min() < 0.05f && l.average() in 0.25..0.65
        val still = same && back.size == l.size && l.indices.all { abs(l[it] - back[it]) < 0.02f }
        if (!still) { back = if (same) l else FloatArray(0); backAt = now }
        return still && now - backAt >= BACK_MS
    }

    /** Hvor tom hver plads er: 0 = bagsiden ligger der, 1 = det bare bord. */
    private fun empty(l: FloatArray) = FloatArray(l.size) { (l[it] - back[it]) / maxOf(0.05f, 1f - back[it]) }

    /** Det bare bord på alle pladser. Et lyst vindue over kortene er lysere end bordet. */
    private fun gone(e: FloatArray) = e.all { it > 0.8f && it < BRIGHT }

    private fun begin(now: Long) {
        val sz = table!!.size
        peak = FloatArray(sz); lastPair = null; pairA = -1; from.clear(); to.clear(); mixed = false
        moving = false; movedAt = 0L; allAt = 0L; fewAt = 0L; picked = false; goneAt = 0L; flash = false; stillAt = now; beginAt = now; maxGap = 0; frames = 0
        state = state.copy(phase = Phase.SHUFFLE, swaps = 0, sure = true)
    }

    private fun follow(e: FloatArray, now: Long) {
        val gap = now - lastAt
        val shuffling = state.phase == Phase.SHUFFLE
        val busy = e.any { abs(it) >= MOVED }
        if (shuffling) {
            frames++
            if (gap > maxGap) maxGap = gap
        }
        // Alle kort er væk: runden er slut. Er svaret fundet, skal det ses lidt: et enkelt billede kan være et glimt.
        if (shuffling && e.all { it > 0.8f }) { reset(); return }
        if (!shuffling && gone(e)) { if (goneAt == 0L) goneAt = now; if (now - goneAt >= GONE_MS) reset(); return }
        goneAt = 0L
        // Et bytte tømmer to pladser. Er de alle anderledes på én gang, ligger der noget over kortene.
        if (!shuffling && e.all { it > FLASH }) flash = true
        // Er alle spillets bytter set, kan to tomme pladser ikke være et bytte: noget ligger over kortene.
        val done = state.phase == Phase.PICK && state.swaps == usualSwaps(e.size)
        if (busy) {
            if (!done && !flash) watch(e, now)
            if (!moving) movedAt = now
            moving = true
            if (state.phase == Phase.PICK) {
                if (e.all { abs(it) >= MOVED }) { fewAt = 0L; if (allAt == 0L) allAt = now }
                else { allAt = 0L; if (fewAt == 0L) fewAt = now; if (now - fewAt >= PICK_MS) picked = true }
                if (cover(now)) return
            }
            for (i in e.indices) if (e[i] > peak[i]) peak[i] = e[i]
        } else {
            if (moving) {
                val (a, b) = top()
                if (flash) { if (pairA >= 0 || (!done && e.size == 3)) { pairA = -1; state = state.copy(sure = false) } }
                else if (done && peak[b] >= SWAPPED) state = state.copy(sure = false)
                else if (pairA >= 0) swap()
                else if (peak[b] >= SWAPPED) { mixed = true; pairA = a; pairB = b; pairFrom = movedAt; pairTo = now; swap() }   // aldrig set tomme samtidig
                else if (!shuffling && (peak[a] >= SWAPPED || now - movedAt >= PICK_MS)) { reset(); return }   // spilleren vendte et kort
                else if (shuffling && peak[a] >= SWAPPED) mixed = true
                peak.fill(0f); moving = false; stillAt = now; flash = false
            }
            allAt = 0L; fewAt = 0L; picked = false
            if (shuffling && state.swaps > 0 && now - stillAt >= rest()) state = state.copy(phase = Phase.PICK, sure = certain())
        }
        // Et åbent kort bliver liggende (PICK), eller noget andet dækker kortene (SHUFFLE). Ligger kortene stille,
        // huskes helten, uanset hvor længe spilleren venter; HelperService slukker kun optagelsen, når der ikke er noget at huske.
        if (moving && now - movedAt > (if (state.phase == Phase.PICK) LONG_MS else STUCK_MS)) reset()
    }

    /** De to pladser, der har været mest tomme. */
    private fun top(): Pair<Int, Int> {
        val o = peak.indices.sortedByDescending { peak[it] }
        return o[0] to o[1]
    }

    /** Hvilket bytte viser dette billede? Er det et andet end det, der var i gang, er det forrige slut. */
    private fun watch(e: FloatArray, now: Long) {
        var a = -1; var b = -1; var third = 0f
        for (i in e.indices) when {
            a < 0 || e[i] > e[a] -> { if (b >= 0) third = maxOf(third, e[b]); b = a; a = i }
            b < 0 || e[i] > e[b] -> { if (b >= 0) third = maxOf(third, e[b]); b = i }
            else -> third = maxOf(third, e[i])
        }
        if (e[b] < SWAPPED) { if (pairA >= 0) low = minOf(low, maxOf(e[pairA], e[pairB])); return }
        if (third >= MIXED) { if (state.phase == Phase.SHUFFLE) mixed = true; return }
        val x = minOf(a, b); val y = maxOf(a, b)
        // Samme par to gange i træk: de var næsten på plads og letter så igen.
        val again = x == pairA && y == pairB && e[b] > low + REBOUND
        if (pairA >= 0 && (x != pairA || y != pairB || again)) { swap(); peak.fill(0f); movedAt = now }
        if (pairA < 0) { pairA = x; pairB = y; pairFrom = now; low = 1f }
        pairTo = now
    }

    private fun swap() {
        val a = pairA; val b = pairB; val s = state.slot
        lastPair = minOf(a, b) to maxOf(a, b)
        from += pairFrom; to += pairTo; pairA = -1
        state = state.copy(phase = Phase.SHUFFLE, slot = if (s == a) b else if (s == b) a else s, swaps = state.swaps + 1)
    }

    /**
     * Er alle bytter set? Kom billederne tæt hele vejen, kan intet være skjult. Ellers skal antallet være det, spillet
     * plejer at bruge, og bytterne skal ligge i fast takt uden plads til et mere.
     */
    private fun certain(): Boolean {
        if (mixed) return false
        if (maxGap <= GAP_MS) return true
        if (state.swaps != usualSwaps(table!!.size)) return false
        val beat = (1 until from.size).map { from[it] - from[it - 1] }.sorted().let { it[it.size / 2] }
        return (1 until from.size).all { from[it] - to[it - 1] < beat }
    }

    /** Så længe skal kortene ligge stille før svaret. Er alle spillets bytter set, og er de sikre, kan svaret komme før. */
    private fun rest() = if (state.swaps == usualSwaps(table!!.size) && certain()) QUICK_MS else END_MS

    private fun reset() { lastPair = null; state = State(Phase.SEEK); table = null; moving = false; movedAt = 0L; findAt = -FIND_MS; candidate = -1 }

    companion object {
        private const val MOVED = 0.09f
        private const val SWAPPED = 0.20f
        private const val MIXED = 0.35f
        private const val REBOUND = 0.15f
        /** Er alle pladser mindst så anderledes i samme billede, er det ikke et bytte. */
        private const val FLASH = 0.35f
        /** Så meget lysere end bordet er et vindue, der ligger over kortene. */
        private const val BRIGHT = 1.3f
        private const val GONE_MS = 100L
        private const val FIND_MS = 100L
        /** Kommer billederne så tæt, er der altid et af hvert bytte. Må ikke hæves: 65 ms skjulte et helt bytte i en rigtig optagelse. */
        private const val GAP_MS = 50L
        /** Antal bytter i en runde, målt i en rigtig optagelse: to runder af hver slags. 0: ukendt. */
        internal fun usualSwaps(cards: Int) = when (cards) { 3 -> 9; 4 -> 12; 6 -> 15; else -> 0 }
        private const val BACK_MS = 60L
        private const val END_MS = 500L
        private const val QUICK_MS = 200L
        private const val FLIP_MS = 2_500L
        private const val PICK_MS = 150L
        /** Længere end to bytter lige efter hinanden kan få alle tre kort til at være i bevægelse. */
        private const val COVER_MS = 250L
        private const val LONG_MS = 1_500L
        private const val STUCK_MS = 3_000L
    }
}
