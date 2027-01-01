package dev.grumb13.soulshelper.bubble

import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.Bingo
import android.graphics.PointF
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.PetGrid
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.Shape
import dev.grumb13.soulshelper.game.Suggestion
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
private const val OPAQUE_ALPHA = 255
private const val IDLE_LOGO_SCALE = 0.58f
private const val OPEN_CROSS_SCALE = 0.4f
private const val BUSY_STROKE_DP = 2.5f
private const val BUSY_TRACK_SCALE = 0.38f
private const val WHITE_TRACK_COLOR = 0x40FFFFFF
private const val FULL_CIRCLE_DEGREES = 360f
private const val BUSY_ARC_TURNS = 3
private const val ARC_SWEEP_DEGREES = 100f
private const val BADGE_RADIUS_DP = 10f
private const val BADGE_CENTER_SCALE = 0.72f
private const val BADGE_ICON_SCALE = 0.62f
private const val BADGE_RING_STROKE_DP = 1f
private const val BADGE_RING_ALPHA = 0xCC
private const val BADGE_RING_INSET_DP = 0.5f
private const val MARK_ANIM_MS = 1400L
private const val SWEET_MARK_RADIUS = 5f
private const val SWEET_LINE_GAP_DP = 14f
private const val SWEET_OUTER_STROKE_DP = 6f
private const val SWEET_INNER_STROKE_DP = 3f
private const val SHADOW_DARK_COLOR = 0x990B0B1A.toInt()
private const val HERO_CORNER_SCALE = 0.08f
private const val HERO_GLOW_GROW_DP = 3f
private const val HERO_GLOW_STROKE_DP = 8f
private const val HERO_GLOW_ALPHA = 70
private const val HERO_STROKE_DP = 3f
private const val HERO_GUESS_COLOR = 0xFFFFB45C.toInt()
private const val HERO_GUESS_BADGE_RADIUS_DP = 13f
private const val BADGE_SHADOW_COLOR = 0xE60B0B1A.toInt()
private const val BADGE_HALO_DP = 1.5f
private const val BADGE_TEXT_COLOR = 0xFF0B0B1A.toInt()
private const val HERO_GUESS_TEXT_SCALE = 1.4f
private const val HERO_DASH_ON_DP = 9f
private const val HERO_DASH_OFF_DP = 7f
private const val CALIB_ANIM_MS = 1000L
private const val CALIB_STROKE_DP = 1.5f
private const val TILE_FADE_IN_END = 0.2f
private const val TILE_FADE_OUT_START = 0.6f
private const val TILE_FADE_OUT_SPAN = 0.4f
private const val TILE_ALPHA_MAX = 230
private const val TILE_CORNER_SCALE = 0.22f
private const val BINGO_MARK_RADIUS = 7f
private const val PET_CARD_CORNER_RADIUS = 8f
private const val PET_HOT_STROKE_DP = 3.5f
private const val PET_DIM_ALPHA = 150
private const val PET_HOT_BADGE_RADIUS = 15f
private const val PET_BADGE_RADIUS = 12f
private const val PET_BADGE_CENTER_SCALE = 0.9f
private const val PET_BADGE_TEXT_SCALE = 1.35f
private const val CALIB_SWEEP_SPEED = 1.6f
private const val CALIB_STAGGER_STEP = 0.06f
private const val CALIB_PEAK_POS = 0.3f
private const val CALIB_FADE_SPAN = 0.7f
private const val CALIB_ALPHA_MAX = 220
private const val CALIB_SCAN_END = 0.65f
private const val CALIB_SCAN_FADE = 0.8f
private const val CALIB_CORNER_LEN_DP = 18f
private const val CALIB_CORNER_OFFSET_DP = 4f
private const val CORNER_STROKE_DP = 2.5f
private const val REF_HOLD_X = 191f
private const val REF_HOLD_Y = 928f
private const val HOLD_RING_RADIUS = 17f
private const val HOLD_STROKE_DP = 2.5f
private const val REF_HOLD_LEFT = 100f
private const val REF_HOLD_TOP = 890f
private const val REF_HOLD_RIGHT = 175f
private const val REF_HOLD_BOTTOM = 966f
private const val HOLD_RECT_CORNER_RADIUS = 14f
private const val REF_HOLD_CENTER_X = 137f
private const val TAP_DOT_RADIUS_DP = 9f
private const val TAP_DOT_HALO_DP = 3f
private const val TAP_DOT_PULSE_RADIUS_DP = 6f
private const val TAP_DOT_PULSE_BASE = 0.7f
private const val RING_STROKE_DP_HOLD = 2.5f
private const val RING_FADE_ALPHA = 200
private const val RING_PULSE_RADIUS_DP = 5f
private const val HINT_LABEL_TEXT_SIZE = 10f
private const val HINT_LABEL_LETTER_SPACING = 0.08f
private const val HINT_TITLE_TEXT_SIZE = 14f
private const val HINT_SUBTITLE_TEXT_SIZE = 12f
private const val HINT_MIN_HEIGHT_DP = 56
private const val HINT_PAD_H_DP = 10
private const val HINT_PAD_V_DP = 8
private const val HINT_TILE_SIZE_DP = 36
private const val WRAP_CONTENT = -2
private const val HINT_ELEVATION_DP = 6f
private const val HINT_CORNER_RADIUS = 18f
private const val HINT_ERROR_BORDER = 0x73FF7A8A
private const val HINT_ERROR_TILE_BG = 0x29FF7A8A
private const val HINT_TILE_RADIUS = 11f
private const val HINT_ALERT_ICON_SIZE = 22
private const val HINT_SHAPE_ICON_SIZE = 20
private const val HINT_CHECK_ICON_SIZE = 18
private const val CLOSE_ICON_SIZE = 40
private const val CLOSE_PAD_DP = 11
private const val PICK_HEIGHT_DP = 56
private const val PICK_GAP_DP = 6
private const val PICK_PAD_DP = 4
private const val PICK_SELECTED_BG = 0x12FFFFFF
private const val PICK_CORNER_RADIUS = 11f
private const val SPINNER_STROKE_DP = 2.5f
private const val SPINNER_DURATION_MS = 800L
private const val SPINNER_SIZE_DP = 20
private const val MINI_SHAPE_SIZE_DP = 26
private const val MINI_SHAPE_CELL_DP = 8f
private const val MINI_SHAPE_STEP_DP = 9f
private const val GAIN_TEXT_SIZE = 15f
private const val GAIN_TEXT_PAD_DP = 4

