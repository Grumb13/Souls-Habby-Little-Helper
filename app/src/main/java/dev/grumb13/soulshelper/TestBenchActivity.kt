package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.PetGrid
import dev.grumb13.soulshelper.game.Shape
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Indbygget testbænk til alle værktøjer – tegnet 100 % i kode uden skærmbilleder fra spillet.
 * Boblen ser testbænken som spillet, så alle scannere, løsere og overlays kan afprøves direkte.
 */
class TestBenchActivity : Activity() {
    private var activeView: BenchView? = null
    private lateinit var panel: PracticePanel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupTool(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        activeView?.onStopBench()
        setupTool(intent)
    }

    private fun setupTool(intent: Intent) {
        val tool = intent.getStringExtra(EXTRA_TOOL)?.let { name -> ToolId.entries.firstOrNull { it.name == name } } ?: ToolId.LUCKY
        val ev = Content.tools.first { it.tool == tool }

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        val status = Ui.text(this, "", 11.5f, Ui.MUTED)
        var primaryButton: android.widget.TextView? = null
        var labelFor: (() -> String)? = null
        val report: (String) -> Unit = { s ->
            status.text = s
            primaryButton?.let { b -> labelFor?.let { b.text = it() } }
        }
        val bench: BenchView = when (tool) {
            ToolId.LUCKY -> LuckyBenchView(this) { report(it) }
            ToolId.PETS -> PetBenchView(this) { report(it) }
            ToolId.BINGO -> BingoBenchView(this) { report(it) }
            ToolId.MIMIC -> MimicBenchView(this) { report(it) }
            ToolId.SWEET -> SweetBenchView(this) { report(it) }
            ToolId.HERO -> HeroBenchView(this) { report(it) }
            ToolId.COLLAGE -> TeamBenchView(this) { report(it) }
        }
        activeView = bench
        luckyGoal = (bench as? LuckyBenchView)?.goal
        labelFor = { bench.primaryLabel }
        root.addView(bench, FrameLayout.LayoutParams(-1, -1))

        panel = PracticePanel(this, tool, ev.color)
        if (visible) PracticePanel.active = panel
        val panelLp = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        root.addView(panel, panelLp)

        // Diskret kontrolpanel nederst i appens eget kortdesign (Ui.PANEL, iconTile, afrundet luk-knap).
        val bar = Ui.vertical(this).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Ui.rounded(this@TestBenchActivity, Ui.PANEL, 20f, Ui.LINE)
            elevation = dp(8f)
        }
        val topRow = Ui.horizontal(this)
        topRow.addView(Ui.iconTile(this, ev.icon, ev.color, 34, 11f))
        val info = Ui.vertical(this).apply {
            // Plads til to linjer status fra start, så brættet ikke flytter sig, når teksten bliver længere.
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50f * resources.configuration.fontScale.coerceIn(1f, 1.3f)).toInt()
            addView(Ui.text(this@TestBenchActivity, "PRACTICE · ${ev.name}".uppercase(), 9.5f, Ui.MUTED, Ui.HEAVY).apply { letterSpacing = 0.08f })
            addView(status.apply { setTextColor(Ui.ON); textSize = 12.5f; setPadding(0, dp(2), 0, 0) })
        }
        topRow.addView(info, Ui.lp(0, -2, 1f).apply { marginStart = dp(10); marginEnd = dp(8) })
        val closeBtn = FrameLayout(this).apply {
            // Trykfladen er 48 dp, selv om cirklen kun ses som 34.
            background = android.graphics.drawable.InsetDrawable(Ui.rounded(this@TestBenchActivity, 0x12FFFFFF, 17f), dp(7))
            setPadding(0, 0, 0, 0)
            contentDescription = "Close"
            addView(Ui.icon(this@TestBenchActivity, R.drawable.ic_close, Ui.ON, 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { finish() }
        }
        val extra = bench.extraControl(this)
        val big = resources.configuration.fontScale > 1.3f   // stor skrift: hver knap får sin egen linje
        if (extra == null && !big) {
            val pri = Ui.button(this, bench.primaryLabel, "pri", small = true) { panel.reset(); bench.onPrimary() }
            primaryButton = pri
            topRow.addView(pri, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            topRow.addView(closeBtn)
            bar.addView(topRow)
        } else {
            topRow.addView(closeBtn)
            bar.addView(topRow)
            val actions = (if (big) Ui.vertical(this) else Ui.horizontal(this)).apply { setPadding(0, dp(8), 0, 0) }
            if (extra != null) {
                if (big) actions.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(extra) }, Ui.lp().apply { bottomMargin = dp(8) })
                else actions.addView(extra, Ui.lp(0, -2, 1f).apply { marginEnd = dp(8) })
            }
            val pri = Ui.button(this, bench.primaryLabel, "pri", small = true) { panel.reset(); bench.onPrimary() }
            primaryButton = pri
            actions.addView(pri)
            bar.addView(actions)
        }

        val barLp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(14))
        }
        root.addView(bar, barLp)
        var navLeft = 0; var navTop = 0; var navRight = 0; var navBottom = 0
        fun syncLayout() {
            val w = root.width; val h = root.height
            if (w <= 0 || h <= 0) return
            val fallbackBar = h - dp(if (extra == null && !big) 88 else 132)
            val barTop = if (bar.height > 0 && bar.top > 0) bar.top else fallbackBar
            val panelTop = navTop + dp(8)
            val heightLimit = (barTop - panelTop - dp(6)).coerceAtLeast(dp(72))
            if (panel.heightLimit != heightLimit) panel.heightLimit = heightLimit
            val top = maxOf(panelTop, if (panel.openHeight > 0) panel.top + panel.openHeight + dp(4) else panelTop)
            val bottom = minOf(h, barTop - dp(4)).coerceAtLeast(top)
            val newTop = top.coerceAtLeast(0)
            val newBottomInset = (h - bottom).coerceAtLeast(0)
            if (bench.topInset != newTop || bench.bottomInset != newBottomInset ||
                bench.leftInset != navLeft || bench.rightInset != navRight) {
                bench.topInset = newTop
                bench.bottomInset = newBottomInset
                bench.leftInset = navLeft
                bench.rightInset = navRight
                bench.onInsetsChanged()
                bench.invalidate()
            }
        }
        root.setOnApplyWindowInsetsListener { _, ins ->
            val nav = ins.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
            navLeft = nav.left; navTop = nav.top; navRight = nav.right; navBottom = nav.bottom
            panelLp.setMargins(navLeft + dp(12), navTop + dp(8), navRight + dp(12), 0)
            panel.requestLayout()
            barLp.leftMargin = navLeft + dp(12); barLp.rightMargin = navRight + dp(12)
            barLp.bottomMargin = navBottom + dp(14)
            bar.requestLayout()
            root.post { syncLayout() }
            ins
        }
        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncLayout() }
        root.addOnLayoutChangeListener(relayout)
        panel.addOnLayoutChangeListener(relayout)
        bar.addOnLayoutChangeListener(relayout)

        // Som MainActivity: uden dette lægger Android 11-14 selv luft til bundlinjen, oven i vores egen.
        @Suppress("DEPRECATION") window.setDecorFitsSystemWindows(false)
        setContentView(root)
        root.post { syncLayout() }
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onResume() {
        super.onResume()
        PracticePanel.active = panel
        luckyGoal = (activeView as? LuckyBenchView)?.goal
        visible = true
        HelperService.refreshFront()
    }

    override fun onPause() {
        if (PracticePanel.active === panel) PracticePanel.active = null
        visible = false
        HelperService.refreshFront()
        activeView?.onStopBench()
        super.onPause()
    }

    companion object {
        const val EXTRA_TOOL = "tool"
        /** Læses af boble-tjenesten (samme proces): testbænken tæller som Souls. */
        @Volatile var visible = false
        internal var luckyGoal: Int? = null
    }
}

