package dev.grumb13.soulshelper.bubble

import android.graphics.Rect
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.SavedGrid
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import dev.grumb13.soulshelper.game.SweetGiftScanner
import dev.grumb13.soulshelper.game.SweetGiftTracker
import dev.grumb13.soulshelper.game.SweetHeroes

// Sweet Gift: fra skærmbillede til godkendt bræt.

/** Så mange felter under brættets midte slutter bjælken. */
private const val SWEET_BAR_BOTTOM_PITCH = 4.7f

/** Brættet med bolsjer og kager samt bjælken under det. */
internal fun HelperService.sweetArea(at: SweetGiftScanner.Found?): Rect {
    if (at == null) return searchArea()
    val g = at.grid; val e = g.half * AREA_PADDING_SCALE
    return Rect(
        (g.cookieX - e).toInt(),
        (g.candyY - e).toInt(),
        (g.x(SweetGift.CELLS - 1) + e).toInt(),
        (g.cy + SWEET_BAR_BOTTOM_PITCH * g.pitch).toInt()
    )
}

/** Kun resultatet må krydse over til hovedtråden, aldrig skærmbilledets pixelbuffer. */
internal class SweetFrame(
    val found: SweetGiftScanner.Found?, val board: SweetGift.Board?, val heroes: SweetHeroes?,
    val fresh: Boolean = false, val cached: Boolean = false, val editing: Boolean = false,
)

/** Læser brættet dér, hvor det lå eller er gemt, og leder ellers efter det (worker-tråden). */
internal fun readSweetFrame(
    px: Pixels,
    at: SweetGiftScanner.Found?,
    known: SavedGrid?,
    search: Boolean
): SweetFrame {
    val here = if (at != null) readSweetAt(px, at)
        // Valgte felter kan mørklægge brættet, selv om redigeringen stadig er åben.
        ?: if (SweetGiftScanner.editing(px, at)) SweetFrame(at, null, null, editing = true) else null
        else known?.takeIf { it.fits(px) }?.let {
            readSweetAt(px, SweetGiftScanner.Found(SweetGiftGrid(it.a, it.b, it.c), 0f), cached = true)
        }
    val seen = here ?: if (search) findSweet(px) else null
    return seen ?: SweetFrame(at, null, null)
}

private fun readSweetAt(px: Pixels, at: SweetGiftScanner.Found, cached: Boolean = false): SweetFrame? =
    Speed.time(ToolId.SWEET, Speed.Part.READ) { SweetGiftScanner.read(px, at) }
        ?.let { SweetFrame(at, it, goldenHeroes(px, at, it), cached = cached) }

private fun findSweet(px: Pixels): SweetFrame? =
    Speed.time(ToolId.SWEET, Speed.Part.FIND) { SweetGiftScanner.find(px) }
        ?.let { (at, board) -> SweetFrame(at, board, goldenHeroes(px, at, board), fresh = true) }

private fun goldenHeroes(px: Pixels, at: SweetGiftScanner.Found, board: SweetGift.Board) =
    if (board.isGolden) SweetGiftScanner.heroes(px, at.grid, board) else null

/** Genbrug en kendt placering direkte. Gem kun et nyt gitter efter to ens målinger. */
internal fun HelperService.confirmSweetGrid(frame: SweetFrame, search: Boolean, place: ShotPlace): Boolean {
    val g = frame.found?.grid
    val sure = !frame.fresh || (g != null && calibration.confirm(g.cx, g.cy, g.scale))
    if (search && !frame.fresh) calibration.miss()
    if (frame.fresh && sure && g != null)
        save(ToolId.SWEET, SavedGrid(place.width, place.height, g.cx, g.cy, g.scale))
    return sure
}

internal fun HelperService.sweetRead(
    tr: SweetGiftTracker,
    frame: SweetFrame,
    sure: Boolean,
    g: SweetGiftGrid,
    place: ShotPlace
) {
    val seen = frame.board.takeIf { sure }
    val heroes = frame.heroes
    val base = sweetBase
    if (seen == null) {
        sweetLast = null; sweetSettling = false
        if (frame.editing && base != null) { sweetMissed = 0; showSweet(base, tr.heroes?.cells, true, g, place) }
        // popup, trækning eller andet foran
        else if (++sweetMissed >= 2) { sweetShown = null; marks?.clear(); hideHint() }
        return
    }
    sweetMissed = 0
    val board = seen.copy(swapsLeft = null)   // tallet kan være ulæseligt i et enkelt billede; brættet er det samme
    // To guldpræmier kan bytte plads, uden at brættet ser anderledes ud. Derfor følges billederne også.
    val known = tr.heroes?.takeIf { heroes != null && base != null && seen.sameAxes(base) }
    val at = heroes?.let { known?.locate(it) }
    if (!stableSweetBoard(board, at, tr.need(board))) return
    // Under redigering er et bytte først brugt efter Complete.
    val editingBoard = seen.bar == SweetGift.BarState.EDITING
    if (!editingBoard || base == null || !seen.sameAxes(base)) {
        commitSweetBoard(tr, seen, board, heroes, at)
    }
    showSweet(board, at, editingBoard, g, place)
}

internal fun HelperService.stableSweetBoard(board: SweetGift.Board, at: List<Int>?, required: Int): Boolean {
    if (board == sweetLast && at == sweetLastAt) sweetRuns++ else {
        sweetLast = board
        sweetLastAt = at
        sweetRuns = 1
    }
    sweetSettling = sweetRuns < required
    return !sweetSettling
}

internal fun HelperService.commitSweetBoard(
    tr: SweetGiftTracker, seen: SweetGift.Board, board: SweetGift.Board,
    heroes: SweetHeroes?, at: List<Int>?,
) {
    val known = tr.heroes
    val shifted = at != null && at != known?.cells
    val left = tr.update(seen, shifted = shifted)
    val changed = shifted || (heroes != null && at == null)
    if (at != null) known?.moveTo(at) else tr.heroes = heroes
    if (board == sweetBase && left == sweetLeft && !changed) return
    sweetBase = board
    sweetLeft = left
    tr.planned = board to left
    sweetSolve(board)
}
