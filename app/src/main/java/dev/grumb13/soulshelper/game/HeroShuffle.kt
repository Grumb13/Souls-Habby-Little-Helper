package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.game.HeroTracker.Phase
import dev.grumb13.soulshelper.game.HeroTracker.State
import kotlin.math.abs

private const val MOVED = 0.09f
private const val SWAPPED = 0.20f
private const val MIXED = 0.35f
private const val REBOUND = 0.15f
/** Er alle pladser mindst så anderledes i samme billede, er det ikke et bytte. */
private const val FLASH = 0.35f
private const val EMPTY_MIN = 0.8f
/** Så meget lysere end bordet er et vindue, der ligger over kortene. */
private const val BRIGHT = 1.3f
private const val GONE_MS = 100L
/**
 * Kommer billederne så tæt, er der altid et af hvert bytte. Må ikke hæves: 65 ms skjulte et helt bytte i en
 * rigtig optagelse.
 */
private const val GAP_MS = 50L
private const val END_MS = 500L
private const val QUICK_MS = 200L
private const val PICK_MS = 150L
/** Længere end to bytter lige efter hinanden kan få alle tre kort til at være i bevægelse. */
private const val COVER_MS = 250L
private const val LONG_MS = 1_500L
private const val STUCK_MS = 3_000L
private const val MS_PER_SECOND = 1000L
private const val BACK_MS = 60L
private const val BACK_SAME_MAX = 0.05f
private const val BACK_MIN = 0.25
private const val BACK_MAX = 0.65
private const val BACK_STILL_MAX = 0.02f
private const val MIN_BACK_RANGE = 0.05f

/** Hvor mørke bagsiderne er. Det måles i hver runde: det varierer lidt med telefonens farver. */
internal class HeroBacks {
    private var back = FloatArray(0)
    private var backAt = 0L

    /** Bagsiderne er ens, så alle pladser er lige mørke og står stille lidt. */
    fun settled(l: FloatArray, now: Long): Boolean {
        val same = l.max() - l.min() < BACK_SAME_MAX && l.average() in BACK_MIN..BACK_MAX
        val still = same && back.size == l.size &&
            l.indices.all { abs(l[it] - back[it]) < BACK_STILL_MAX }
        if (!still) { back = if (same) l else FloatArray(0); backAt = now }
        return still && now - backAt >= BACK_MS
    }

    /** Hvor tom hver plads er: 0 = bagsiden ligger der, 1 = det bare bord. */
    fun empty(l: FloatArray) =
        FloatArray(l.size) { (l[it] - back[it]) / maxOf(MIN_BACK_RANGE, 1f - back[it]) }

    fun set(levels: FloatArray) { back = levels.copyOf() }

    fun forget() { back = FloatArray(0) }
}

/** De to mest tomme pladser i ét billede, og hvor tom den tredje er. Genbruges fra billede til billede. */
private class MostEmpty {
    var a = -1; private set
    var b = -1; private set
    var third = 0f; private set

    fun see(e: FloatArray) {
        a = -1; b = -1; third = 0f
        for (i in e.indices) when {
            a < 0 || e[i] > e[a] -> { pushOut(e); b = a; a = i }
            b < 0 || e[i] > e[b] -> { pushOut(e); b = i }
            else -> third = maxOf(third, e[i])
        }
    }

    private fun pushOut(e: FloatArray) { if (b >= 0) third = maxOf(third, e[b]) }
}

/** Bytterne i en blanding: hvilke to pladser der er tomme nu, og hvornår de afsluttede bytter skete. */
private class HeroSwaps(private val onSwap: (Int, Int) -> Unit) {
    private val most = MostEmpty()
    /** Det seneste afsluttede bytte. */
    var lastPair: Pair<Int, Int>? = null
    /** Et billede kunne ikke forklares med ét bytte. */
    var mixed = false
    /** Hvor tom hver plads har været, siden kortene sidst lå stille. */
    var peak = FloatArray(0); private set
    /** Byttet, der er i gang: de to pladser, hvornår det er set første og sidste gang, og hvor tomme de er igen. */
    private var pairA = -1
    private var pairB = -1
    private var pairFrom = 0L
    private var pairTo = 0L
    private var low = 1f
    /** Hvert afsluttet bytte: set fra og til. */
    private val from = ArrayList<Long>()
    private val to = ArrayList<Long>()