private abstract class BenchView(ctx: Context) : View(ctx) {
    open val primaryLabel: String = "Reset"
    var bottomInset: Int = 0
    var topInset: Int = 0
    var leftInset: Int = 0
    var rightInset: Int = 0
    protected fun area(): PracticeArea = PracticeGeometry.area(width, height, leftInset, topInset, rightInset, bottomInset)
    protected fun effW(): Float = minOf(width.toFloat(), height * 9f / 16f)
    abstract fun onPrimary()
    open fun extraControl(ctx: Context): View? = null
    open fun onInsetsChanged() = Unit
    open fun onStopBench() = Unit
}

// ------------------------------------------------------------------ 1. Lucky Puzzle

/** Syntetisk 5×5 Lucky Puzzle-bræt i nøjagtige referencekoordinater og farver for Calibrator + Detector. */
private class LuckyBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD8D4EA.toInt(); textAlign = Paint.Align.CENTER; typeface = Ui.BOLD }
    private val rnd = Random(SystemClock.uptimeMillis())
    var goal = Prefs(ctx).luckyTarget
        private set
    private var mask = 0
    private var current: Shape = nextShape()
    private var hold: Shape? = null
    private var placements = 0
    private var previewPos: Pair<Int, Int>? = null
    private var downX = 0f
    private var downY = 0f

    init { updateStatus() }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Goal", 12f, Ui.MUTED, Ui.BOLD), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(8) })
        addView(Ui.segmented(ctx, listOf("20", "25"), if (goal == LuckyPractice.GOAL_25) 1 else 0) { i ->
            goal = if (i == 1) LuckyPractice.GOAL_25 else LuckyPractice.GOAL_20
            TestBenchActivity.luckyGoal = goal
            HelperService.practiceGoalChanged()
            if (LuckyPractice.reached(Board.count(mask), goal)) previewPos = null
            updateStatus(); invalidate()
        })
    }

    private val fit get() = PracticeGeometry.fit(area(), PracticeGeometry.LUCKY)
    private val s get() = fit.scale
    private val xOff get() = fit.xOff
    private val yOff get() = fit.yOff
    private fun x(v: Float) = xOff + v * s
    private fun y(v: Float) = yOff + v * s
    private val grid get() = BoardGrid(x(BoardGrid.REF_X0), y(BoardGrid.REF_Y0), BoardGrid.REF_PITCH * s)

    private fun nextShape() = Shape.entries[rnd.nextInt(Shape.entries.size)]

    override fun onPrimary() {
        mask = 0; current = nextShape(); hold = null; placements = 0; previewPos = null
        updateStatus(); invalidate()
    }

    private fun updateStatus() {
        val n = Board.count(mask)
        val pv = previewPos
        onStatus(when {
            LuckyPractice.reached(n, goal) ->
                if (goal == LuckyPractice.GOAL_25) "Board complete (25/25) · $placements moves"
                else "Goal reached (${LuckyPractice.flipped(n, goal)}/$goal) · $placements moves"
            pv != null -> "Previewing ${current.label} · tap Choose or Cancel"
            else -> "Flipped ${LuckyPractice.flipped(n, goal)}/$goal · $placements move${if (placements == 1) "" else "s"} · tap tile or Hold"
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.x; downY = e.y; return true }
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        if (hypot(e.x - downX, e.y - downY) > context.dp(20f)) return true
        if (LuckyPractice.reached(Board.count(mask), goal)) return true

        val pv = previewPos
        if (pv != null) {
            val cancelBox = RectF(x(96f), y(896f), x(232f), y(972f))
            val chooseBox = RectF(x(246f), y(896f), x(382f), y(972f))
            if (cancelBox.contains(e.x, e.y)) {
                previewPos = null; updateStatus(); invalidate(); return true
            }
            if (chooseBox.contains(e.x, e.y)) {
                mask = Board.place(mask, current, pv.first, pv.second)
                placements++
                current = nextShape()
                previewPos = null
                updateStatus(); invalidate(); return true
            }
            val g = grid; val h = g.tileSize / 2f
            for (r in 0 until Board.N) for (c in 0 until Board.N) {
                if (e.x in g.cx(c) - h..g.cx(c) + h && e.y in g.cy(r) - h..g.cy(r) + h) {
                    if (Board.isValid(mask, current, r, c)) {
                        previewPos = r to c; updateStatus(); invalidate()
                    }
                    return true
                }
            }
            return true
        }

        if (LuckyPractice.reached(Board.count(mask), goal)) return true
        val g = grid; val h = g.tileSize / 2f
        for (r in 0 until Board.N) for (c in 0 until Board.N) {
            if (e.x in g.cx(c) - h..g.cx(c) + h && e.y in g.cy(r) - h..g.cy(r) + h) {
                if (Board.isValid(mask, current, r, c)) {
                    previewPos = r to c
                    updateStatus(); invalidate()
                }
                return true
            }
        }
        val holdSwapBox = RectF(x(84f), y(876f), x(218f), y(988f))
        if (holdSwapBox.contains(e.x, e.y)) {
            if (hold == null) {
                hold = current; current = nextShape()
            } else {
                val t = hold!!; hold = current; current = t
            }
            updateStatus(); invalidate()
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF1E1B28.toInt())
        val g = grid

        // Brætramme + fuger i nøjagtig fugefarve (104, 90, 72) så både indre fuger og ydre ramme ses af Calibrator.
        p.style = Paint.Style.FILL
        p.color = 0xFF685A48.toInt()
        c.drawRect(x(96f), y(559f), x(380f), y(843f), p)

        // 25 felter (51 px ud af 55 px pitch → 4 px rene fuger i reference-skala).
        val half = 25.5f * s
        val rad = 6.5f * s
        val pv = previewPos
        val pvMask = if (pv != null) Board.cover(current, pv.first, pv.second) else 0
        for (r in 0 until Board.N) for (col in 0 until Board.N) {
            val cx = g.cx(col); val cy = g.cy(r)
            val bit = Board.bit(r, col)
            val flipped = mask and bit != 0
            val inPv = pvMask and bit != 0
            if (inPv) {
                // Grøn forhåndsvisning i Detector.classify's grønne bånd (g > r og (g-r)/g >= 0.30).
                p.color = 0xFF39C868.toInt()
                c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, rad, rad, p)
            } else if (flipped) {
                p.color = 0xFFE9DCC0.toInt()
                c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, rad, rad, p)
                p.color = 0xFFD4A843.toInt()
                c.drawCircle(cx, cy, half * 0.34f, p)
            } else {
                // Brunt kløverfelt (122, 91, 65) – præcis i Detector.classify's brune bånd.
                p.color = 0xFF7A5B41.toInt()
                c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, rad, rad, p)
            }
        }

        if (pv != null) {
            p.color = 0xFF5A4E44.toInt()
            c.drawRoundRect(x(96f), y(900f), x(232f), y(964f), 14f * s, 14f * s, p)
            // Varm smaragdgrøn (b - r = 6 <= 30), så knappen aldrig forveksles med Detector.isTeal() i CURRENT-boksen.
            p.color = 0xFF3A8A40.toInt()
            c.drawRoundRect(x(246f), y(900f), x(382f), y(964f), 14f * s, 14f * s, p)
            text.textSize = 16f * s
            c.drawText("Cancel", x(164f), y(938f), text)
            c.drawText("Choose", x(314f), y(938f), text)
        } else {
            // Hold-boks, byt-knap (⇌) og aktuel blok-boks (R+G+B = 206 >= 150, så tomme celler ikke rammer Detector.isUnknown).
            p.color = 0xFF423A52.toInt()
            c.drawRoundRect(x(97f), y(888f), x(178f), y(968f), 12f * s, 12f * s, p)
            c.drawRoundRect(x(205f), y(880f), x(335f), y(980f), 14f * s, 14f * s, p)
            text.textSize = 18f * s
            c.drawText("⇌", x(191f), y(934f), text)
            text.textSize = 11f * s
            c.drawText("HOLD", x(137.5f), y(984f), text)
            c.drawText("CURRENT", x(270f), y(996f), text)

            drawShape(c, current, x(270f), y(930f), 26f, 0xFF3FE0C5.toInt())
            hold?.let { drawShape(c, it, x(137.5f), y(928f), 18.5f, 0xFF56948F.toInt()) }
        }
    }

    private fun drawShape(c: Canvas, sh: Shape, cx: Float, cy: Float, refPitch: Float, col: Int) {
        val pitch = refPitch * s; val size = (refPitch - 2.5f) * s
        val rows = sh.pattern.maxOf { it.first } + 1
        val cols = sh.pattern.maxOf { it.second } + 1
        val ox = cx - cols * pitch / 2f; val oy = cy - rows * pitch / 2f
        p.color = col
        for ((r, colIdx) in sh.pattern) {
            val px = ox + colIdx * pitch; val py = oy + r * pitch
            c.drawRoundRect(px, py, px + size, py + size, 4f * s, 4f * s, p)
        }
    }
}

