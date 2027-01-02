package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Shape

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
