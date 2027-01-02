package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.Button
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import kotlin.math.sin

private const val DISC_DIAMETER_DP = 52f
private const val BUBBLE_PAD_DP = 8f
private const val BUSY_SPIN_DURATION_MS = 2400L
private const val PULSE_WAVE_HALF = 0.5
private const val RING_STROKE_DP = 1.5f
private const val RING_ALPHA_MAX = 150
private const val RING_ALPHA_RANGE = 100
private const val RING_GROW_DP = 3f
private const val IDLE_HIGHLIGHT_OFFSET_X = 0.3f
private const val IDLE_HIGHLIGHT_OFFSET_Y = 0.44f
private const val IDLE_HIGHLIGHT_RADIUS = 1.4f
private const val DROP_SHADOW_COLOR = 0x66000000
private const val EDGE_STROKE_DP = 1.5f
private const val EDGE_ALPHA = 180
private const val EDGE_INSET_DP = 0.75f
private const val IDLE_LOGO_SCALE = 0.58f
private const val OPEN_CROSS_SCALE = 0.4f
private const val BUSY_STROKE_DP = 2.5f
private const val BUSY_TRACK_SCALE = 0.38f
private const val BUSY_ARC_TURNS = 3
private const val BADGE_RADIUS_DP = 10f
private const val BADGE_CENTER_SCALE = 0.72f
private const val BADGE_ICON_SCALE = 0.62f
private const val BADGE_RING_STROKE_DP = 1f
private const val BADGE_RING_ALPHA = 0xCC
private const val BADGE_RING_INSET_DP = 0.5f

/** Skærmlæseren siger, hvad et tryk på boblen gør lige nu. Selve trykket er klik-lytteren fra HelperService. */
private class BubbleVoice(private val says: () -> String) : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = Button::class.java.name
        info.contentDescription = says()
    }
}

/** Hovedboblen. Tegnes selv, så tilstandene (hvile, åben, arbejder, kører) kan animeres. */
class BubbleView(ctx: Context) : View(ctx) {
    enum class Mode { IDLE, OPEN, BUSY, ACTIVE }

    var mode = Mode.IDLE
        set(v) { field = v; invalidate(); syncAnim() }
    var discPx = ctx.dp(DISC_DIAMETER_DP)
        set(v) { field = v; requestLayout(); invalidate() }
    val pad = ctx.dp(BUBBLE_PAD_DP)

    private val logo = ctx.getDrawable(R.drawable.logo)!!
    private val cross = ctx.getDrawable(R.drawable.ic_close)!!.mutate().apply { setTint(Color.WHITE) }
    private var badgeName = ""
    private var badgeColor = 0xFF3FE0C5.toInt()
    private var badgeIcon = ctx.getDrawable(R.drawable.ic_lucky)!!.mutate().apply { setTint(badgeColor) }

    init {
        accessibilityDelegate = BubbleVoice {
            when (mode) {
                Mode.IDLE -> "Souls Helper, open tools"
                Mode.OPEN -> "Souls Helper, close tools"
                Mode.BUSY, Mode.ACTIVE -> "Stop $badgeName"
            }
        }
    }

    /**
     * Rådet i ord til skærmlæsere; null når der intet er at gøre. Forslagskortet slipper tryk igennem til spillet, og
     * sådan et vindue viser Android ikke til skærmlæsere. Boblen kan altid findes. Samme råd igen læses ikke op.
     */
    fun say(advice: String?) {
        if (advice == stateDescription) return
        // Slukkes først, så det ikke læses op, at rådet er væk.
        accessibilityLiveRegion = if (advice == null) ACCESSIBILITY_LIVE_REGION_NONE
            else ACCESSIBILITY_LIVE_REGION_POLITE
        stateDescription = advice
    }