// ------------------------------------------------------------------ 2. Pet Memory

/** Syntetisk 4×3 Pet Memory med 3 sek. nedtælling og fuldt spilbar par-matching. */
private class PetBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Ui.HEAVY }
    private val hues = intArrayOf(0xFFB03A2E.toInt(), 0xFF2E86C1.toInt(), 0xFF28B463.toInt(), 0xFFD4AC0D.toInt(), 0xFF7D3C98.toInt(), 0xFFE67E22.toInt())

    private var order = IntArray(PetGrid.CARDS)
    private var open = BooleanArray(PetGrid.CARDS)
    private var matched = BooleanArray(PetGrid.CARDS)
    private var picked = -1
    private var locked = false
    private var countdown = 0
    private var started = false

    override val primaryLabel = "Start round"

    init {
        resetBoard()
        onStatus("Tap Start round for 3 s countdown")
    }

    private fun resetBoard() {
        handler.removeCallbacksAndMessages(null)
        val deck = (0 until 6).flatMap { listOf(it, it) }.shuffled()
        order = deck.toIntArray()
        open = BooleanArray(PetGrid.CARDS)
        matched = BooleanArray(PetGrid.CARDS)
        picked = -1; locked = false; countdown = 0; started = false
        invalidate()
    }

    override fun onPrimary() {
        resetBoard()
        started = true; locked = true
        open.fill(true)
        countdown = 3
        tickCountdown()
    }

    private fun tickCountdown() {
        if (countdown > 0) {
            onStatus("Memorise the cards · $countdown s")
            invalidate()
            val next = countdown - 1
            handler.postDelayed({ countdown = next; tickCountdown() }, 1000)
        } else {
            open.fill(false); locked = false
            onStatus("0/6 pairs · tap two matching cards")
            invalidate()
        }
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        if (locked) {
            locked = false
            countdown = 0
            for (i in open.indices) if (!matched[i]) open[i] = false
            val donePairs = matched.count { it } / 2
            onStatus(if (donePairs == 6) "All 6 pairs found!" else "$donePairs/6 pairs · tap two matching cards")
            invalidate()
        }
    }

    private fun grid(): PetGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.PETS)
        return PetGrid(fit.x(270f), fit.y(265f), fit.scale)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || locked || !started) return true
        val g = grid(); val hw = g.cardW / 2f; val hh = g.cardH / 2f
        for (i in 0 until PetGrid.CARDS) {
            if (matched[i] || open[i]) continue
            if (e.x in g.x(i) - hw..g.x(i) + hw && e.y in g.y(i) - hh..g.y(i) + hh) {
                open[i] = true
                if (picked < 0) {
                    picked = i
                } else {
                    val first = picked; picked = -1
                    if (order[first] == order[i]) {
                        matched[first] = true; matched[i] = true
                        val donePairs = matched.count { it } / 2
                        onStatus(if (donePairs == 6) "All 6 pairs found!" else "$donePairs/6 pairs found")
                    } else {
                        locked = true
                        handler.postDelayed({ open[first] = false; open[i] = false; locked = false; invalidate() }, 700)
                    }
                }
                invalidate()
                return true
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF35506B.toInt())
        val g = grid(); val k = g.scale
        for (i in 0 until PetGrid.CARDS) {
            val l = g.x(i) - g.cardW / 2f; val t = g.y(i) - g.cardH / 2f
            fun rect(col: Int, x: Float, y: Float, w: Float, h: Float) {
                p.color = col
                c.drawRect(l + x * k, t + y * k, l + (x + w) * k, t + (y + h) * k, p)
            }
            rect(0xFF9A8070.toInt(), 0f, 0f, 88f, 105f)
            if (open[i] || matched[i]) {
                val m = order[i]
                rect(hues[m], 6f, 6f, 76f, 93f)
                rect(0xFFF4F4F4.toInt(), 14f + m * 6f, 30f, 26f, 40f)
                rect(0xFF1A1A2A.toInt(), 30f, 14f + m * 9f, 34f, 14f)
            } else {
                rect(0xFF4A2F5E.toInt(), 6f, 6f, 76f, 93f)
                rect(0xFFE0C070.toInt(), 26f, 34f, 36f, 36f)
            }
        }
        if (countdown > 0) {
            text.textSize = 44f * k
            p.color = 0xAA0B0B1A.toInt()
            val timerX = g.cx
            val timerY = g.cy - 223f * k
            c.drawCircle(timerX, timerY, 34f * k, p)
            c.drawText("$countdown", timerX, timerY - (text.ascent() + text.descent()) / 2f, text)
        }
    }
}

