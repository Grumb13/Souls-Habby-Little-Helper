package dev.grumb13.soulshelper.bubble

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Shape

// Forslagskortet.

private const val HINT_EDGE_GAP_DP = 20
private const val HINT_MAX_WIDTH_DP = 440
private const val HINT_BOTTOM_GAP_DP = 16
private const val HINT_TOP_GAP_DP = 10
private const val HINT_SLIDE_DP = 12f
private const val HINT_FADE_MS = 220L

internal fun HelperService.placeHint() {
    val h = hint ?: return
    // Kortet kommer med på optagelsen, og nederst ville det dække bordet i Find a Hero.
    val bottom = prefs.hintBottom && tool != ToolId.HERO
    hintLp.gravity = (if (bottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.START
    val room = screenW - insets.left - insets.right
    hintLp.width = minOf(room - dp(HINT_EDGE_GAP_DP), dp(HINT_MAX_WIDTH_DP))
    hintLp.x = insets.left + (room - hintLp.width) / 2
    hintLp.y = if (bottom) insets.bottom + dp(HINT_BOTTOM_GAP_DP) else insets.top + dp(HINT_TOP_GAP_DP)
    if (h.isAttachedToWindow) runCatching { wm.updateViewLayout(h, hintLp) }
}

/** [spoken]: rådet med stedet i ord, til skærmlæsere. Uden det er der intet råd at læse op lige nu. */
@Suppress("LongParameterList")   // kortets felter, de samme som i HintCard.show; kaldene bruger navnene
internal fun HelperService.showHint(
    kind: String,
    label: String,
    title: String,
    sub: String?,
    shape: Shape? = null,
    gain: Int? = null,
    action: String? = null,
    picture: Bitmap? = null,
    choose: HintCard.Picks? = null,
    spoken: String? = null,
    onAction: (() -> Unit)? = null
) {
    val h = hint
    if (h == null || asleep) return
    bubble?.say(spoken)
    main.removeCallbacksAndMessages(SHOT_HINT)   // et nyt kort må ikke lukkes af det gamles ur
    val buttons = action != null || choose != null
    // Ét kort i øvelsen. Knapper (fx ny tilladelse) bliver altid i den rigtige dialog.
    val practice = PracticePanel.forTool(tool)
    if (practice != null && !buttons && tool != ToolId.COLLAGE) {
        h.visibility = View.GONE
        practice.hint(title, sub)
    } else {
        h.show(kind, label, title, sub, shape, gain, action, onAction, picture, choose) { hideHint() }
        letTouchThrough(h, !buttons)
        if (h.visibility != View.VISIBLE) slideIn(h)
    }
}

/** Uden knap må kortet ikke sluge tryk: de skal gå til spillet (og melde ACTION_OUTSIDE). */
private fun HelperService.letTouchThrough(h: HintCard, through: Boolean) {
    val flags = if (through) hintLp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else hintLp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
    if (flags == hintLp.flags) return
    hintLp.flags = flags
    if (h.isAttachedToWindow) runCatching { wm.updateViewLayout(h, hintLp) }
}

private fun HelperService.slideIn(h: HintCard) {
    h.visibility = View.VISIBLE
    h.alpha = 0f; h.translationY = dp(if (prefs.hintBottom) HINT_SLIDE_DP else -HINT_SLIDE_DP)
    h.animate().alpha(1f).translationY(0f).setDuration(HINT_FADE_MS).start()
}

internal fun HelperService.hideHint() {
    hint?.visibility = View.GONE
    bubble?.say(null)
    PracticePanel.active?.reset()
}