/** En skjult visning skal ikke tegne 60 gange i sekundet. */
private fun ValueAnimator?.run(visible: Boolean) { if (visible) this?.resume() else this?.pause() }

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

/** Det gennemsigtige lag over spillet: kalibreringsmarkører og forslaget, i skærmkoordinater. */
// De offentlige show*/clear-metoder kaldes fra HelperService og kan ikke flyttes; de private tegnefunktioner
// deler Paint og animationstilstand med onDraw, så de hører til samme klasse.
@Suppress("TooManyFunctions")
class MarkView(ctx: Context) : View(ctx) {
    private var grid: BoardGrid? = null
    private var ox = 0f
    private var oy = 0f
    private var sug: Suggestion? = null
    private var calibrating = false
    private var t = 0f
    private var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loc = IntArray(2)

    /** Eksemplet i appen: koordinaterne er viewets egne, ikke skærmens. */
    var local = false

    private var petGrid: PetGrid? = null
    private var pets: PetMemory.State? = null

    /** Pet Memory: samme tal og farve på to kort = et par. */
    fun showPets(g: PetGrid, ox: Float, oy: Float, st: PetMemory.State) {
        clear()
        petGrid = g; pets = st; this.ox = ox; this.oy = oy
    }

    private var bingoGrid: BingoGrid? = null
    private var bingoCell = 0

    /** Magic Bingo: feltet, der skal åbnes. */
    fun showBingo(g: BingoGrid, ox: Float, oy: Float, cell: Int) {
        clear()
        bingoGrid = g; bingoCell = cell; this.ox = ox; this.oy = oy
        startAnim(MARK_ANIM_MS, true)
    }

    private var mimicGrid: MimicGrid? = null
    private var mimicCell = 0

    /** Mimic Capture: feltet, der skal bombes. */
    fun showMimic(g: MimicGrid, ox: Float, oy: Float, cell: Int) {
        clear()
        mimicGrid = g; mimicCell = cell; this.ox = ox; this.oy = oy
        startAnim(MARK_ANIM_MS, true)
    }

    private var sweetGrid: SweetGiftGrid? = null
    private var sweetSwap = SweetGift.Swap(0, 0)

    /** Sweet Gift: de to felter, der skal bytte plads. */
    fun showSweet(g: SweetGiftGrid, ox: Float, oy: Float, swap: SweetGift.Swap) {
        clear()
        sweetGrid = g; sweetSwap = swap; this.ox = ox; this.oy = oy
        startAnim(MARK_ANIM_MS, true)
    }

