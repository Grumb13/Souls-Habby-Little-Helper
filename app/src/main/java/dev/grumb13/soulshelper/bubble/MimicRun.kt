package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.MimicScanner
import dev.grumb13.soulshelper.game.MimicTracker
import dev.grumb13.soulshelper.game.SavedGrid

// Mimic Capture: scanningsløkken.

internal fun HelperService.startMimic(mem: Any?) {
    mimic = mem as? MimicTracker ?: MimicTracker()
    mimicAt = null
    calibration.miss()
    mimicCovered = 0
    mimicShown = null
    mimicTouchAt = 0L
    mimicAsked = null; mimicAdvice = null
    mimicGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
    stillLooking("Mimic Capture", "Press Capture Start, and close any popup") { mimicAt == null }
    showHint(
        "spin",
        "Mimic Capture",
        if (saved == null) "Calibrating · looking for the board" else "Looking for the board",
        "Press Capture Start, and close any popup"
    )
    mimicScan(session)
}

internal fun HelperService.mimicNext(s: Int, every: Long) {
    main.removeCallbacksAndMessages(SCAN)
    main.postAtTime({ mimicScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + NEXT_SHOT_MIN_DELAY_MS, shotAt + every))
}

internal fun HelperService.onMimicTouch() {
    mimicTouchAt = SystemClock.uptimeMillis()
    if (mimicAt != null && !busy) mimicNext(session, PET_MS)
}

internal fun HelperService.mimicEvery(t: MimicTracker): Long = when {
    t.settling ||
        t.state.phase == MimicTracker.Phase.MOVING ||
        SystemClock.uptimeMillis() - mimicTouchAt < PET_AWAKE_MS -> PET_MS
    t.state.phase == MimicTracker.Phase.COVERED -> coveredEvery(mimicCovered)
    else -> if (ownWindowShots) PET_SLOW_MS else PET_QUIET_MS
}

internal fun HelperService.mimicScan(s: Int) {
    val tr = mimic ?: return
    if (s != session) return
    if (busy) mimicNext(s, PET_MS) else mimicShoot(s, tr)
}

private fun HelperService.mimicShoot(s: Int, tr: MimicTracker) {
    val at = mimicAt
    // pladen kan være flyttet; find() er dyr
    val search = at == null || calibration.pending || mimicCovered % SEARCH_EVERY_COVERED == 2
    val look = MimicLook(s, tr, at, search)
    val known = if (at == null) saved else null
    capture(s, over = mimicArea(if (search) null else at), onFail = { code ->
        if (s == session && mimic === tr) mimicShotFailed(s, at == null, code)
    }) { run, px, ox, oy ->
        val place = ShotPlace(px.width, px.height, ox, oy)
        val frame = mimicFrame(px, look, known)
        run.postCurrent { if (s == session && mimic === tr) mimicSeen(look, frame, place) }
    }
}

private fun HelperService.mimicShotFailed(s: Int, searching: Boolean, code: Int) {
    val wait = shotFailed(ToolId.MIMIC, code) ?: return
    if (searching && SystemClock.uptimeMillis() >= mimicGiveUpAt) mimicGiveUp() else mimicNext(s, wait)
}

private fun HelperService.mimicSeen(look: MimicLook, frame: MimicFrame, place: ShotPlace) {
    failures = 0
    val sure = mimicAgreed(look, frame)
    val f = if (sure) frame.found else look.at
    if (f == null) {
        if (SystemClock.uptimeMillis() < mimicGiveUpAt) mimicNext(look.s, PET_MS) else mimicGiveUp()
        return
    }
    val g = f.grid
    mimicAt = f
    if (frame.fresh && sure) save(ToolId.MIMIC, SavedGrid(place.width, place.height, g.cx, g.cy, g.scale))
    if (frame.cached) {
        Log.i(HelperService.TAG, "mimic: saved calibration ${place.width}x${place.height} $g")
        setMode(BubbleView.Mode.ACTIVE)
    }
    if (look.at == null && !frame.cached) mimicCalibrated(look.s, f, place)
    else mimicRead(look, frame.seen.takeIf { sure }, g, place)
}

private fun HelperService.mimicRead(look: MimicLook, seen: MimicScanner.Reading?, g: MimicGrid, place: ShotPlace) {
    val tr = look.tr
    val st = tr.onReading(seen)
    mimicCovered = if (st.phase == MimicTracker.Phase.COVERED) mimicCovered + 1 else 0
    // En popup skjuler kun stillingen. Ved bevægelse eller rundeskift er rådet forældet.
    if (st.phase != MimicTracker.Phase.PLAY && st.phase != MimicTracker.Phase.COVERED && mimicAsked != null) {
        mimicRuns.cancel()
        mimicAsked = null; mimicAdvice = null; mimicFailed = false
    }
    if (st.phase == MimicTracker.Phase.PLAY && st != mimicAsked) {
        mimicAdvise(look.s, tr, st, place)
    }
    showMimic(st, g, place.x, place.y)
    mimicNext(look.s, mimicEvery(tr))
}

internal fun HelperService.mimicGiveUp() {
    stopKeeping()
    showHint(
        "err",
        "Can't start",
        "No Mimic board found",
        "Press Capture Start in the game, then try again",
        action = "Try again"
    ) {
        startTool(ToolId.MIMIC)
    }
}
