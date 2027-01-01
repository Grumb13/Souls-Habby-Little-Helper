package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

// ------------------------------------------------------------------ berøring & drejefysik

internal fun OrbitWheelView.setScroll(v: Float) {
    scroll = v
    val nearest = scroll.roundToInt()
    if (nearest != lastTickIdx) {
        lastTickIdx = nearest
        sayFocus()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    invalidate()
}

/** Hjulets eget område: buens højde, og aldrig striben nederst, hvor man stryger op til hjem og appvisning. */
internal fun OrbitWheelView.inWheel(x: Float, y: Float): Boolean {
    val home =
        rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures())?.bottom ?: 0
    return y < height - maxOf(home.toFloat(), context.dp(WHEEL_BOTTOM_CLEARANCE_DP)) &&
        abs(y - hubY) <= arcR + context.dp(WHEEL_HIT_MARGIN_DP) && side * (x - hubX) <= arcRx + pillW
}

internal fun OrbitWheelView.snapTo(slot: Int) {
    spinAnim?.cancel()
    val dist = abs(slot - scroll)
    spinAnim = ValueAnimator.ofFloat(scroll, slot.toFloat()).apply {
        // Et langt kast får lidt mere tid og bremser blødt; et enkelt hak fjedrer på plads.
        duration = (SNAP_BASE_MS + SNAP_PER_SLOT_MS * (dist - 1f).coerceAtLeast(0f)).toLong()
        interpolator = if (dist > SNAP_TENSION_DIST) DecelerateInterpolator(SNAP_DECEL_TENSION) else
            OvershootInterpolator(SNAP_OVERSHOOT_TENSION)
        addUpdateListener { setScroll(it.animatedValue as Float) }
        start()
    }
}

/** Et lodret strøg på hjulet med mere end et event drejer hjulet i stedet for at være Tilbage. */
internal fun OrbitWheelView.verticalDrag(fromX: Float, fromY: Float): Boolean =
    onWheel && fromY > touchSlop && fromY > fromX * DRAG_VERTICAL_BIAS

internal fun OrbitWheelView.touchDown(e: MotionEvent): Boolean {
    spinAnim?.cancel()
    downX = e.x; downY = e.y; lastY = e.y; dragging = false; moved = false; onWheel = inWheel(e.x, e.y)
    velocity?.recycle()
    velocity = VelocityTracker.obtain().apply { addMovement(e) }
    return true
}

internal fun OrbitWheelView.touchMove(e: MotionEvent): Boolean {
    velocity?.addMovement(e)
    val dy = e.y - lastY
    lastY = e.y
    val fromX = abs(e.x - downX); val fromY = abs(e.y - downY)
    if (hypot(fromX, fromY) > touchSlop) moved = true
    // Et vandret strøg er Tilbage, ikke en drejning.
    if (!dragging && events.size > 1 && verticalDrag(fromX, fromY))
        dragging = true
    if (dragging) {
        // Træk op = drej hjulet fremad (næste event glider op i fokus)
        setScroll(scroll - dy / context.dp(SLOT_DP))
    }
    return true
}

internal fun OrbitWheelView.touchPointerUp(e: MotionEvent): Boolean {
    moved = true
    if (e.actionIndex == 0) lastY = e.getY(1)
    return true
}

internal fun OrbitWheelView.touchUp(e: MotionEvent): Boolean {
    if (dragging) {
        velocity?.computeCurrentVelocity(VELOCITY_UNITS)
        // Android overtog strøget (CANCEL): intet kast
        val vy = if (e.actionMasked == MotionEvent.ACTION_UP) velocity?.yVelocity ?: 0f else 0f
        velocity?.recycle(); velocity = null
        // Let inerti baseret på fingerens fart, derefter snap til nærmeste event
        val throwBy = (vy * THROW_VELOCITY_SCALE / context.dp(SLOT_DP)).coerceIn(-MAX_THROW, MAX_THROW)
        val projected = scroll - throwBy
        snapTo(projected.roundToInt())
    } else {
        velocity?.recycle(); velocity = null
        if (e.actionMasked == MotionEvent.ACTION_UP && !moved) handleTap(e.x, e.y)
        else snapTo(scroll.roundToInt())   // DOWN kan have stoppet hjulet mellem to pladser
    }
    return true
}

internal fun OrbitWheelView.handleTap(x: Float, y: Float) {
    val hx = hubX; val hy = hubY
    // 1. Luk-boblen i navet
    val onHub = hypot(x - hx, y - hy) <= bubbleDiscPx * HUB_HIT_SCALE
    // 2. Satellitter (App over, Settings under)
    val onHomeSat = hypot(x - hx, y - (hy - satOffsetY)) <= satR + context.dp(SATELLITE_HIT_PAD_DP)
    val onGearSat = hypot(x - hx, y - (hy + satOffsetY)) <= satR + context.dp(SATELLITE_HIT_PAD_DP)
    // 3. Fokus-kapslen → start det valgte event med det samme
    val focusSlot = scroll.roundToInt()
    val onCapsule = events.isNotEmpty() && capsuleRect.contains(x, y)
    when {
        onHub -> close()
        onHomeSat -> close { onHome() }
        onGearSat -> close { onSettings() }
        onCapsule -> {
            val ev = events[eventAt(focusSlot)]
            close { onLaunch(ev) }
        }
        else -> tapOrb(x, y, focusSlot)
    }
}

/** 4. Tryk på en orb (eller dens nabo-chip) — bagfra, så fokus-orben (tegnet øverst) altid vinder; ellers luk. */
private fun OrbitWheelView.tapOrb(x: Float, y: Float, focusSlot: Int) {
    for (i in hitCount - 1 downTo 0) {
        val orb = hitOrbs[i]
        val onOrb = hypot(x - orb.x, y - orb.y) <= orb.r
        val onChip = orb.label.contains(x, y)
        if (onOrb || onChip) {
            if (orb.slot == focusSlot) {
                val ev = events[eventAt(orb.slot)]
                close { onLaunch(ev) }
            } else {
                snapTo(orb.slot)
            }
            return
        }
    }
    // 5. Tryk udenfor → luk
    close()
}
