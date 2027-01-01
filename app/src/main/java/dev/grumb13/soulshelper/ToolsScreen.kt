package dev.grumb13.soulshelper

import android.view.View
import android.widget.FrameLayout
import dev.grumb13.soulshelper.Ui.dp

/** Tools-fanen: værktøjslisten og listen over events, der vises i boblen. */

internal fun MainActivity.toolsScreen() {
    h2("Tools", "Tap a tool name to practise or change its settings. Start opens Souls.")
    body.addView(Ui.caption(this, "Tools"))
    body.addView(Ui.toolList(this, prefs, inApp = true, onExpanded = {
        scroll.post { reveal(it) }
    }, onPractice = ::openTest) {
        startTool(it)
    })

    // Værktøjerne har deres egen kontakt ovenfor.
    body.addView(Ui.caption(this, "Show in the bubble"))
    val rows = Content.events.filter { it.tool == null }.map { e ->
        Ui.eventRow(this, e, "Opens a small guide card over the game", Ui.Switch(this, prefs.inBubble(e.id)) {
            prefs.setInBubble(e.id, it)
        })
    }
    body.addView(Ui.groupList(this, rows))
}

/** Rul, så hele [v] ses over den svævende navigationslinje (efter et kort er foldet ud). */
private fun MainActivity.reveal(v: View) {
    var top = 0; var p: View = v
    while (p !== body) { top += p.top; p = p.parent as? View ?: return }
    val navCover = nav.height + (nav.layoutParams as FrameLayout.LayoutParams).bottomMargin + dp(REVEAL_MARGIN_DP)
    val visibleBottom = scroll.scrollY + scroll.height - navCover
    val overflow = top + v.height - visibleBottom
    if (overflow > 0) scroll.smoothScrollTo(0, minOf(scroll.scrollY + overflow, top - dp(REVEAL_MARGIN_DP)))
}