    private fun drawSweet(c: Canvas, g: SweetGiftGrid) {
        val ax = g.x(sweetSwap.from); val ay = g.y(sweetSwap.from)
        val bx = g.x(sweetSwap.to); val by = g.y(sweetSwap.to)
        tileMark(c, ax, ay, g.half, SWEET_MARK_RADIUS * g.scale)
        tileMark(c, bx, by, g.half, SWEET_MARK_RADIUS * g.scale)
        // Stregen går fra prik til prik, så parret også ses, når felterne ligger langt fra hinanden.
        val d = kotlin.math.hypot(bx - ax, by - ay)
        if (d > 0f) {
            val ux = (bx - ax) / d; val uy = (by - ay) / d; val gap = context.dp(SWEET_LINE_GAP_DP)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
            for (k in 0..1) {
                p.strokeWidth = context.dp(if (k == 0) SWEET_OUTER_STROKE_DP else SWEET_INNER_STROKE_DP)
                p.color = if (k == 0) SHADOW_DARK_COLOR else Color.WHITE
                c.drawLine(ax + ux * gap, ay + uy * gap, bx - ux * gap, by - uy * gap, p)
            }
        }
        tapDot(c, ax, ay); tapDot(c, bx, by)
    }

    private var hero: android.graphics.RectF? = null
    private var heroSure = true

    /** Find a Hero: kortet med helten. Midten holdes fri, for mærket kommer med på optagelsen. */
    fun showHero(card: android.graphics.RectF, sure: Boolean) {
        clear()
        hero = card; heroSure = sure; ox = 0f; oy = 0f
        if (sure) startAnim(MARK_ANIM_MS, true)
    }

    private fun drawHero(c: Canvas, r: android.graphics.RectF) {
        if (!heroSure) { drawHeroGuess(c, r); return }
        val col = Ui.CYAN
        val rad = r.width() * HERO_CORNER_SCALE
        val grow = context.dp(HERO_GLOW_GROW_DP) + context.dp(HERO_GLOW_GROW_DP) * sin(t * Math.PI.toFloat())
        p.shader = null; p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(HERO_GLOW_STROKE_DP); p.color = Ui.withAlpha(col, HERO_GLOW_ALPHA)
        c.drawRoundRect(r.left - grow, r.top - grow, r.right + grow, r.bottom + grow, rad, rad, p)
        p.strokeWidth = context.dp(HERO_STROKE_DP); p.color = col
        c.drawRoundRect(r, rad, rad, p)
    }

    /** Et gæt må ikke ligne et svar: stiplet, stille ramme og et spørgsmålstegn i hjørnet. */
    private fun drawHeroGuess(c: Canvas, r: android.graphics.RectF) {
        val col = HERO_GUESS_COLOR; val rad = r.width() * HERO_CORNER_SCALE
        p.shader = null; p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(HERO_STROKE_DP); p.color = col; p.pathEffect = heroDash
        c.drawRoundRect(r, rad, rad, p)
        p.pathEffect = null
        val br = context.dp(HERO_GUESS_BADGE_RADIUS_DP)
        p.style = Paint.Style.FILL
        p.color = BADGE_SHADOW_COLOR; c.drawCircle(r.left, r.top, br + context.dp(BADGE_HALO_DP), p)
        p.color = col; c.drawCircle(r.left, r.top, br, p)
        p.color = BADGE_TEXT_COLOR; p.textAlign = Paint.Align.CENTER
        p.typeface = Ui.HEAVY; p.textSize = br * HERO_GUESS_TEXT_SCALE
        c.drawText("?", r.left, r.top - (p.ascent() + p.descent()) / 2, p)
    }
    private val heroDash =
        android.graphics.DashPathEffect(floatArrayOf(ctx.dp(HERO_DASH_ON_DP), ctx.dp(HERO_DASH_OFF_DP)), 0f)

    private var tiles: List<PointF>? = null
    private var tileW = 0f
    private var tileH = 0f

    /** Kalibreringen af Magic Bingo og Mimic Capture: et kort omrids af hvert målt felt. */
    fun showCalibration(g: BingoGrid, ox: Float, oy: Float) =
        showTiles(CalibrationTiles(
            List(Bingo.CELLS) { PointF(g.x(it), g.y(it)) }, g.half, g.half, hex = false, ox = ox, oy = oy))

    fun showCalibration(g: SweetGiftGrid, ox: Float, oy: Float) =
        showTiles(CalibrationTiles(
            List(SweetGift.CELLS) { PointF(g.x(it), g.y(it)) }, g.half, g.half, hex = false, ox = ox, oy = oy))

    fun showCalibration(g: MimicGrid, ox: Float, oy: Float) =
        showTiles(CalibrationTiles(
            List(Mimic.CELLS) {
                PointF(g.x(it), g.y(it))
            }, MimicGrid.HALF_W * g.scale, MimicGrid.HALF_H * g.scale, hex = true, ox = ox, oy = oy))

    /** Felterne i en kalibrering: midtpunkter, halv størrelse, om de er sekskanter, og placeringen på skærmen. */
    private class CalibrationTiles(
        val at: List<PointF>, val w: Float, val h: Float, val hex: Boolean, val ox: Float, val oy: Float
    )

