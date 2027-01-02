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
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bannerCard
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val AURA_ALPHA = 115
private const val ARC_EDGE_COLOR = 0x0033D3EE
private const val ARC_MID_COLOR = 0x00AADFFF
private const val ARC_MID_ALPHA = 170
private const val ARC_MID_STOP = 0.5f
private const val ARC_RADIUS_DP = 100f
private const val ARC_WIDTH_EXTRA_DP = 44f
private const val SATELLITE_OFFSET_DP = 22f
private const val SATELLITE_RADIUS_DP = 15.5f
private const val FOCUS_RADIUS_DP = 22f
private const val ORB_BASE_RADIUS_DP = 16.5f
private const val PILL_WIDTH_DP = 222f
private const val QUARTER_SHIFT_EVENTS = 4
private const val QUARTER_SLOT_SHIFT = 0.25f
private const val EDGE_FADE_FULL_EVENTS = 6
private const val EDGE_FADE_NEAR_END = 0.9f
private const val EDGE_FADE_DEFAULT = 0.5f
private const val HUB_MARGIN_DP = 30f
private const val HUB_ARC_GAP_DP = 26f
private const val SMALL_TEXT_SP = 11f
private const val OPEN_ANIM_MS = 320L
private const val OPEN_OVERSHOOT_TENSION = 1.1f
private const val CLOSE_ANIM_MS = 180L
internal const val BACKDROP_COLOR = 0x00070716
internal const val BACKDROP_ALPHA_MAX = 88
internal const val ARC_MIN_SCALE = 0.35f
internal const val ARC_GROW_SCALE = 0.65f
internal const val ARC_CENTER_OFFSET_DP = 16f
internal const val ARC_RIGHT_START_DEG = 104f
internal const val ARC_LEFT_START_DEG = -76f
internal const val ARC_SWEEP_DEG = 152f
internal const val ARC_GLOW_STROKE_DP = 6f
internal const val ARC_GLOW_ALPHA = 38
internal const val ARC_CORE_STROKE_DP = 1.6f
internal const val WHEEL_OPAQUE_ALPHA = 255
internal const val TEXT_MAX_COLOR = 0x00ECEAF8
internal const val TEXT_MAX_ALPHA = 240
internal const val EMPTY_TEXT_OFFSET_DP = 26f
internal const val EMPTY_TEXT_FIRST_Y_DP = 3f
internal const val EMPTY_TEXT_SECOND_Y_DP = 12f
internal const val HALF_CIRCLE_DEGREES = 180.0
internal const val FADE_VISIBLE_MIN = 0.02f
internal const val ORB_SHRINK_DP = 4f
internal const val ORB_SHRINK_ANGLE_DEG = 84f
internal const val ORB_OPEN_MIN_SCALE = 0.5f
internal const val ORB_OPEN_MAX_SCALE = 1.08f
internal const val FOCUS_AURA_SCALE = 1.65f
internal const val SHADOW_BLACK = 0x00000000
internal const val ORB_SHADOW_ALPHA = 120
internal const val ORB_SHADOW_Y_DP = 2.5f
internal const val FOCUS_ORB_BG = 0x00182438
internal const val NEIGHBOR_ORB_BG = 0x00121428
internal const val ORB_BG_ALPHA = 242
internal const val FOCUS_TINT_ALPHA = 48
internal const val ORB_ICON_SCALE = 0.54f
internal const val ORB_EDGE_STROKE_DP = 1.3f
internal const val ORB_EDGE_ALPHA_FOCUS = 240
internal const val ORB_EDGE_ALPHA = 175
internal const val ORB_HIT_PAD_DP = 6f
internal const val NEIGHBOR_CHIP_MAX_ANGLE = 56f
internal const val HUB_SHADOW_COLOR = 0x66000000
internal const val HUB_EDGE_STROKE_DP = 1.5f
internal const val HUB_EDGE_ALPHA = 200
internal const val HUB_EDGE_INSET_DP = 0.75f
internal const val HUB_CLOSE_SCALE = 0.4f
internal const val SATELLITE_MIN_SCALE = 0.6f
internal const val SATELLITE_GROW_SCALE = 0.4f
internal const val SATELLITE_SHADOW_ALPHA = 100
internal const val SATELLITE_STROKE_DP = 1.2f
internal const val SATELLITE_INSET_DP = 0.6f
internal const val SATELLITE_ICON_SCALE = 0.52f
internal const val DRAWN_BOUNDS_EPSILON = 0.01f
internal const val WHEEL_TEXT_HEIGHT_SCALE = 1.25f
internal const val WHEEL_CHIP_PAD_H_DP = 9f
internal const val CHIP_MAX_ROOM_MARGIN_DP = 49f
internal const val CHIP_MIN_WIDTH_DP = 20f
internal const val CHIP_FADE_WIDTH_DP = 30f
internal const val CHIP_GAP_DP = 6f
internal const val CHIP_SCREEN_MARGIN_DP = 4f
internal const val CHIP_SHADOW_RADIUS_DP = 2.5f
internal const val CHIP_SHADOW_ALPHA = 200
internal const val CAPSULE_GAP_DP = 8f
internal const val CAPSULE_ROOM_GAP_DP = 10f
internal const val CAPSULE_MIN_WIDTH_DP = 120f
internal const val CAPSULE_SCREEN_MARGIN_DP = 10f
internal const val CAPSULE_BANNER_HALF = 0.5f
internal const val CAPSULE_BANNER_PAD_DP = 72f
internal const val CAPSULE_TEXT_PAD_DP = 16f
internal const val CAPSULE_MIN_TEXT_DP = 40f
internal const val TITLE_FIT_SCALE = 0.98f
internal const val TITLE_MIN_SCALE = 0.9f
internal const val TEXT_SHADOW_ALPHA = 220
internal const val TITLE_TEXT_COLOR = 0x00F6F7FF
internal const val TEXT_SHADOW_RADIUS_DP = 3f
internal const val SUBTITLE_ALPHA = 235
internal const val WHEEL_BOTTOM_CLEARANCE_DP = 32f
internal const val WHEEL_HIT_MARGIN_DP = 30f
internal const val SNAP_BASE_MS = 240
internal const val SNAP_PER_SLOT_MS = 45
internal const val SNAP_TENSION_DIST = 1.5f
internal const val SNAP_DECEL_TENSION = 1.6f
internal const val SNAP_OVERSHOOT_TENSION = 0.85f
internal const val DRAG_VERTICAL_BIAS = 0.6f
internal const val VELOCITY_UNITS = 1000
internal const val THROW_VELOCITY_SCALE = 0.14f
internal const val HUB_HIT_SCALE = 0.65f
internal const val SATELLITE_HIT_PAD_DP = 10f

