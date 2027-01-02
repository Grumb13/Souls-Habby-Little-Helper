package dev.grumb13.soulshelper.game

/**
 * Hvor Sweet Gift-brættet ligger i skærmbilledet.
 * [cx]/[cy] er midten af det 6×6 præmiegitter; [scale] er pixels pr. referencepixel (540 px bred skærm).
 */
data class SweetGiftGrid(val cx: Float, val cy: Float, val scale: Float) {
    fun x(i: Int) = cx + (i % SweetGift.N - GRID_CENTER) * PITCH * scale
    fun y(i: Int) = cy + (i / SweetGift.N - GRID_CENTER) * PITCH * scale
    fun candyX(c: Int) = cx + (c - GRID_CENTER) * PITCH * scale
    val candyY get() = cy - AXIS_OFFSET * PITCH * scale
    val cookieX get() = cx - AXIS_OFFSET * PITCH * scale
    fun cookieY(r: Int) = cy + (r - GRID_CENTER) * PITCH * scale
    val pitch get() = PITCH * scale
    val half get() = HALF * scale

    companion object {
        const val PITCH = 62.5f
        const val HALF = 28f
        const val AXIS_OFFSET = 3.55f
        internal const val GRID_CENTER = 2.5f
    }
}

/**
 * Finder og aflæser Sweet Gift Event (både normalt bræt og Golden Board). Ren Kotlin uden Android.
 *
 * Designprincipper:
 * - Gitteret findes via de 5 indre vandrette + 5 indre lodrette mørkebrune gitterlinjer (uafhængigt af
 *   om brætrammefarven er varm creme eller lysende Golden Board-guld).
 * - Akse-ikonerne (6 bolsjer i toppen, 6 kager til venstre) grupperes med 6×6 RGB-fingeraftryk uden
 *   hardcodet farvetabel, så fremtidige sæson-temaer virker automatisk.
 * - Golden Gates kendes på den varme trædør (> 62 % varme træ-pixels i feltets midte); top-præmier på
 *   den skarpe guldkant langs alle 4 indre sider.
 * - Dæmpede skærme (popups, valgte felter under redigering, træk-animation, gaveæske/bolsje hen over
 *   brættet) afvises sikkert som null.
 */
object SweetGiftScanner {
    class Found(val grid: SweetGiftGrid, val fit: Float)

    fun find(px: Pixels): Pair<Found, SweetGift.Board>? {
        val s = px.small(WIDTH)
        val (g, f) = SweetGiftLocator.locate(s)
        if (f < MIN_FIT) return null
        val full = up(g, s.factor)
        return SweetGiftReader.readBoard(px, s, g, full)?.let { board -> Found(full, f) to board }
    }

    /** Aflæser et bræt på en allerede fundet plads, eller null når brættet ikke ses klart dér. */
    fun read(px: Pixels, at: Found): SweetGift.Board? {
        val s = px.small(WIDTH)
        val g = down(at.grid, s.factor)
        val (f, clear) = SweetGiftMeasure.fitAndClear(s, g)
        if (f < MIN_FIT || clear < MIN_CLEAR_SEGS) return null
        return SweetGiftReader.readBoard(px, s, g, at.grid, alreadyCheckedClear = true)
    }

    /** Er redigeringsfeltet åbent? Ses også, mens valgte felter dæmper brættet, så [read] giver null. */
    fun editing(px: Pixels, at: Found): Boolean {
        val s = px.small(WIDTH)
        return SweetGiftMeasure.readBar(s, down(at.grid, s.factor)) == SweetGift.BarState.EDITING
    }

    /** De fire guldpræmier på et aflæst Golden Board: udklip til kortet og et groft aftryk til at følge dem med. */
    fun heroes(px: Pixels, at: SweetGiftGrid, board: SweetGift.Board, prior: SweetHeroes? = null): SweetHeroes {
        val s = px.small(WIDTH)
        val g = down(at, s.factor)
        val cells = (0 until SweetGift.CELLS).filter { board.golds and SweetGift.bit(it) != 0L }
        val size = (2f * PIC_HALF * at.scale).toInt().coerceIn(1, minOf(px.width, px.height))
        val step = 2f * PRINT_HALF * g.scale / PRINT_GRID
        val prints = cells.map { i ->
            val l = g.x(i) - PRINT_HALF * g.scale; val t = g.y(i) - PRINT_HALF * g.scale
            IntArray(PRINT_GRID * PRINT_GRID * CHANNELS) {
                val x = l + it / CHANNELS % PRINT_GRID * step
                val y = t + it / CHANNELS / PRINT_GRID * step
                s.mean(it % CHANNELS, x, y, x + step, y + step)
            }
        }
        val pics = prior?.matchingPictures(size, prints, cells) ?: cells.map { i ->
            val x0 = (at.x(i) - size / 2f).toInt().coerceIn(0, px.width - size)
            val y0 = (at.y(i) - size / 2f).toInt().coerceIn(0, px.height - size)
            IntArray(size * size) { px[x0 + it % size, y0 + it / size] or ALPHA_MASK }
        }
        return SweetHeroes(size, pics, prints, cells)
    }

    /** Til tests. */
    fun bestFit(px: Pixels): Float = SweetGiftLocator.locate(px.small(WIDTH)).second

    /** Bjælkens egen lysstyrke, målt i venstre halvdel, hvor skæret fra et tryk på tallet ikke når hen. */
    internal fun barLum(px: Pixels, g: SweetGiftGrid): Int = SweetGiftMeasure.barLum(px, g)

    /** Hvor ens tæller og nævner er (-1..1). */
    internal fun swapLikeness(px: Pixels, g: SweetGiftGrid): Float? = SweetGiftMeasure.swapLikeness(px, g)

    private fun up(g: SweetGiftGrid, f: Int) = SweetGiftGrid(g.cx * f, g.cy * f, g.scale * f)
    private fun down(g: SweetGiftGrid, f: Int) = SweetGiftGrid(g.cx / f, g.cy / f, g.scale / f)

    internal const val WIDTH = 540f
    internal const val MIN_CLEAR_SEGS = 48
    private const val MIN_FIT = 18f

    private const val PIC_HALF = 27f       // med guldkanten
    private const val PRINT_HALF = 20f     // kun billedet inden for kanten
    private const val PRINT_GRID = 8

    private const val ALPHA_MASK = 0xff shl 24
    internal const val CHANNELS = 3
    internal const val RED_SHIFT = 16
    internal const val GREEN_SHIFT = 8
    internal const val BYTE_MASK = 0xff
}