    private fun showTiles(t: CalibrationTiles) {
        clear()
        tiles = t.at; tileW = t.w; tileH = t.h; hexTiles = t.hex; this.ox = t.ox; this.oy = t.oy
        startAnim(CALIB_ANIM_MS, false)
    }
    private var hexTiles = false

    private fun drawTiles(c: Canvas, at: List<PointF>) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(CALIB_STROKE_DP)
        val a = if (t < TILE_FADE_IN_END) t / TILE_FADE_IN_END else
            if (t < TILE_FADE_OUT_START) 1f else (1f - t) / TILE_FADE_OUT_SPAN
        p.color = Ui.withAlpha(Ui.CYAN, (a * TILE_ALPHA_MAX).toInt())
        for (o in at) if (hexTiles) { hexagon(o.x, o.y, tileW, tileH); c.drawPath(hex, p) }
        else c.drawRoundRect(o.x - tileW, o.y - tileH, o.x + tileW, o.y + tileH,
            tileW * TILE_CORNER_SCALE, tileW * TILE_CORNER_SCALE, p)
    }

    private fun hexagon(x: Float, y: Float, w: Float, h: Float) {
        hex.rewind()
        hex.moveTo(x - w, y); hex.lineTo(x - w / 2, y - h); hex.lineTo(x + w / 2, y - h)
        hex.lineTo(x + w, y); hex.lineTo(x + w / 2, y + h); hex.lineTo(x - w / 2, y + h); hex.close()
    }

    fun clear() {
        hero = null
        tiles = null
        sweetGrid = null
        mimicGrid = null
        bingoGrid = null
        petGrid = null
        pets = null
        grid = null
        sug = null
        calibrating = false
        stopAnim()
        invalidate()
    }

    fun showCalibration(g: BoardGrid, ox: Float, oy: Float) {
        clear()
        grid = g; this.ox = ox; this.oy = oy; calibrating = true
        startAnim(CALIB_ANIM_MS, false)
    }

    fun showSuggestion(g: BoardGrid, ox: Float, oy: Float, s: Suggestion?) {
        clear()
        grid = g; this.ox = ox; this.oy = oy; sug = s; calibrating = false
        // Kun prikken/felterne pulserer; "færdig" og "ingen blok" tegner intet, så ingen 60 fps-animation.
        if (s is Suggestion.Place || s is Suggestion.PutInHold) startAnim(MARK_ANIM_MS, true) else {
            stopAnim(); invalidate()
        }
    }

    private fun startAnim(ms: Long, loop: Boolean) {
        stopAnim()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms; interpolator = LinearInterpolator()
            if (loop) repeatCount = ValueAnimator.INFINITE
            // En kalibrering er kun et glimt: ryd den til sidst, så hjørnerne ikke bliver stående.
            addUpdateListener {
                t = it.animatedValue as Float
                if (!loop && t >= 1f) { tiles = null; if (calibrating) { calibrating = false; grid = null } }
                invalidate()
            }
            start()
            if (!isShown) pause()
        }
    }

    private fun stopAnim() { anim?.cancel(); anim = null }
    override fun onDetachedFromWindow() { stopAnim(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); anim.run(v) }

    override fun onDraw(c: Canvas) {
        val pg = petGrid
        val g = grid
        val bg = bingoGrid
        val mg = mimicGrid
        val ts = tiles
        val hr = hero
        val sg = sweetGrid
        if (nothingToDraw()) return
        if (!local) getLocationOnScreen(loc)
        c.save()
        c.translate(ox - loc[0], oy - loc[1])
        if (hr != null) drawHero(c, hr)
        else if (ts != null) drawTiles(c, ts)
            else if (sg != null) drawSweet(c, sg)
                else if (mg != null) drawMimic(c, mg)
                    else if (bg != null) drawBingo(c, bg)
                        else if (pg != null) drawPets(c, pg)
                            else if (g == null) Unit
                                else if (calibrating) drawCalibration(c, g) else drawSuggestion(c, g)
        c.restore()
    }

    /** Sandt når intet er sat til visning; delt i tre dele, så betingelsen er til at læse. */
    private fun nothingToDraw(): Boolean = noSmallGrids() && noMarks() && mimicGrid == null

    private fun noSmallGrids(): Boolean = petGrid == null && grid == null && bingoGrid == null

    private fun noMarks(): Boolean = hero == null && tiles == null && sweetGrid == null

    private fun drawBingo(c: Canvas, g: BingoGrid) {
        val x = g.x(bingoCell); val y = g.y(bingoCell); val h = g.half
        tileMark(c, x, y, h, BINGO_MARK_RADIUS * g.scale)
        tapDot(c, x, y)
    }

    private fun drawMimic(c: Canvas, g: MimicGrid) {
        val x = g.x(mimicCell)
        val y = g.y(mimicCell)
        val w = MimicGrid.HALF_W * g.scale
        val h = MimicGrid.HALF_H * g.scale
        if (mimicGradW != w || mimicGradH != h) {
            mimicGradW = w; mimicGradH = h
            mimicGrad = LinearGradient(-w, -h, w, h, MARK_GRAD, null, Shader.TileMode.CLAMP)
        }
        hexagon(0f, 0f, w, h)
        c.save()
        c.translate(x, y)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        p.shader = mimicGrad
        c.drawPath(hex, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2f); p.color = 0xE6AAEBFF.toInt()
        c.drawPath(hex, p)
        c.restore()
        tapDot(c, x, y)
    }
    private val hex = android.graphics.Path()
    private val calibRect = RectF()
    private var tileGradH = -1f
    private var tileGrad: LinearGradient? = null
    private var mimicGradW = -1f; private var mimicGradH = -1f
    private var mimicGrad: LinearGradient? = null

    private fun drawPets(c: Canvas, g: PetGrid) {
        val st = pets ?: return
        val hw = g.cardW / 2; val hh = g.cardH / 2; val rad = PET_CARD_CORNER_RADIUS * g.scale
        val play = st.phase == PetMemory.Phase.PLAY
        for (i in 0 until PetGrid.CARDS) {
            val n = st.pair[i]
            if (n < 0 || i in st.done) continue
            val x = g.x(i); val y = g.y(i); val col = PET_COLORS[n % PET_COLORS.size]
            // Er det ene kort vendt, fremhæves kun makkeren.
            val hot = play && (if (st.partner >= 0) i == st.partner else n == st.next)
            p.shader = null; p.style = Paint.Style.STROKE
            p.strokeWidth = context.dp(if (hot) PET_HOT_STROKE_DP else 2f)
            p.color = Ui.withAlpha(col, if (hot || !play) OPAQUE_ALPHA else PET_DIM_ALPHA)
            c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, rad, rad, p)
            // Tallet sidder i hjørnet, så motivet stadig kan ses.
            val br = (if (hot) PET_HOT_BADGE_RADIUS else PET_BADGE_RADIUS) * g.scale
            val bx = x - hw + br * PET_BADGE_CENTER_SCALE; val by = y - hh + br * PET_BADGE_CENTER_SCALE
            p.style = Paint.Style.FILL
            p.color = BADGE_SHADOW_COLOR; c.drawCircle(bx, by, br + context.dp(BADGE_HALO_DP), p)
            p.color = col; c.drawCircle(bx, by, br, p)
            p.color = BADGE_TEXT_COLOR
            p.textAlign = Paint.Align.CENTER
            p.typeface = Ui.HEAVY
            p.textSize = br * PET_BADGE_TEXT_SCALE
            c.drawText("${n + 1}", bx, by - (p.ascent() + p.descent()) / 2, p)
        }
    }

    private companion object {
        /** Seks tydeligt forskellige farver; tallet gælder også uden farvesyn. */
        val PET_COLORS = intArrayOf(
            0xFFFFD65C.toInt(),
            0xFF33D3EE.toInt(),
            0xFFFF7AC6.toInt(),
            0xFF7CF08A.toInt(),
            0xFFFF9A4D.toInt(),
            0xFFC9B3FF.toInt()
        )
        val MARK_GRAD = intArrayOf(0x668B5CFF, 0x6633D3EE)
        val SCAN_GRAD = intArrayOf(0, Ui.CYAN, 0)
    }

    private fun drawCalibration(c: Canvas, g: BoardGrid) {
        val h = g.tileSize / 2
        // Felterne blinker kort, diagonalt fra øverste venstre hjørne.
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(CALIB_STROKE_DP)
        for (r in 0 until Board.N) for (col in 0 until Board.N) {
            val local = ((t * CALIB_SWEEP_SPEED) - (r + col) * CALIB_STAGGER_STEP).coerceIn(0f, 1f)
            val a = if (local < CALIB_PEAK_POS) local / CALIB_PEAK_POS else
                1f - (local - CALIB_PEAK_POS) / CALIB_FADE_SPAN
            p.color = Ui.withAlpha(Ui.CYAN, (a * CALIB_ALPHA_MAX).toInt())
            c.drawRoundRect(g.cx(col) - h, g.cy(r) - h, g.cx(col) + h, g.cy(r) + h, g.tileRadius, g.tileRadius, p)
        }
        // Scanlinje
        val y = g.top + (g.bottom - g.top) * (t / CALIB_SCAN_END).coerceAtMost(1f)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        p.shader = LinearGradient(g.left, 0f, g.right, 0f, SCAN_GRAD, null, Shader.TileMode.CLAMP)
        p.alpha = (OPAQUE_ALPHA * (1f - t * CALIB_SCAN_FADE)).toInt()
        c.drawRect(g.left, y - context.dp(1f), g.right, y + context.dp(1f), p)
        p.shader = null; p.alpha = OPAQUE_ALPHA
        calibRect.set(g.left, g.top, g.right, g.bottom)
        corners(c, calibRect)
    }

    private fun corners(c: Canvas, b: RectF) {
        val len = context.dp(CALIB_CORNER_LEN_DP); val o = context.dp(CALIB_CORNER_OFFSET_DP)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(CORNER_STROKE_DP)
        p.strokeCap = Paint.Cap.ROUND; p.color = Ui.CYAN
        val l = b.left - o; val t0 = b.top - o; val r = b.right + o; val bt = b.bottom + o
        c.drawLine(l, t0, l + len, t0, p); c.drawLine(l, t0, l, t0 + len, p)
        c.drawLine(r, t0, r - len, t0, p); c.drawLine(r, t0, r, t0 + len, p)
        c.drawLine(l, bt, l + len, bt, p); c.drawLine(l, bt, l, bt - len, p)
        c.drawLine(r, bt, r - len, bt, p); c.drawLine(r, bt, r, bt - len, p)
    }

    private fun drawSuggestion(c: Canvas, g: BoardGrid) {
        val s = sug ?: return
        val h = g.tileSize / 2
        when (s) {
            is Suggestion.Place -> drawPlace(c, g, s, h)
            is Suggestion.PutInHold -> drawPutInHold(c, g)
            else -> Unit
        }
    }

    // Ét skridt ad gangen: før byttet vises kun ⇌. Ellers lægger et tryk på prikken den aktuelle blok
    // i stedet for den viste. Felterne kommer, så snart byttet er aflæst.
    private fun drawPlace(c: Canvas, g: BoardGrid, s: Suggestion.Place, h: Float) {
        if (s.useHold) {
            val x = g.refX(REF_HOLD_X); val y = g.refY(REF_HOLD_Y)
            ring(c, x, y, HOLD_RING_RADIUS * g.scale); tapDot(c, x, y)
            return
        }
        // Felterne der vendes: præcis feltets form (53/55 af afstanden, samme hjørneradius som spillet).
        for (r in 0 until Board.N) for (col in 0 until Board.N) {
            if (s.newCells and Board.bit(r, col) == 0) continue
            val x = g.cx(col); val y = g.cy(r)
            tileMark(c, x, y, h, g.tileRadius)
        }
        tapDot(c, g.cx(s.col), g.cy(s.row))
    }

    private fun drawPutInHold(c: Canvas, g: BoardGrid) {
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(HOLD_STROKE_DP); p.color = Ui.CYAN
        c.drawRoundRect(g.refX(REF_HOLD_LEFT), g.refY(REF_HOLD_TOP),
            g.refX(REF_HOLD_RIGHT), g.refY(REF_HOLD_BOTTOM),
            HOLD_RECT_CORNER_RADIUS * g.scale, HOLD_RECT_CORNER_RADIUS * g.scale, p)
        tapDot(c, g.refX(REF_HOLD_CENTER_X), g.refY(REF_HOLD_Y))
    }

    /** Et markeret felt: [h] er den halve sidelængde. */
    private fun tileMark(c: Canvas, x: Float, y: Float, h: Float, rad: Float) {
        if (tileGradH != h) {
            tileGradH = h
            tileGrad = LinearGradient(-h, -h, h, h, MARK_GRAD, null, Shader.TileMode.CLAMP)
        }
        c.save()
        c.translate(x, y)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK   // fuld alfa, ellers arver shaderen forrige farves gennemsigtighed
        p.shader = tileGrad
        c.drawRoundRect(-h, -h, h, h, rad, rad, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2f); p.color = 0xE6AAEBFF.toInt()
        val i = p.strokeWidth / 2
        c.drawRoundRect(-h + i, -h + i, h - i, h - i, rad, rad, p)
        c.restore()
    }

    private fun tapDot(c: Canvas, x: Float, y: Float) {
        val r = context.dp(TAP_DOT_RADIUS_DP)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = SHADOW_DARK_COLOR; c.drawCircle(x, y, r + context.dp(TAP_DOT_HALO_DP), p)
        p.color = Color.WHITE; c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2f)
        p.color = Ui.withAlpha(Color.WHITE, ((1f - t) * OPAQUE_ALPHA).toInt())
        c.drawCircle(x, y, r + context.dp(TAP_DOT_PULSE_RADIUS_DP) * (TAP_DOT_PULSE_BASE + t), p)
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float) {
        p.shader = null; p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(RING_STROKE_DP_HOLD); p.color = Ui.CYAN
        c.drawCircle(x, y, r, p)
        p.color = Ui.withAlpha(Ui.CYAN, ((1f - t) * RING_FADE_ALPHA).toInt())
        c.drawCircle(x, y, r + context.dp(RING_PULSE_RADIUS_DP) * t, p)
    }
}

