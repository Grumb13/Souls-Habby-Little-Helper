package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

private const val FONT_WEIGHT_BOLD = 700
private const val FONT_WEIGHT_HEAVY = 800
private const val TEXT_LINE_SPACING = 1.25f
private const val BADGE_BG_ALPHA = 0x24
private const val ICON_TILE_FILL = 0.56f
private const val TEXT_SIZE_BODY = 13.5f
private const val TOUCH_TARGET_DP = 44
private const val SMALL_SIDE_PAD_DP = 12
private const val SIDE_PAD_DP = 16
private const val RADIUS_SMALL_DP = 11f
private const val RADIUS_BODY_DP = 14f
private const val DANGER_BG_ALPHA = 0x1F
private const val NEUTRAL_BG_ALPHA = 0x12FFFFFF
private const val PRESSED_OVERLAY = 0x33FFFFFF
private const val CHIP_PAD_DP = 3
private const val CHIP_BG = 0x59000000
private const val RADIUS_CHIP_DP = 13f
private const val RADIUS_SELECTED_DP = 10f
private const val CHIP_SIDE_PAD_DP = 10
private const val ICON_WIDTH_DP = 44f
private const val ICON_HEIGHT_DP = 26f
private const val ICON_BUTTON_DP = 48
private const val ICON_INSET_DP = 3f
private const val ROW_TOUCH_DP = 48
private const val TEXT_SIZE_TITLE = 13f
private const val TEXT_SIZE_CAPTION = 10.5f
private const val RADIUS_SETTINGS_CARD_DP = 16f
private const val CARD_STROKE = 0x0AFFFFFF
private const val CARD_SIDE_PAD_DP = 12
private const val CAPTION_LETTER_SPACING = 0.1f
private const val CAPTION_SIDE_PAD_DP = 6
private const val CAPTION_TOP_PAD_DP = 16
private const val RADIUS_GUIDE_CARD_DP = 18f
private const val GUIDE_SIDE_PAD_DP = 14
private const val GUIDE_VERTICAL_PAD_DP = 12
private const val TEXT_SIZE_GUIDE_BODY = 12.5f
private const val GUIDE_BODY_COLOR = 0xFFC3C0DE.toInt()
private const val GUIDE_BODY_TOP_PAD_DP = 5
private const val ALPHA_SHIFT = 24
private const val GUIDE_CARD_GAP_DP = 8

/** Designsystemet fra mockuppen (indigo, violet→blå→cyan), samlet ét sted. */
// Byggeklodserne. Større dele er udvidelser af Ui i UiBanner.kt, UiToolRows.kt, UiCollapse.kt og ShapeView.kt.
@Suppress("TooManyFunctions")
object Ui {
    const val BG = 0xFF0B0B1A.toInt()
    // Helt uigennemsigtige: selv 4 % gennemsigtighed lader spillets lyse tekst skinne igennem.
    const val PANEL = 0xFF141428.toInt()
    const val SHEET = 0xFF101022.toInt()
    const val CARD = 0x09FFFFFF
    const val LINE = 0x24A096FF
    const val ON = 0xFFECEAF8.toInt()
    const val MUTED = 0xFF9895B5.toInt()
    const val DIM = 0xFF8784AB.toInt()
    const val VIOLET = 0xFF8B5CFF.toInt()
    const val BLUE = 0xFF5B7CFF.toInt()
    const val CYAN = 0xFF33D3EE.toInt()
    const val GREEN = 0xFF5FE3A1.toInt()
    const val AMBER = 0xFFFFC857.toInt()
    const val RED = 0xFFFF7A8A.toInt()
    val GRAD = intArrayOf(VIOLET, BLUE, CYAN)

    // Mål og farver, som også bruges i udvidelserne.
    internal const val COLOR_RGB_MASK = 0x00FFFFFF
    internal const val TEXT_SIZE_SMALL = 12f
    internal const val WHITE = 0xFFFFFFFF.toInt()
    internal const val SUBTLE_STROKE = 0x0DFFFFFF
    internal const val ROW_VERTICAL_PAD_DP = 6

    fun Context.dp(v: Float) = v * resources.displayMetrics.density
    fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    val BOLD: Typeface = Typeface.create(Typeface.DEFAULT, FONT_WEIGHT_BOLD, false)
    val HEAVY: Typeface = Typeface.create(Typeface.DEFAULT, FONT_WEIGHT_HEAVY, false)

    fun withAlpha(c: Int, a: Int) = (c and COLOR_RGB_MASK) or (a shl ALPHA_SHIFT)

    fun rounded(ctx: Context, color: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 1f) =
        GradientDrawable().apply {
            setColor(color); cornerRadius = ctx.dp(radiusDp)
            if (strokeColor != 0) setStroke(ctx.dp(strokeDp).toInt().coerceAtLeast(1), strokeColor)
        }