    /** Et bytte er i gang. */
    val open get() = pairA >= 0

    fun begin(cards: Int) {
        peak = FloatArray(cards); lastPair = null; pairA = -1; from.clear(); to.clear(); mixed = false
    }

    /** Glem byttet, der er i gang. */
    fun drop() { pairA = -1 }

    fun raise(e: FloatArray) { for (i in e.indices) if (e[i] > peak[i]) peak[i] = e[i] }

    /** De to pladser, der har været mest tomme. */
    fun top(): Pair<Int, Int> {
        val o = peak.indices.sortedByDescending { peak[it] }
        return o[0] to o[1]
    }

    /**
     * Hvilket bytte viser dette billede? Er det et andet end det, der var i gang, er det forrige slut, og svaret er
     * sandt: en ny bevægelse er begyndt.
     */
    fun watch(e: FloatArray, now: Long, shuffling: Boolean): Boolean {
        most.see(e)
        val a = most.a; val b = most.b; val third = most.third
        val two = e[b] >= SWAPPED
        if (!two && open) low = minOf(low, maxOf(e[pairA], e[pairB]))
        if (two && third >= MIXED && shuffling) mixed = true
        return two && third < MIXED && follow(minOf(a, b), maxOf(a, b), e[b], now)
    }

    private fun follow(x: Int, y: Int, second: Float, now: Long): Boolean {
        // Samme par to gange i træk: de var næsten på plads og letter så igen.
        val again = x == pairA && y == pairB && second > low + REBOUND
        val next = open && (x != pairA || y != pairB || again)
        if (next) { finish(); peak.fill(0f) }
        if (!open) { pairA = x; pairB = y; pairFrom = now; low = 1f }
        pairTo = now
        return next
    }

    /** Et bytte, hvor de to pladser aldrig er set tomme samtidig. */
    fun late(a: Int, b: Int, since: Long, now: Long) {
        mixed = true
        pairA = a
        pairB = b
        pairFrom = since
        pairTo = now
        finish()
    }

    fun finish() {
        val a = pairA; val b = pairB
        lastPair = minOf(a, b) to maxOf(a, b)
        from += pairFrom; to += pairTo; pairA = -1
        onSwap(a, b)
    }

    /**
     * Er alle bytter set? Kom billederne tæt hele vejen, kan intet være skjult. Ellers skal antallet være det, spillet
     * plejer at bruge, og bytterne skal ligge i fast takt uden plads til et mere.
     */
    private fun certain(count: Int, maxGap: Long): Boolean = when {
        mixed -> false
        maxGap <= GAP_MS -> true
        count != HeroTracker.usualSwaps(peak.size) -> false
        else -> {
            val beat = (1 until from.size).map { from[it] - from[it - 1] }.sorted().let { it[it.size / 2] }
            (1 until from.size).all { from[it] - to[it - 1] < beat }
        }
    }

    /**
     * Svaret, når kortene har ligget stille længe nok ([still] ms). Er alle spillets bytter set, og er de sikre, kan
     * det komme før.
     */
    fun answer(now: State, still: Long, maxGap: Long): State {
        if (now.swaps == 0) return now
        val sure = certain(now.swaps, maxGap)
        val rest = if (sure && now.swaps == HeroTracker.usualSwaps(peak.size)) QUICK_MS else END_MS
        return if (still >= rest) now.copy(phase = Phase.PICK, sure = sure) else now
    }
}

