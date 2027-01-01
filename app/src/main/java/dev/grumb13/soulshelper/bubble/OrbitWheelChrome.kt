package dev.grumb13.soulshelper.bubble

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.ceil

internal fun OrbitWheelView.drawHubBubble(c: Canvas, cx: Float, cy: Float) {
    val r = bubbleDiscPx / 2f
    p.style = Paint.Style.FILL; p.shader = null
    p.color = HUB_SHADOW_COLOR
    c.drawCircle(cx, cy + context.dp(2f), r, p)
    p.color = Color.BLACK
    p.shader = hubGrad
    c.save(); c.translate(cx, cy)
    c.drawCircle(0f, 0f, r, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(HUB_EDGE_STROKE_DP); p.alpha = HUB_EDGE_ALPHA
    c.drawCircle(0f, 0f, r - context.dp(HUB_EDGE_INSET_DP), p)
    c.restore()
    p.shader = null; p.alpha = WHEEL_OPAQUE_ALPHA; p.style = Paint.Style.FILL
    val s = (r * HUB_CLOSE_SCALE).toInt()
    icClose.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
    icClose.draw(c)
}

internal fun OrbitWheelView.drawSatellite(c: Canvas, look: SatelliteLook, cx: Float, cy: Float, alpha: Float) {
    if (alpha <= FADE_VISIBLE_MIN) return
    val r = satR * (SATELLITE_MIN_SCALE + SATELLITE_GROW_SCALE * alpha)
    p.style = Paint.Style.FILL; p.shader = null
    p.color = Ui.withAlpha(SHADOW_BLACK, (alpha * SATELLITE_SHADOW_ALPHA).toInt())
    c.drawCircle(cx, cy + context.dp(2f), r, p)
    p.color = Ui.withAlpha(look.bg, (alpha * Color.alpha(look.bg)).toInt())
    c.drawCircle(cx, cy, r, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(SATELLITE_STROKE_DP)
    p.color = Ui.withAlpha(look.stroke, (alpha * Color.alpha(look.stroke)).toInt())
    c.drawCircle(cx, cy, r - context.dp(SATELLITE_INSET_DP), p)
    p.style = Paint.Style.FILL
    val s = (r * SATELLITE_ICON_SCALE).toInt()
    look.ic.alpha = (alpha * WHEEL_OPAQUE_ALPHA).toInt()
    look.ic.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
    look.ic.draw(c)
    look.ic.alpha = WHEEL_OPAQUE_ALPHA
}

/** Tegner [bg] i [rect] med gennemsigtighed [alpha]; spejlet ved højre kant, så faden peger væk fra orben. */
internal fun OrbitWheelView.drawFaded(c: Canvas, bg: Drawable, rect: RectF, alpha: Float) {
    c.save()
    if (onRight) c.scale(-1f, 1f, rect.centerX(), rect.centerY())
    // Fast størrelse i hele pixels, så kortets færdige billede kan genbruges, mens det flytter sig.
    c.translate(rect.left, rect.top)
    bg.setBounds(0, 0, ceil(rect.width() - DRAWN_BOUNDS_EPSILON).toInt(),
        ceil(rect.height() - DRAWN_BOUNDS_EPSILON).toInt())
    bg.alpha = (alpha * WHEEL_OPAQUE_ALPHA).toInt().coerceIn(0, WHEEL_OPAQUE_ALPHA)
    bg.draw(c)
    c.restore()
}

// Respektér skriftstørrelsen inden for hjulets faste højde. Hele navnet står også i værktøjslisten.
internal fun OrbitWheelView.wheelText(sp: Float) = android.util.TypedValue.applyDimension(
    android.util.TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics
).coerceAtMost(context.dp(sp * WHEEL_TEXT_HEIGHT_SCALE))

internal fun OrbitWheelView.drawNeighborChip(
    c: Canvas,
    chipBg: Drawable,
    label: String,
    hit: OrbitWheelView.HitOrb,
    alpha: Float
) {
    val ox = hit.x; val oy = hit.y; val orbR = hit.orbR
    val padH = context.dp(WHEEL_CHIP_PAD_H_DP)
    val chipH = context.dp(CHIP_H_DP)
    val room = (if (onRight) ox else width - ox) - orbR - context.dp(CHIP_MAX_ROOM_MARGIN_DP)
    val visible = ellipsize(label, chipPaint, room.coerceAtLeast(context.dp(CHIP_MIN_WIDTH_DP)))
    val tw = chipPaint.measureText(visible)
    val cw = tw + padH + context.dp(CHIP_FADE_WIDTH_DP)   // plads til, at baggrunden fader ud efter teksten
    val gap = context.dp(CHIP_GAP_DP)
    val x0 = if (onRight) (ox - orbR - gap - cw).coerceAtLeast(context.dp(CHIP_SCREEN_MARGIN_DP))
        else (ox + orbR + gap).coerceAtMost(width - context.dp(CHIP_SCREEN_MARGIN_DP) - cw)
    hit.label.set(x0, oy - chipH / 2f, x0 + cw, oy + chipH / 2f)
    drawFaded(c, chipBg, hit.label, alpha)
    chipPaint.color = Ui.withAlpha(TEXT_MAX_COLOR, (alpha * TEXT_MAX_ALPHA).toInt())
    chipPaint.setShadowLayer(
        context.dp(CHIP_SHADOW_RADIUS_DP), 0f, 0f, Ui.withAlpha(0, (alpha * CHIP_SHADOW_ALPHA).toInt())
    )
    val fm = chipPaint.fontMetrics
    val tx = if (onRight) hit.label.right - padH - tw else hit.label.left + padH
    c.drawText(visible, tx, hit.label.centerY() - (fm.ascent + fm.descent) / 2f, chipPaint)
    chipPaint.clearShadowLayer()
}

internal fun OrbitWheelView.drawFocusCapsule(c: Canvas, ev: Event) {
    val ox = focusSpot.x; val oy = focusSpot.y; val orbR = focusSpot.r; val idx = focusSpot.idx
    val alpha = focusSpot.edge * frame.fade
    val gap = context.dp(CAPSULE_GAP_DP)
    // Bred nok til motiv og titel ved siden af hinanden, men aldrig ind over orben på smalle skærme.
    val room = (if (onRight) ox - orbR else width - ox - orbR) - gap - context.dp(CAPSULE_ROOM_GAP_DP)
    val maxW = room.coerceIn(context.dp(CAPSULE_MIN_WIDTH_DP), pillW)
    val x0 = if (onRight) (ox - orbR - gap - maxW).coerceAtLeast(context.dp(CAPSULE_SCREEN_MARGIN_DP))
        else (ox + orbR + gap).coerceAtMost(width - context.dp(CAPSULE_SCREEN_MARGIN_DP) - maxW)
    val y0 = oy - pillH / 2f
    capsuleRect.set(x0, y0, x0 + maxW, y0 + pillH)

    // Banner + baggrund, der fader ud mod den yderste ende: ingen kant, ingen skygge.
    drawFaded(c, capsuleBgs[idx], capsuleRect, alpha)

    // Titel + undertekst over banneret (skygge giver kontrast).
    val pad = if (bannerW[idx] > 0f) minOf(bannerW[idx] * CAPSULE_BANNER_HALF,
        context.dp(CAPSULE_BANNER_PAD_DP)) else context.dp(CAPSULE_TEXT_PAD_DP)
    val textW = (maxW - pad - context.dp(CAPSULE_TEXT_PAD_DP)).coerceAtLeast(context.dp(CAPSULE_MIN_TEXT_DP))
    // Et langt navn skrives lidt mindre, før det klippes.
    val titleSize = wheelText(TITLE_DP)
    textPaint.textSize = titleSize
    val full = textPaint.measureText(ev.name)
    if (full > textW) textPaint.textSize =
        titleSize * (textW / full * TITLE_FIT_SCALE).coerceAtLeast(TITLE_MIN_SCALE)
    val title = ellipsize(ev.name, textPaint, textW)
    val sub = ellipsize(ev.tool?.whenToStart ?: "Open guide", subPaint, textW)
    val tx = if (onRight) capsuleRect.right - pad else capsuleRect.left + pad
    textPaint.textAlign = if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT
    subPaint.textAlign = textPaint.textAlign
    val shadow = Ui.withAlpha(0, (alpha * TEXT_SHADOW_ALPHA).toInt())
    textPaint.color = Ui.withAlpha(TITLE_TEXT_COLOR, (alpha * WHEEL_OPAQUE_ALPHA).toInt())
    textPaint.setShadowLayer(context.dp(TEXT_SHADOW_RADIUS_DP), 0f, 0f, shadow)
    subPaint.color = Ui.withAlpha(ev.color, (alpha * SUBTITLE_ALPHA).toInt())
    subPaint.setShadowLayer(context.dp(TEXT_SHADOW_RADIUS_DP), 0f, 0f, shadow)
    val tfm = textPaint.fontMetrics
    val sfm = subPaint.fontMetrics
    val top = capsuleRect.centerY() - (tfm.descent - tfm.ascent + sfm.descent - sfm.ascent) / 2f
    c.drawText(title, tx, top - tfm.ascent, textPaint)
    c.drawText(sub, tx, top - tfm.ascent + tfm.descent - sfm.ascent, subPaint)
    textPaint.clearShadowLayer(); subPaint.clearShadowLayer()
}

private fun ellipsize(s: String, paint: Paint, maxW: Float): String {
    if (paint.measureText(s) <= maxW) return s
    var end = s.length
    while (end > 1 && paint.measureText(s, 0, end) + paint.measureText("…") > maxW) end--
    return s.substring(0, end) + "…"
}