    fun gradient(ctx: Context, radiusDp: Float) = GradientDrawable(GradientDrawable.Orientation.TL_BR, GRAD).apply {
        cornerRadius = ctx.dp(radiusDp)
    }

    private val bitmaps = HashMap<Int, Bitmap>()
    fun bitmap(ctx: Context, res: Int): Bitmap = bitmaps.getOrPut(res) {
        BitmapFactory.decodeResource(ctx.resources, res, BitmapFactory.Options().apply { inScaled = false })
    }

    fun text(ctx: Context, s: CharSequence, sp: Float, color: Int = ON, face: Typeface? = null) = TextView(ctx).apply {
        text = s; textSize = sp; setTextColor(color); face?.let { typeface = it }
        includeFontPadding = false
        setLineSpacing(0f, TEXT_LINE_SPACING)
    }

    fun icon(ctx: Context, res: Int, color: Int, sizeDp: Int) = ImageView(ctx).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
    }

    /** Lille rundet flise med et farvet ikon (som i mockuppen). */
    fun iconTile(
        ctx: Context,
        res: Int,
        color: Int,
        sizeDp: Int = 36,
        radiusDp: Float = 11f
    ): View = FrameLayout(ctx).apply {
        background = rounded(ctx, withAlpha(color, BADGE_BG_ALPHA), radiusDp)
        val side = ctx.dp(sizeDp * ICON_TILE_FILL).toInt()
        addView(ImageView(ctx).apply { setImageResource(res); imageTintList = ColorStateList.valueOf(color) },
            FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
    }

    fun vertical(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun horizontal(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun lp(
        w: Int = ViewGroup.LayoutParams.MATCH_PARENT,
        h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        weight: Float = 0f
    ) =
        LinearLayout.LayoutParams(w, h, weight)

    /** Knap. [kind]: "pri" (gradient), "sec" (diskret), "danger" (rød). */
    fun button(
        ctx: Context, label: String, kind: String = "pri", small: Boolean = false, onClick: () -> Unit
    ): TextView {
        val size = if (small) TEXT_SIZE_SMALL else TEXT_SIZE_BODY
        val fg = if (kind == "danger") RED else ON
        return text(ctx, label, size, fg, HEAVY).apply {
            gravity = Gravity.CENTER
            minHeight = ctx.dp(TOUCH_TARGET_DP)
            isFocusable = true
            val sidePad = ctx.dp(if (small) SMALL_SIDE_PAD_DP else SIDE_PAD_DP)
            setPadding(sidePad, 0, sidePad, 0)
            background = when (kind) {
                "pri" -> gradient(ctx, if (small) RADIUS_SMALL_DP else RADIUS_BODY_DP)
                "danger" -> rounded(ctx, withAlpha(RED, DANGER_BG_ALPHA),
                    if (small) RADIUS_SMALL_DP else RADIUS_BODY_DP)
                else -> rounded(ctx, NEUTRAL_BG_ALPHA, if (small) RADIUS_SMALL_DP else RADIUS_BODY_DP)
            }
            isClickable = true
            foreground = RippleDrawable(
                ColorStateList.valueOf(PRESSED_OVERLAY),
                null,
                rounded(ctx, WHITE, if (small) RADIUS_SMALL_DP else RADIUS_BODY_DP)
            )
            setOnClickListener { onClick() }
        }
    }

    /** Segmenteret valg (fx 80 % / Full). */
    fun segmented(ctx: Context, options: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val row = horizontal(ctx).apply {
            setPadding(ctx.dp(CHIP_PAD_DP), ctx.dp(CHIP_PAD_DP), ctx.dp(CHIP_PAD_DP), ctx.dp(CHIP_PAD_DP))
            background = rounded(ctx, CHIP_BG, RADIUS_CHIP_DP, SUBTLE_STROKE)
        }
        fun paint(sel: Int) {
            for (i in 0 until row.childCount) {
                val t = row.getChildAt(i) as TextView
                t.isSelected = i == sel
                t.background = if (i == sel) gradient(ctx, RADIUS_SELECTED_DP) else null
                t.setTextColor(if (i == sel) 0xFFFFFFFF.toInt() else MUTED)
            }
        }
        options.forEachIndexed { i, o ->
            row.addView(text(ctx, o, TEXT_SIZE_SMALL, MUTED, HEAVY).apply {
                gravity = Gravity.CENTER; minWidth = ctx.dp(TOUCH_TARGET_DP); minHeight = ctx.dp(TOUCH_TARGET_DP)
                isFocusable = true
                setPadding(ctx.dp(CHIP_SIDE_PAD_DP), 0, ctx.dp(CHIP_SIDE_PAD_DP), 0)
                setOnClickListener { paint(i); onPick(i) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        paint(selected)
        return row
    }

    /** Kontakt (on/off), tegnet i appens stil. */
    @SuppressLint("ViewConstructor")
    class Switch(ctx: Context, on: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
        var on = on
            set(v) { field = v; stateDescription = if (v) "On" else "Off"; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grad = LinearGradient(
            0f, 0f, ctx.dp(ICON_WIDTH_DP), ctx.dp(ICON_HEIGHT_DP), GRAD, null, Shader.TileMode.CLAMP
        )

        init {
            layoutParams = LinearLayout.LayoutParams(ctx.dp(ICON_BUTTON_DP), ctx.dp(ICON_BUTTON_DP))
            isFocusable = true
            stateDescription = if (on) "On" else "Off"
            setOnClickListener { this.on = !this.on; onChange(this.on) }
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = android.widget.Switch::class.java.name
            info.isCheckable = true
            info.isChecked = on
        }

        override fun onDraw(c: Canvas) {
            val h = context.dp(ICON_HEIGHT_DP); val w = context.dp(ICON_WIDTH_DP)
            c.save(); c.translate((width - w) / 2f, (height - h) / 2f)
            p.shader = if (on) grad else null
            p.color = if (on) ON else 0xFF2A2848.toInt()
            c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
            p.shader = null
            p.color = if (on) 0xFFFFFFFF.toInt() else 0xFF8D8AB0.toInt()
            val r = h / 2 - context.dp(ICON_INSET_DP)
            c.drawCircle(if (on) w - h / 2 else h / 2, h / 2, r, p)
            c.restore()
        }
    }

    /** Række med tekst (og evt. undertekst) til venstre og en kontrol til højre. */
    fun row(
        ctx: Context,
        title: String,
        sub: String? = null,
        control: View? = null
    ): LinearLayout = horizontal(ctx).apply {
        minimumHeight = ctx.dp(ROW_TOUCH_DP)
        setPadding(0, ctx.dp(ROW_VERTICAL_PAD_DP), 0, ctx.dp(ROW_VERTICAL_PAD_DP))
        val col = vertical(ctx)
        col.addView(text(ctx, title, TEXT_SIZE_TITLE))
        sub?.let { col.addView(text(ctx, it, TEXT_SIZE_SMALL, MUTED).apply { setPadding(0, ctx.dp(2), 0, 0) }) }
        if (control is Switch && control.contentDescription == null) control.contentDescription = title
        addView(col, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        control?.let { addView(it) }
    }

    /** Kort-gruppe med tynde skillelinjer mellem rækkerne. */
    fun group(ctx: Context, vararg rows: View): LinearLayout = groupList(ctx, rows.toList())

    /** Som [group], men tager rækkerne som liste, så en liste ikke skal spredes ud i vararg. */
    internal fun groupList(ctx: Context, rows: List<View>): LinearLayout = vertical(ctx).apply {
        background = rounded(ctx, CARD, RADIUS_SETTINGS_CARD_DP, CARD_STROKE)
        setPadding(ctx.dp(CARD_SIDE_PAD_DP), 0, ctx.dp(CARD_SIDE_PAD_DP), 0)
        rows.forEachIndexed { i, r ->
            if (i > 0) addView(View(ctx).apply { setBackgroundColor(SUBTLE_STROKE) }, lp(h = 1))
            addView(r)
        }
    }

    fun caption(ctx: Context, s: String) = text(ctx, s.uppercase(), TEXT_SIZE_CAPTION, DIM, BOLD).apply {
        letterSpacing = CAPTION_LETTER_SPACING
        setPadding(
            ctx.dp(CAPTION_SIDE_PAD_DP), ctx.dp(CAPTION_TOP_PAD_DP),
            ctx.dp(CAPTION_SIDE_PAD_DP), ctx.dp(CAPTION_SIDE_PAD_DP)
        )
    }

    /** Guide-afsnit: titel og brødtekst. */
    fun section(ctx: Context, s: Section): View = vertical(ctx).apply {
        background = rounded(ctx, CARD, RADIUS_GUIDE_CARD_DP, CARD_STROKE)
        setPadding(
            ctx.dp(GUIDE_SIDE_PAD_DP), ctx.dp(GUIDE_VERTICAL_PAD_DP),
            ctx.dp(GUIDE_SIDE_PAD_DP), ctx.dp(GUIDE_VERTICAL_PAD_DP)
        )
        addView(text(ctx, s.title, TEXT_SIZE_BODY, ON, BOLD))
        addView(text(ctx, s.body, TEXT_SIZE_GUIDE_BODY, GUIDE_BODY_COLOR).apply {
            setPadding(0, ctx.dp(GUIDE_BODY_TOP_PAD_DP), 0, 0)
        })
        layoutParams = lp().apply { bottomMargin = ctx.dp(GUIDE_CARD_GAP_DP) }
    }

}
