package dev.grumb13.soulshelper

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

    val BOLD: Typeface = Typeface.create(Typeface.DEFAULT, 700, false)
    val HEAVY: Typeface = Typeface.create(Typeface.DEFAULT, 800, false)

    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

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
    fun bannerCard(ctx: Context, res: Int?, bgColor: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 1f,
                   fadeStart: Float = 0.28f, fadeEnd: Float = 0.94f, bgFadeFrom: Float = -1f): Drawable {
        // [bgFadeFrom] >= 0: hele kortet (også baggrunden) fader til gennemsigtigt fra den andel af bredden mod højre.
        // [res] null: kun baggrunden (pille uden billede, fx med et ikon ovenpå).
        val bmp = res?.let { bitmap(ctx, it) }
        val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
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
                    val clear = bgColor and 0x00FFFFFF
                    val mid = withAlpha(bgColor, 0x99)
                    p.color = 0xFF000000.toInt()
                    p.shader = LinearGradient(x0, 0f, x1.coerceAtLeast(x0 + 1f), 0f,
                        intArrayOf(clear, mid, bgColor), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
                    c.drawRect(x0, rect.top, rect.right, rect.bottom, p)
                    p.shader = null
                }
                c.restore()   // klip af: masken skal også ramme klippets bløde kantpixels, ellers står en streg tilbage
                if (fadeOut) {
                    // Blød udtoning (ease-out) af alt, så kortet ikke har nogen højre kant.
                    val f0 = rect.left + rect.width() * bgFadeFrom
                    mask.shader = LinearGradient(f0, 0f, rect.right, 0f,
                        // Helt gennemsigtig før kanten, så den runde ende aldrig anes.
                        intArrayOf(0xFF000000.toInt(), 0x99000000.toInt(), 0x26000000, 0x00000000),
                        floatArrayOf(0f, 0.35f, 0.68f, 0.86f), Shader.TileMode.CLAMP)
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
        setLineSpacing(0f, 1.25f)
    }

    fun icon(ctx: Context, res: Int, color: Int, sizeDp: Int) = ImageView(ctx).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
    }

    /** Lille rundet flise med et farvet ikon (som i mockuppen). */
    fun iconTile(ctx: Context, res: Int, color: Int, sizeDp: Int = 36, radiusDp: Float = 11f): View = FrameLayout(ctx).apply {
        background = rounded(ctx, withAlpha(color, 0x24), radiusDp)
        addView(ImageView(ctx).apply { setImageResource(res); imageTintList = ColorStateList.valueOf(color) },
            FrameLayout.LayoutParams(ctx.dp(sizeDp * 0.56f).toInt(), ctx.dp(sizeDp * 0.56f).toInt(), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
    }

    fun vertical(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun horizontal(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight)

    /** Knap. [kind]: "pri" (gradient), "sec" (diskret), "danger" (rød). */
    fun button(ctx: Context, label: String, kind: String = "pri", small: Boolean = false, onClick: () -> Unit) =
        text(ctx, label, if (small) 12f else 13.5f, if (kind == "danger") RED else ON, HEAVY).apply {
            gravity = Gravity.CENTER
            minHeight = ctx.dp(44)
            isFocusable = true
            setPadding(ctx.dp(if (small) 12 else 16), 0, ctx.dp(if (small) 12 else 16), 0)
            background = when (kind) {
                "pri" -> gradient(ctx, if (small) 11f else 14f)
                "danger" -> rounded(ctx, withAlpha(RED, 0x1F), if (small) 11f else 14f)
                else -> rounded(ctx, 0x12FFFFFF, if (small) 11f else 14f)
            }
            isClickable = true
            foreground = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, rounded(ctx, 0xFFFFFFFF.toInt(), if (small) 11f else 14f))
            setOnClickListener { onClick() }
        }

    /** Segmenteret valg (fx 80 % / Full). */
    fun segmented(ctx: Context, options: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val row = horizontal(ctx).apply {
            setPadding(ctx.dp(3), ctx.dp(3), ctx.dp(3), ctx.dp(3))
            background = rounded(ctx, 0x59000000, 13f, 0x0DFFFFFF)
        }
        fun paint(sel: Int) {
            for (i in 0 until row.childCount) {
                val t = row.getChildAt(i) as TextView
                t.isSelected = i == sel
                t.background = if (i == sel) gradient(ctx, 10f) else null
                t.setTextColor(if (i == sel) 0xFFFFFFFF.toInt() else MUTED)
            }
        }
        options.forEachIndexed { i, o ->
            row.addView(text(ctx, o, 12f, MUTED, HEAVY).apply {
                gravity = Gravity.CENTER; minWidth = ctx.dp(44); minHeight = ctx.dp(44)
                isFocusable = true
                setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
                setOnClickListener { paint(i); onPick(i) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        paint(selected)
        return row
    }

    /** Kontakt (on/off), tegnet i appens stil. */
    class Switch(ctx: Context, on: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
        var on = on
            set(v) { field = v; stateDescription = if (v) "On" else "Off"; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grad = LinearGradient(0f, 0f, ctx.dp(44f), ctx.dp(26f), GRAD, null, Shader.TileMode.CLAMP)

        init {
            layoutParams = LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48))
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
            val h = context.dp(26f); val w = context.dp(44f)
            c.save(); c.translate((width - w) / 2f, (height - h) / 2f)
            p.shader = if (on) grad else null
            p.color = if (on) ON else 0xFF2A2848.toInt()
            c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
            p.shader = null
            p.color = if (on) 0xFFFFFFFF.toInt() else 0xFF8D8AB0.toInt()
            val r = h / 2 - context.dp(3f)
            c.drawCircle(if (on) w - h / 2 else h / 2, h / 2, r, p)
            c.restore()
        }
    }

    /** Række med tekst (og evt. undertekst) til venstre og en kontrol til højre. */
    fun row(ctx: Context, title: String, sub: String? = null, control: View? = null): LinearLayout = horizontal(ctx).apply {
        minimumHeight = ctx.dp(48)
        setPadding(0, ctx.dp(6), 0, ctx.dp(6))
        val col = vertical(ctx)
        col.addView(text(ctx, title, 13f))
        sub?.let { col.addView(text(ctx, it, 12f, MUTED).apply { setPadding(0, ctx.dp(2), 0, 0) }) }
        if (control is Switch && control.contentDescription == null) control.contentDescription = title
        addView(col, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        control?.let { addView(it) }
    }

    /** Række for et event med dets banner bag teksten (eller ikon, når appen er bygget uden bannere). */
    fun eventRow(ctx: Context, e: Event, sub: String, control: View? = null): LinearLayout = row(ctx, e.name, sub, control).apply {
        val ban = e.banner
        // Uden eget banner (Screenshot): samme kort som de andre, med ikonet midt på bannerets plads.
        // I en app helt uden bannere er alle rækker enkle ikonrækker.
        val card = ban != null || Content.tools.any { it.banner != null }
        if (!card) {
            minimumHeight = ctx.dp(56)
            addView(iconTile(ctx, e.icon, e.color, 32, 10f), 0)
        } else {
            minimumHeight = ctx.dp(62)
            setPadding(0, ctx.dp(6), ctx.dp(8), ctx.dp(6))
            background = bannerCard(ctx, ban, 0xFF1A1838.toInt(), 12f, withAlpha(e.color, 0x40), fadeStart = 0.25f, fadeEnd = 0.70f).let {
                if (ban != null) it else android.graphics.drawable.LayerDrawable(arrayOf(it, android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(withAlpha(e.color, 0x40), withAlpha(e.color, 0), withAlpha(e.color, 0))).apply { cornerRadius = ctx.dp(12f) }))
            }
            layoutParams = lp().apply { topMargin = ctx.dp(6); bottomMargin = ctx.dp(6) }
            if (ban == null) addView(iconTile(ctx, e.icon, e.color, 40, 12f).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = ctx.dp(22) }, 0)
        }
        val col = getChildAt(if (ban == null) 1 else 0) as LinearLayout
        (col.getChildAt(0) as TextView).typeface = BOLD
        (col.layoutParams as LinearLayout.LayoutParams).apply { marginStart = ctx.dp(if (ban != null) 84 else if (card) 22 else 12); marginEnd = ctx.dp(8) }
    }

    /**
     * Alle værktøjer i én ens liste, i appen og i boblens ark. Et tryk på en række folder dens
     * indstillinger ud; "Start" virker også, når den er foldet ind.
     */
    fun toolList(ctx: Context, prefs: Prefs, inApp: Boolean, onExpanded: ((View) -> Unit)? = null,
                 onPractice: ((ToolId) -> Unit)? = null, onStart: (ToolId) -> Unit): View =
        group(ctx, *Content.tools.map { e ->
            val id = e.tool!!
            val sub = when (id) {
                ToolId.LUCKY -> "Shows where each block goes"
                ToolId.PETS -> "Start it before the round begins"
                ToolId.BINGO -> "Marks the best slot to open"
                ToolId.MIMIC -> "Marks the best tile to bomb"
                ToolId.SWEET -> "Shows what to swap before you draw"
                ToolId.HERO -> "Follows the card. Needs screen recording"
                ToolId.COLLAGE -> e.subtitle
            }
            val head = eventRow(ctx, e, sub, button(ctx, "Start", small = true) { onStart(id) }.apply { contentDescription = "Start ${e.name}" })
            val box = vertical(ctx)
            if (inApp && onPractice != null) box.addView(button(ctx, "Practice ${e.name}", "sec") { onPractice(id) }, lp())
            when (id) {
                ToolId.LUCKY -> box.addView(luckyGoalRow(ctx, prefs))
                ToolId.BINGO -> box.addView(bingoGoalRow(ctx, prefs))
                ToolId.SWEET -> box.addView(sweetGoalRow(ctx, prefs))
                else -> Unit
            }
            if (inApp) box.addView(row(ctx, "Show in bubble", null, Switch(ctx, prefs.inBubble(e.id)) { prefs.setInBubble(e.id, it) }.apply {
                contentDescription = "Show ${e.name} in bubble"
            }))
            if (id != ToolId.COLLAGE) box.addView(calibrationRow(ctx, prefs, id))
            if (box.childCount == 0) return@map head      // intet at folde ud
            val item = vertical(ctx).apply { addView(head); addView(box, lp()) }
            collapsible(ctx, head, box, prefs.toolOpen(e.id), { prefs.setToolOpen(e.id, it) }) { onExpanded?.invoke(item) }
            item
        }.toTypedArray())

    /** Målet i Lucky Puzzle, ens i appen og boblen. */
    fun luckyGoalRow(ctx: Context, prefs: Prefs): View =
        row(ctx, "Goal per round", "80 % opens the round chest",
            segmented(ctx, listOf("80 %", "Full"), if (prefs.luckyFull) 1 else 0) { prefs.luckyFull = it == 1 })

    /** Værktøjets gemte kalibrering, med en knap der sletter den, så der måles forfra ved næste start. */
    fun calibrationRow(ctx: Context, prefs: Prefs, id: ToolId): View {
        // Find a Hero måler bordet i hver runde under optagelsen, så der er intet at gemme.
        if (id == ToolId.HERO) return row(ctx, "Calibration", "Measured live in every round, nothing is saved")
        val sub = text(ctx, "", 11f, MUTED).apply { setPadding(0, ctx.dp(2), 0, 0) }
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
        max = 70; progress = prefs.idleAlpha - 30
        progressTintList = ColorStateList.valueOf(VIOLET); thumbTintList = ColorStateList.valueOf(ON)
        contentDescription = "Idle opacity"
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) { if (user) prefs.idleAlpha = v + 30 }
            override fun onStartTrackingTouch(s: SeekBar?) = Unit
            override fun onStopTrackingTouch(s: SeekBar?) = Unit
        })
        layoutParams = LinearLayout.LayoutParams(ctx.dp(130), -2)
    })

    /** Kort-gruppe med tynde skillelinjer mellem rækkerne. */
    fun group(ctx: Context, vararg rows: View): LinearLayout = vertical(ctx).apply {
        background = rounded(ctx, CARD, 16f, 0x0AFFFFFF)
        setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
        rows.forEachIndexed { i, r ->
            if (i > 0) addView(View(ctx).apply { setBackgroundColor(0x0DFFFFFF) }, lp(h = 1))
            addView(r)
        }
    }

    /**
     * Gør [content] foldbar under [head]: tryk på hovedet folder ud/ind med en højde-animation,
     * så alt under kortet glider med i stedet for at hoppe. [onToggle] gemmer tilstanden;
     * [onExpanded] kaldes, når udfoldningen er færdig (fx for at rulle kortet helt frem).
     */
    fun collapsible(ctx: Context, head: LinearLayout, content: View, open: Boolean,
                    onToggle: (Boolean) -> Unit, onExpanded: (() -> Unit)? = null) {
        var isOpen = open
        var anim: ValueAnimator? = null
        val chev = icon(ctx, R.drawable.ic_chev, MUTED, 20).apply { rotation = if (open) 180f else 0f }
        head.addView(chev, (chev.layoutParams as LinearLayout.LayoutParams).apply { marginStart = ctx.dp(8) })
        content.visibility = if (open) View.VISIBLE else View.GONE
        content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { anim?.cancel() }
        })
        head.isClickable = true
        head.foreground = RippleDrawable(ColorStateList.valueOf(0x1FFFFFFF), null, rounded(ctx, 0xFFFFFFFF.toInt(), 12f))
        fun describe() { head.stateDescription = if (isOpen) "Expanded" else "Collapsed" }
        describe()
        head.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
                info.addAction(if (isOpen) AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE else AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND)
            }
            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE) { host.performClick(); return true }
                return super.performAccessibilityAction(host, action, args)
            }
        }
        head.setOnClickListener {
            isOpen = !isOpen
            onToggle(isOpen); describe()
            chev.animate().rotation(if (isOpen) 180f else 0f).setDuration(200).start()
            anim?.cancel()
            val lp = content.layoutParams
            val from = if (content.visibility == View.VISIBLE) content.height else 0
            val to = if (isOpen) {
                val w = (content.parent as View).let { it.width - it.paddingLeft - it.paddingRight }
                content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                content.measuredHeight
            } else 0
            content.visibility = View.VISIBLE
            lp.height = from; content.layoutParams = lp
            anim = ValueAnimator.ofInt(from, to).apply {
                duration = 220; interpolator = DecelerateInterpolator()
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
                        if (isOpen) onExpanded?.invoke() else content.visibility = View.GONE
                    }
                })
                start()
            }
        }
    }

    fun caption(ctx: Context, s: String) = text(ctx, s.uppercase(), 10.5f, DIM, BOLD).apply {
        letterSpacing = 0.1f
        setPadding(ctx.dp(6), ctx.dp(16), ctx.dp(6), ctx.dp(6))
    }

    /** Guide-afsnit: titel og brødtekst. */
    fun section(ctx: Context, s: Section): View = vertical(ctx).apply {
        background = rounded(ctx, CARD, 18f, 0x0AFFFFFF)
        setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
        addView(text(ctx, s.title, 13.5f, ON, BOLD))
        addView(text(ctx, s.body, 12.5f, 0xFFC3C0DE.toInt()).apply { setPadding(0, ctx.dp(5), 0, 0) })
        layoutParams = lp().apply { bottomMargin = ctx.dp(8) }
    }

    /** Lille 3×3-tegning af en form; feltet man trykker på er fremhævet. */
    class ShapeView(ctx: Context, private val shape: Shape, private val cellDp: Float = 18f) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grad = (ctx.dp(cellDp) + ctx.dp(3f)).let { LinearGradient(it, it, it + ctx.dp(cellDp), it + ctx.dp(cellDp), GRAD, null, Shader.TileMode.CLAMP) }   // det midterste felt

        init {
            val s = ctx.dp(cellDp * 3 + 6).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s)
        }

        override fun onDraw(c: Canvas) {
            val cell = context.dp(cellDp); val gap = context.dp(3f); val rad = context.dp(5f)
            for (r in -1..1) for (col in -1..1) {
                val x = (col + 1) * (cell + gap); val y = (r + 1) * (cell + gap)
                val anchor = r == 0 && col == 0
                val on = shape.offsets.contains(r to col)
                p.shader = if (anchor) grad else null
                p.color = when { anchor -> ON; on -> 0x8C7B5CFF.toInt(); else -> 0x0DFFFFFF }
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