// ------------------------------------------------------------------ 3. Magic Bingo

/** Syntetisk 5×5 Magic Bingo med spillertræk + spillets tilfældige felt efter 350 ms. */
private class BingoBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(SystemClock.uptimeMillis())
    private val round = dev.grumb13.soulshelper.game.PracticeBingo()
    private val open get() = round.open
    private var waiting = false
    private val mine = 0xFF62277F.toInt()
    private val randomTile = 0xFF134678.toInt()

    init { updateStatus() }

    override fun onPrimary() {
        handler.removeCallbacksAndMessages(null)
        round.reset(); waiting = false
        updateStatus(); invalidate()
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        if (waiting) {
            val closed = (0 until Bingo.CELLS).filter { open shr it and 1 == 0 }
            if (closed.isNotEmpty() && Integer.bitCount(open) % 2 == 1) round.mark(closed.random(rnd), false, SystemClock.uptimeMillis())
            waiting = false; updateStatus(); invalidate()
        }
    }

    private fun grid(): BingoGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.BINGO)
        return BingoGrid(fit.x(270f), fit.y(235f), fit.scale)
    }

    private fun updateStatus() {
        val n = Integer.bitCount(open); val b = Bingo.bingos(open)
        onStatus(when {
            n >= Bingo.OPENED -> "Finished · $b bingo${if (b == 1) "" else "s"}"
            waiting -> "Opening random slot…"
            else -> "Turn ${n / 2 + 1}/${Bingo.TURNS} · $b bingo${if (b == 1) "" else "s"} · tap a slot"
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || waiting || Integer.bitCount(open) >= Bingo.OPENED) return true
        val g = grid(); val h = g.half
        for (i in 0 until Bingo.CELLS) {
            if (open shr i and 1 == 1) continue
            if (e.x in g.x(i) - h..g.x(i) + h && e.y in g.y(i) - h..g.y(i) + h) {
                round.mark(i, true, SystemClock.uptimeMillis())
                waiting = true
                updateStatus(); invalidate()
                handler.postDelayed({
                    val closed = (0 until Bingo.CELLS).filter { open shr it and 1 == 0 }
                    if (closed.isNotEmpty()) round.mark(closed.random(rnd), false, SystemClock.uptimeMillis())
                    waiting = false
                    updateStatus(); invalidate()
                }, 400)
                return true
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFFC8A070.toInt())
        val g = grid(); val k = g.scale
        p.style = Paint.Style.FILL
        p.color = 0xFF827665.toInt()
        c.drawRect(g.cx - 178f * k, g.cy - 178f * k, g.cx + 178f * k, g.cy + 178f * k, p)
        val h = g.half
        for (i in 0 until Bingo.CELLS) {
            val x = g.x(i); val y = g.y(i)
            val isOpen = open shr i and 1 == 1
            p.color = if (isOpen) (if (round.mine(i)) mine else randomTile) else 0xFFDCAD68.toInt()
            c.drawRect(x - h, y - h, x + h, y + h, p)
            if (isOpen) {
                // Lille ikon midt i feltet (langt inden for feltets yderkant, som BingoScanner måler).
                p.color = 0xFFD9C08C.toInt()
                if (round.mine(i)) c.drawCircle(x, y, 9f * k, p)
                else c.drawRect(x - 8*k, y - 8*k, x + 8*k, y + 8*k, p)
            }
        }
        val now = SystemClock.uptimeMillis()
        var animating = false
        val gold = 0xFFFFDC68.toInt()
        p.strokeCap = Paint.Cap.ROUND
        // Tynd streg: kantprøverne skal stadig se det mørke felt, også ved en krydsning.
        Bingo.LINES.forEachIndexed { j, line ->
            val start = round.since[j]
            if (start >= 0) {
                val a = Integer.numberOfTrailingZeros(line); val b = 31 - Integer.numberOfLeadingZeros(line)
                val f = ((now - start) / 300f).coerceIn(0f, 1f)
                if (f < 1f) animating = true
                val x = g.x(a) + f * (g.x(b) - g.x(a)); val y = g.y(a) + f * (g.y(b) - g.y(a))
                p.strokeWidth = 6f*k; p.color = 0x38FFCC40
                c.drawLine(g.x(a), g.y(a), x, y, p)
                p.strokeWidth = 2.4f*k; p.color = gold
                c.drawLine(g.x(a), g.y(a), x, y, p)
            }
        }
        c.save(); c.translate(g.cx, g.cy); c.scale(k, k)
        p.typeface = Ui.HEAVY; p.textSize = 19f; p.textAlign = Paint.Align.LEFT
        p.color = mine; c.drawCircle(-157f, -205f, 9f, p)
        p.color = randomTile; c.drawRect(-59f, -214f, -41f, -196f, p)
        p.color = 0xFF281A16.toInt(); c.drawText("You", -139f, -198f, p); c.drawText("Random", -32f, -198f, p)
        val n = Integer.bitCount(open)
        c.drawText("Turn ${minOf(n / 2 + 1, Bingo.TURNS)}/${Bingo.TURNS}", 78f, -198f, p)
        val times = round.since.filter { it >= 0 }.sorted()
        p.textSize = 23f; c.drawText("Bingos: ${times.size}", -175f, 226f, p)
        for (i in 0 until Bingo.TOP) {
            val lit = i < times.size
            val pulse = if (lit) (1f - (now - times[i]) / 480f).coerceIn(0f, 1f) else 0f
            if (pulse > 0) animating = true
            c.save(); c.translate(-30f + i * 60f, 218f)
            if (lit) {
                p.color = if (i == Bingo.TOP - 1) 0x99FFE47AL.toInt() else 0x45FFDE54
                c.drawCircle(0f, 0f, 26f + 6f * pulse, p)
            }
            c.scale(1f + pulse * 0.16f, 1f + pulse * 0.16f)
            p.color = 0xFF493125.toInt(); c.drawRoundRect(-21f,-17f,21f,16f,6f,6f,p)
            p.color = if (lit) gold else 0xFF99765D.toInt()
            c.drawRoundRect(-18f,-14f,18f,-4f,3f,3f,p); c.drawRect(-18f,-1f,18f,13f,p)
            p.color = if (lit) 0xFF8A4614.toInt() else 0xFF493125.toInt(); c.drawRect(-4f,-6f,4f,5f,p)
            c.restore()
        }
        c.restore()
        if (animating) postInvalidateOnAnimation()
    }
}

// ------------------------------------------------------------------ 4. Mimic Capture

/** Syntetisk 7×7 hex-plade i farver og mål, der passer præcis med MimicScanner + Mimic.hops. */
private class MimicBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hex = Path()
    private val rnd = Random(SystemClock.uptimeMillis())
    private var open = Mimic.ALL
    private var at = 24
    private var moving = false
    private var mode = MimicPractice.Mode.NORMAL

    override val primaryLabel = "New board"

    init { newBoard() }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Mimic", 12f, Ui.MUTED, Ui.BOLD), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(8) })
        addView(Ui.segmented(ctx, MimicPractice.Mode.entries.map { it.label }, mode.ordinal) { i ->
            onStopBench()                     // et hop i gang gøres færdigt; ellers mistede Mimic sin tur
            mode = MimicPractice.Mode.entries[i]
        })
    }

    private fun newBoard() {
        handler.removeCallbacksAndMessages(null)
        var m: Long
        do {
            m = Mimic.ALL
            while (java.lang.Long.bitCount(m) > Mimic.CELLS - Mimic.HOLES) {
                val t = rnd.nextInt(Mimic.CELLS)
                if (t != 24) m = m and Mimic.bit(t).inv()
            }
        } while (Mimic.hops(m, 24) == 0L)
        open = m; at = 24; moving = false
        updateStatus(); invalidate()
    }

    override fun onPrimary() = newBoard()
    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        if (moving) {
            val to = MimicPractice.next(mode, open, at, rnd.nextInt())
            if (to >= 0) at = to
            moving = false; updateStatus(); invalidate()
        }
    }

    private fun grid(): MimicGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.MIMIC)
        return MimicGrid(fit.x(270f), fit.y(240f), fit.scale)
    }

    private fun updateStatus() {
        val left = maxOf(0, Mimic.bombsLeft(open))
        onStatus(when {
            Mimic.EDGE and Mimic.bit(at) != 0L -> "Mimic escaped!"
            Mimic.hops(open, at) == 0L -> "Mimic trapped! ${java.lang.Long.bitCount(Mimic.reach(open, at))} tiles inside"
            left == 0 -> "No bombs left"
            moving -> "Mimic jumping…"
            else -> "$left bombs left · tap a stone tile to bomb"
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || moving) return true
        if (Mimic.bombsLeft(open) <= 0 || Mimic.EDGE and Mimic.bit(at) != 0L || Mimic.hops(open, at) == 0L) return true
        val g = grid(); val rHit = 27f * g.scale
        var best = -1; var bestD = rHit
        for (i in 0 until Mimic.CELLS) {
            if (i == at || open and Mimic.bit(i) == 0L) continue
            val d = hypot(e.x - g.x(i), e.y - g.y(i))
            if (d < bestD) { bestD = d; best = i }
        }
        if (best < 0) return true
        open = open and Mimic.bit(best).inv()
        val h = Mimic.hops(open, at)
        if (h == 0L) { updateStatus(); invalidate(); return true }
        moving = true
        updateStatus(); invalidate()
        handler.postDelayed({
            val to = MimicPractice.next(mode, open, at, rnd.nextInt())
            if (to >= 0) at = to
            moving = false
            updateStatus(); invalidate()
        }, MimicPractice.HOP_PAUSE_MS)
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF1A2838.toInt())
        val g = grid(); val k = g.scale
        val hw = MimicGrid.HALF_W * k; val hh = MimicGrid.HALF_H * k
        for (i in 0 until Mimic.CELLS) {
            val x = g.x(i); val y = g.y(i)
            hex.rewind()
            hex.moveTo(x - hw, y); hex.lineTo(x - hw / 2f, y - hh); hex.lineTo(x + hw / 2f, y - hh)
            hex.lineTo(x + hw, y); hex.lineTo(x + hw / 2f, y + hh); hex.lineTo(x - hw / 2f, y + hh); hex.close()
            p.style = Paint.Style.FILL
            // Begge er svagt varm grå (består MimicScanner.stones); lys (>124) = felt, mørk (<108) = hul.
            p.color = if (open and Mimic.bit(i) != 0L) 0xFFBBB4A4.toInt() else 0xFF5A5344.toInt()
            c.drawPath(hex, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * k; p.color = 0xFF282622.toInt()
            c.drawPath(hex, p)
        }
        // Mimic: guldmaske + røde detaljer ved (x, y - 14*k), præcis som MimicScanner.mimic() leder efter.
        val mx = g.x(at); val my = g.y(at) - 14f * k
        p.style = Paint.Style.FILL
        p.color = 0xFFE6BE45.toInt()
        c.drawRoundRect(mx - 19f * k, my - 16f * k, mx + 19f * k, my + 16f * k, 6f * k, 6f * k, p)
        p.color = 0xFFC83232.toInt()
        c.drawRect(mx - 12f * k, my - 10f * k, mx + 12f * k, my + 4f * k, p)
    }
}

