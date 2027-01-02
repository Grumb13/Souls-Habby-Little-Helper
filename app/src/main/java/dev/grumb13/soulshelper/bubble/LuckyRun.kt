package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Detector
import dev.grumb13.soulshelper.game.LuckyTable
import dev.grumb13.soulshelper.game.SavedGrid
import dev.grumb13.soulshelper.game.ScanDecider
import dev.grumb13.soulshelper.game.Suggestion

// Lucky Puzzle: scanningsløkken.

/** Trykker spilleren hele tiden, bruges en aflæsning alligevel så længe efter det første. */
private const val STARVED_MS = 1200L
/** Efter så mange "dækket"-aflæsninger i træk prøver vi at finde brættet igen. */
private const val RECAL_AFTER = 3

internal fun HelperService.resetScanState() {
    decider = ScanDecider(luckyGoal(), SHOT_GAP_MS)
    touchAt = 0L
    waitFrom = 0L
}

internal fun HelperService.scheduleScan(delay: Long, reset: Boolean) {
    if (reset) resetScanState()
    main.removeCallbacksAndMessages(SCAN)
    main.postAtTime({ scan() }, SCAN, SystemClock.uptimeMillis() + delay)
}

/**
 * Spilleren rørte skærmen. Forslaget bliver stående: mange tryk ændrer intet på brættet (vælge
 * et felt, Confirm før blokken lander, reward-vinduet). Aflæs hurtigt og hold øje med, hvad der
 * faktisk ændrede sig ([onReading]).
 */
internal fun HelperService.onGameTouch() {
    touchEpoch++                      // et skærmbillede taget før trykket er forældet
    touchAt = SystemClock.uptimeMillis()
    if (waitFrom == 0L) waitFrom = touchAt
    decider?.onTouch(touchAt)
    scheduleScan(if (starved()) 0 else ScanDecider.AFTER_TOUCH_MS, reset = false)
}

internal fun HelperService.starved() = waitFrom != 0L && SystemClock.uptimeMillis() - waitFrom > STARVED_MS

/** Det, der gjaldt, da billedet blev bestilt. */
private class LuckyLook(
    val s: Int,
    val grid: BoardGrid,
    val target: Int,          // samme mål til løsning, nøgle og tekst
    val decider: ScanDecider?,
    val epoch: Int,
    val slot: LuckyCache.Slot<LuckyTable>
)

internal fun HelperService.scan() {
    val g = grid ?: return
    if (busy) scheduleScan(RETRY_MS, reset = false)
    else scanBoard(LuckyLook(session, g, luckyGoal(), decider, touchEpoch, lucky.slot))
}

private fun HelperService.scanBoard(look: LuckyLook) {
    // Hver RECAL_AFTER. "dækket"-aflæsning i træk (ikke hver gang: find() er dyr).
    val dec = look.decider
    val recalibrate = dec != null && dec.coveredRuns > 0 && dec.coveredRuns % RECAL_AFTER == 0
    // Slås til med: adb shell setprop log.tag.SoulsHelper DEBUG
    if (Log.isLoggable(HelperService.TAG, Log.DEBUG))
        Log.d(HelperService.TAG, "scan tick (covered=${dec?.coveredRuns} changes=${dec?.changes})")
    capture(look.s, onFail = { scanFailed(look.s, it) }) { run, px, ox, oy ->
        val place = ShotPlace(px.width, px.height, ox, oy)
        val frame = luckyFrame(px, look.grid, recalibrate)
        val sug = luckySuggestion(frame.res, look.target, look.slot)
        run.postCurrent { if (stillWanted(look)) luckySeen(look, frame, sug, place) }
        // Debug-billedet (langsomt: PNG) gemmes kun i en debug-build med DEBUG-log slået til, og først efter svaret
        // er sendt.
        val key = frame.res?.key
        if (key != null && key != savedKey && debugImagesOn()) {
            savedKey = key
            saveDebug(px, key + "\nsuggestion=$sug")
        }
    }
}

/**
 * Et billede taget, før spilleren rørte skærmen, er forældet: onGameTouch har allerede bestilt et nyt. Ved hurtige
 * tryk ville ingen aflæsning nogensinde nå frem, så en gang imellem bruges den alligevel. Er målet skiftet imens,
 * gælder svaret det gamle mål, og en ny scanning er bestilt.
 */
private fun HelperService.stillWanted(look: LuckyLook): Boolean {
    val running = look.s == session && grid != null
    return running && (look.epoch == touchEpoch || starved()) && decider === look.decider
}

private fun HelperService.luckySeen(look: LuckyLook, frame: LuckyFrame, sug: Suggestion?, place: ShotPlace) {
    failures = 0; waitFrom = 0L
    val g = frame.grid
    if (g !== look.grid) {
        grid = g
        if (frame.keep) save(ToolId.LUCKY, SavedGrid(place.width, place.height, g.x0, g.y0, g.pitch))
        Log.i(HelperService.TAG, "recalibrated: x0=${g.x0} y0=${g.y0} pitch=${g.pitch}")
    }
    onReading(LuckyPlace(g, place.x, place.y, look.target), frame.res, sug)
}

/**
 * En ny aflæsning vises først, når den er set to gange i træk. Så vises der ikke et halvt
 * færdigt billede midt i en flip-animation eller mellem to blokke. Ændrer aflæsningen sig
 * hele tiden ([MAX_RUNS] gange i træk), venter vi i stedet for at blinke.
 * Når forslaget står stille: langsom scanning som sikkerhedsnet (et tryk, Android ikke meldte).
 * Ved målet endnu langsommere ([DONE_MS]), men aldrig helt stop: spillet kan selv gå videre til
 * næste runde, og et tryk på vores kort eller boble melder ikke ACTION_OUTSIDE.
 */
private fun HelperService.onReading(at: LuckyPlace, res: Detector.Result?, sug: Suggestion?) {
    val d = decider ?: return
    val step = d.onReading(res, sug, SystemClock.uptimeMillis())
    when (step) {
        is ScanDecider.Step.Show -> showReading(at, step.res, step.sug)
        is ScanDecider.Step.Hide -> {
            val covered = step.reason == ScanDecider.Reason.COVERED
            val why = if (covered) "board not visible, hint" else "board changed, old hint"
            Log.i(HelperService.TAG, "scan: $why hidden")
            marks?.clear(); hideHint()
        }
        is ScanDecider.Step.Settle -> {
            Log.i(HelperService.TAG, "scan: reading keeps changing, waiting")
            marks?.clear()
            showHint("spin", "Lucky Puzzle", "Waiting for the board to settle", null)
        }
        is ScanDecider.Step.Preview -> {
            step.again?.let { marks?.showSuggestion(at.grid, at.x.toFloat(), at.y.toFloat(), it) }
            showPreviewHint(step.sug)
        }
        is ScanDecider.Step.Keep -> Unit
    }
    scheduleScan(step.delayMs, reset = false)
}

/** Skærmbillede mislykkedes under kørsel: prøv igen lidt senere, eller stop ([shotFailed]). */
private fun HelperService.scanFailed(s: Int, code: Int) {
    if (s != session || grid == null || shotFailed(ToolId.LUCKY, code) == null) return
    if (failures >= CapturePolicy.TELL_AFTER) resetScanState()
    scheduleScan(ScanDecider.IDLE_MS, reset = false)
}