/** Under PICK: er kortene dækket af noget, er de væk, eller har spilleren vendt et? */
private class HeroCover {
    /** Noget har dækket alle kort på én gang. */
    var flash = false
    // Siden hvornår alle pladser / kun nogle af dem har set forkerte ud, og om spilleren har vendt et kort.
    private var allAt = 0L
    private var fewAt = 0L
    private var picked = false
    // Siden hvornår bordet har set tomt ud.
    private var goneAt = 0L

    fun begin() { calm(); present(); flash = false }

    /** Kortene ligger stille, som de skal. */
    fun calm() { allAt = 0L; fewAt = 0L; picked = false }

    fun see(all: Boolean, now: Long) {
        if (all) {
            fewAt = 0L
            if (allAt == 0L) allAt = now
        } else {
            allAt = 0L
            if (fewAt == 0L) fewAt = now
            if (now - fewAt >= PICK_MS) picked = true
        }
    }

    /** Alle kort ser forkerte ud på én gang: noget ligger over dem. Vender spilleren et kort, er det kun ét. */
    fun covered(now: Long) = !picked && allAt != 0L && now - allAt >= COVER_MS

    fun present() { goneAt = 0L }

    /** Bordet er tomt i dette billede. Sandt, når det har varet længe nok: et enkelt billede kan være et glimt. */
    fun gone(now: Long): Boolean {
        if (goneAt == 0L) goneAt = now
        return now - goneAt >= GONE_MS
    }

    fun stillGone(now: Long) = goneAt > 0L && now - goneAt >= GONE_MS
}

/** Det bare bord på alle pladser. Et lyst vindue over kortene er lysere end bordet. */
private fun bare(e: FloatArray) = e.all { it > EMPTY_MIN && it < BRIGHT }

/**
 * Følger runden, fra bagsiderne ligger der, til spilleren har valgt. [onCover]: noget ligger over kortene.
 * [onReset]: runden er slut eller opgivet.
 */
internal class HeroShuffle(private val onCover: () -> Unit, private val onReset: () -> Unit) {
    var state = State(Phase.SEEK)
    var maxGap = 0L; private set
    var frames = 0; private set
    /** Det seneste billede, uanset fase. */
    var lastAt = 0L

    private var beginAt = 0L
    private val swaps = HeroSwaps { a, b ->
        val s = state.slot
        state = state.copy(
            phase = Phase.SHUFFLE,
            slot = if (s == a) b else if (s == b) a else s,
            swaps = state.swaps + 1
        )
    }
    private val cover = HeroCover()
    private var moving = false
    private var movedAt = 0L
    private var stillAt = 0L

    val rate get() = if (lastAt > beginAt) (frames * MS_PER_SECOND / (lastAt - beginAt)).toInt() else 0
    val lastPair get() = swaps.lastPair

    /** Så længe må en bevægelse vare: et åbent kort bliver liggende (PICK), eller noget dækker kortene (SHUFFLE). */
    private val limit get() = if (state.phase == Phase.PICK) LONG_MS else STUCK_MS

    fun begin(cards: Int, now: Long) {
        swaps.begin(cards)
        cover.begin()
        moving = false
        movedAt = 0L
        stillAt = now
        beginAt = now
        maxGap = 0
        frames = 0
        state = state.copy(phase = Phase.SHUFFLE, swaps = 0, sure = true)
    }

    fun reset() {
        swaps.lastPair = null
        state = State(Phase.SEEK)
        moving = false
        movedAt = 0L
        onReset()
    }

    /** Der kom intet nyt billede: så står skærmen stille. Halve bevægelser opgives efter lidt tid. */
    fun quiet(now: Long) {
        val stuck = moving && now - movedAt > limit
        when (state.phase) {
            Phase.SHUFFLE -> if (stuck) reset() else if (!moving) state = swaps.answer(state, now - stillAt, maxGap)
            Phase.PICK -> if (cover.stillGone(now) || (!covered(now) && stuck)) reset()
            else -> {}
        }
    }

    private fun covered(now: Long): Boolean {
        val yes = state.phase == Phase.PICK && cover.covered(now)
        if (yes) { state = state.copy(phase = Phase.COVERED); onCover() }
        return yes
    }

