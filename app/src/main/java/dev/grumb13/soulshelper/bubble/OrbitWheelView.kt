package dev.grumb13.soulshelper.bubble

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Floating Air Arc (1C): en let, rammeløs drejebue langs skærmkanten til 1–20+ tools og guides.
 *
 * - Spillet forbliver synligt bag en ultratynd lysbue med svævende ikon-orbs.
 * - Det valgte event i midten (0°) forstørres og åbner en svævende fokus-kapsel med direkte start.
 * - Træk lodret på hjulet (ikke resten af skærmen, så Androids egne bevægelser går fri) for at dreje hjulet med inerti og haptiske klik; tryk på et nabo-ikon for at
 *   dreje det ind i fokus; tryk på fokus-kapslen (eller midter-orben) for at starte.
 * - Båndet kører i ring: et ikon, der forlader den ene ende af buen, dukker straks op i den anden (men ses aldrig begge steder).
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
    private val insetSide: Int,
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
    private val eventIcons: List<Drawable> = events.map { ev ->
        ctx.getDrawable(ev.icon)!!.mutate().apply { setTint(ev.color) }
    }
    // Samme pille som før hjulet: banneret i fuld højde, ingen ramme, og hele baggrunden fader ud
    // væk fra orben (Ui.bannerCard). Højre skærmkant tegnes spejlvendt, så faden peger væk fra navet.
    private val capsuleBgs: List<Drawable> = events.map { ev ->
        Ui.bannerCard(ctx, ev.banner, CARD_BG, PILL_H_DP / 2f, fadeStart = 0.24f, fadeEnd = 0.62f, bgFadeFrom = 0.62f)
    }
    private val chipBgs: List<Drawable> = events.map { Ui.bannerCard(ctx, null, CARD_BG, CHIP_H_DP / 2f, bgFadeFrom = 0.55f) }
    private val bannerW: List<Float> = events.map { ev ->
        ev.banner?.let { val b = Ui.bitmap(ctx, it); ctx.dp(PILL_H_DP) * b.width / b.height.toFloat() } ?: 0f
    }
    // Farveovergange laves én gang og flyttes/skaleres med lærredet i stedet for at blive lavet i hvert billede.
    private val auras = events.map { RadialGradient(0f, 0f, 1f, intArrayOf(Ui.withAlpha(it.color, 115), 0), null, Shader.TileMode.CLAMP) }
    private val hubGrad = (bubbleDiscPx / 2f).let { LinearGradient(-it, -it, it, it, Ui.GRAD, null, Shader.TileMode.CLAMP) }
    private val arcGrad = LinearGradient(0f, -1f, 0f, 1f, intArrayOf(0x0033D3EE, Ui.withAlpha(0x00AADFFF, 170), 0x0033D3EE),
        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    private val arcMatrix = Matrix()

    // Geometri i pixels
    // Oval bue: fladere vandret, så midten ligger tæt på skærmkanten, mens top og bund bliver, hvor de er.
    private val arcR = ctx.dp(100f)    // lodret
    private val arcRx = bubbleDiscPx / 2f + ctx.dp(44f)   // vandret; følger luk-boblens størrelse, så fokus-orben går fri
    private val satOffsetY = bubbleDiscPx / 2f + ctx.dp(22f)
    private val satR = ctx.dp(15.5f)
    private val focusR = ctx.dp(22f)
    private val orbBaseR = ctx.dp(16.5f)
    private val pillH = ctx.dp(PILL_H_DP)
    private val pillW = ctx.dp(222f)
    private val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    // Tilstand
    private var openT = 0f
    private var closing = false
    // Plads på båndet. Den vokser frit i begge retninger; eventAt() oversætter en plads til et event.
    private var scroll = initialIndex.coerceIn(0, (events.size - 1).coerceAtLeast(0)).toFloat()
    private var lastTickIdx = scroll.roundToInt()
    private var openAnim: ValueAnimator? = null
    private var spinAnim: ValueAnimator? = null

    // Touch / inerti
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var moved = false       // et strøg er aldrig et tryk
    private var onWheel = false     // fingeren blev sat på hjulet
    private var velocity: VelocityTracker? = null

    // Beregnede hit-områder (opdateres i onDraw / layout)
    private val loc = IntArray(2)
    private val capsuleRect = RectF()
    private val arcRect = RectF()
    // Genbruges fra billede til billede; de første [hitCount] gælder.
    private val hitOrbs = Array(2 * ceil(EDGE_SLOTS).toInt() + 1) { HitOrb() }
    private var hitCount = 0

    private class HitOrb { var slot = 0; var x = 0f; var y = 0f; var r = 0f; val label = RectF() }

    private fun eventAt(slot: Int) = slot.mod(events.size)

    // Buen viser højst én omgang, så intet event ses to steder: når et ikon toner ud i den ene ende, toner
    // det frem i den anden. Ved 2 og 4 events ligger det bageste ikon lige på skellet; vinduet rykkes
    // derfor en kvart plads, så det altid vises nederst i stedet for slet ikke.
    private val halfSpan = minOf(EDGE_SLOTS, events.size / 2f)
    private val spanShift = if (events.size == 2 || events.size == 4) 0.25f else 0f
    private val edgeFadeSlots = when { events.size >= 6 -> 0.9f; spanShift > 0f -> 0.25f; else -> 0.5f }

    private val side get() = if (onRight) -1f else 1f
    private val localBubbleCx get() = bubbleCx - loc[0]
    private val localBubbleCy get() = bubbleCy - loc[1]
    private val hubX get() = if (onRight) width - insetSide - context.dp(30f) else insetSide + context.dp(30f)
    private val hubY: Float get() {
        val margin = arcR + context.dp(26f)
        val lo = insetTop + margin
        val hi = (height - insetBottom - margin).coerceAtLeast(lo)
        return localBubbleCy.coerceIn(lo, hi)
    }

    init {
        textPaint.typeface = Ui.HEAVY
        textPaint.textSize = wheelText(TITLE_DP)
        subPaint.textSize = wheelText(11f)
        chipPaint.typeface = Ui.BOLD
        chipPaint.textSize = wheelText(11f)
        isFocusable = true
        contentDescription = if (events.isEmpty()) "Everything is hidden from the bubble. Turn events on under Tools in the app" else "Events"
        sayFocus()
    }

    // ------------------------------------------------------------------ skærmlæser
    // Hjulet er ét felt, der kan skydes frem og tilbage som en skyder; et dobbelttryk starter eventet i midten.

    private fun sayFocus() { if (events.isNotEmpty()) stateDescription = events[eventAt(lastTickIdx)].name }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (events.isNotEmpty()) {
            info.className = android.widget.SeekBar::class.java.name
            info.isClickable = true
            info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, if (events[eventAt(lastTickIdx)].tool != null) "start" else "open guide"))
        }
        if (events.size > 1) { info.isScrollable = true; info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD); info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD) }
        // Egne handlinger skal have et ressource-id; ikonernes er entydige.
        info.addAction(AccessibilityAction(R.drawable.ic_home, "Open the app"))
        info.addAction(AccessibilityAction(R.drawable.ic_gear, "Settings"))
        info.addAction(AccessibilityAction(R.drawable.ic_close, "Close"))
    }

    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean {
        if (closing) return false
        when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> if (events.isEmpty()) return false else { val ev = events[eventAt(scroll.roundToInt())]; close { onLaunch(ev) } }
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> if (events.size < 2) return false else snapTo(scroll.roundToInt() + 1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> if (events.size < 2) return false else snapTo(scroll.roundToInt() - 1)
            R.drawable.ic_home -> close { onHome() }
            R.drawable.ic_gear -> close { onSettings() }
            R.drawable.ic_close -> close()
            else -> return super.performAccessibilityAction(action, args)
        }
        return true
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
                private var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) {
                    if (cancelled) return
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
        val curRx = arcRx * (0.35f + 0.65f * t)
        val arcCx = hx - side * context.dp(16f)
        val startDeg = if (onRight) 104f else -76f
        val sweepDeg = 152f
        arcRect.set(arcCx - curRx, hy - curR, arcCx + curRx, hy + curR)

        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        // Blød aura-glød langs buen
        p.strokeWidth = context.dp(6f)
        p.color = Ui.withAlpha(Ui.CYAN, (fade * 38).toInt())
        if (events.isNotEmpty()) c.drawArc(arcRect, startDeg, sweepDeg, false, p)   // uden events ville buen gå gennem teksten
        // Skarp 1.6dp lyslinje med blød fade i enderne
        p.strokeWidth = context.dp(1.6f)
        p.color = Color.BLACK
        arcMatrix.setScale(1f, curR.coerceAtLeast(1f)); arcMatrix.postTranslate(0f, hy)
        arcGrad.setLocalMatrix(arcMatrix)
        p.shader = arcGrad; p.alpha = (fade * 255).toInt()
        if (events.isNotEmpty()) c.drawArc(arcRect, startDeg, sweepDeg, false, p)
        p.shader = null

        // 3. Luk-boble i navet + App & Settings satellitter over/under
        drawHubBubble(c, hx, hy)
        drawSatellite(c, hx, hy - satOffsetY * t, icHome, 0xE6262152.toInt(), 0xB38B5CFF.toInt(), fade)
        drawSatellite(c, hx, hy + satOffsetY * t, icGear, 0xE614162C.toInt(), 0x80A096FF.toInt(), fade)

        // 4. Event-orbs langs buen + fokus-kapsel
        hitCount = 0
        capsuleRect.setEmpty()
        if (events.isEmpty()) {
            chipPaint.color = Ui.withAlpha(0x00ECEAF8, (fade * 240).toInt())
            chipPaint.textAlign = if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT
            val x = hx + side * (bubbleDiscPx / 2f + context.dp(26f))
            c.drawText("Everything is hidden from the bubble", x, hy - context.dp(3f), chipPaint)
            c.drawText("Turn events on under Tools in the app", x, hy + context.dp(12f), chipPaint)
            return
        }

        val focusSlot = scroll.roundToInt()
        val mid = scroll + spanShift
        val slots = ceil(mid - halfSpan).toInt()..floor(mid + halfSpan).toInt()

        // Tegn naboer først og fokus-orb sidst (så den altid ligger forrest)
        for (pass in 0..1) {
            for (slot in slots) {
                val i = eventAt(slot)
                val isFocus = (slot == focusSlot)
                if ((pass == 0 && isFocus) || (pass == 1 && !isFocus)) continue

                val delta = slot - scroll
                val deg = delta * SLOT_DEG

                val rad = deg * (PI / 180.0)
                val ox = arcCx + side * curRx * cos(rad).toFloat()
                val oy = hy + curR * sin(rad).toFloat()
                val closeness = (1f - abs(delta)).coerceIn(0f, 1f)
                val edgeFade = ((halfSpan - abs(slot - mid)) / edgeFadeSlots).coerceIn(0f, 1f) * fade
                if (edgeFade <= 0.02f) continue

                val ev = events[i]
                val r = (orbBaseR - context.dp(4f) * (abs(deg) / 84f)) + (focusR - orbBaseR) * closeness
                val drawR = r * (0.5f + 0.5f * t).coerceAtMost(1.08f)

                if (isFocus) {
                    // Glødende aura bag fokus-orb
                    p.style = Paint.Style.FILL
                    p.color = Color.BLACK
                    p.shader = auras[i]; p.alpha = (edgeFade * 255).toInt()
                    c.save(); c.translate(ox, oy); c.scale(drawR * 1.65f, drawR * 1.65f)
                    c.drawCircle(0f, 0f, 1f, p)
                    c.restore()
                    p.shader = null; p.alpha = 255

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
                if (hitCount == hitOrbs.size) continue
                val hit = hitOrbs[hitCount++]
                hit.slot = slot; hit.x = ox; hit.y = oy; hit.r = drawR + context.dp(6f); hit.label.setEmpty()
                if (!isFocus && abs(deg) <= 56f) drawNeighborChip(c, chipBgs[i], ev.name, ox, oy, drawR, edgeFade, hit.label)
            }
        }
    }

    private fun drawHubBubble(c: Canvas, cx: Float, cy: Float) {
        val r = bubbleDiscPx / 2f
        p.style = Paint.Style.FILL; p.shader = null
        p.color = 0x66000000
        c.drawCircle(cx, cy + context.dp(2f), r, p)
        p.color = Color.BLACK
        p.shader = hubGrad
        c.save(); c.translate(cx, cy)
        c.drawCircle(0f, 0f, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f); p.alpha = 200
        c.drawCircle(0f, 0f, r - context.dp(0.75f), p)
        c.restore()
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
        c.save()
        if (onRight) c.scale(-1f, 1f, rect.centerX(), rect.centerY())
        // Fast størrelse i hele pixels, så kortets færdige billede kan genbruges, mens det flytter sig.
        c.translate(rect.left, rect.top)
        bg.setBounds(0, 0, ceil(rect.width() - 0.01f).toInt(), ceil(rect.height() - 0.01f).toInt())
        bg.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        bg.draw(c)
        c.restore()
    }

    // Respektér skriftstørrelsen inden for hjulets faste højde. Hele navnet står også i værktøjslisten.
    private fun wheelText(sp: Float) = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics
    ).coerceAtMost(context.dp(sp * 1.25f))

    private fun drawNeighborChip(c: Canvas, chipBg: Drawable, label: String, ox: Float, oy: Float, orbR: Float, alpha: Float, rect: RectF) {
        val padH = context.dp(9f)
        val chipH = context.dp(CHIP_H_DP)
        val room = (if (onRight) ox else width - ox) - orbR - context.dp(49f)
        val visible = ellipsize(label, chipPaint, room.coerceAtLeast(context.dp(20f)))
        val tw = chipPaint.measureText(visible)
        val cw = tw + padH + context.dp(30f)   // plads til, at baggrunden fader ud efter teksten
        val gap = context.dp(6f)
        val x0 = if (onRight) (ox - orbR - gap - cw).coerceAtLeast(context.dp(4f))
            else (ox + orbR + gap).coerceAtMost(width - context.dp(4f) - cw)
        rect.set(x0, oy - chipH / 2f, x0 + cw, oy + chipH / 2f)
        drawFaded(c, chipBg, rect, alpha)
        chipPaint.color = Ui.withAlpha(0x00ECEAF8, (alpha * 240).toInt())
        chipPaint.setShadowLayer(context.dp(2.5f), 0f, 0f, Ui.withAlpha(0, (alpha * 200).toInt()))
        val fm = chipPaint.fontMetrics
        val tx = if (onRight) rect.right - padH - tw else rect.left + padH
        c.drawText(visible, tx, rect.centerY() - (fm.ascent + fm.descent) / 2f, chipPaint)
        chipPaint.clearShadowLayer()
    }

    private fun drawFocusCapsule(c: Canvas, ev: Event, idx: Int, ox: Float, oy: Float, orbR: Float, alpha: Float) {
        val gap = context.dp(8f)
        // Bred nok til motiv og titel ved siden af hinanden, men aldrig ind over orben på smalle skærme.
        val room = (if (onRight) ox - orbR else width - ox - orbR) - gap - context.dp(10f)
        val maxW = room.coerceIn(context.dp(120f), pillW)
        val x0 = if (onRight) (ox - orbR - gap - maxW).coerceAtLeast(context.dp(10f))
            else (ox + orbR + gap).coerceAtMost(width - context.dp(10f) - maxW)
        val y0 = oy - pillH / 2f
        capsuleRect.set(x0, y0, x0 + maxW, y0 + pillH)

        // Banner + baggrund, der fader ud mod den yderste ende: ingen kant, ingen skygge.
        drawFaded(c, capsuleBgs[idx], capsuleRect, alpha)

        // Titel + undertekst over banneret (skygge giver kontrast).
        val pad = if (bannerW[idx] > 0f) minOf(bannerW[idx] * 0.5f, context.dp(72f)) else context.dp(16f)
        val textW = (maxW - pad - context.dp(16f)).coerceAtLeast(context.dp(40f))
        // Et langt navn skrives lidt mindre, før det klippes.
        val titleSize = wheelText(TITLE_DP)
        textPaint.textSize = titleSize
        val full = textPaint.measureText(ev.name)
        if (full > textW) textPaint.textSize = titleSize * (textW / full * 0.98f).coerceAtLeast(0.9f)
        val title = ellipsize(ev.name, textPaint, textW)
        val sub = ellipsize(ev.tool?.whenToStart ?: "Open guide", subPaint, textW)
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

    // ------------------------------------------------------------------ berøring & drejefysik

    private fun setScroll(v: Float) {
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
    private fun inWheel(x: Float, y: Float): Boolean {
        val home = rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures())?.bottom ?: 0
        return y < height - maxOf(home.toFloat(), context.dp(32f)) &&
            abs(y - hubY) <= arcR + context.dp(30f) && side * (x - hubX) <= arcRx + pillW
    }

    private fun snapTo(slot: Int) {
        spinAnim?.cancel()
        val dist = abs(slot - scroll)
        spinAnim = ValueAnimator.ofFloat(scroll, slot.toFloat()).apply {
            // Et langt kast får lidt mere tid og bremser blødt; et enkelt hak fjedrer på plads.
            duration = (240 + 45 * (dist - 1f).coerceAtLeast(0f)).toLong()
            interpolator = if (dist > 1.5f) DecelerateInterpolator(1.6f) else OvershootInterpolator(0.85f)
            addUpdateListener { setScroll(it.animatedValue as Float) }
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (closing) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                spinAnim?.cancel()
                downX = e.x; downY = e.y; lastY = e.y; dragging = false; moved = false; onWheel = inWheel(e.x, e.y)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(e) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                val dy = e.y - lastY
                lastY = e.y
                val fromX = abs(e.x - downX); val fromY = abs(e.y - downY)
                if (hypot(fromX, fromY) > touchSlop) moved = true
                // Et vandret strøg er Tilbage, ikke en drejning.
                if (!dragging && onWheel && events.size > 1 && fromY > touchSlop && fromY > fromX * 0.6f) dragging = true
                if (dragging) {
                    // Træk op = drej hjulet fremad (næste event glider op i fokus)
                    setScroll(scroll - dy / context.dp(SLOT_DP))
                }
                return true
            }
            // Løftes den første af to fingre, følger hjulet den anden derfra, uden hop.
            MotionEvent.ACTION_POINTER_UP -> { moved = true; if (e.actionIndex == 0) lastY = e.getY(1); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    velocity?.computeCurrentVelocity(1000)
                    // Android overtog strøget (CANCEL): intet kast
                    val vy = if (e.actionMasked == MotionEvent.ACTION_UP) velocity?.yVelocity ?: 0f else 0f
                    velocity?.recycle(); velocity = null
                    // Let inerti baseret på fingerens fart, derefter snap til nærmeste event
                    val throwBy = (vy * 0.14f / context.dp(SLOT_DP)).coerceIn(-MAX_THROW, MAX_THROW)
                    val projected = scroll - throwBy
                    snapTo(projected.roundToInt())
                } else {
                    velocity?.recycle(); velocity = null
                    if (e.actionMasked == MotionEvent.ACTION_UP && !moved) handleTap(e.x, e.y)
                    else snapTo(scroll.roundToInt())   // DOWN kan have stoppet hjulet mellem to pladser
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
        val focusSlot = scroll.roundToInt()
        if (events.isNotEmpty() && capsuleRect.contains(x, y)) {
            val ev = events[eventAt(focusSlot)]
            close { onLaunch(ev) }; return
        }
        // 4. Tryk på en orb (eller dens nabo-chip) — bagfra, så fokus-orben (tegnet øverst) altid vinder.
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

    companion object {
        private const val SLOT_DEG = 26f
        private const val SLOT_DP = 45f       // fingerens vej pr. event = afstanden mellem to orbs på buen
        private const val EDGE_SLOTS = 3.35f  // så langt fra midten er et ikon helt væk
        private const val MAX_THROW = 8f
        private const val PILL_H_DP = 47f
        private const val TITLE_DP = 13f
        private const val CHIP_H_DP = 21f
        private const val CARD_BG = 0xF2181832.toInt()   // samme mørke baggrund som de gamle piller
    }
}
