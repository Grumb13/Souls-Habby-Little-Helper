package dev.grumb13.soulshelper.bubble

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Farverne og ikonet til en af satellitterne omkring navet. */
internal class SatelliteLook(val ic: Drawable, val bg: Int, val stroke: Int)

/** Tal fra det aktuelle billede, som deltrinnene i tegningen deler, så de ikke skal have dem som parametre. */
internal class WheelFrame {
    var t = 0f
    var fade = 0f
    var hx = 0f
    var hy = 0f
    var arcCx = 0f
    var curR = 0f
    var curRx = 0f
    var mid = 0f
}

/** Position og alfa for fokus-orben og dens kapsel i det aktuelle billede. */
internal class FocusSpot {
    var x = 0f
    var y = 0f
    var r = 0f
    var idx = 0
    var edge = 0f
}

/** Tegner hele hjulet i ét billede: baggrund, bue, nav med satellitter, orbs og fokus-kapsel. */
internal fun OrbitWheelView.drawWheel(c: Canvas) {
    if (width == 0 || height == 0) return
    getLocationOnScreen(loc)
    val t = openT.coerceAtLeast(0f)
    val fade = t.coerceIn(0f, 1f)
    frame.t = t
    frame.fade = fade
    frame.hx = localBubbleCx + (hubX - localBubbleCx) * fade
    frame.hy = localBubbleCy + (hubY - localBubbleCy) * fade

    // 1. Let mørk baggrund så spillet stadig anes tydeligt
    drawBackdrop(c, fade)

    // 2. Tynd lysende bue (Floating Air Arc)
    drawArc(c)

    // 3. Luk-boble i navet + App & Settings satellitter over/under
    drawHubBubble(c, frame.hx, frame.hy)
    drawSatellite(c, satHome, frame.hx, frame.hy - satOffsetY * t, fade)
    drawSatellite(c, satGear, frame.hx, frame.hy + satOffsetY * t, fade)

    // 4. Event-orbs langs buen + fokus-kapsel
    hitCount = 0
    capsuleRect.setEmpty()
    if (events.isEmpty()) {
        drawEmptyText(c)
        return
    }
    drawOrbRing(c)
}

/** 1. Let mørk baggrund så spillet stadig anes tydeligt. */
internal fun OrbitWheelView.drawBackdrop(c: Canvas, fade: Float) {
    p.shader = null; p.style = Paint.Style.FILL
    p.color = Ui.withAlpha(BACKDROP_COLOR, (fade * BACKDROP_ALPHA_MAX).toInt())
    c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
}

/** 2. Tynd lysende bue (Floating Air Arc); buen og dens centrum gemmes i [frame] til orbs'ene. */
internal fun OrbitWheelView.drawArc(c: Canvas) {
    val t = frame.t
    val curR = arcR * (ARC_MIN_SCALE + ARC_GROW_SCALE * t)
    val curRx = arcRx * (ARC_MIN_SCALE + ARC_GROW_SCALE * t)
    val arcCx = frame.hx - side * context.dp(ARC_CENTER_OFFSET_DP)
    val startDeg = if (onRight) ARC_RIGHT_START_DEG else ARC_LEFT_START_DEG
    val sweepDeg = ARC_SWEEP_DEG
    frame.arcCx = arcCx; frame.curR = curR; frame.curRx = curRx
    arcRect.set(arcCx - curRx, frame.hy - curR, arcCx + curRx, frame.hy + curR)

    p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
    // Blød aura-glød langs buen
    p.strokeWidth = context.dp(ARC_GLOW_STROKE_DP)
    p.color = Ui.withAlpha(Ui.CYAN, (frame.fade * ARC_GLOW_ALPHA).toInt())
    // uden events ville buen gå gennem teksten
    if (events.isNotEmpty()) c.drawArc(arcRect, startDeg, sweepDeg, false, p)
    // Skarp 1.6dp lyslinje med blød fade i enderne
    p.strokeWidth = context.dp(ARC_CORE_STROKE_DP)
    p.color = Color.BLACK
    arcMatrix.setScale(1f, curR.coerceAtLeast(1f)); arcMatrix.postTranslate(0f, frame.hy)
    arcGrad.setLocalMatrix(arcMatrix)
    p.shader = arcGrad; p.alpha = (frame.fade * WHEEL_OPAQUE_ALPHA).toInt()
    if (events.isNotEmpty()) c.drawArc(arcRect, startDeg, sweepDeg, false, p)
    p.shader = null
}

/** 4a. Teksten midt på buen, når alle events er skjult i boblen. */
internal fun OrbitWheelView.drawEmptyText(c: Canvas) {
    chipPaint.color = Ui.withAlpha(TEXT_MAX_COLOR, (frame.fade * TEXT_MAX_ALPHA).toInt())
    chipPaint.textAlign = if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT
    val x = frame.hx + side * (bubbleDiscPx / 2f + context.dp(EMPTY_TEXT_OFFSET_DP))
    c.drawText("Everything is hidden from the bubble", x,
        frame.hy - context.dp(EMPTY_TEXT_FIRST_Y_DP), chipPaint)
    c.drawText("Turn events on under Tools in the app", x,
        frame.hy + context.dp(EMPTY_TEXT_SECOND_Y_DP), chipPaint)
}

