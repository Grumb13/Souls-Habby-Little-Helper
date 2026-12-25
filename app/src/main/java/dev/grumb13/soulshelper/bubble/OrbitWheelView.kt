package dev.grumb13.soulshelper.bubble

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Floating Air Arc (1C): en let, rammeløs drejebue langs skærmkanten til 1–20+ tools og guides.
 *
 * - Spillet forbliver synligt bag en ultratynd lysbue med svævende ikon-orbs.
 * - Det valgte event i midten (0°) forstørres og åbner en svævende fokus-kapsel med direkte start.
 * - Træk lodret for at dreje hjulet med inerti og haptiske klik; tryk på et nabo-ikon for at
 *   dreje det ind i fokus; tryk på fokus-kapslen (eller midter-orben) for at starte.
 * - Spejler automatisk til højre skærmkant og holder hele buen inde i sikker zone ved top/bund.
 */
class OrbitWheelView(
    ctx: Context,
    private val events: List<Event>,
    initialIndex: Int,
    private val onRight: Boolean,
    private val bubbleCx: Float,
    private val bubbleCy: Float,
    private val bubbleDiscPx: Float,
    private val insetTop: Int,
    private val insetBottom: Int,
    private val onLaunch: (Event) -> Unit,
    private val onHome: () -> Unit,
    private val onSettings: () -> Unit,
    private val onDismiss: () -> Unit,
) : View(ctx) {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val icClose = ctx.getDrawable(R.drawable.ic_close)!!.mutate().apply { setTint(Color.WHITE) }
    private val icHome = ctx.getDrawable(R.drawable.ic_home)!!.mutate().apply { setTint(Color.WHITE) }
    private val icGear = ctx.getDrawable(R.drawable.ic_gear)!!.mutate().apply { setTint(Ui.ON) }
    private val icPlay = ctx.getDrawable(R.drawable.ic_play)!!.mutate().apply { setTint(Color.WHITE) }
    private val icGuide = ctx.getDrawable(R.drawable.ic_guide)!!.mutate().apply { setTint(Color.WHITE) }
    private val eventIcons: List<Drawable> = events.map { ev ->
        ctx.getDrawable(ev.icon)!!.mutate().apply { setTint(ev.color) }
    }
    // Samme pille som før hjulet: banneret i fuld højde, ingen ramme, og hele baggrunden fader ud
    // væk fra orben (Ui.bannerCard). Højre skærmkant tegnes spejlvendt, så faden peger væk fra navet.
    private val capsuleBgs: List<Drawable> = events.map { ev ->
        Ui.bannerCard(ctx, ev.banner, CARD_BG, PILL_H_DP / 2f, fadeStart = 0.18f, fadeEnd = 1f, bgFadeFrom = 0.42f)
    }
    private val chipBg: Drawable = Ui.bannerCard(ctx, null, CARD_BG, CHIP_H_DP / 2f, bgFadeFrom = 0.55f)
    private val bannerW: List<Float> = events.map { ev ->
        ev.banner?.let { val b = Ui.bitmap(ctx, it); ctx.dp(PILL_H_DP) * b.width / b.height.toFloat() } ?: 0f
    }
    private val bounds = Rect()

    // Geometri i pixels
    private val arcR = ctx.dp(116f)
    private val satOffsetY = ctx.dp(56f)
    private val satR = ctx.dp(18f)
    private val focusR = ctx.dp(26f)
    private val orbBaseR = ctx.dp(19f)
    private val pillH = ctx.dp(PILL_H_DP)
    private val pillW = ctx.dp(202f)
    private val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    // Tilstand
    private var openT = 0f
    private var closing = false
    private var scroll = initialIndex.coerceIn(0, (events.size - 1).coerceAtLeast(0)).toFloat()
    private var lastTickIdx = scroll.roundToInt()
    private var openAnim: ValueAnimator? = null
    private var spinAnim: ValueAnimator? = null

    // Touch / inerti
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null

    // Beregnede hit-områder (opdateres i onDraw / layout)
    private val loc = IntArray(2)
    private val capsuleRect = RectF()
    private val clipPath = Path()
    private val tmpRect = RectF()
    private val srcRect = Rect()
    private val arcRect = RectF()
    private val hitOrbs = ArrayList<HitOrb>(events.size)

    private data class HitOrb(val index: Int, val x: Float, val y: Float, val r: Float, val labelRect: RectF?)

    private val side get() = if (onRight) -1f else 1f
    private val localBubbleCx get() = bubbleCx - loc[0]
    private val localBubbleCy get() = bubbleCy - loc[1]
    private val hubX get() = if (onRight) width - context.dp(30f) else context.dp(30f)
    private val hubY: Float get() {
        val margin = arcR + context.dp(26f)
        val lo = insetTop + margin
        val hi = (height - insetBottom - margin).coerceAtLeast(lo)
        return localBubbleCy.coerceIn(lo, hi)
    }

    init {
        textPaint.typeface = Ui.HEAVY
        textPaint.textSize = ctx.dp(14.5f)
        subPaint.textSize = ctx.dp(10.5f)
        chipPaint.typeface = Ui.BOLD
        chipPaint.textSize = ctx.dp(10.5f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        openAnim?.cancel()
        openAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener { openT = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        openAnim?.cancel(); openAnim = null
        spinAnim?.cancel(); spinAnim = null
        velocity?.recycle(); velocity = null
        super.onDetachedFromWindow()
    }

    fun close(then: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        spinAnim?.cancel()
        openAnim?.cancel()
        openAnim = ValueAnimator.ofFloat(openT.coerceIn(0f, 1f), 0f).apply {
            duration = 180
            interpolator = DecelerateInterpolator()
            addUpdateListener { openT = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    onDismiss()
                    then?.invoke()
                }
            })
            start()
        }
    }

    // ------------------------------------------------------------------ tegning

    override fun onDraw(c: Canvas) {
        if (width == 0 || height == 0) return
        getLocationOnScreen(loc)
        val t = openT.coerceAtLeast(0f)
        val fade = t.coerceIn(0f, 1f)
        val hx = localBubbleCx + (hubX - localBubbleCx) * fade
        val hy = localBubbleCy + (hubY - localBubbleCy) * fade

        // 1. Let mørk baggrund så spillet stadig anes tydeligt
        p.shader = null; p.style = Paint.Style.FILL
        p.color = Ui.withAlpha(0x00070716, (fade * 88).toInt())
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)

        // 2. Tynd lysende bue (Floating Air Arc)
        val curR = arcR * (0.35f + 0.65f * t)
        val arcCx = hx - side * context.dp(16f)
        val startDeg = if (onRight) 104f else -76f
        val sweepDeg = 152f
        arcRect.set(arcCx - curR, hy - curR, arcCx + curR, hy + curR)

        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        // Blød aura-glød langs buen
        p.strokeWidth = context.dp(6f)
        p.color = Ui.withAlpha(Ui.CYAN, (fade * 38).toInt())
        c.drawArc(arcRect, startDeg, sweepDeg, false, p)
        // Skarp 1.6dp lyslinje med blød fade i enderne
        p.strokeWidth = context.dp(1.6f)
        p.color = Color.BLACK
        p.shader = LinearGradient(
            0f, hy - curR, 0f, hy + curR,
            intArrayOf(0x0033D3EE, Ui.withAlpha(0x00AADFFF, (fade * 170).toInt()), 0x0033D3EE),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawArc(arcRect, startDeg, sweepDeg, false, p)
        p.shader = null

        // 3. Luk-boble i navet + App & Settings satellitter over/under
        drawHubBubble(c, hx, hy)
        drawSatellite(c, hx, hy - satOffsetY * t, icHome, 0xE6262152.toInt(), 0xB38B5CFF.toInt(), fade)
        drawSatellite(c, hx, hy + satOffsetY * t, icGear, 0xE614162C.toInt(), 0x80A096FF.toInt(), fade)

        // 4. Event-orbs langs buen + fokus-kapsel
        hitOrbs.clear()
        capsuleRect.setEmpty()
        if (events.isEmpty()) return

        val focusIdx = scroll.roundToInt().coerceIn(0, events.lastIndex)

        // Tegn naboer først og fokus-orb sidst (så den altid ligger forrest)
        for (pass in 0..1) {
            for (i in events.indices) {
                val isFocus = (i == focusIdx)
                if ((pass == 0 && isFocus) || (pass == 1 && !isFocus)) continue

                val delta = i - scroll
                val deg = delta * SLOT_DEG
                if (abs(deg) > 84f) continue

                val rad = deg * (PI / 180.0)
                val ox = arcCx + side * curR * cos(rad).toFloat()
                val oy = hy + curR * sin(rad).toFloat()
                val closeness = (1f - abs(delta)).coerceIn(0f, 1f)
                val edgeFade = (1f - ((abs(deg) - 52f) / 32f).coerceIn(0f, 1f)) * fade
                if (edgeFade <= 0.02f) continue

                val ev = events[i]
                val r = (orbBaseR - context.dp(4f) * (abs(deg) / 84f)) + (focusR - orbBaseR) * closeness
                val drawR = r * (0.5f + 0.5f * t).coerceAtMost(1.08f)

                if (isFocus) {
                    // Glødende aura bag fokus-orb
                    p.style = Paint.Style.FILL
                    p.color = Color.BLACK
                    p.shader = RadialGradient(
                        ox, oy, drawR * 1.65f,
                        intArrayOf(Ui.withAlpha(ev.color, (edgeFade * 115).toInt()), 0),
                        null, Shader.TileMode.CLAMP,
                    )
                    c.drawCircle(ox, oy, drawR * 1.65f, p)
                    p.shader = null

                    // Fokus-kapsel ved siden af orben
                    drawFocusCapsule(c, ev, i, ox, oy, drawR, edgeFade * fade)
                }

                // Skygge
                p.style = Paint.Style.FILL; p.shader = null
                p.color = Ui.withAlpha(0x00000000, (edgeFade * 120).toInt())
                c.drawCircle(ox, oy + context.dp(2.5f), drawR, p)

                // Orb-indhold: farvet mørk skive + ikon (banneret vises i kapslen, ikke beskåret rundt)
                p.color = Ui.withAlpha(if (isFocus) 0x00182438 else 0x00121428, (edgeFade * 242).toInt())
                c.drawCircle(ox, oy, drawR, p)
                if (isFocus) {
                    p.color = Ui.withAlpha(ev.color, (edgeFade * 48).toInt())
                    c.drawCircle(ox, oy, drawR, p)
                }
                val ic = eventIcons[i]
                val halfIc = (drawR * 0.54f).toInt()
                ic.alpha = (edgeFade * 255).toInt()
                ic.setBounds((ox - halfIc).toInt(), (oy - halfIc).toInt(), (ox + halfIc).toInt(), (oy + halfIc).toInt())
                ic.draw(c)
                ic.alpha = 255

                // Lysende kant på orben
                p.style = Paint.Style.STROKE
                p.strokeWidth = context.dp(if (isFocus) 2f else 1.3f)
                p.color = Ui.withAlpha(ev.color, (edgeFade * if (isFocus) 240 else 175).toInt())
                c.drawCircle(ox, oy, drawR - p.strokeWidth / 2f, p)
                p.style = Paint.Style.FILL

                // Lille svævende mørk tekst-chip ved nabo-orbs (høj kontrast over lys spilbaggrund)
                var labelRect: RectF? = null
                if (!isFocus && abs(deg) <= 56f) {
                    labelRect = drawNeighborChip(c, ev.name, ox, oy, drawR, edgeFade)
                }
                hitOrbs.add(HitOrb(i, ox, oy, drawR + context.dp(6f), labelRect))
            }
        }
    }

    private fun drawHubBubble(c: Canvas, cx: Float, cy: Float) {
        val r = bubbleDiscPx / 2f
        p.style = Paint.Style.FILL; p.shader = null
        p.color = 0x66000000
        c.drawCircle(cx, cy + context.dp(2f), r, p)
        p.color = Color.BLACK
        p.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, Ui.GRAD, null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, Ui.GRAD, null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f); p.alpha = 200
        c.drawCircle(cx, cy, r - context.dp(0.75f), p)
        p.shader = null; p.alpha = 255; p.style = Paint.Style.FILL
        val s = (r * 0.4f).toInt()
        icClose.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
        icClose.draw(c)
    }

    private fun drawSatellite(c: Canvas, cx: Float, cy: Float, ic: Drawable, bg: Int, stroke: Int, alpha: Float) {
        if (alpha <= 0.02f) return
        val r = satR * (0.6f + 0.4f * alpha)
        p.style = Paint.Style.FILL; p.shader = null
        p.color = Ui.withAlpha(0x00000000, (alpha * 100).toInt())
        c.drawCircle(cx, cy + context.dp(2f), r, p)
        p.color = Ui.withAlpha(bg, (alpha * Color.alpha(bg)).toInt())
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.2f)
        p.color = Ui.withAlpha(stroke, (alpha * Color.alpha(stroke)).toInt())
        c.drawCircle(cx, cy, r - context.dp(0.6f), p)
        p.style = Paint.Style.FILL
        val s = (r * 0.52f).toInt()
        ic.alpha = (alpha * 255).toInt()
        ic.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
        ic.draw(c)
        ic.alpha = 255
    }

    /** Tegner [bg] i [rect] med gennemsigtighed [alpha]; spejlet ved højre kant, så faden peger væk fra orben. */
    private fun drawFaded(c: Canvas, bg: Drawable, rect: RectF, alpha: Float) {
        val save = c.saveLayerAlpha(rect, (alpha * 255).toInt().coerceIn(0, 255))
        if (onRight) c.scale(-1f, 1f, rect.centerX(), rect.centerY())
        rect.roundOut(bounds); bg.bounds = bounds; bg.draw(c)
        c.restoreToCount(save)
    }

    private fun drawNeighborChip(c: Canvas, label: String, ox: Float, oy: Float, orbR: Float, alpha: Float): RectF {
        val padH = context.dp(9f)
        val chipH = context.dp(CHIP_H_DP)
        val tw = chipPaint.measureText(label)
        val cw = tw + padH + context.dp(30f)   // plads til, at baggrunden fader ud efter teksten
        val gap = context.dp(6f)
        val x0 = if (onRight) (ox - orbR - gap - cw).coerceAtLeast(context.dp(4f))
            else (ox + orbR + gap).coerceAtMost(width - context.dp(4f) - cw)
        val rect = RectF(x0, oy - chipH / 2f, x0 + cw, oy + chipH / 2f)
        drawFaded(c, chipBg, rect, alpha)
        chipPaint.color = Ui.withAlpha(0x00ECEAF8, (alpha * 240).toInt())
        chipPaint.setShadowLayer(context.dp(2.5f), 0f, 0f, Ui.withAlpha(0, (alpha * 200).toInt()))
        val fm = chipPaint.fontMetrics
        val tx = if (onRight) rect.right - padH - tw else rect.left + padH
        c.drawText(label, tx, rect.centerY() - (fm.ascent + fm.descent) / 2f, chipPaint)
        chipPaint.clearShadowLayer()
        return rect
    }

    private fun drawFocusCapsule(c: Canvas, ev: Event, idx: Int, ox: Float, oy: Float, orbR: Float, alpha: Float) {
        val gap = context.dp(8f)
        val maxW = (width - context.dp(24f)).coerceAtMost(pillW)
        val x0 = if (onRight) (ox - orbR - gap - maxW).coerceAtLeast(context.dp(10f))
            else (ox + orbR + gap).coerceAtMost(width - context.dp(10f) - maxW)
        val y0 = oy - pillH / 2f
        capsuleRect.set(x0, y0, x0 + maxW, y0 + pillH)

        // Banner + baggrund, der fader ud mod den yderste ende: ingen kant, ingen skygge.
        drawFaded(c, capsuleBgs[idx], capsuleRect, alpha)

        // Handlingsknap (▶ eller guide) i den yderste ende: egen mørk skive, så den kan ses over spillet.
        val btnR = context.dp(14f)
        val btnCx = if (onRight) capsuleRect.left + context.dp(12f) + btnR else capsuleRect.right - context.dp(12f) - btnR
        val btnCy = capsuleRect.centerY()
        p.style = Paint.Style.FILL; p.shader = null
        p.color = Ui.withAlpha(CARD_BG, (alpha * 225).toInt())
        c.drawCircle(btnCx, btnCy, btnR, p)
        p.color = Ui.withAlpha(ev.color, (alpha * 70).toInt())
        c.drawCircle(btnCx, btnCy, btnR, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.2f)
        p.color = Ui.withAlpha(ev.color, (alpha * 210).toInt())
        c.drawCircle(btnCx, btnCy, btnR, p)
        p.style = Paint.Style.FILL
        val btnIc = if (ev.tool != null) icPlay else icGuide
        val bi = (btnR * 0.52f).toInt()
        btnIc.alpha = (alpha * 255).toInt()
        btnIc.setBounds((btnCx - bi).toInt(), (btnCy - bi).toInt(), (btnCx + bi).toInt(), (btnCy + bi).toInt())
        btnIc.draw(c)
        btnIc.alpha = 255

        // Titel + undertekst over banneret (skygge giver kontrast); tæller vises, når der er flere events.
        val pad = if (bannerW[idx] > 0f) minOf(bannerW[idx] * 0.42f, context.dp(56f)) else context.dp(16f)
        val textW = (maxW - pad - btnR * 2 - context.dp(20f)).coerceAtLeast(context.dp(40f))
        val title = ellipsize(ev.name, textPaint, textW)
        val actionHint = if (ev.tool != null) "Tap to start" else "Open guide"
        val sub = if (events.size > 1) "$actionHint · ${idx + 1}/${events.size}" else actionHint
        val tx = if (onRight) capsuleRect.right - pad else capsuleRect.left + pad
        textPaint.textAlign = if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT
        subPaint.textAlign = textPaint.textAlign
        val shadow = Ui.withAlpha(0, (alpha * 220).toInt())
        textPaint.color = Ui.withAlpha(0x00F6F7FF, (alpha * 255).toInt())
        textPaint.setShadowLayer(context.dp(3f), 0f, 0f, shadow)
        subPaint.color = Ui.withAlpha(ev.color, (alpha * 235).toInt())
        subPaint.setShadowLayer(context.dp(3f), 0f, 0f, shadow)
        val tfm = textPaint.fontMetrics
        val sfm = subPaint.fontMetrics
        c.drawText(title, tx, capsuleRect.centerY() - context.dp(7f) - (tfm.ascent + tfm.descent) / 2f, textPaint)
        c.drawText(sub, tx, capsuleRect.centerY() + context.dp(9f) - (sfm.ascent + sfm.descent) / 2f, subPaint)
        textPaint.clearShadowLayer(); subPaint.clearShadowLayer()
    }

    private fun ellipsize(s: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(s) <= maxW) return s
        var end = s.length
        while (end > 1 && paint.measureText(s, 0, end) + paint.measureText("…") > maxW) end--
        return s.substring(0, end) + "…"
    }

    // ------------------------------------------------------------------ berøring & drejefysik

    private fun setScroll(v: Float) {
        val maxIdx = (events.size - 1).coerceAtLeast(0).toFloat()
        // Blød elastisk modstand uden for enderne
        scroll = when {
            v < 0f -> v * 0.3f
            v > maxIdx -> maxIdx + (v - maxIdx) * 0.3f
            else -> v
        }
        val nearest = scroll.roundToInt().coerceIn(0, (events.size - 1).coerceAtLeast(0))
        if (nearest != lastTickIdx) {
            lastTickIdx = nearest
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        invalidate()
    }

    private fun snapTo(targetIdx: Int) {
        val target = targetIdx.coerceIn(0, (events.size - 1).coerceAtLeast(0)).toFloat()
        spinAnim?.cancel()
        spinAnim = ValueAnimator.ofFloat(scroll, target).apply {
            duration = 240
            interpolator = OvershootInterpolator(0.85f)
            addUpdateListener {
                scroll = it.animatedValue as Float
                val n = scroll.roundToInt().coerceIn(0, (events.size - 1).coerceAtLeast(0))
                if (n != lastTickIdx) {
                    lastTickIdx = n
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                invalidate()
            }
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (closing) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                spinAnim?.cancel()
                downX = e.x; downY = e.y; lastY = e.y; dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(e) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                val dy = e.y - lastY
                lastY = e.y
                if (!dragging && events.size > 1 && hypot(e.x - downX, e.y - downY) > touchSlop) {
                    dragging = true
                }
                if (dragging) {
                    // Træk op = drej hjulet fremad (næste event glider op i fokus)
                    setScroll(scroll - dy / context.dp(50f))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    velocity?.computeCurrentVelocity(1000)
                    val vy = velocity?.yVelocity ?: 0f
                    velocity?.recycle(); velocity = null
                    // Let inerti baseret på fingerens fart, derefter snap til nærmeste event
                    val projected = scroll - (vy * 0.14f) / context.dp(50f)
                    snapTo(projected.roundToInt())
                } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    velocity?.recycle(); velocity = null
                    handleTap(e.x, e.y)
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private fun handleTap(x: Float, y: Float) {
        val hx = hubX; val hy = hubY
        // 1. Luk-boblen i navet
        if (hypot(x - hx, y - hy) <= bubbleDiscPx * 0.65f) {
            close(); return
        }
        // 2. Satellitter (App over, Settings under)
        if (hypot(x - hx, y - (hy - satOffsetY)) <= satR + context.dp(10f)) {
            close { onHome() }; return
        }
        if (hypot(x - hx, y - (hy + satOffsetY)) <= satR + context.dp(10f)) {
            close { onSettings() }; return
        }
        // 3. Fokus-kapslen → start det valgte event med det samme
        val focusIdx = scroll.roundToInt().coerceIn(0, (events.size - 1).coerceAtLeast(0))
        if (events.isNotEmpty() && capsuleRect.contains(x, y)) {
            val ev = events[focusIdx]
            close { onLaunch(ev) }; return
        }
        // 4. Tryk på en orb (eller dens nabo-chip)
        for (orb in hitOrbs) {
            val onOrb = hypot(x - orb.x, y - orb.y) <= orb.r
            val onChip = orb.labelRect?.contains(x, y) == true
            if (onOrb || onChip) {
                if (orb.index == focusIdx) {
                    val ev = events[orb.index]
                    close { onLaunch(ev) }
                } else {
                    snapTo(orb.index)
                }
                return
            }
        }
        // 5. Tryk udenfor → luk
        close()
    }

    companion object {
        private const val SLOT_DEG = 26f
        private const val PILL_H_DP = 56f
        private const val CHIP_H_DP = 24f
        private const val CARD_BG = 0xF2181832.toInt()   // samme mørke baggrund som de gamle piller
    }
}