    /** Sandt, når dækket er afklaret: kortene ligger der igen, som de gjorde, eller bordet er tomt. */
    fun uncover(e: FloatArray, now: Long): Boolean {
        val gone = bare(e)
        if (!gone) cover.present()
        val clear = if (gone) cover.gone(now) else e.none { abs(it) >= MOVED }
        if (clear && gone) reset()
        else if (clear) {
            swaps.peak.fill(0f); swaps.drop(); cover.flash = false
            moving = false; stillAt = now; cover.calm()
            state = state.copy(phase = Phase.PICK)
        }
        return clear
    }

    /** Ét billede under SHUFFLE eller PICK. [e]: hvor tom hver plads er. */
    fun follow(e: FloatArray, now: Long) {
        val shuffling = state.phase == Phase.SHUFFLE
        if (shuffling) {
            frames++
            maxGap = maxOf(maxGap, now - lastAt)
        }
        // Alle kort er væk: runden er slut. Er svaret fundet, skal det ses lidt: et enkelt billede kan være et glimt.
        val over = if (shuffling) e.all { it > EMPTY_MIN } else bare(e)
        if (!over) cards(e, now, shuffling)
        else if (shuffling || cover.gone(now)) reset()
    }

    private fun cards(e: FloatArray, now: Long, shuffling: Boolean) {
        cover.present()
        // Et bytte tømmer to pladser. Er de alle anderledes på én gang, ligger der noget over kortene.
        if (!shuffling && e.all { it > FLASH }) cover.flash = true
        // Er alle spillets bytter set, kan to tomme pladser ikke være et bytte: noget ligger over kortene.
        val done = !shuffling && state.swaps == HeroTracker.usualSwaps(e.size)
        val over = if (e.any { abs(it) >= MOVED }) busy(e, now, done) else still(now, shuffling, done)
        // Ligger kortene stille, huskes helten her, uanset hvor længe spilleren venter; HelperService slukker selv
        // optagelsen efter tre minutter uden fremdrift ([HeroIdle]) og beholder et fundet svar.
        if (!over && moving && now - movedAt > limit) reset()
    }

    /** Noget bevæger sig. Sandt, hvis kortene er dækket. */
    private fun busy(e: FloatArray, now: Long, done: Boolean): Boolean {
        val next = !done && !cover.flash && swaps.watch(e, now, state.phase == Phase.SHUFFLE)
        if (next || !moving) movedAt = now
        moving = true
        if (state.phase == Phase.PICK) cover.see(e.all { abs(it) >= MOVED }, now)
        val covered = covered(now)
        if (!covered) swaps.raise(e)
        return covered
    }

    /** Alle kort ligger stille. Sandt, hvis runden er slut: spilleren vendte et kort. */
    private fun still(now: Long, shuffling: Boolean, done: Boolean): Boolean {
        val turned = moving && land(now, shuffling, done)
        if (turned) reset()
        else {
            if (moving) { swaps.peak.fill(0f); moving = false; stillAt = now; cover.flash = false }
            cover.calm()
            if (shuffling) state = swaps.answer(state, now - stillAt, maxGap)
        }
        return turned
    }

    /** Hvad var den bevægelse, der lige er slut? Sandt, hvis spilleren vendte et kort. */
    private fun land(now: Long, shuffling: Boolean, done: Boolean): Boolean {
        val (a, b) = swaps.top()
        val first = swaps.peak[a] >= SWAPPED
        val second = swaps.peak[b] >= SWAPPED
        var turned = false
        when {
            cover.flash -> if (swaps.open || (!done && swaps.peak.size == HeroTracker.TRIO_CARDS)) {
                swaps.drop()
                state = state.copy(sure = false)
            }
            done && second -> state = state.copy(sure = false)
            swaps.open -> swaps.finish()
            second -> swaps.late(a, b, movedAt, now)   // aldrig set tomme samtidig
            !shuffling -> turned = first || now - movedAt >= PICK_MS
            first -> swaps.mixed = true
        }
        return turned
    }
}