// ------------------------------------------------------------------ 5. Find a Hero

/** Syntetisk Find a Hero (3, 4 eller 6 kort) med 60 fps blandingsanimation, der passer med HeroScanner + HeroTracker. */
private class HeroBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private class Card(var x: Float, var y: Float, val hero: Boolean, val figure: Int)
    private val art = PracticeCards()

    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(SystemClock.uptimeMillis())
    private val modes = intArrayOf(3, 4, 6)
    private var modeIdx = 2   // starter med 6 kort

    private var cards = emptyList<Card>()
    private var order = mutableListOf<Card>()
    private var faceUp = false
    private var phase = "IDLE"   // IDLE, LOOK, SHUFFLE, PICK, REVEAL
    private var swapsLeft = 0
    private var swapA: Card? = null; private var swapB: Card? = null
    private var fromAx = 0f; private var fromAy = 0f; private var fromBx = 0f; private var fromBy = 0f
    private var swapStart = 0L; private var swapDur = 260L
    private var tickerUntil = 0L
    private var ticking = false

    /** Holder billedstrømmen i gang under LOOK og SHUFFLE, så VirtualDisplay leverer frames til HeroTracker. */
    private val frameTicker = object : Runnable {
        override fun run() {
            if (!ticking) return
            val keep = phase == "LOOK" || phase == "SHUFFLE" || SystemClock.uptimeMillis() < tickerUntil
            if (!keep) { ticking = false; return }
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun startTicker() {
        removeCallbacks(frameTicker)
        ticking = true
        postOnAnimation(frameTicker)
    }

    private fun stopTicker() {
        removeCallbacks(frameTicker)
        ticking = false
    }

    override val primaryLabel = "Start round"

    init {
        onStatus("Allow screen recording, then tap Start round")
    }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Cards", 12f, Ui.MUTED, Ui.BOLD), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(8) })
        addView(Ui.segmented(ctx, listOf("3", "4", "6"), modeIdx) { i ->
            modeIdx = i
            PracticePanel.forTool(ToolId.HERO)?.reset()
            resetIdle()
            onStatus("${modes[modeIdx]} cards selected · tap Start round")
        })
    }

    private var revealAt = 0L
    private fun heroFit() = PracticeGeometry.heroFit(area(), height)
    private fun heroScale() = heroFit().scale

    private fun slotCoords(n: Int): List<Pair<Float, Float>> {
        val fit = heroFit()
        val raw = when (n) {
            3 -> listOf(86f to 531f, 180f to 531f, 273f to 531f)
            4 -> listOf(127f to 485f, 233f to 485f, 127f to 586f, 233f to 586f)
            else -> listOf(90f to 485f, 180f to 485f, 270f to 485f, 90f to 586f, 180f to 586f, 270f to 586f)
        }
        return raw.map { (x, y) -> fit.x(x) to fit.y(y) }
    }

    private fun resetIdle() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); stopTicker()
        phase = "IDLE"; faceUp = false; swapA = null; swapB = null; tickerUntil = 0L
        if (width > 0) setupCards()
        invalidate()
    }

    private fun setupCards() {
        val n = modes[modeIdx]
        val at = slotCoords(n)
        val heroIdx = rnd.nextInt(n)
        val figures = (0 until art.count).shuffled(rnd)
        cards = at.mapIndexed { i, (x, y) -> Card(x, y, i == heroIdx, figures[i]) }
        order = cards.toMutableList()
    }

    override fun onInsetsChanged() {
        if (width > 0 && height > 0 && cards.isNotEmpty() && phase != "SHUFFLE") {
            val at = slotCoords(order.size)
            for (i in order.indices) { order[i].x = at[i].first; order[i].y = at[i].second }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        if (cards.isEmpty()) setupCards()
        else {
            val at = slotCoords(order.size)
            for (i in order.indices) { order[i].x = at[i].first; order[i].y = at[i].second }
        }
    }

    override fun onPrimary() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); stopTicker()
        if (width == 0) return
        setupCards()
        faceUp = true; phase = "LOOK"; tickerUntil = 0L
        onStatus("Find the hero shown above (${modes[modeIdx]} cards)")
        startTicker()
        handler.postDelayed({
            faceUp = false; phase = "SHUFFLE"; swapsLeft = dev.grumb13.soulshelper.game.HeroTracker.usualSwaps(cards.size)
            onStatus("Shuffling…")
            invalidate()
            handler.postDelayed({ startNextSwap() }, 450)
        }, 1800)
    }

    private fun startNextSwap() {
        if (phase != "SHUFFLE") return
        if (swapsLeft <= 0) {
            phase = "PICK"
            // Fortsæt billeder i 650 ms efter sidste bytte, så HeroTracker straks ser END_MS (500 ms) ro.
            tickerUntil = SystemClock.uptimeMillis() + 650L
            onStatus("Pick the hero card!")
            invalidate()
            return
        }
        swapsLeft--
        val n = order.size
        val i = rnd.nextInt(n); val j = (i + 1 + rnd.nextInt(n - 1)) % n
        val a = order[i]; val b = order[j]
        order[i] = b; order[j] = a
        swapA = a; swapB = b
        fromAx = a.x; fromAy = a.y; fromBx = b.x; fromBy = b.y
        swapDur = 240L + rnd.nextInt(70)
        swapStart = SystemClock.uptimeMillis()
        postOnAnimation(stepAnim)
    }

    private val stepAnim = object : Runnable {
        override fun run() {
            val a = swapA ?: return; val b = swapB ?: return
            val f = ((SystemClock.uptimeMillis() - swapStart).toFloat() / swapDur).coerceIn(0f, 1f)
            a.x = fromAx + (fromBx - fromAx) * f; a.y = fromAy + (fromBy - fromAy) * f
            b.x = fromBx + (fromAx - fromBx) * f; b.y = fromBy + (fromAy - fromBy) * f
            invalidate()
            if (f < 1f) {
                postOnAnimation(this)
            } else {
                swapA = null; swapB = null
                handler.postDelayed({ startNextSwap() }, 85)
            }
        }
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); stopTicker()
        swapA = null; swapB = null; tickerUntil = 0L
        if (phase == "LOOK" || phase == "SHUFFLE") resetIdle()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || phase != "PICK") return true
        val k = heroScale()
        val hw = (if (cards.size == 3) 80f else 70f) * k / 2f
        val hh = (if (cards.size == 3) 104f else 90f) * k / 2f
        for (card in order) {
            if (e.x in card.x - hw..card.x + hw && e.y in card.y - hh..card.y + hh) {
                faceUp = true; phase = "REVEAL"; revealAt = SystemClock.uptimeMillis()
                onStatus(if (card.hero) "Correct! You found the hero card" else "Missed — try another round")
                invalidate()
                return true
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF463226.toInt())
        if (width == 0) return
        val fit = heroFit()
        val k = fit.scale
        val xOff = fit.xOff
        val yOff = fit.yOff
        // Varm beige bord (188, 169, 145) – nøjagtig farve for HeroScanner.isTable.
        p.style = Paint.Style.FILL
        p.color = 0xFFBCA991.toInt()
        c.drawRect(xOff + 24f * k, yOff + 425f * k, xOff + 336f * k, yOff + 652f * k, p)

        val cw = (if (cards.size == 3) 80f else 70f) * k
        val ch = (if (cards.size == 3) 104f else 90f) * k
        if (phase != "IDLE" && cards.isNotEmpty()) {
            val targetX = fit.x(180f)
            val targetY = fit.y(360f)
            art.front(c, targetX, targetY, 62f * k, 80f * k, cards.first { it.hero }.figure)
            p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.typeface = Ui.HEAVY; p.textSize = 14f * k
            c.drawText("Find this hero", targetX, targetY - 49f * k, p)
        }
        val flip = if (phase == "REVEAL") ((SystemClock.uptimeMillis() - revealAt) / 280f).coerceIn(0f, 1f) else 1f
        if (flip < 1f) postInvalidateOnAnimation()
        val front = faceUp && flip >= 0.5f
        val sorted = if (swapA == null) cards else cards.sortedBy { if (it === swapA || it === swapB) 1 else 0 }
        for (card in sorted) {
            if (flip < 1f) {
                c.save()
                c.scale(kotlin.math.abs(2f * flip - 1f), 1f, card.x, card.y)
            }
            if (front && card.hero) {
                p.color = 0xFFFDD255.toInt()
                c.drawRect(card.x - cw / 2f - 3.5f * k, card.y - ch / 2f - 3.5f * k, card.x + cw / 2f + 3.5f * k, card.y + ch / 2f + 3.5f * k, p)
            }
            if (front) art.front(c, card.x, card.y, cw, ch, card.figure)
            else art.back(c, card.x, card.y, cw, ch)
            if (flip < 1f) c.restore()
        }
    }
}

