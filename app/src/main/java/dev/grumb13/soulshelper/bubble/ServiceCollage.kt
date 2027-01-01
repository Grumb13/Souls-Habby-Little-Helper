package dev.grumb13.soulshelper.bubble

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.ToolId

// Det, [CollageTool] og Screenshot bruger af tjenesten.

internal fun HelperService.showSheet(card: View, onBack: () -> Unit): FrameLayout =
    scrim(card, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, SHEET_WIDTH_DP).also { showLayer(it, onBack) }

internal fun HelperService.collageOpen(sheet: View?) = sheet != null && layer?.content === sheet

internal fun HelperService.collageBar() = tool == ToolId.COLLAGE && layer == null && shouldShow()

/** Opsætningen er overstået, eller et stoppet forløb fortsættes. */
internal fun HelperService.startCollage() { kept = ToolId.COLLAGE; startTool(ToolId.COLLAGE) }

/** Collagen ligger i Galleri. Spilleren kan være gået ud af spillet imens, så dens pause skal også glemmes. */
internal fun HelperService.collageSaved(from: CollageTool, inPractice: Boolean) {
    sessions.forgetPaused(ToolId.COLLAGE.name, inPractice)
    if (collage !== from) return          // spilleren er på den anden flade nu (øvelse/spil)
    // var ved at fortsætte
    if (tool == null && kept == ToolId.COLLAGE) { kept = null; main.removeCallbacksAndMessages(START) }
    if (tool == ToolId.COLLAGE) { closeLayer(); stopTool() }
    if (tool == null &&
        shouldShow()) showHint(
            "ok",
            "Team collage",
            "Saved to Gallery",
            "The single pictures are deleted again",
            action = "Make another"
        ) {
        collage.openSetup()
    }
}

/** Ét skærmbillede ligger i Galleri. Kortet går væk af sig selv, så det ikke dækker spillet. */
internal fun HelperService.screenshotSaved(
    share: () -> Unit
) = screenshotHint("ok", "Saved to Gallery", "Pictures/Souls Helper", "Share") {
    hideHint()
    share()
}

internal fun HelperService.screenshotFailed(title: String, sub: String) =
    screenshotHint("err", title, sub, "Try again") { startTool(ToolId.COLLAGE) }

private fun HelperService.screenshotHint(
    kind: String,
    title: String,
    sub: String,
    action: String,
    onAction: () -> Unit
) {
    if (tool != null || !shouldShow()) return
    showHint(kind, Content.collage.name, title, sub, action = action, onAction = onAction)
    main.removeCallbacksAndMessages(SHOT_HINT)
    main.postAtTime({ if (tool == null) hideHint() }, SHOT_HINT, SystemClock.uptimeMillis() + UNDO_MS)
}

/**
 * Ét billede af spillet. [done] kører på worker-tråden og ejer billedet; dens [Boolean] svarer på main, om
 * værktøjet stadig kører.
 */
internal fun HelperService.takePicture(onFail: () -> Unit, done: (Bitmap, () -> Boolean) -> Unit) {
    if (!shouldShow() || !sessions.beginCapture(prefs.onlySouls)) { onFail(); return }
    stayAwake(always = true)          // ét skærmbillede må ikke nå at blive afbrudt af skærmlås, selv uden værktøj
    val s = session
    val generation = sessions.generation
    picture(ShotRequest(s, {
        if (tool == null) letSleep()
        onFail()
    }) { b, _, _ ->
        main.post { if (s == session && tool == null) letSleep() }
        done(b) { s == session && generation == sessions.generation }
    })
}