/**
 * Floating Air Arc (1C): en let, rammeløs drejebue langs skærmkanten til 1–20+ tools og guides.
 *
 * - Spillet forbliver synligt bag en ultratynd lysbue med svævende ikon-orbs.
 * - Det valgte event i midten (0°) forstørres og åbner en svævende fokus-kapsel med direkte start.
 * - Træk lodret på hjulet (ikke resten af skærmen, så Androids egne bevægelser går fri) for at dreje hjulet med inerti
 * og haptiske klik; tryk på et nabo-ikon for at
 *   dreje det ind i fokus; tryk på fokus-kapslen (eller midter-orben) for at starte.
 * - Båndet kører i ring: et ikon, der forlader den ene ende af buen, dukker straks op i den anden (men ses aldrig begge
 * steder).
 * - Spejler automatisk til højre skærmkant og holder hele buen inde i sikker zone ved top/bund.
 */
internal const val SLOT_DEG = 26f
internal const val SLOT_DP = 45f       // fingerens vej pr. event = afstanden mellem to orbs på buen
internal const val MAX_THROW = 8f
internal const val TITLE_DP = 13f
internal const val CHIP_H_DP = 21f

// Constructoren bruges fra HelperService og testbænken; signaturen må ikke ændres.
@Suppress("LongParameterList")
@SuppressLint("ViewConstructor")
class OrbitWheelView(
    ctx: Context,
    internal val events: List<Event>,
    initialIndex: Int,
    internal val onRight: Boolean,
    internal val bubbleCx: Float,
    internal val bubbleCy: Float,
    internal val bubbleDiscPx: Float,
    internal val insetTop: Int,
    internal val insetBottom: Int,
    internal val insetSide: Int,
    internal val onLaunch: (Event) -> Unit,
    internal val onHome: () -> Unit,
    internal val onSettings: () -> Unit,
    internal val onDismiss: () -> Unit,
) : View(ctx) {

    internal val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    internal val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val subPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    internal val icClose = ctx.getDrawable(R.drawable.ic_close)!!.mutate().apply { setTint(Color.WHITE) }
    internal val icHome = ctx.getDrawable(R.drawable.ic_home)!!.mutate().apply { setTint(Color.WHITE) }
    internal val icGear = ctx.getDrawable(R.drawable.ic_gear)!!.mutate().apply { setTint(Ui.ON) }
    // Farverne til de to satellitter om navet, og den genbrugte ramme og position til tegningen.
    internal val satHome = SatelliteLook(icHome, 0xE6262152.toInt(), 0xB38B5CFF.toInt())
    internal val satGear = SatelliteLook(icGear, 0xE614162C.toInt(), 0x80A096FF.toInt())
    internal val frame = WheelFrame()
    internal val focusSpot = FocusSpot()
    internal val eventIcons: List<Drawable> = events.map { ev ->
        ctx.getDrawable(ev.icon)!!.mutate().apply { setTint(ev.color) }
    }
    // Samme pille som før hjulet: banneret i fuld højde, ingen ramme, og hele baggrunden fader ud
    // væk fra orben (Ui.bannerCard). Højre skærmkant tegnes spejlvendt, så faden peger væk fra navet.
    internal val capsuleBgs: List<Drawable> = events.map { ev ->
        Ui.bannerCard(ctx, ev.banner, CARD_BG, PILL_H_DP / 2f, fadeStart = 0.24f, fadeEnd = 0.62f,
            bgFadeFrom = 0.62f, bufferWidth = ceil(ctx.dp(PILL_WIDTH_DP)).toInt())
    }
    internal val chipBgs: List<Drawable> by lazy {
        // Skriften er først sat efter init. Reservér plads til hele navnet, selv når det afkortes.
        events.map { ev ->
            val full = chipPaint.measureText(ev.name) + ctx.dp(WHEEL_CHIP_PAD_H_DP + CHIP_FADE_WIDTH_DP)
            Ui.bannerCard(ctx, null, CARD_BG, CHIP_H_DP / 2f, bgFadeFrom = 0.55f, bufferWidth = ceil(full).toInt())
        }
    }
    internal val bannerW: List<Float> = events.map { ev ->
        ev.banner?.let { val b = Ui.bitmap(ctx, it); ctx.dp(PILL_H_DP) * b.width / b.height.toFloat() } ?: 0f
    }
    // Farveovergange laves én gang og flyttes/skaleres med lærredet i stedet for at blive lavet i hvert billede.
    internal val auras = events.map {
        RadialGradient(0f, 0f, 1f, intArrayOf(Ui.withAlpha(it.color, AURA_ALPHA), 0), null, Shader.TileMode.CLAMP)
    }
    internal val hubGrad = (bubbleDiscPx / 2f).let {
        LinearGradient(-it, -it, it, it, Ui.GRAD, null, Shader.TileMode.CLAMP)
    }
    internal val arcGrad = LinearGradient(0f, -1f, 0f, 1f, intArrayOf(
        ARC_EDGE_COLOR,
        Ui.withAlpha(ARC_MID_COLOR, ARC_MID_ALPHA),
        ARC_EDGE_COLOR
    ),
        floatArrayOf(0f, ARC_MID_STOP, 1f), Shader.TileMode.CLAMP)
    internal val arcMatrix = Matrix()

    // Geometri i pixels
    // Oval bue: fladere vandret, så midten ligger tæt på skærmkanten, mens top og bund bliver, hvor de er.
    internal val arcR = ctx.dp(ARC_RADIUS_DP)    // lodret
    // vandret; følger luk-boblens størrelse, så fokus-orben går fri
    internal val arcRx = bubbleDiscPx / 2f + ctx.dp(ARC_WIDTH_EXTRA_DP)
    internal val satOffsetY = bubbleDiscPx / 2f + ctx.dp(SATELLITE_OFFSET_DP)
    internal val satR = ctx.dp(SATELLITE_RADIUS_DP)
    internal val focusR = ctx.dp(FOCUS_RADIUS_DP)
    internal val orbBaseR = ctx.dp(ORB_BASE_RADIUS_DP)
    internal val pillH = ctx.dp(PILL_H_DP)
    internal val pillW = ctx.dp(PILL_WIDTH_DP)
    internal val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    // Tilstand
    internal var openT = 0f
    internal var closing = false
    // Plads på båndet. Den vokser frit i begge retninger; eventAt() oversætter en plads til et event.
    internal var scroll = initialIndex.coerceIn(0, (events.size - 1).coerceAtLeast(0)).toFloat()
    internal var lastTickIdx = scroll.roundToInt()
    internal var openAnim: ValueAnimator? = null
    internal var spinAnim: ValueAnimator? = null

    // Touch / inerti
    internal var downX = 0f
    internal var downY = 0f
    internal var lastY = 0f
    internal var dragging = false
    internal var moved = false       // et strøg er aldrig et tryk
    internal var onWheel = false     // fingeren blev sat på hjulet
    internal var velocity: VelocityTracker? = null

    // Beregnede hit-områder (opdateres i onDraw / layout)
    internal val loc = IntArray(2)
    internal val capsuleRect = RectF()
    internal val arcRect = RectF()
    // Genbruges fra billede til billede; de første [hitCount] gælder.
    internal val hitOrbs = Array(2 * ceil(EDGE_SLOTS).toInt() + 1) { HitOrb() }
    internal var hitCount = 0

    internal class HitOrb { var slot = 0; var x = 0f; var y = 0f; var r = 0f; var orbR = 0f; val label = RectF() }

    internal fun eventAt(slot: Int) = slot.mod(events.size)

    // Buen viser højst én omgang, så intet event ses to steder: når et ikon toner ud i den ene ende, toner
    // det frem i den anden. Ved 2 og 4 events ligger det bageste ikon lige på skellet; vinduet rykkes
    // derfor en kvart plads, så det altid vises nederst i stedet for slet ikke.
    internal val halfSpan = minOf(EDGE_SLOTS, events.size / 2f)
    internal val spanShift = if (events.size == 2 || events.size == QUARTER_SHIFT_EVENTS) QUARTER_SLOT_SHIFT else 0f
    internal val edgeFadeSlots = when {
        events.size >= EDGE_FADE_FULL_EVENTS -> EDGE_FADE_NEAR_END
        spanShift > 0f -> QUARTER_SLOT_SHIFT
        else -> EDGE_FADE_DEFAULT
    }

    internal val side get() = if (onRight) -1f else 1f
    internal val localBubbleCx get() = bubbleCx - loc[0]
    internal val localBubbleCy get() = bubbleCy - loc[1]
    internal val hubX get() = if (onRight) width - insetSide - context.dp(HUB_MARGIN_DP) else
        insetSide + context.dp(HUB_MARGIN_DP)
    internal val hubY: Float get() {
        val margin = arcR + context.dp(HUB_ARC_GAP_DP)
        val lo = insetTop + margin
        val hi = (height - insetBottom - margin).coerceAtLeast(lo)
        return localBubbleCy.coerceIn(lo, hi)
    }

    init {
        textPaint.typeface = Ui.HEAVY
        textPaint.textSize = wheelText(TITLE_DP)
        subPaint.textSize = wheelText(SMALL_TEXT_SP)
        chipPaint.typeface = Ui.BOLD
        chipPaint.textSize = wheelText(SMALL_TEXT_SP)
        isFocusable = true
        contentDescription = if (events.isEmpty()) "Everything is hidden from the bubble. Turn events on under " +
            "Tools in the app"
            else "Events"
        sayFocus()
    }

    // ------------------------------------------------------------------ skærmlæser
    // Hjulet er ét felt, der kan skydes frem og tilbage som en skyder; et dobbelttryk starter eventet i midten.

    internal fun sayFocus() { if (events.isNotEmpty()) stateDescription = events[eventAt(lastTickIdx)].name }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (events.isNotEmpty()) {
            info.className = android.widget.SeekBar::class.java.name
            info.isClickable = true
            info.addAction(
                AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_CLICK,
                    if (events[eventAt(lastTickIdx)].tool != null) "start" else "open guide"
                )
            )
        }
        if (events.size > 1) {
            info.isScrollable = true
            info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
        // Egne handlinger skal have et ressource-id; ikonernes er entydige.
        info.addAction(AccessibilityAction(R.drawable.ic_home, "Open the app"))
        info.addAction(AccessibilityAction(R.drawable.ic_gear, "Settings"))
        info.addAction(AccessibilityAction(R.drawable.ic_close, "Close"))
    }

    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean {
        if (closing) return false
        return when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> if (events.isEmpty()) false else {
                val ev = events[eventAt(scroll.roundToInt())]
                close { onLaunch(ev) }
                true
            }
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ->
                if (events.size < 2) false else { snapTo(scroll.roundToInt() + 1); true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ->
                if (events.size < 2) false else { snapTo(scroll.roundToInt() - 1); true }
            R.drawable.ic_home -> { close { onHome() }; true }
            R.drawable.ic_gear -> { close { onSettings() }; true }
            R.drawable.ic_close -> { close(); true }
            else -> super.performAccessibilityAction(action, args)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        openAnim?.cancel()
        openAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = OPEN_ANIM_MS
            interpolator = OvershootInterpolator(OPEN_OVERSHOOT_TENSION)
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
            duration = CLOSE_ANIM_MS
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

    // Tegningen ligger i OrbitWheelDraw.kt og OrbitWheelChrome.kt.
    override fun onDraw(c: Canvas) { drawWheel(c) }


    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (closing) return true
        return when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> touchDown(e)
            MotionEvent.ACTION_MOVE -> touchMove(e)
            // Løftes den første af to fingre, følger hjulet den anden derfra, uden hop.
            MotionEvent.ACTION_POINTER_UP -> touchPointerUp(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchUp(e)
            else -> super.onTouchEvent(e)
        }
    }


    companion object {
        private const val EDGE_SLOTS = 3.35f  // så langt fra midten er et ikon helt væk
        private const val PILL_H_DP = 47f
        private const val CARD_BG = 0xF2181832.toInt()   // samme mørke baggrund som de gamle piller
    }
}