// ------------------------------------------------------------------ 6. Sweet Gift

/** Syntetisk 6×6-bræt med bolsjer, kager, to bytter pr. runde og Golden Board, i mål som SweetGiftScanner. */
private class SweetBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val round = SweetPractice()
    override val primaryLabel get() = if (round.awaitingAccept) "Accept" else "Draw"
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rnd = Random(SystemClock.uptimeMillis())
    private var candies = IntArray(6); private var cookies = IntArray(6)
    private val tiles = IntArray(SweetGift.CELLS)          // 0 = almindelig, 1 = guld, 2 = Golden Gate
    private val face = IntArray(SweetGift.CELLS)           // hvilken af de fire præmier et guldfelt viser på Golden Board
    private val faceCols = intArrayOf(0xFF7A7090.toInt(), 0xFFC8508C.toInt(), 0xFF2F8F6A.toInt(), 0xFF2F6FC0.toInt())
    private var golden = false
    private val picked = ArrayList<Int>()
    private var candy = -1; private var cookie = -1        // trukket type i denne runde
    private val candyCols = intArrayOf(0xFFF39A22.toInt(), 0xFF4FB02E.toInt(), 0xFF2D8CE8.toInt(), 0xFFD02A2A.toInt(), 0xFF7A35C8.toInt(), 0xFFF9EEF6.toInt())
    private val cookieCols = intArrayOf(0xFF9A5A28.toInt(), 0xFFF6F1EA.toInt(), 0xFF35231E.toInt(), 0xFFC02424.toInt(), 0xFF6E9A3A.toInt(), 0xFFE8B838.toInt())

    private var kind: android.widget.TextView? = null                     // knappen, der skifter mellem de to bræt

    init { newRound(false) }

    private fun newRound(gold: Boolean) {
        golden = gold
        kind?.text = kindLabel()
        round.newRound()
        picked.clear(); candy = -1; cookie = -1
        candies = IntArray(6) { rnd.nextInt(6) }; cookies = IntArray(6) { rnd.nextInt(6) }
        tiles.fill(0)
        val at = (0 until SweetGift.CELLS).shuffled(rnd)
        for (i in 0 until 4) { tiles[at[i]] = 1; face[at[i]] = if (gold) i else 0 }
        if (!gold) for (i in 4 until 6) tiles[at[i]] = 2
        refresh()
    }

    private fun refresh(text: String? = null) {
        val pending = round.pending
        onStatus(text ?: when {
            pending != null -> "${pending.summary} · Tap Accept to continue"
            round.editing -> "Pick two tiles, then Complete"
            round.left == 0 -> "No swaps left · tap Draw"
            else -> "Tap the bar to swap (${round.left}/2), or Draw"
        })
        invalidate()
    }

    private fun kindLabel() = if (golden) "Normal Board" else "Golden Board"

    override fun extraControl(ctx: Context): View = Ui.button(ctx, kindLabel(), "sec", small = true) {
        handler.removeCallbacksAndMessages(null); newRound(!golden)
        PracticePanel.forTool(ToolId.SWEET)?.reset()       // forklaringen gjaldt det gamle bræt
    }.also { kind = it }

    override fun onPrimary() {
        if (round.drawing) return
        if (round.awaitingAccept) {
            val gate = round.accept() ?: return
            newRound(gate)
            return
        }
        if (!round.beginDraw()) return
        candy = candies[rnd.nextInt(6)]
        refresh("Drawing a candy…")
        handler.postDelayed({ cookie = cookies[rnd.nextInt(6)]; refresh("Drawing a cookie…") }, 900)
        handler.postDelayed({
            val won = (0 until SweetGift.CELLS).filter { cookies[it / 6] == cookie && candies[it % 6] == candy }
            val gate = won.any { tiles[it] == 2 }
            round.resolve(won.size, won.count { tiles[it] == 1 }, gate)
            refresh()
        }, 1800)
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        val wasDrawing = round.drawing
        round.cancelDraw()
        if (wasDrawing) { candy = -1; cookie = -1 }
        if (!round.awaitingAccept && !round.editing) refresh()
    }

    private fun grid(): SweetGiftGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.SWEET)
        return SweetGiftGrid(fit.x(270f + 0.566f * SweetGiftGrid.PITCH), fit.y(260f), fit.scale)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || round.drawing) return true
        val g = grid()
        if (!round.editing) {
            if (!round.awaitingAccept && round.left > 0 &&
                e.x in g.cx - 3.4f * g.pitch..g.cx + 2.4f * g.pitch && e.y in g.cy + 3.3f * g.pitch..g.cy + 4f * g.pitch) {
                if (round.openEditing()) refresh()
            }
            return true
        }
        if (e.y in g.cy + 3.95f * g.pitch..g.cy + 4.9f * g.pitch) {
            if (e.x < g.cx - 0.5f * g.pitch) {
                picked.clear(); round.cancelEditing()
            } else {
                val swapped = picked.size == 2
                if (swapped) {
                    val (a, b) = picked
                    tiles[a] = tiles[b].also { tiles[b] = tiles[a] }
                    face[a] = face[b].also { face[b] = face[a] }
                }
                picked.clear()
                round.finishEditing(swapped)
            }
            refresh(); return true
        }
        val i = (0 until SweetGift.CELLS).firstOrNull { kotlin.math.abs(e.x - g.x(it)) < g.half && kotlin.math.abs(e.y - g.y(it)) < g.half } ?: return true
        if (!picked.remove(i) && picked.size < 2) picked.add(i)
        refresh()
        return true
    }

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, col: Int) {
        p.style = Paint.Style.FILL; p.color = col
        c.drawRoundRect(x - w, y - h, x + w, y + h, r, r, p)
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int = Color.WHITE) {
        p.style = Paint.Style.FILL; p.color = col; p.textSize = size; p.textAlign = Paint.Align.CENTER; p.typeface = Ui.BOLD
        c.drawText(s, x, y - (p.ascent() + p.descent()) / 2, p)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFFC09A88.toInt())
        val g = grid(); val k = g.scale; val pitch = g.pitch
        val frame = if (golden) 0xFFF5E59A.toInt() else 0xFFD9CBB2.toInt()
        p.style = Paint.Style.FILL; p.color = frame
        c.drawRoundRect(g.cx - 4.15f * pitch, g.cy - 4.15f * pitch, g.cx + 3.2f * pitch, g.cy + 3.2f * pitch, 14f * k, 14f * k, p)
        p.color = 0xFF46352A.toInt()
        c.drawRect(g.cx - 3.05f * pitch, g.cy - 3.05f * pitch, g.cx + 3.05f * pitch, g.cy + 3.05f * pitch, p)
        for (i in 0 until 6) {
            val x = g.candyX(i); val y = g.candyY
            p.color = candyCols[candies[i]]
            path.rewind(); path.moveTo(x - 25f * k, y - 9f * k); path.lineTo(x, y); path.lineTo(x - 25f * k, y + 9f * k); path.close()
            path.moveTo(x + 25f * k, y - 9f * k); path.lineTo(x, y); path.lineTo(x + 25f * k, y + 9f * k); path.close()
            c.drawPath(path, p); c.drawCircle(x, y, 15f * k, p)
            // Mønster som i spillet; scanneren afviser ensfarvede ikoner.
            p.color = 0xAAFFFFFF.toInt(); c.drawCircle(x - 5f * k, y - 6f * k, 5f * k, p)
            p.color = 0x66000000; c.drawRect(x - 11f * k, y + 3f * k, x + 11f * k, y + 9f * k, p)
            val cy = g.cookieY(i)
            p.color = cookieCols[cookies[i]]; c.drawCircle(g.cookieX, cy, 17f * k, p)
            p.color = 0xFF7A4A20.toInt(); c.drawRect(g.cookieX - 13f * k, cy + 9f * k, g.cookieX + 13f * k, cy + 17f * k, p)
        }
        for (i in 0 until SweetGift.CELLS) {
            val x = g.x(i); val y = g.y(i); val h = 28f * k
            when (tiles[i]) {
                2 -> {
                    box(c, x, y, h, h, 3f * k, 0xFFB0804E.toInt())
                    p.color = 0xFF5A3A1C.toInt(); c.drawRect(x - 0.8f * k, y - 22f * k, x + 0.8f * k, y + 22f * k, p)
                    p.color = 0xFFF2D9A0.toInt(); c.drawCircle(x - 5f * k, y, 2.2f * k, p); c.drawCircle(x + 5f * k, y, 2.2f * k, p)
                }
                1 -> {
                    box(c, x, y, h, h, 3f * k, 0xFFFFD35A.toInt())
                    box(c, x, y, 23f * k, 23f * k, 2f * k, faceCols[face[i]])
                    box(c, x, y, 9f * k, 9f * k, 9f * k, 0xFFB9E4FF.toInt())
                }
                else -> {
                    box(c, x, y, h, h, 3f * k, 0xFF9A8E80.toInt())
                    box(c, x, y, 23f * k, 23f * k, 2f * k, 0xFF6C6660.toInt())
                    box(c, x, y, 6f * k, 6f * k, 6f * k, 0xFF5AA8C8.toInt())
                }
            }
            val won = candy >= 0 && candies[i % 6] == candy && (cookie < 0 || cookies[i / 6] == cookie)
            if ((picked.isNotEmpty() && i !in picked) || (candy >= 0 && !won)) box(c, x, y, h, h, 3f * k, 0x99000000.toInt())
            if (i in picked) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f * k; p.color = 0xFFFF9AB4.toInt()
                c.drawRect(x - h, y - h, x + h, y + h, p)
            }
        }
        val by = g.cy + 3.62f * pitch
        when {
            round.editing -> {
                p.style = Paint.Style.FILL; p.color = 0xFF7A4418.toInt()
                c.drawRoundRect(g.cx - 4.1f * pitch, g.cy + 3.3f * pitch, g.cx + 3.1f * pitch, g.cy + 5.1f * pitch, 12f * k, 12f * k, p)
                label(c, "Select a reward to change:", g.cx - 0.5f * pitch, by, 13f * k)
                val y = g.cy + 4.4f * pitch
                box(c, g.cx - 2.1f * pitch, y, 1.4f * pitch, 20f * k, 20f * k, 0xFF5F5040.toInt())
                box(c, g.cx + 1.1f * pitch, y, 1.4f * pitch, 20f * k, 20f * k, 0xFF8A5626.toInt())
                label(c, "Cancel", g.cx - 2.1f * pitch, y, 15f * k); label(c, "Complete", g.cx + 1.1f * pitch, y, 15f * k)
            }
            round.left > 0 -> {
                box(c, g.cx - 0.5f * pitch, by, 2.75f * pitch, 17f * k, 17f * k, 0xFF5C4436.toInt())
                label(c, "Position change limit", g.cx - 0.9f * pitch, by, 13f * k)
                // Cifrene står med fast afstand som i spillet; scanneren sammenligner dem.
                val x = g.cx + 1.4f * pitch
                label(c, "${round.left}", x - 14f * k, by, 14f * k); label(c, "/", x - 7f * k, by, 14f * k); label(c, "2", x, by, 14f * k)
            }
            // Lysebrun som i spillet: scanneren kender den låste bjælke på, at teksten næsten ikke lyser op.
            else -> label(c,
                if (round.awaitingAccept) "Tap Accept to continue" else "Rewards cannot be changed during drawing.",
                g.cx - 0.6f * pitch, by, 13f * k, 0xFFDCC4B6.toInt())
        }
    }
}