/** Forslags-/statuskortet øverst (eller nederst) på skærmen. */
class HintCard(ctx: Context) : LinearLayout(ctx) {
    private val tile = FrameLayout(ctx)
    private val small = Ui.text(ctx, "", HINT_LABEL_TEXT_SIZE, Ui.MUTED, Ui.HEAVY)
        .apply { letterSpacing = HINT_LABEL_LETTER_SPACING }
    private val big = Ui.text(ctx, "", HINT_TITLE_TEXT_SIZE, Ui.ON, Ui.BOLD)
    private val sub = Ui.text(ctx, "", HINT_SUBTITLE_TEXT_SIZE, Ui.MUTED)
    private val right = FrameLayout(ctx)
    private val picks = Ui.horizontal(ctx)
    private var spinning = false

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(HINT_MIN_HEIGHT_DP)
        setPadding(ctx.dp(HINT_PAD_H_DP), ctx.dp(HINT_PAD_V_DP), ctx.dp(HINT_PAD_H_DP), ctx.dp(HINT_PAD_V_DP))
        val row = Ui.horizontal(ctx)
        row.addView(tile, LayoutParams(ctx.dp(HINT_TILE_SIZE_DP), ctx.dp(HINT_TILE_SIZE_DP)))
        val col = Ui.vertical(ctx)
        col.addView(small)
        col.addView(big, Ui.lp().apply { topMargin = ctx.dp(2) })
        col.addView(sub, Ui.lp().apply { topMargin = ctx.dp(1) })
        row.addView(col, Ui.lp(0, WRAP_CONTENT, 1f).apply {
            marginStart = ctx.dp(HINT_PAD_H_DP); marginEnd = ctx.dp(HINT_PAD_V_DP)
        })
        row.addView(right, Ui.lp(WRAP_CONTENT, WRAP_CONTENT))
        addView(row, Ui.lp())
        addView(picks, Ui.lp().apply { topMargin = ctx.dp(HINT_PAD_V_DP) })
        elevation = ctx.dp(HINT_ELEVATION_DP)
    }

    /**
     * Billeder at vælge imellem under teksten, og en knap for "ligegyldigt". [onPick] får billedets nummer eller -1.
     */
    class Picks(val pics: List<Bitmap>, val selected: Int, val onPick: (Int) -> Unit)

    /**
     * [kind]: "spin", "ok", "err", "shape". [action] vises som knap til højre, [gain] som "+N", [picture] i stedet for
     * ikonet.
     */
    @Suppress("LongParameterList")   // kaldes fra HelperService med faste argumenter; signaturen må ikke ændres
    fun show(kind: String, label: String, title: String, subtitle: String?, shape: Shape? = null, gain: Int? = null,
             action: String? = null, onAction: (() -> Unit)? = null, picture: Bitmap? = null,
             choose: Picks? = null, onClose: (() -> Unit)? = null) {
        val err = kind == "err"
        background = Ui.rounded(context, Ui.PANEL, HINT_CORNER_RADIUS, if (err) HINT_ERROR_BORDER else Ui.LINE)
        // Hjulet får lov at køre videre, når kun teksten skifter.
        updateTile(kind, err, picture, shape)
        spinning = kind == "spin"
        small.text = label.uppercase()
        big.text = title
        sub.text = subtitle ?: ""
        sub.visibility = if (subtitle == null) View.GONE else View.VISIBLE
        updateRight(action, gain, onAction, onClose)
        updatePicks(choose)
    }

    /** Ikonet til venstre: foto, spinner, advarsel, form eller flueben. Ved "spin" kører hjulet videre. */
    private fun updateTile(kind: String, err: Boolean, picture: Bitmap?, shape: Shape?) {
        if (kind == "spin" && spinning) return
        tile.removeAllViews()
        tile.background = if (err) Ui.rounded(context, HINT_ERROR_TILE_BG, HINT_TILE_RADIUS) else
            Ui.gradient(context, HINT_TILE_RADIUS)
        val inner: View = when {
            picture != null -> photo(picture)
            kind == "spin" -> Spinner(context)
            err -> Ui.icon(context, R.drawable.ic_alert, Ui.RED, HINT_ALERT_ICON_SIZE)
            kind == "shape" && shape != null -> MiniShape(context, shape)
            kind == "shape" -> Ui.icon(context, R.drawable.ic_lucky, Color.WHITE, HINT_SHAPE_ICON_SIZE)
            else -> Ui.icon(context, R.drawable.ic_check, Color.WHITE, HINT_CHECK_ICON_SIZE)
        }
        val side = if (picture != null) -1 else WRAP_CONTENT
        tile.addView(inner, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
    }

    /** Højre side: knappen med luk, eller "+N" belønningen. */
    private fun updateRight(action: String?, gain: Int?, onAction: (() -> Unit)?, onClose: (() -> Unit)?) {
        right.removeAllViews()
        when {
            // Kortet tager imod tryk, når det har en knap, så det skal også kunne lukkes.
            action != null -> right.addView(Ui.horizontal(context).apply {
                addView(Ui.button(context, action, "sec", small = true) { onAction?.invoke() })
                addView(Ui.icon(context, R.drawable.ic_close, Ui.MUTED, CLOSE_ICON_SIZE).apply {
                    val q = context.dp(CLOSE_PAD_DP); setPadding(q, q, q, q); contentDescription = "Close"
                    setOnClickListener { onClose?.invoke() }
                })
            })
            gain != null -> right.addView(GainText(context, "+$gain"))
        }
    }

    /** Valgmulighederne under teksten: billederne og "Any". */
    private fun updatePicks(choose: Picks?) {
        picks.removeAllViews()
        picks.visibility = if (choose == null) View.GONE else View.VISIBLE
        if (choose == null) return
        fun add(v: View, i: Int, name: String) {
            v.contentDescription = name; v.isSelected = i == choose.selected
            picks.addView(v, Ui.lp(0, context.dp(PICK_HEIGHT_DP), 1f).apply {
                if (i != 0) marginStart = context.dp(PICK_GAP_DP)
            })
        }
        choose.pics.forEachIndexed { i, b ->
            add(photo(b).apply {
                val q = context.dp(PICK_PAD_DP); setPadding(q, q, q, q)
                background = Ui.rounded(context, PICK_SELECTED_BG, PICK_CORNER_RADIUS,
                    if (i == choose.selected) Ui.CYAN else Ui.LINE)
                isFocusable = true; setOnClickListener { choose.onPick(i) }
            }, i, "Reward ${i + 1}")
        }
        add(Ui.button(context, "Any", "sec", small = true) { choose.onPick(-1) }.apply {
            setPadding(0, 0, 0, 0)
        }, -1, "Any")
    }

    private fun photo(b: Bitmap) = ImageView(context).apply {
        setImageBitmap(b)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    private class Spinner(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = ctx.dp(SPINNER_STROKE_DP)
        }
        private val rect = RectF()
        private var a = 0f
        private val anim = ValueAnimator.ofFloat(0f, FULL_CIRCLE_DEGREES).apply {
            duration = SPINNER_DURATION_MS; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { a = it.animatedValue as Float; invalidate() }
        }
        init { layoutParams = FrameLayout.LayoutParams(ctx.dp(SPINNER_SIZE_DP), ctx.dp(SPINNER_SIZE_DP)) }
        override fun onMeasure(w: Int, h: Int) =
            setMeasuredDimension(context.dp(SPINNER_SIZE_DP), context.dp(SPINNER_SIZE_DP))
        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
        override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); anim.run(v) }
        override fun onDraw(c: Canvas) {
            val i = p.strokeWidth; rect.set(i, i, width - i, height - i)
            p.color = WHITE_TRACK_COLOR; c.drawOval(rect, p)
            p.color = Color.WHITE; c.drawArc(rect, a, ARC_SWEEP_DEGREES, false, p)
        }
    }

    private class MiniShape(ctx: Context, private val s: Shape?) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        override fun onMeasure(w: Int, h: Int) =
            setMeasuredDimension(context.dp(MINI_SHAPE_SIZE_DP), context.dp(MINI_SHAPE_SIZE_DP))
        override fun onDraw(c: Canvas) {
            val pat = s?.pattern ?: return
            val rows = pat.maxOf { it.first } + 1; val cols = pat.maxOf { it.second } + 1
            val cell = context.dp(MINI_SHAPE_CELL_DP); val step = context.dp(MINI_SHAPE_STEP_DP)
            val ox = (width - (cols * step - (step - cell))) / 2f
            val oy = (height - (rows * step - (step - cell))) / 2f
            for ((r, col) in pat) c.drawRoundRect(
                ox + col * step,
                oy + r * step,
                ox + col * step + cell,
                oy + r * step + cell,
                context.dp(2f),
                context.dp(2f),
                p
            )
        }
    }

    private class GainText(ctx: Context, s: String) : TextView(ctx) {
        init {
            text = s; textSize = GAIN_TEXT_SIZE; typeface = Ui.HEAVY
            setPadding(ctx.dp(GAIN_TEXT_PAD_DP), 0, ctx.dp(GAIN_TEXT_PAD_DP), 0)
        }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            super.onSizeChanged(w, h, ow, oh)
            paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, Ui.GRAD, null, Shader.TileMode.CLAMP)
        }
    }
}
