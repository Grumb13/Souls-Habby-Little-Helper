package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import dev.grumb13.soulshelper.game.Shape

/** Designsystemet fra mockuppen (indigo, violet→blå→cyan), samlet ét sted. */

private const val FONT_WEIGHT_BOLD = 700
private const val FONT_WEIGHT_HEAVY = 800
private const val COLOR_RGB_MASK = 0x00FFFFFF
private const val FADE_MID_ALPHA = 0x99
private const val FADE_MID_STOP = 0.52f
private const val FADE_OPAQUE = 0xFF000000.toInt()
private const val FADE_PARTLY = 0x99000000.toInt()
private const val FADE_NEAR_CLEAR = 0x26000000
private const val FADE_STOP_ONE = 0.35f
private const val FADE_STOP_TWO = 0.68f
private const val FADE_STOP_THREE = 0.86f
private const val TEXT_LINE_SPACING = 1.25f
private const val BADGE_BG_ALPHA = 0x24
private const val ICON_TILE_FILL = 0.56f
private const val TEXT_SIZE_SMALL = 12f
private const val TEXT_SIZE_BODY = 13.5f
private const val TOUCH_TARGET_DP = 44
private const val SMALL_SIDE_PAD_DP = 12
private const val SIDE_PAD_DP = 16
private const val RADIUS_SMALL_DP = 11f
private const val RADIUS_BODY_DP = 14f
private const val DANGER_BG_ALPHA = 0x1F
private const val NEUTRAL_BG_ALPHA = 0x12FFFFFF
private const val PRESSED_OVERLAY = 0x33FFFFFF
private const val WHITE = 0xFFFFFFFF.toInt()
private const val CHIP_PAD_DP = 3
private const val CHIP_BG = 0x59000000
private const val RADIUS_CHIP_DP = 13f
private const val SUBTLE_STROKE = 0x0DFFFFFF
private const val RADIUS_SELECTED_DP = 10f
private const val CHIP_SIDE_PAD_DP = 10
private const val ICON_WIDTH_DP = 44f
private const val ICON_HEIGHT_DP = 26f
private const val ICON_BUTTON_DP = 48
private const val ICON_INSET_DP = 3f
private const val ROW_TOUCH_DP = 48
private const val ROW_VERTICAL_PAD_DP = 6
private const val TEXT_SIZE_TITLE = 13f
private const val EVENT_ROW_MIN_DP = 56
private const val EVENT_ICON_SIZE_DP = 32
private const val RADIUS_EVENT_ICON_DP = 10f
private const val BANNER_ROW_MIN_DP = 62
private const val ROW_END_PAD_DP = 8
private const val BANNER_FADE_ALPHA = 0x40
private const val RADIUS_BANNER_DP = 12f
private const val BANNER_ICON_SIZE_DP = 40
private const val BANNER_ICON_START_DP = 22
private const val BANNER_TEXT_START_DP = 84
private const val CARD_TEXT_START_DP = 22
private const val PLAIN_TEXT_START_DP = 12
private const val TEXT_SIZE_CAPTION = 10.5f
private const val TEXT_SIZE_SUB = 11f
private const val IDLE_ALPHA_SLIDER_MAX = 70
private const val IDLE_ALPHA_MIN = 30
private const val SLIDER_WIDTH_DP = 130
private const val RADIUS_SETTINGS_CARD_DP = 16f
private const val CARD_STROKE = 0x0AFFFFFF
private const val CARD_SIDE_PAD_DP = 12
private const val CHEVRON_SIZE_DP = 20
private const val ROTATED_HALF = 180f
private const val CHEVRON_START_DP = 8
private const val HEAD_RIPPLE = 0x1FFFFFFF
private const val RADIUS_THUMB_DP = 12f
private const val CHEVRON_ANIM_MS = 200L
private const val EXPAND_ANIM_MS = 220L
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
private const val LAYOUT_WRAP_CONTENT = -2
private const val GUIDE_CARD_GAP_DP = 8
private const val CELL_GAP_DP = 3f
private const val CELL_COUNT = 3
private const val CELL_GAPS_TOTAL = 6
private const val CELL_RADIUS_DP = 5f
private const val ON_TILE_COLOR = 0x8C7B5CFF.toInt()