    /** Det lille mærke viser det kørende værktøjs ikon. */
    fun setBadge(ev: Event) {
        badgeName = ev.name
        badgeColor = ev.color
        badgeIcon = context.getDrawable(ev.icon)!!.mutate().apply { setTint(ev.color) }
        invalidate()
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var phase = 0f
    private var anim: ValueAnimator? = null
    private val noBack = android.graphics.Rect()
    private var gradW = -1; private var gradH = -1; private var gradR = -1f
    private var fillGrad: LinearGradient? = null
    private var idleGrad: RadialGradient? = null

    override fun onMeasure(w: Int, h: Int) {
        val s = (discPx + 2 * pad).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Undgå at Androids kant-tilbage-gestus fanger fingeren, når brugeren trækker i boblen.
        val sameSize = noBack.width() == width && noBack.height() == height
        if (width == 0 || height == 0 || sameSize) return
        noBack.set(0, 0, width, height)
        systemGestureExclusionRects = listOf(noBack)
    }

    private fun syncAnim() {
        val need = mode == Mode.BUSY || mode == Mode.ACTIVE
        if (need && anim == null) {
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = BUSY_SPIN_DURATION_MS; repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
                start()
                if (!isShown) pause()
            }
        } else if (!need) { anim?.cancel(); anim = null }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); syncAnim() }
    override fun onDetachedFromWindow() { anim?.cancel(); anim = null; super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); anim.run(v) }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = discPx / 2f
        val filled = mode != Mode.IDLE
        p.style = Paint.Style.FILL; p.shader = null

        if (mode == Mode.ACTIVE) {   // åndende ring
            val k = (sin(phase * 2 * Math.PI) * PULSE_WAVE_HALF + PULSE_WAVE_HALF).toFloat()
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(RING_STROKE_DP)
            p.color = Ui.withAlpha(Ui.CYAN, (RING_ALPHA_MAX - RING_ALPHA_RANGE * k).toInt())
            c.drawCircle(cx, cy, r + context.dp(RING_GROW_DP) + context.dp(RING_GROW_DP) * k, p)
            p.style = Paint.Style.FILL
        }
        ensureGradients(cx, cy, r)
        // Skygge
        p.color = DROP_SHADOW_COLOR
        c.drawCircle(cx, cy + context.dp(2f), r, p)
        // Skive (alfa nulstilles: en shader arver ellers skyggens gennemsigtighed)
        p.color = Color.BLACK
        p.shader = if (filled) fillGrad else idleGrad
        c.drawCircle(cx, cy, r, p)
        // Kant
        p.shader = fillGrad
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(EDGE_STROKE_DP); p.alpha = EDGE_ALPHA
        c.drawCircle(cx, cy, r - context.dp(EDGE_INSET_DP), p)
        p.shader = null; p.alpha = OPAQUE_ALPHA; p.style = Paint.Style.FILL

        drawModeGlyph(c, cx, cy, r)
    }

    /** Gradienterne til skiven og hvile-gløden bygges kun om, når størrelsen ændrer sig. */
    private fun ensureGradients(cx: Float, cy: Float, r: Float) {
        if (gradW == width && gradH == height && gradR == r) return
        gradW = width; gradH = height; gradR = r
        fillGrad = LinearGradient(cx - r, cy - r, cx + r, cy + r, Ui.GRAD, null, Shader.TileMode.CLAMP)
        idleGrad = RadialGradient(
            cx - r * IDLE_HIGHLIGHT_OFFSET_X,
            cy - r * IDLE_HIGHLIGHT_OFFSET_Y,
            r * IDLE_HIGHLIGHT_RADIUS,
            0xFF2A2850.toInt(),
            0xFF121126.toInt(),
            Shader.TileMode.CLAMP
        )
    }

    /** Tegningen indeni skiven for tilstanden, og det lille værktøjsmærke når boblen er aktiv. */
    private fun drawModeGlyph(c: Canvas, cx: Float, cy: Float, r: Float) {
        when (mode) {
            Mode.IDLE -> {
                val s = (r * IDLE_LOGO_SCALE).toInt()
                logo.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
                logo.draw(c)
            }
            Mode.OPEN, Mode.ACTIVE -> {
                val s = (r * OPEN_CROSS_SCALE).toInt()
                cross.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
                cross.draw(c)
            }
            Mode.BUSY -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(BUSY_STROKE_DP); p.strokeCap = Paint.Cap.ROUND
                val s = r * BUSY_TRACK_SCALE
                p.color = WHITE_TRACK_COLOR; c.drawCircle(cx, cy, s, p)
                p.color = Color.WHITE
                c.drawArc(cx - s, cy - s, cx + s, cy + s, phase * FULL_CIRCLE_DEGREES * BUSY_ARC_TURNS,
                    ARC_SWEEP_DEGREES, false, p)
                p.style = Paint.Style.FILL
            }
        }
        if (mode == Mode.ACTIVE) {   // lille mærke med værktøjets ikon
            val br = context.dp(BADGE_RADIUS_DP)
            val bx = cx + r * BADGE_CENTER_SCALE
            val by = cy + r * BADGE_CENTER_SCALE
            p.color = Ui.BG; c.drawCircle(bx, by, br + context.dp(2f), p)
            val s = (br * BADGE_ICON_SCALE).toInt()
            badgeIcon.setBounds((bx - s).toInt(), (by - s).toInt(), (bx + s).toInt(), (by + s).toInt())
            badgeIcon.draw(c)
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(BADGE_RING_STROKE_DP)
            p.color = Ui.withAlpha(badgeColor, BADGE_RING_ALPHA)
            c.drawCircle(bx, by, br - context.dp(BADGE_RING_INSET_DP), p)
            p.style = Paint.Style.FILL
        }
    }
}
