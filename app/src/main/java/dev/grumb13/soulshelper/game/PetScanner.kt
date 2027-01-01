package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Hvor de 12 kort i Pet Memory ligger i ét skærmbillede. [cx]/[cy] er midten af kortfeltet,
 * [scale] er pixels pr. referencepixel (referencebilledet er 540 px bredt).
 *
 * Mål fra billedet: 4×3 kort, 106 px mellem kolonner, 125 px mellem rækker, kort 88×105.
 */
data class PetGrid(val cx: Float, val cy: Float, val scale: Float) {
    fun x(i: Int) = cx + (i % COLS - COL_CENTER) * PITCH_X * scale
    fun y(i: Int) = cy + (i / COLS - 1f) * PITCH_Y * scale
    val cardW get() = CARD_W * scale
    val cardH get() = CARD_H * scale

    companion object {
        const val COLS = 4
        const val ROWS = 3
        const val CARDS = COLS * ROWS
        const val PITCH_X = 106f
        const val PITCH_Y = 125f
        const val CARD_W = 88f
        const val CARD_H = 105f
        private const val COL_CENTER = 1.5f
    }
}

/** Et korts udseende: middelfarven i 6×8 små felter midt på kortet. */
class CardLook(private val rgb: IntArray) {
    /**
     * Afstand 0–255. Den værste fjerdedel af felterne tæller ikke med, så nedtællingstallet,
     * der dækker et hjørne af to kort, ikke gør to ens kort forskellige.
     */
    fun distance(o: CardLook): Float = distance(o, 1f)

    /** Som [distance], men alle felter tæller med. */
    fun wholeDistance(o: CardLook): Float = distance(o, 1f, CELLS)

    /** Som [distance], men kun den fjerdedel, der passer bedst: hører et delvist dækket kort sammen med [o]? */
    fun bestDistance(o: CardLook): Float = distance(o, 1f, KEEP_QUARTER)

    private fun distance(o: CardLook, gain: Float, keep: Int = KEEP_THREE_QUARTERS): Float {
        val d = IntArray(CELLS) { i ->
            (0 until CHANNELS).sumOf { ch ->
                abs(rgb[i * CHANNELS + ch] - (o.rgb[i * CHANNELS + ch] * gain).toInt())
            }
        }
        d.sort()
        var sum = 0
        for (i in 0 until keep) sum += d[i]
        return sum / (CHANNELS_F * keep)
    }

    fun same(o: CardLook) = distance(o) < SAME

    /** Samme motiv, også når skærmen er blevet lysere eller mørkere imens. */
    fun sameMotif(o: CardLook): Boolean =
        same(o) || distance(o, (rgb.sum().toFloat() / max(1, o.rgb.sum())).coerceIn(GAIN_MIN, GAIN_MAX)) < SAME

    /** Næsten ensfarvet: en tom plads eller en blank flade, ikke et kort. */
    val flat: Boolean by lazy {
        (0 until CHANNELS).all { ch ->
            val mean = (0 until CELLS).sumOf { rgb[it * CHANNELS + ch] } / CELLS
            (0 until CELLS).count { abs(rgb[it * CHANNELS + ch] - mean) > FLAT_SPREAD } <= CELLS / FLAT_CELL_DIVISOR
        }
    }

    companion object {
        const val NX = 6
        const val NY = 8
        const val CELLS = NX * NY
        /** Under dette er to kort det samme billede. */
        const val SAME = 16f
        const val CHANNELS = 3
        private const val CHANNELS_F = 3f
        private const val KEEP_THREE_QUARTERS = CELLS * 3 / 4
        private const val KEEP_QUARTER = CELLS / 4
        private const val GAIN_MIN = 0.5f
        private const val GAIN_MAX = 2f
        private const val FLAT_SPREAD = 14
        private const val FLAT_CELL_DIVISOR = 8
    }
}

private const val EDGE_CAP = 40
private const val EDGE_THICKNESS = 6f
private const val EDGE_GAP = 8f
private const val CORNER_CUT = 0.7f
private const val EDGE_COUNT = 4
private const val EDGE_COUNT_F = 4f

/**
 * Hvor godt kortene passer på [g] (i den lille udgaves pixels): gennemsnitlig kantforskel for de 48 kortkanter,
 * hver højst [EDGE_CAP], så få meget skarpe kanter ikke kan bære resten. Et kort uden tydelig kant
 * (spillet har fjernet det) trækker derfor ned, men vælter ikke resultatet.
 */
private fun fit(s: SmallImage, g: PetGrid): Float = (0 until PetGrid.CARDS).sumOf {
    edges(s, g, it)
} / (EDGE_COUNT_F * PetGrid.CARDS)