// Ui.x kaldes fra HelperService, MainActivity, PracticePanel og flere filer, så funktionerne bliver i Ui.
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


    /**
     * Kort-baggrund med spejlvendt bannerbillede til venstre, der fader sømløst ud i [bgColor] mod højre.
     * Faden slutter altid før billedets højre kant, så der aldrig opstår en skarp overgang.
     */
    @Suppress("LongParameterList")   // kaldes fra OrbitWheelView og MainActivity med faste parametre
    fun bannerCard(ctx: Context, res: Int?, bgColor: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 1f,
                   fadeStart: Float = 0.28f, fadeEnd: Float = 0.94f, bgFadeFrom: Float = -1f): Drawable {
        // [bgFadeFrom] >= 0: hele kortet (også baggrunden) fader til gennemsigtigt fra den andel af bredden mod højre.
        // [res] null: kun baggrunden (pille uden billede, fx med et ikon ovenpå).
        val bmp = res?.let { bitmap(ctx, it) }
        val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        val r = ctx.dp(radiusDp)
        val sw = if (strokeColor != 0) ctx.dp(strokeDp).coerceAtLeast(1f) else 0f
        return object : Drawable() {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            private val path = Path()
            private val rect = RectF()
            private val dst = RectF()

            private var ready: Bitmap? = null     // det udtonede kort, tegnet én gang pr. størrelse
            private val out = Paint(Paint.FILTER_BITMAP_FLAG)

            override fun draw(c: Canvas) {
                val b = bounds
                if (b.isEmpty) return
                if (bgFadeFrom < 0f) { paint(c); return }
                val bm = ready?.takeIf { it.width == b.width() && it.height == b.height() }
                    ?: Bitmap.createBitmap(b.width(), b.height(), Bitmap.Config.ARGB_8888).also {
                        val cc = Canvas(it); cc.translate(-b.left.toFloat(), -b.top.toFloat()); paint(cc); ready = it
                    }
                c.drawBitmap(bm, b.left.toFloat(), b.top.toFloat(), out)
            }

            private fun paint(c: Canvas) {
                val b = bounds
                rect.set(b)
                path.reset()
                path.addRoundRect(rect, r, r, Path.Direction.CW)

                val fadeOut = bgFadeFrom >= 0f
                if (fadeOut) c.saveLayer(rect, null)
                c.save()
                c.clipPath(path)
                p.shader = null
                p.style = Paint.Style.FILL
                p.color = bgColor
                c.drawRect(rect, p)

                if (bmp != null) {
                    val drawW = rect.height() * bmp.width / bmp.height.toFloat()
                    dst.set(rect.left, rect.top, rect.left + drawW, rect.bottom)
                    c.drawBitmap(bmp, null, dst, p)

                    val span = minOf(drawW, rect.width())
                    val x0 = rect.left + span * fadeStart
                    val x1 = rect.left + span * fadeEnd
                    val clear = bgColor and COLOR_RGB_MASK
                    val mid = withAlpha(bgColor, FADE_MID_ALPHA)
                    p.color = 0xFF000000.toInt()
                    p.shader = LinearGradient(x0, 0f, x1.coerceAtLeast(x0 + 1f), 0f,
                        intArrayOf(clear, mid, bgColor), floatArrayOf(0f, FADE_MID_STOP, 1f), Shader.TileMode.CLAMP)
                    c.drawRect(x0, rect.top, rect.right, rect.bottom, p)
                    p.shader = null
                }
                c.restore()   // klip af: masken skal også ramme klippets bløde kantpixels, ellers står en streg tilbage
                if (fadeOut) {
                    // Blød udtoning (ease-out) af alt, så kortet ikke har nogen højre kant.
                    val f0 = rect.left + rect.width() * bgFadeFrom
                    mask.shader = LinearGradient(f0, 0f, rect.right, 0f,
                        // Helt gennemsigtig før kanten, så den runde ende aldrig anes.
                        intArrayOf(FADE_OPAQUE, FADE_PARTLY, FADE_NEAR_CLEAR, 0x00000000),
                        floatArrayOf(0f, FADE_STOP_ONE, FADE_STOP_TWO, FADE_STOP_THREE), Shader.TileMode.CLAMP)
                    c.drawRect(rect, mask)
                    c.restore()   // laget
                }

                if (sw > 0f) {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = sw
                    p.color = strokeColor
                    val half = sw / 2f
                    c.drawRoundRect(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half, r, r, p)
                }
            }

            override fun setAlpha(alpha: Int) { out.alpha = alpha }   // kun de udtonede kort bruger den
            override fun setColorFilter(cf: ColorFilter?) { out.colorFilter = cf }
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = PixelFormat.TRANSLUCENT
        }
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

    /** Baggrunden til en event-række: bannerkortet, og uden banner en farvet gradient bag ikonet. */
    private fun eventRowBackground(ctx: Context, ban: Int?, color: Int): Drawable {
        val card = bannerCard(
            ctx,
            ban,
            0xFF1A1838.toInt(),
            TEXT_SIZE_SMALL,
            withAlpha(color, BANNER_FADE_ALPHA),
            fadeStart = 0.25f,
            fadeEnd = 0.70f
        )
        if (ban != null) return card
        return android.graphics.drawable.LayerDrawable(arrayOf(card,
            android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                withAlpha(color, BANNER_FADE_ALPHA),
                withAlpha(color, 0),
                withAlpha(color, 0)
            )).apply {
                cornerRadius = ctx.dp(RADIUS_BANNER_DP)
            }))
    }

    /** Række for et event med dets banner bag teksten (eller ikon, når appen er bygget uden bannere). */
    fun eventRow(
        ctx: Context,
        e: Event,
        sub: String,
        control: View? = null
    ): LinearLayout = row(ctx, e.name, sub, control).apply {
        val ban = e.banner
        // Uden eget banner (Screenshot): samme kort som de andre, med ikonet midt på bannerets plads.
        // I en app helt uden bannere er alle rækker enkle ikonrækker.
        val card = ban != null || Content.tools.any { it.banner != null }
        if (!card) {
            minimumHeight = ctx.dp(EVENT_ROW_MIN_DP)
            addView(iconTile(ctx, e.icon, e.color, EVENT_ICON_SIZE_DP, RADIUS_EVENT_ICON_DP), 0)
        } else {
            minimumHeight = ctx.dp(BANNER_ROW_MIN_DP)
            setPadding(0, ctx.dp(ROW_VERTICAL_PAD_DP), ctx.dp(ROW_END_PAD_DP), ctx.dp(ROW_VERTICAL_PAD_DP))
            background = eventRowBackground(ctx, ban, e.color)
            layoutParams = lp().apply {
                topMargin = ctx.dp(ROW_VERTICAL_PAD_DP)
                bottomMargin = ctx.dp(ROW_VERTICAL_PAD_DP)
            }
            if (ban == null) addView(iconTile(ctx, e.icon, e.color, BANNER_ICON_SIZE_DP, RADIUS_BANNER_DP).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = ctx.dp(BANNER_ICON_START_DP)
            }, 0)
        }
        val col = getChildAt(if (ban == null) 1 else 0) as LinearLayout
        (col.getChildAt(0) as TextView).typeface = BOLD
        (col.layoutParams as LinearLayout.LayoutParams).apply {
            marginStart = ctx.dp(
                if (ban != null) BANNER_TEXT_START_DP else if (card) CARD_TEXT_START_DP else PLAIN_TEXT_START_DP
            )
            marginEnd = ctx.dp(ROW_END_PAD_DP)
        }
    }

    /**
     * Alle værktøjer i én ens liste, i appen og i boblens ark. Et tryk på en række folder dens
     * indstillinger ud; "Start" virker også, når den er foldet ind.
     */
    @Suppress("LongParameterList")   // kaldes fra HelperService og MainActivity med faste parametre
    fun toolList(ctx: Context, prefs: Prefs, inApp: Boolean, onExpanded: ((View) -> Unit)? = null,
                 onPractice: ((ToolId) -> Unit)? = null, onStart: (ToolId) -> Unit): View =
        groupList(ctx, Content.tools.map { e ->
            val id = e.tool!!
            val head = eventRow(ctx, e, toolSubtitle(e), button(ctx, "Start", small = true) {
                onStart(id)
            }.apply { contentDescription = "Start ${e.name}" })
            val box = vertical(ctx)
            if (inApp && onPractice != null) box.addView(button(ctx, "Practice ${e.name}", "sec") {
                onPractice(id)
            }, lp())
            toolGoalRow(ctx, prefs, id)?.let { box.addView(it) }
            if (inApp) box.addView(row(ctx, "Show in bubble", null, Switch(ctx, prefs.inBubble(e.id)) {
                prefs.setInBubble(e.id, it)
            }.apply {
                contentDescription = "Show ${e.name} in bubble"
            }))
            if (id != ToolId.COLLAGE) box.addView(calibrationRow(ctx, prefs, id))
            if (box.childCount == 0) return@map head      // intet at folde ud
            val item = vertical(ctx).apply { addView(head); addView(box, lp()) }
            collapsible(ctx, head, box,
                CollapsibleState(prefs.toolOpen(e.id), { prefs.setToolOpen(e.id, it) }) { onExpanded?.invoke(item) })
            item
        })

    /** Underteksten under værktøjets navn i listen. */
    private fun toolSubtitle(e: Event): String = when (e.tool) {
        ToolId.LUCKY -> "Shows where each block goes"
        ToolId.PETS -> "Start it before the round begins"
        ToolId.BINGO -> "Marks the best slot to open"
        ToolId.MIMIC -> "Marks the best tile to bomb"
        ToolId.SWEET -> "Shows what to swap before you draw"
        ToolId.HERO -> "Follows the card. Needs screen recording"
        ToolId.COLLAGE, null -> e.subtitle
    }

    /** Værktøjets mål-række (Lucky, Bingo, Sweet), eller null når det ikke har et mål i listen. */
    private fun toolGoalRow(ctx: Context, prefs: Prefs, id: ToolId): View? = when (id) {
        ToolId.LUCKY -> luckyGoalRow(ctx, prefs)
        ToolId.BINGO -> bingoGoalRow(ctx, prefs)
        ToolId.SWEET -> sweetGoalRow(ctx, prefs)
        else -> null
    }

    /** Målet i Lucky Puzzle, ens i appen og boblen. */
    fun luckyGoalRow(ctx: Context, prefs: Prefs): View =
        row(ctx, "Goal per round", "80 % opens the round chest",
            segmented(ctx, listOf("80 %", "Full"), if (prefs.luckyFull) 1 else 0) { prefs.luckyFull = it == 1 })

    /** Værktøjets gemte kalibrering, med en knap der sletter den, så der måles forfra ved næste start. */
    fun calibrationRow(ctx: Context, prefs: Prefs, id: ToolId): View {
        // Find a Hero måler bordet i hver runde under optagelsen, så der er intet at gemme.
        if (id == ToolId.HERO) return row(ctx, "Calibration", "Measured live in every round, nothing is saved")
        val sub = text(ctx, "", TEXT_SIZE_SUB, MUTED).apply { setPadding(0, ctx.dp(2), 0, 0) }
        lateinit var delete: View
        fun paint() {
            val has = prefs.savedGrid(id) != null
            sub.text = if (has) "Saved, and used on every start" else "Not saved yet. Made on the next start"
            delete.visibility = if (has) View.VISIBLE else View.GONE
        }
        delete = button(ctx, "Delete", "danger", small = true) { prefs.setSavedGrid(id, null); paint() }
        delete.contentDescription = "Delete saved calibration"
        paint()
        return row(ctx, "Calibration", null, delete).apply { (getChildAt(0) as LinearLayout).addView(sub) }
    }

    /** Målet i Sweet Gift, ens i appen og boblen. */
    fun sweetGoalRow(ctx: Context, prefs: Prefs): View =
        row(ctx, "Goal", "The Golden Board always goes for gold tiles",
            segmented(ctx, listOf("Gate", "Gold"), if (prefs.sweetGold) 1 else 0) { prefs.sweetGold = it == 1 })

    /** Målet i Magic Bingo, ens i appen og boblen. Tallene er regnet ud i BingoTest.goalOdds. */
    fun bingoGoalRow(ctx: Context, prefs: Prefs): View =
        row(ctx, "Goal", "Most: 96.7 % get 3 or more, 25.9 % get 4\nFour: 94.7 % get 3 or more, 26.2 % get 4",
            segmented(ctx, listOf("Most", "Four"), if (prefs.bingoFour) 1 else 0) { prefs.bingoFour = it == 1 })

    /** Boblens synlighed i hvile, ens i appen og boblen. */
    fun opacityRow(ctx: Context, prefs: Prefs): View = row(ctx, "Idle opacity", null, SeekBar(ctx).apply {
        max = IDLE_ALPHA_SLIDER_MAX; progress = prefs.idleAlpha - IDLE_ALPHA_MIN
        progressTintList = ColorStateList.valueOf(VIOLET); thumbTintList = ColorStateList.valueOf(ON)
        contentDescription = "Idle opacity"
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) {
                if (user) prefs.idleAlpha = v + IDLE_ALPHA_MIN
            }
            override fun onStartTrackingTouch(s: SeekBar?) = Unit
            override fun onStopTrackingTouch(s: SeekBar?) = Unit
        })
        layoutParams = LinearLayout.LayoutParams(ctx.dp(SLIDER_WIDTH_DP), LAYOUT_WRAP_CONTENT)
    })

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

    /** Tilstand og callbacks for [collapsible]: åben/lukket ved start, ved tryk og når udfoldningen er slut. */
    private class CollapsibleState(
        val open: Boolean,
        val onToggle: (Boolean) -> Unit,
        val onExpanded: (() -> Unit)?
    )

    /**
     * Gør [content] foldbar under [head]: tryk på hovedet folder ud/ind med en højde-animation,
     * så alt under kortet glider med i stedet for at hoppe. [CollapsibleState.onToggle] gemmer tilstanden;
     * [CollapsibleState.onExpanded] kaldes, når udfoldningen er færdig (fx for at rulle kortet helt frem).
     */
    private fun collapsible(ctx: Context, head: LinearLayout, content: View, state: CollapsibleState) {
        var isOpen = state.open
        var anim: ValueAnimator? = null
        val chev = icon(ctx, R.drawable.ic_chev, MUTED, CHEVRON_SIZE_DP).apply {
            rotation = if (state.open) ROTATED_HALF else 0f
        }
        head.addView(chev, (chev.layoutParams as LinearLayout.LayoutParams).apply {
            marginStart = ctx.dp(CHEVRON_START_DP)
        })
        content.visibility = if (state.open) View.VISIBLE else View.GONE
        content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { anim?.cancel() }
        })
        head.isClickable = true
        head.foreground = RippleDrawable(
            ColorStateList.valueOf(HEAD_RIPPLE),
            null,
            rounded(ctx, WHITE, RADIUS_THUMB_DP)
        )
        fun describe() { head.stateDescription = if (isOpen) "Expanded" else "Collapsed" }
        describe()
        head.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
                info.addAction(
                    if (isOpen) AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                    else AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
                )
            }
            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE) {
                    host.performClick()
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
        head.setOnClickListener {
            isOpen = !isOpen
            state.onToggle(isOpen); describe()
            chev.animate().rotation(if (isOpen) ROTATED_HALF else 0f).setDuration(CHEVRON_ANIM_MS).start()
            anim?.cancel()
            val lp = content.layoutParams
            val from = if (content.visibility == View.VISIBLE) content.height else 0
            val to = if (isOpen) {
                val w = (content.parent as View).let { it.width - it.paddingLeft - it.paddingRight }
                content.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                content.measuredHeight
            } else 0
            content.visibility = View.VISIBLE
            lp.height = from; content.layoutParams = lp
            anim = ValueAnimator.ofInt(from, to).apply {
                duration = EXPAND_ANIM_MS; interpolator = DecelerateInterpolator()
                addUpdateListener {
                    lp.height = it.animatedValue as Int; content.layoutParams = lp
                    content.alpha = if (to > 0) it.animatedFraction else 1f - it.animatedFraction
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(a: Animator) { cancelled = true }
                    override fun onAnimationEnd(a: Animator) {
                        if (cancelled) return
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; content.layoutParams = lp
                        content.alpha = 1f
                        if (isOpen) state.onExpanded?.invoke() else content.visibility = View.GONE
                    }
                })
                start()
            }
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

    /** Lille 3×3-tegning af en form; feltet man trykker på er fremhævet. */
    @SuppressLint("ViewConstructor")
    class ShapeView(ctx: Context, private val shape: Shape, private val cellDp: Float = 18f) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // det midterste felt
        private val grad = (ctx.dp(cellDp) + ctx.dp(CELL_GAP_DP)).let {
            LinearGradient(it, it, it + ctx.dp(cellDp), it + ctx.dp(cellDp), GRAD, null, Shader.TileMode.CLAMP)
        }

        init {
            val s = ctx.dp(cellDp * CELL_COUNT + CELL_GAPS_TOTAL).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s)
        }

        override fun onDraw(c: Canvas) {
            val cell = context.dp(cellDp); val gap = context.dp(CELL_GAP_DP); val rad = context.dp(CELL_RADIUS_DP)
            for (r in -1..1) for (col in -1..1) {
                val x = (col + 1) * (cell + gap); val y = (r + 1) * (cell + gap)
                val anchor = r == 0 && col == 0
                val on = shape.offsets.contains(r to col)
                p.shader = if (anchor) grad else null
                p.color = when { anchor -> ON; on -> ON_TILE_COLOR; else -> SUBTLE_STROKE }
                c.drawRoundRect(x, y, x + cell, y + cell, rad, rad, p)
            }
        }
    }

    fun shapeName(s: Shape) = when (s) {
        Shape.H3 -> "3-Tile Horizontal" to "Left & right"
        Shape.L -> "L-shape (┌)" to "Right & down"
        Shape.O -> "2×2" to "Right, down & bottom right"
        Shape.T -> "T-shape" to "Left, right & down"
        Shape.PLUS -> "Cross" to "Up, down, left & right"
    }
}
