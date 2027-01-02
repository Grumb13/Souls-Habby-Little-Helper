package dev.grumb13.soulshelper.bubble

import android.util.Log
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.PetMemory

// Et mislykket skærmbillede, fælles for værktøjerne.

/** Ventetiden til næste forsøg, eller null når værktøjet er stoppet efter for mange fejl i træk. */
internal fun HelperService.shotFailed(t: ToolId, code: Int): Long? {
    failures = CapturePolicy.count(failures, code == ERROR_WINDOW_CHANGED)
    return when (CapturePolicy.step(failures)) {
        CapturePolicy.Step.RETRY -> PET_MS
        CapturePolicy.Step.SLOW -> {
            petShown = null; bingoShown = null; mimicShown = null; sweetShown = null
            marks?.clear()
            showHint("err", toolName(t), "Screenshot failed", "Android refused the picture. Retrying")
            PET_SLOW_MS
        }
        CapturePolicy.Step.STOP -> { stopFailing(t, code); null }
    }
}

/** Runden huskes til Try again, men brættet læses igen, og huskede kort efterprøves, før der gives råd. */
private fun HelperService.stopFailing(t: ToolId, code: Int) {
    Log.w(HelperService.TAG, "$t stopped: $failures screenshots failed, last $code")
    stopKeeping()
    (kept as? PetMemory)?.doubt()
    showHint(
        "err", toolName(t), "Stopped · screenshots keep failing", "Android refused the pictures",
        action = "Try again"
    ) { startTool(t) }
}

private fun toolName(t: ToolId) = Content.tools.first { it.tool == t }.name
