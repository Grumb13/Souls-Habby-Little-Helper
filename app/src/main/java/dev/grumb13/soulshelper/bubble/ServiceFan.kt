package dev.grumb13.soulshelper.bubble

import android.content.Intent
import android.util.Log
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.MainActivity

// Viften med events, og genvejen til appen.

/**
 * Åbner Floating Air Arc (1C): roterende bue til 1–20+ events med svævende fokus-kapsel og
 * App/Settings-satellitter ved navet. Husker sidst valgte event, så det er 1 tryk væk.
 */
internal fun HelperService.openFan() {
    val bv = bubble ?: return
    val evs = Content.wheel.filter { prefs.inBubble(it.id) }
    val initIdx = prefs.lastWheelEvent?.let { id -> evs.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: 0
    var wheel: OrbitWheelView? = null
    wheel = OrbitWheelView(
        ctx = this,
        events = evs,
        initialIndex = initIdx,
        onRight = onRight,
        bubbleCx = bubbleCx,
        bubbleCy = bubbleCy,
        bubbleDiscPx = bv.discPx,
        insetTop = insets.top,
        insetBottom = insets.bottom,
        insetSide = if (onRight) insets.right else insets.left,
        onLaunch = { ev ->
            prefs.lastWheelEvent = ev.id
            if (stoppedByHand) kept = null
            if (ev.tool != null) startTool(ev.tool) else openGuide(ev)
        },
        onHome = { openApp(null) },
        onSettings = { openSheet(false) },
        onDismiss = { if (layer?.content === wheel) closeLayer() },
    )
    showLayer(wheel)
    setMode(BubbleView.Mode.OPEN)
}

internal fun HelperService.openApp(eventId: String?) {
    stopTool()
    val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
        eventId?.let { putExtra(MainActivity.EXTRA_EVENT, it) }
    }
    runCatching { startActivity(i) }.onFailure { Log.w(HelperService.TAG, "open app", it) }
}
