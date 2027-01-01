package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.abs

// Boblen: plads, træk, snap til kanten og tryk.

private const val ALPHA_PERCENT = 100f
private const val BUBBLE_EDGE_PAD_DP = 8f
private const val BUBBLE_EDGE_MARGIN_DP = 6
private const val SNAP_DURATION_MS = 340L
private const val SNAP_OVERSHOOT = 1.2f
private const val PRESS_SCALE = 0.92f
private const val PRESS_DOWN_MS = 90L
private const val PRESS_UP_MS = 140L

internal fun HelperService.applyAlpha() {
    val b = bubble ?: return
    b.alpha = if (b.mode == BubbleView.Mode.IDLE) prefs.idleAlpha / ALPHA_PERCENT else 1f
}

internal fun HelperService.setMode(m: BubbleView.Mode) { bubble?.mode = m; applyAlpha() }

internal fun HelperService.edgeX(right: Boolean, size: Int, pad: Float = bubble?.pad ?: dp(BUBBLE_EDGE_PAD_DP)): Int {
    val margin = dp(BUBBLE_EDGE_MARGIN_DP)
    return if (right) screenW - insets.right - size + pad.toInt() - margin else insets.left - pad.toInt() + margin
}

/** Lodret plads mellem systemlinjerne; er der mindre plads end boblen fylder, ligger den øverst. */
internal fun HelperService.clampY(y: Int, size: Int) =
    y.coerceIn(insets.top, maxOf(insets.top, screenH - insets.bottom - size))

/** Ældre udgaver gemte kun x. */
internal fun HelperService.savedRight() = prefs.bubbleRight ?: (prefs.bubbleX > screenW / 2)

internal val HelperService.bubbleSize get() = bubble?.let { (it.discPx + 2 * it.pad).toInt() } ?: 0

internal val HelperService.onRight get() = bubbleLp.x + bubbleSize / 2 > screenW / 2

internal val HelperService.bubbleCx get() = bubbleLp.x + bubbleSize / 2f

internal val HelperService.bubbleCy get() = bubbleLp.y + bubbleSize / 2f

internal fun HelperService.snapToEdge(animate: Boolean) {
    val bv = bubble ?: return
    snapAnim?.cancel(); snapAnim = null
    // Uden et træk er det den gemte side, der gælder: på en foldet telefon ligger "højre" et andet sted.
    val right = if (animate) onRight else savedRight()
    val target = edgeX(right, bubbleSize)
    val ty = clampY(bubbleLp.y, bubbleSize)
    if (!animate) {
        bubbleLp.x = target
        bubbleLp.y = ty
        runCatching { wm.updateViewLayout(bv, bubbleLp) }
        savePos(right, ty)
        return
    }
    savePos(right, ty)
    val sx = bubbleLp.x; val sy = bubbleLp.y
    snapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = SNAP_DURATION_MS; interpolator = OvershootInterpolator(SNAP_OVERSHOOT)
        addUpdateListener {
            val f = it.animatedValue as Float
            bubbleLp.x = (sx + (target - sx) * f).toInt(); bubbleLp.y = (sy + (ty - sy) * f).toInt()
            runCatching { wm.updateViewLayout(bv, bubbleLp) }
        }
        start()
    }
}

internal fun HelperService.savePos(right: Boolean, y: Int) {
    heroBubbleY = -1
    prefs.bubbleRight = right
    prefs.bubbleY = y
}

/** Tryk = vifte (eller stop værktøjet), træk = flyt, tryk et andet sted = ny scanning. */
internal class BubbleTouch(private val svc: HelperService) : View.OnTouchListener {
    private var sx = 0f; private var sy = 0f; private var ox = 0; private var oy = 0; private var moved = false
    private val slop = ViewConfiguration.get(svc).scaledTouchSlop

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> { svc.stayAwake(); svc.onTouchOutside() }
            MotionEvent.ACTION_DOWN -> down(v, e)
            MotionEvent.ACTION_MOVE -> move(v, e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> up(v, e)
        }
        return true
    }

    private fun down(v: View, e: MotionEvent) {
        svc.snapAnim?.cancel()
        sx = e.rawX
        sy = e.rawY
        ox = svc.bubbleLp.x
        oy = svc.bubbleLp.y
        moved = false
        v.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE).setDuration(PRESS_DOWN_MS).start()
    }

    private fun move(v: View, e: MotionEvent) {
        if (abs(e.rawX - sx) + abs(e.rawY - sy) > slop) moved = true
        if (moved) {
            svc.bubbleLp.x = ox + (e.rawX - sx).toInt()
            svc.bubbleLp.y = oy + (e.rawY - sy).toInt()
            runCatching { svc.wm.updateViewLayout(v, svc.bubbleLp) }
        }
    }

    private fun up(v: View, e: MotionEvent) {
        v.animate().scaleX(1f).scaleY(1f).setDuration(PRESS_UP_MS).start()
        // Et tryk kan have standset boblen på vej ind til kanten: gør turen færdig.
        if (moved || svc.bubbleLp.x != svc.edgeX(svc.onRight, svc.bubbleSize)) svc.snapToEdge(true)
        if (!moved && e.actionMasked == MotionEvent.ACTION_UP) svc.onBubbleTap()
    }
}

/** Et tryk uden for boblen, altså i spillet. */
private fun HelperService.onTouchOutside() {
    when (tool) {
        ToolId.PETS -> onPetTouch()
        ToolId.BINGO -> onBingoTouch()
        ToolId.MIMIC -> onMimicTouch()
        ToolId.SWEET -> onSweetTouch()
        ToolId.LUCKY -> if (grid != null) onGameTouch()
        ToolId.HERO, ToolId.COLLAGE -> Unit
        null -> if (heroOld) onOldHeroTouch()
    }
}

internal fun HelperService.onBubbleTap() {
    val wheel = layer?.content as? OrbitWheelView
    when {
        // Kun skærmlæsere kommer hertil: hjulet ligger over boblen og tager selv almindelige tryk.
        wheel != null -> wheel.close()
        tool != null || bubble?.mode == BubbleView.Mode.BUSY -> stopByHand()
        hint?.visibility == View.VISIBLE -> { forgetOldHero(); hideHint(); openFan() }
        else -> openFan()
    }
}

/** Boblen er let at ramme ved en fejl, og kortene i Pet Memory kan ikke læses igen: tilbyd at fortsætte. */
internal fun HelperService.stopByHand() {
    if (tool == ToolId.COLLAGE) {
        val n = collage.taken
        stopTool()
        if (n > 0) showHint(
            "ok",
            "Team collage",
            "Stopped",
            "$n picture${if (n > 1) "s are" else " is"} kept for later",
            action = "Continue"
        ) {
            startCollage()
        }
        return
    }
    val mem = pets?.takeIf { petAt != null }
    stopTool()
    if (mem == null) return
    kept = mem; stoppedByHand = true
    showHint("ok", "Pet Memory", "Helper stopped", "The cards are still remembered", action = "Continue") {
        startTool(ToolId.PETS)
    }
    val s = session
    main.postDelayed({ if (s == session && stoppedByHand) hideHint() }, UNDO_MS)
}