/** 4b. Event-orbsene: først naboerne, så fokus-orben, så den altid ligger forrest. */
internal fun OrbitWheelView.drawOrbRing(c: Canvas) {
    val focusSlot = scroll.roundToInt()
    val mid = scroll + spanShift
    frame.mid = mid
    val slots = ceil(mid - halfSpan).toInt()..floor(mid + halfSpan).toInt()

    // Tegn naboer først og fokus-orb sidst (så den altid ligger forrest)
    // Først alle naboer i rækkefølge, derefter fokus-orb (der er netop én plads i fokus midt i vinduet).
    for (slot in slots) if (slot != focusSlot) drawOrb(c, slot, false)
    for (slot in slots) if (slot == focusSlot) drawOrb(c, slot, true)
}

/** Ét event-ikon på buen: glød og kapsel for fokus, skygge, skive, ikon, kant og evt. nabo-chip. */
internal fun OrbitWheelView.drawOrb(c: Canvas, slot: Int, isFocus: Boolean) {
    val i = eventAt(slot)
    val delta = slot - scroll
    val deg = delta * SLOT_DEG

    val rad = deg * (PI / HALF_CIRCLE_DEGREES)
    val ox = frame.arcCx + side * frame.curRx * cos(rad).toFloat()
    val oy = frame.hy + frame.curR * sin(rad).toFloat()
    val closeness = (1f - abs(delta)).coerceIn(0f, 1f)
    val edgeFade = ((halfSpan - abs(slot - frame.mid)) / edgeFadeSlots).coerceIn(0f, 1f) * frame.fade
    if (edgeFade <= FADE_VISIBLE_MIN) return

    val ev = events[i]
    val r = (orbBaseR - context.dp(ORB_SHRINK_DP) * (abs(deg) / ORB_SHRINK_ANGLE_DEG)) +
        (focusR - orbBaseR) * closeness
    val drawR = r * (ORB_OPEN_MIN_SCALE + ORB_OPEN_MIN_SCALE * frame.t).coerceAtMost(ORB_OPEN_MAX_SCALE)

    if (isFocus) {
        focusSpot.x = ox; focusSpot.y = oy; focusSpot.r = drawR; focusSpot.idx = i
        focusSpot.edge = edgeFade
        drawFocusLayer(c)
    }

    // Skygge
    p.style = Paint.Style.FILL; p.shader = null
    p.color = Ui.withAlpha(SHADOW_BLACK, (edgeFade * ORB_SHADOW_ALPHA).toInt())
    c.drawCircle(ox, oy + context.dp(ORB_SHADOW_Y_DP), drawR, p)

    // Orb-indhold: farvet mørk skive + ikon (banneret vises i kapslen, ikke beskåret rundt)
    p.color = Ui.withAlpha(
        if (isFocus) FOCUS_ORB_BG else NEIGHBOR_ORB_BG, (edgeFade * ORB_BG_ALPHA).toInt()
    )
    c.drawCircle(ox, oy, drawR, p)
    if (isFocus) {
        p.color = Ui.withAlpha(ev.color, (edgeFade * FOCUS_TINT_ALPHA).toInt())
        c.drawCircle(ox, oy, drawR, p)
    }
    val ic = eventIcons[i]
    val halfIc = (drawR * ORB_ICON_SCALE).toInt()
    ic.alpha = (edgeFade * WHEEL_OPAQUE_ALPHA).toInt()
    ic.setBounds((ox - halfIc).toInt(), (oy - halfIc).toInt(), (ox + halfIc).toInt(), (oy + halfIc).toInt())
    ic.draw(c)
    ic.alpha = WHEEL_OPAQUE_ALPHA

    // Lysende kant på orben
    p.style = Paint.Style.STROKE
    p.strokeWidth = context.dp(if (isFocus) 2f else ORB_EDGE_STROKE_DP)
    p.color = Ui.withAlpha(
        ev.color, (edgeFade * if (isFocus) ORB_EDGE_ALPHA_FOCUS else ORB_EDGE_ALPHA).toInt()
    )
    c.drawCircle(ox, oy, drawR - p.strokeWidth / 2f, p)
    p.style = Paint.Style.FILL

    // Lille svævende mørk tekst-chip ved nabo-orbs (høj kontrast over lys spilbaggrund)
    if (hitCount == hitOrbs.size) return
    val hit = hitOrbs[hitCount++]
    hit.slot = slot; hit.x = ox; hit.y = oy
    hit.r = drawR + context.dp(ORB_HIT_PAD_DP); hit.label.setEmpty(); hit.orbR = drawR
    if (!isFocus && abs(deg) <= NEIGHBOR_CHIP_MAX_ANGLE)
        drawNeighborChip(c, chipBgs[i], ev.name, hit, edgeFade)
}

/** Glødende aura bag fokus-orben, og fokus-kapslen ved siden af den; positionen står i [focusSpot]. */
internal fun OrbitWheelView.drawFocusLayer(c: Canvas) {
    val ox = focusSpot.x; val oy = focusSpot.y
    // Glødende aura bag fokus-orb
    p.style = Paint.Style.FILL
    p.color = Color.BLACK
    p.shader = auras[focusSpot.idx]; p.alpha = (focusSpot.edge * WHEEL_OPAQUE_ALPHA).toInt()
    c.save(); c.translate(ox, oy); c.scale(focusSpot.r * FOCUS_AURA_SCALE, focusSpot.r * FOCUS_AURA_SCALE)
    c.drawCircle(0f, 0f, 1f, p)
    c.restore()
    p.shader = null; p.alpha = WHEEL_OPAQUE_ALPHA

    // Fokus-kapsel ved siden af orben
    drawFocusCapsule(c, events[focusSpot.idx])
}
