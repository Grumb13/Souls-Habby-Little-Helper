package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.SweetGiftScanner
import dev.grumb13.soulshelper.game.SweetGiftTracker

// Sweet Gift: scanningsløkken.

internal fun HelperService.startSweet(mem: Any?) {
    sweet = mem as? SweetGiftTracker ?: SweetGiftTracker()
    calibration.miss()
    sweetSettling = false
    sweetLeft = 0
    sweetMissed = 0
    sweetTouchAt = 0L
    sweetShown = null
    sweet?.planned?.let { (b, left) -> sweetBase = b; sweetLeft = left; sweetSolve(b) }
    sweetGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
    stillLooking("Sweet Gift", "Open the Sweet Gift board, and close any popup") { sweetAt == null }
    showHint(
        "spin",
        "Sweet Gift",
        if (saved == null) "Calibrating · looking for the board" else "Looking for the board",
        "Open the Sweet Gift board, and close any popup"
    )
    sweetScan(session)
}

internal fun HelperService.sweetNext(s: Int, every: Long) {
    main.removeCallbacksAndMessages(SCAN)
    main.postAtTime({ sweetScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + NEXT_SHOT_MIN_DELAY_MS, shotAt + every))
}

internal fun HelperService.onSweetTouch() {
    sweetTouchAt = SystemClock.uptimeMillis()
    if (sweetAt != null && !busy) sweetNext(session, PET_MS)
}

internal fun HelperService.sweetEvery(): Long = when {
    sweetSettling || SystemClock.uptimeMillis() - sweetTouchAt < PET_AWAKE_MS -> PET_MS
    sweetMissed > 0 -> coveredEvery(sweetMissed)
    else -> if (ownWindowShots) PET_SLOW_MS else PET_QUIET_MS
}

/** Det, der gjaldt, da billedet blev bestilt. */
private class SweetLook(val s: Int, val tr: SweetGiftTracker, val at: SweetGiftScanner.Found?, val search: Boolean)

internal fun HelperService.sweetScan(s: Int) {
    val tr = sweet ?: return
    if (s != session) return
    if (busy) sweetNext(s, PET_MS) else sweetShoot(s, tr)
}

private fun HelperService.sweetShoot(s: Int, tr: SweetGiftTracker) {
    val at = sweetAt
    // En fuld søgning er dyr. Efter kalibrering prøver vi kun igen ved hvert tredje manglende bræt.
    val search = at == null || calibration.pending || sweetMissed % SEARCH_EVERY_COVERED == 2
    val look = SweetLook(s, tr, at, search)
    val known = saved
    capture(s, over = sweetArea(if (search) null else at), onFail = {
        if (s == session && sweet === tr) sweetCaptureFailed(s, at == null)
    }) { px, ox, oy ->
        val place = ShotPlace(px.width, px.height, ox, oy)
        val frame = readSweetFrame(px, at, known, search)
        main.post { if (s == session && sweet === tr) sweetSeen(look, frame, place) }
    }
}

private fun HelperService.sweetSeen(look: SweetLook, frame: SweetFrame, place: ShotPlace) {
    failures = 0
    val sure = confirmSweetGrid(frame, look.search, place)
    val f = if (sure) frame.found else look.at
    if (f == null) { retrySweetSearch(look.s); return }
    sweetAt = f
    if (frame.cached) {
        Log.i(HelperService.TAG, "sweet: saved calibration ${place.width}x${place.height} ${f.grid}")
        setMode(BubbleView.Mode.ACTIVE)
    }
    if (look.at == null && !frame.cached) {
        // Vis kort, hvad der blev målt, så spilleren kan se, at det ligger rigtigt.
        Log.i(HelperService.TAG, "sweet: calibrated ${place.width}x${place.height} ${f.grid} fit=${f.fit}")
        setMode(BubbleView.Mode.ACTIVE)
        marks?.showCalibration(f.grid, place.x.toFloat(), place.y.toFloat())
        showHint("ok", "Sweet Gift", "Calibrated", "The outlines should match the tiles")
        sweetNext(look.s, CALIBRATION_MS)
    } else {
        sweetRead(look.tr, frame, sure, f.grid, place)
        sweetNext(look.s, sweetEvery())
    }
}

internal fun HelperService.sweetCaptureFailed(s: Int, searching: Boolean) {
    val repeated = ++failures >= MAX_CAPTURE_FAILURES
    if (repeated) {
        sweetShown = null
        marks?.clear()
        showHint("err", "Sweet Gift", "Screenshot failed", "Android refused the picture. Retrying")
    }
    val delay = if (repeated) PET_SLOW_MS else PET_MS
    if (searching) retrySweetSearch(s, delay) else sweetNext(s, delay)
}

internal fun HelperService.retrySweetSearch(s: Int, delay: Long = PET_MS) {
    if (SystemClock.uptimeMillis() >= sweetGiveUpAt) sweetGiveUp() else sweetNext(s, delay)
}

internal fun HelperService.sweetGiveUp() {
    stopKeeping()
    showHint(
        "err",
        "Can't start",
        "No Sweet Gift board found",
        "Open Sweet Gift, then try again",
        action = "Try again"
    ) {
        startTool(ToolId.SWEET)
    }
}
