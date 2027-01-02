package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.BingoTracker
import dev.grumb13.soulshelper.game.SavedGrid

// Magic Bingo: scanningsløkken.

internal fun HelperService.startBingo() {
    bingo = BingoTracker()
    bingoAt = null
    calibration.miss()
    bingoCovered = 0
    bingoShown = null
    bingoTouchAt = 0L
    bingoAsked = -1; bingoAdvice = null
    bingoGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
    stillLooking("Magic Bingo", "Open the bingo board, and close any popup") { bingoAt == null }
    showHint(
        "spin",
        "Magic Bingo",
        if (saved == null) "Calibrating · looking for the board" else "Looking for the board",
        "Open the bingo board, and close any popup"
    )
    bingoScan(session)
}

internal fun HelperService.bingoNext(s: Int, every: Long) {
    main.removeCallbacksAndMessages(SCAN)
    main.postAtTime({ bingoScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + NEXT_SHOT_MIN_DELAY_MS, shotAt + every))
}

internal fun HelperService.onBingoTouch() {
    bingoTouchAt = SystemClock.uptimeMillis()
    if (bingoAt != null && !busy) bingoNext(session, PET_MS)
}

/** Pladen ændrer sig kun, når spilleren trykker: hurtigt lige efter et tryk, ellers roligt. */
internal fun HelperService.bingoEvery(t: BingoTracker): Long = when {
    t.settling ||
        t.state.phase == BingoTracker.Phase.TURNING ||
        SystemClock.uptimeMillis() - bingoTouchAt < PET_AWAKE_MS -> PET_MS
    t.state.phase == BingoTracker.Phase.COVERED -> coveredEvery(bingoCovered)
    else -> if (ownWindowShots) PET_SLOW_MS else PET_QUIET_MS
}

internal fun HelperService.bingoScan(s: Int) {
    val tr = bingo ?: return
    if (s != session) return
    if (busy) bingoNext(s, PET_MS) else bingoShoot(s, tr)
}

private fun HelperService.bingoShoot(s: Int, tr: BingoTracker) {
    val at = bingoAt
    // pladen kan være flyttet; find() er dyr
    val search = at == null || calibration.pending || bingoCovered % SEARCH_EVERY_COVERED == 2
    val look = BingoLook(s, tr, at, search)
    val known = if (at == null) saved else null
    capture(s, over = bingoArea(if (search) null else at), onFail = { code ->
        if (s == session && bingo === tr) bingoShotFailed(s, at == null, code)
    }) { run, px, ox, oy ->
        val place = ShotPlace(px.width, px.height, ox, oy)
        val frame = bingoFrame(px, look, known)
        run.postCurrent { if (s == session && bingo === tr) bingoSeen(look, frame, place) }
    }
}

private fun HelperService.bingoShotFailed(s: Int, searching: Boolean, code: Int) {
    val wait = shotFailed(ToolId.BINGO, code) ?: return
    if (searching && SystemClock.uptimeMillis() >= bingoGiveUpAt) bingoGiveUp() else bingoNext(s, wait)
}

private fun HelperService.bingoSeen(look: BingoLook, frame: BingoFrame, place: ShotPlace) {
    failures = 0
    val sure = bingoAgreed(look, frame)
    val f = if (sure) frame.found else look.at
    if (f == null) {
        if (SystemClock.uptimeMillis() < bingoGiveUpAt) bingoNext(look.s, PET_MS) else bingoGiveUp()
        return
    }
    val g = f.grid
    bingoAt = f
    if (frame.fresh && sure) save(ToolId.BINGO, SavedGrid(place.width, place.height, g.cx, g.cy, g.scale))
    if (frame.cached) {
        Log.i(HelperService.TAG, "bingo: saved calibration ${place.width}x${place.height} $g")
        setMode(BubbleView.Mode.ACTIVE)
    }
    if (look.at == null && !frame.cached) bingoCalibrated(look.s, f, place)
    else bingoRead(look, frame.open.takeIf { sure }, g, place)
}

private fun HelperService.bingoRead(look: BingoLook, open: Int?, g: BingoGrid, place: ShotPlace) {
    val tr = look.tr
    val st = tr.onReading(open)
    bingoCovered = if (st.phase == BingoTracker.Phase.COVERED) bingoCovered + 1 else 0
    // En popup skjuler kun stillingen. Ved bevægelse eller rundeskift er rådet forældet.
    if (st.phase != BingoTracker.Phase.PLAY && st.phase != BingoTracker.Phase.COVERED && bingoAsked != -1) {
        bingoRuns.cancel()
        bingoAsked = -1; bingoAdvice = null; bingoFailed = false
    }
    if (st.phase == BingoTracker.Phase.PLAY && st.open != bingoAsked) {
        bingoAdvise(look.s, tr, st.open, place)
    }
    showBingo(st, g, place.x, place.y)
    bingoNext(look.s, bingoEvery(tr))
}

internal fun HelperService.bingoGiveUp() {
    stopTool()
    showHint(
        "err",
        "Can't start",
        "No bingo board found",
        "Open Magic Bingo, then try again",
        action = "Try again"
    ) {
        startTool(ToolId.BINGO)
    }
}