/** Summen af de fire kantforskelle for kort [i] (højst 4 × [EDGE_CAP]). */
private fun edges(s: SmallImage, g: PetGrid, i: Int): Int {
    val k = g.scale
    val hw = g.cardW / 2; val hh = g.cardH / 2
    val th = EDGE_THICKNESS * k; val gap = EDGE_GAP * k  // tykkelse og afstand mellem inde og ude
    val ix = hw * CORNER_CUT; val iy = hh * CORNER_CUT  // hjørnerne er runde: mål kun midt på kanterne
    val x = g.x(i); val y = g.y(i)
    return min(EDGE_CAP, s.diff(x - hw + k, y - iy, x - hw + k + th, y + iy, -gap, 0f)) +
        min(EDGE_CAP, s.diff(x + hw - k - th, y - iy, x + hw - k, y + iy, gap, 0f)) +
        min(EDGE_CAP, s.diff(x - ix, y - hh + k, x + ix, y - hh + k + th, 0f, -gap)) +
        min(EDGE_CAP, s.diff(x - ix, y + hh - k - th, x + ix, y + hh - k, 0f, gap))
}

/** Fra den lille udgaves pixels til skærmens. */
private fun up(g: PetGrid, f: Int) = PetGrid(g.cx * f, g.cy * f, g.scale * f)

/**
 * Finder og aflæser kortene. Ren Kotlin uden Android.
 *
 * Eventets pynt og farver skifter fra gang til gang, så intet her bygger på en bestemt baggrundsfarve:
 * et kort kendes på, at alle fire kanter skiller sig ud fra det, der ligger lige uden for.
 */
object PetScanner {
    class Reading(val grid: PetGrid, val cards: List<CardLook>)

    private fun locate(s: SmallImage): Pair<PetGrid, Float> {
        val base = min(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H) / REF_WIDTH
        var best = PetGrid(s.w / 2f, s.h / 2f, base); var bestFit = -1f
        var grids = Grids()
        fun tryGrid(g: PetGrid) {
            val halfH = (PetGrid.PITCH_Y + PetGrid.CARD_H / 2) * g.scale
            if (g.cy - halfH < 0 || g.cy + halfH > s.h) return
            grids.add(g.cx, g.cy, g.scale)
        }
        fun pick() {
            val i = grids.best(s, Native.PETS, bestFit) { x, y, k -> fit(s, PetGrid(x, y, k)) }
            if (i >= 0) {
                best = grids.at.let {
                    PetGrid(it[i * GRID_STRIDE], it[i * GRID_STRIDE + 1], it[i * GRID_STRIDE + 2])
                }
                bestFit = fit(s, best)
            }
            grids = Grids()
        }
        var k = if (s.h < s.w * TALL_SCREEN_RATIO) WIDE_ZOOM else TALL_ZOOM
        while (k <= MAX_ZOOM) {
            var y = s.h * GRID_Y_MIN_FRAC
            while (y < s.h * GRID_Y_MAX_FRAC) {
                tryGrid(PetGrid(s.w / 2f, y, base * k)); y += GRID_Y_STEP
            }
            k += ZOOM_STEP
        }
        pick()
        val c = best
        for (dk in -FINE_Z_RANGE..FINE_Z_RANGE) for (dy in -FINE_Z_RANGE..FINE_Z_RANGE)
            for (dx in -FINE_XY_RANGE..FINE_XY_RANGE)
                tryGrid(PetGrid(
                    c.cx + dx * FINE_STEP, c.cy + dy * FINE_STEP,
                    c.scale * (1 + dk * FINE_ZOOM_STEP)
                ))
        pick()
        return best to bestFit
    }

    private fun look(s: SmallImage, g: PetGrid, i: Int): CardLook {
        // Kun billedet midt på kortet, ikke rammen (den er ens på alle kort).
        val cw = CARD_INNER_W * g.scale / CardLook.NX; val ch = CARD_INNER_H * g.scale / CardLook.NY
        val l = g.x(i) - cw * CardLook.NX / 2; val t = g.y(i) - ch * CardLook.NY / 2
        val rgb = IntArray(CardLook.CELLS * CardLook.CHANNELS)
        for (r in 0 until CardLook.NY) for (c in 0 until CardLook.NX) for (k in 0 until CardLook.CHANNELS)
            rgb[(r * CardLook.NX + c) * CardLook.CHANNELS + k] =
                s.mean(k, l + c * cw, t + r * ch, l + (c + 1) * cw, t + (r + 1) * ch)
        return CardLook(rgb)
    }

    /** Kortenes middelfarve lige uden for kortene (mellemrummene), til at opdage en popup, der gør alt mørkere. */
    private fun panel(s: SmallImage, g: PetGrid): IntArray = IntArray(CardLook.CHANNELS) { ch ->
        var sum = 0
        for (c in 0 until CardLook.CHANNELS) {
            val x = g.cx + (c - 1f) * PetGrid.PITCH_X * g.scale; val d = PANEL_SAMPLE_HALF * g.scale
            sum += s.mean(ch, x - d, g.cy - PANEL_SAMPLE_REACH * g.scale, x + d, g.cy + PANEL_SAMPLE_REACH * g.scale)
        }
        sum / CardLook.CHANNELS
    }