// ------------------------------------------------------------------ 7. Screenshot

/** Fem hold med hver en holdside og en gearside. Farve og tal er forskellige, så forbyttede billeder ses med det samme. */
private class TeamBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var team = 0
    private var page = 0
    private val tab get() = area().width / 5f
    private val tabY get() = area().top + context.dp(42f) // plads til overskriften over fanerne
    private val pageY get() = area().bottom - context.dp(56f)

    init { status() }

    private fun status() { onStatus("Team ${team + 1} · ${if (page == 0) "Team" else "Gear"}"); invalidate() }
    override fun onPrimary() { team = 0; page = 0; status() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val a = area()
        if (a.width > 0 && e.y in tabY..tabY + context.dp(44f)) team = ((e.x - a.left) / tab).toInt().coerceIn(0, 4)
        if (a.width > 0 && e.y in pageY..pageY + context.dp(48f)) page = if (e.x < a.left + a.width / 2f) 0 else 1
        status(); return true
    }

    private fun tone(shift: Int, s: Float, v: Float) = Color.HSVToColor(floatArrayOf((floatArrayOf(24f, 205f, 285f, 140f, 350f)[team] + shift) % 360f, s, v))
    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) { p.color = color; c.drawRoundRect(x, y, x + w, y + h, context.dp(8f), context.dp(8f), p) }
    private fun text(c: Canvas, s: String, x: Float, y: Float, sp: Float) { p.color = Color.WHITE; p.textSize = context.dp(sp); p.textAlign = Paint.Align.CENTER; p.typeface = Ui.BOLD; c.drawText(s, x, y, p) }

    override fun onDraw(c: Canvas) {
        val a = area()
        if (a.width <= 0f || a.height <= 0f) return
        val g = context.dp(6f); val w = a.width; val left = a.left
        c.drawColor(tone(0, 0.35f, 0.30f))
        for (i in 0 until 5) { box(c, left + i * tab + g / 2, tabY, tab - g, context.dp(44f), if (i == team) tone(0, 0.6f, 0.75f) else 0x55000000); text(c, "Team ${i + 1}", left + (i + 0.5f) * tab, tabY + context.dp(27f), 12f) }
        for (i in 0..1) { box(c, left + i * w / 2 + g, pageY, w / 2 - 2 * g, context.dp(48f), if (i == page) tone(0, 0.6f, 0.75f) else 0x55000000); text(c, if (i == 0) "Team" else "Gear", left + (i + 0.5f) * w / 2, pageY + context.dp(29f), 14f) }
        val top = tabY + context.dp(60f); val row = ((pageY - top - g) / if (page == 0) 2 else 5).coerceAtLeast(1f)
        if (page == 0) for (i in 0 until 5) {
            val n = if (i < 2) 2 else 3; val k = if (i < 2) i else i - 2; val cw = w / 3
            val x = left + (w - n * cw) / 2 + k * cw + g; val y = top + (if (i < 2) 0f else row)
            box(c, x, y, cw - 2 * g, row - 2 * g, tone(i * 40, 0.45f, 0.65f)); text(c, "Lv. ${210 + team * 7 - i * 4}", x + cw / 2 - g, y + row / 2, 15f)
        } else for (r in 0 until 5) for (k in 0 until 6) {
            val cw = w / 6
            box(c, left + k * cw + g / 2, top + r * row, cw - g, row - g, tone(k * 50 + r * 20, if (k == 0) 0.3f else 0.5f, 0.6f))
            text(c, if (k == 0) "H${r + 1}" else "+${team * 3 + r + k}", left + (k + 0.5f) * cw, top + (r + 0.5f) * row, 12f)
        }
        text(c, if (page == 0) "Team ${team + 1}" else "Team ${team + 1} gear", left + w / 2, tabY - context.dp(16f), 20f)
    }
}
