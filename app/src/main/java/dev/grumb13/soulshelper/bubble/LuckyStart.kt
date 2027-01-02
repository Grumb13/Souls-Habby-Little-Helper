package dev.grumb13.soulshelper.bubble

import android.util.Log
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.TestBenchActivity
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Calibrator
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.SavedGrid

// Lucky Puzzle: find brættet, og begynd at læse det.

/** Så mange skærmbilleder (med [START_RETRY_MS] imellem) prøves, før start giver op. */
private const val START_TRIES = 6
private const val START_RETRY_MS = 350L   // over Androids grænse (ca. 3 billeder/s)
/** Efter en pause ventes der på, at brættet er fremme igen. */
private const val RESUME_TRIES = 40
private const val BOARD_FOUND_SCAN_MS = 1100L

private class BoardSeen(val grid: BoardGrid, val saved: Boolean, val keep: Boolean)

internal fun HelperService.startLucky(mem: Any?) {
    resetScanState()
    showHint("spin", "Lucky Puzzle · 1/3", "Checking the screen", "Looking for the 5×5 board")
    findBoard(ToolId.LUCKY, session, 1, if (mem == ToolId.LUCKY) RESUME_TRIES else START_TRIES)
}

/**
 * Søger brættet fra bunden. Det mislykkes tit på et enkelt billede (glimmer, animation, blinkende
 * forhåndsvisning; set i en rigtig optagelse), så vi prøver nogle billeder, før vi giver op.
 */
private fun HelperService.findBoard(t: ToolId, s: Int, attempt: Int, tries: Int) {
    val known = saved
    val again = {
        main.postDelayed({ if (s == session) findBoard(t, s, attempt + 1, tries) }, START_RETRY_MS)
    }
    capture(s, onFail = { code ->
        if (s == session) {
            // Vinduet skiftede lige nu. Er spillet forladt, når [refreshFrontState] at holde pause (ny session) før
            // næste forsøg.
            if (code == ERROR_WINDOW_CHANGED && attempt < tries) again() else failStart(t, code)
        }
    }) { run, px, ox, oy ->
        val place = ShotPlace(px.width, px.height, ox, oy)
        val seen = boardIn(px, known)
        run.postCurrent {
            when {
                s != session -> Unit
                seen != null -> {
                    if (attempt > 1) Log.i(HelperService.TAG, "board found on attempt $attempt")
                    boardFound(t, seen, place)
                }
                attempt < tries -> again()
                else -> refuse(t)
            }
        }
    }
}

/** Den gemte kalibrering bruges kun, når brættet faktisk ses dér. Ellers måles der forfra. */
private fun boardIn(px: Pixels, known: SavedGrid?): BoardSeen? {
    val old = known?.takeIf { it.fits(px) }?.let { BoardGrid(it.a, it.b, it.c) }?.takeIf { Calibrator.sits(px, it) }
    val g = old ?: Speed.time(ToolId.LUCKY, Speed.Part.FIND) { Calibrator.find(px) }
    return g?.let { BoardSeen(it, saved = old != null, keep = old == null && Calibrator.sits(px, it)) }
}

private fun HelperService.boardFound(t: ToolId, seen: BoardSeen, place: ShotPlace) {
    val g = seen.grid
    grid = g
    Log.i(
        HelperService.TAG,
        "${if (seen.saved) "saved calibration" else "calibrated"} ${place.width}x${place.height}: " +
            "x0=${g.x0} y0=${g.y0} pitch=${g.pitch}"
    )
    if (seen.keep) save(t, SavedGrid(place.width, place.height, g.x0, g.y0, g.pitch))
    setMode(BubbleView.Mode.ACTIVE)
    val target = luckyGoal(); val slot = lucky.slot
    if (seen.saved) {
        showHint("spin", "Lucky Puzzle", "Reading the board", null)
        runOnWorker { table(slot, target) }
        scheduleScan(0, reset = true)
    } else {
        marks?.showCalibration(g, place.x.toFloat(), place.y.toFloat())
        showHint("ok", "Lucky Puzzle · 2/3", "Board found", "25 tiles · ${"%.1f".format(g.pitch)} px apart")
        runOnWorker { table(slot, target) }  // forudindlæs, mens kalibreringen vises
        scheduleScan(BOARD_FOUND_SCAN_MS, reset = true)
    }
}

private fun HelperService.refuse(t: ToolId) {
    tool = null; grid = null
    letSleep()
    setMode(BubbleView.Mode.IDLE)
    marks?.clear()
    showHint("err", "Can't start", "This isn't the Lucky Puzzle " +
        "board", "Close any popup and open the board, then try again",
        action = "Try again") { startTool(t) }
}

/** Første skærmbillede mislykkedes (ikke bare "for hurtigt"): stop pænt med en Prøv igen-knap. */
private fun HelperService.failStart(t: ToolId, code: Int) {
    session++                         // et svar, der lander for sent, må ikke starte værktøjet
    tool = null; grid = null
    letSleep()
    setMode(BubbleView.Mode.IDLE)
    marks?.clear()
    showHint("err", "Can't start", "Screenshot failed", "Android refused the picture", action = "Try again") {
        startTool(t)
    }
    Log.w(HelperService.TAG, "start failed: $code")
}

internal fun HelperService.luckyGoal() =
    if (practice) TestBenchActivity.luckyGoal ?: prefs.luckyTarget else prefs.luckyTarget