    /** Et fundet kortfelt, og hvordan det så ud, da det var frit. */
    class Found(val grid: PetGrid, val fit: Float, internal val panel: IntArray, internal val factor: Int) {
        /** Alle kort lå der med skarpe kanter: målingen er god nok til at gemme. */
        val clear get() = fit >= CLEAR
    }

    /** Leder efter kortene i hele billedet. Null, hvis der ikke er 12 kort med pæne kanter og et kendt mønster. */
    fun find(px: Pixels): Pair<Found, Reading>? {
        val s = px.small()
        val (g, f) = locate(s)
        return accept(s, g, f)
    }

    /**
     * Ligger kortene på en gemt plads? Uden at lede, så det er meget hurtigere end [find]. Kravet er [CLEAR], for et
     * gitter, der ligger 20-30 px forkert, kan stadig nå op over [MIN_FIT].
     */
    fun findAt(px: Pixels, at: PetGrid): Pair<Found, Reading>? {
        val s = px.small()
        val g = PetGrid(at.cx / s.factor, at.cy / s.factor, at.scale / s.factor)
        val f = fit(s, g)
        return if (f < CLEAR) null else accept(s, g, f)
    }

    private fun accept(s: SmallImage, g: PetGrid, f: Float): Pair<Found, Reading>? {
        val cards = List(PetGrid.CARDS) { look(s, g, it) }
        if (f < MIN_FIT && !partlyCleared(s, g, cards)) return null
        // Kanterne alene kunne være en anden menu med felter: kortene skal også være par eller bagsider.
        val known = PetMemory.clearPairs(cards).count { it >= 0 } >= PetMemory.OPEN_PAIRS * 2 ||
            PetMemory.commonBack(cards) != null || PetMemory.flatBack(cards) != null
        return if (!known) null
        else Found(up(g, s.factor), f, panel(s, g), s.factor) to Reading(up(g, s.factor), cards)
    }

    /**
     * Startet midt i en runde, hvor fundne kort er fjernet: hvert kort har enten skarpe kanter eller er en tom plads.
     * Øverste og nederste række skal have kort, ellers kan pladen ikke skelnes fra den samme plade én række forskudt.
     */
    private fun partlyCleared(s: SmallImage, g: PetGrid, cards: List<CardLook>): Boolean {
        val there = cards.indices.filter { edges(s, g, it) >= EDGE_COUNT * MIN_FIT }
        return there.size >= MIN_CARDS_PRESENT && there.any { it < PetGrid.COLS } &&
            there.any { it >= PetGrid.CARDS - PetGrid.COLS } &&
            cards.indices.all { it in there || cards[it].flat }
    }

    /** Hurtig aflæsning på en kendt plads. Null, når noget dækker kortene, eller skærmen er en anden. */
    fun read(px: Pixels, at: Found): Reading? {
        val s = px.small()
        if (s.factor != at.factor) return null
        val g = PetGrid(at.grid.cx / s.factor, at.grid.cy / s.factor, at.grid.scale / s.factor)
        val p = panel(s, g)
        return if ((0 until CardLook.CHANNELS).any { abs(p[it] - at.panel[it]) > PANEL_TOLERANCE }) null
        else Reading(at.grid, List(PetGrid.CARDS) { look(s, g, it) })
    }

    /** Til tests: hvor godt det bedste sted passer, uanset om det godtages. */
    fun bestFit(px: Pixels): Float = locate(px.small()).second

    private const val SCREEN_ASPECT_W = 9f
    private const val SCREEN_ASPECT_H = 16f
    private const val REF_WIDTH = 540f
    private const val GRID_STRIDE = 3
    private const val TALL_SCREEN_RATIO = 1.85f
    private const val WIDE_ZOOM = 0.72f
    private const val TALL_ZOOM = 0.80f
    private const val MAX_ZOOM = 1.121f
    private const val GRID_Y_MIN_FRAC = 0.25f
    private const val GRID_Y_MAX_FRAC = 0.80f
    private const val GRID_Y_STEP = 1f
    private const val ZOOM_STEP = 0.02f
    private const val FINE_Z_RANGE = 2
    private const val FINE_XY_RANGE = 3
    private const val FINE_STEP = 0.5f
    private const val FINE_ZOOM_STEP = 0.005f
    private const val CARD_INNER_W = 62f
    private const val CARD_INNER_H = 78f
    private const val PANEL_SAMPLE_HALF = 4f
    private const val PANEL_SAMPLE_REACH = 150f
    private const val MIN_CARDS_PRESENT = 6
    /** Det rigtige kortfelt giver 39,5; spillets øvrige skærme højst 24. */
    private const val MIN_FIT = 30f
    /** Så godt skal et gemt sted passe. Det rigtige giver 39,5; samme kort 6 px forskudt 36,7 og 20-30 px højst 34. */
    private const val CLEAR = 36f
    private const val PANEL_TOLERANCE = 22
}
