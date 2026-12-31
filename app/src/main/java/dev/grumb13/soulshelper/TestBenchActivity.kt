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
        val bench: BenchView = when (tool) {
            ToolId.LUCKY -> LuckyBenchView(this) { status.text = it }
            ToolId.PETS -> PetBenchView(this) { status.text = it }
            ToolId.BINGO -> BingoBenchView(this) { status.text = it }
            ToolId.MIMIC -> MimicBenchView(this) { status.text = it }
            ToolId.SWEET -> SweetBenchView(this) { status.text = it }
            ToolId.HERO -> HeroBenchView(this) { status.text = it }
            ToolId.COLLAGE -> TeamBenchView(this) { status.text = it }
        }
        activeView = bench
        root.addView(bench, FrameLayout.LayoutParams(-1, -1))

        // Diskret kontrolpanel nederst i appens eget kortdesign (Ui.PANEL, iconTile, afrundet luk-knap).
        val bar = Ui.vertical(this).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Ui.rounded(this@TestBenchActivity, Ui.PANEL, 20f, Ui.LINE)
            elevation = dp(8f)
        }
        val topRow = Ui.horizontal(this)
        topRow.addView(Ui.iconTile(this, ev.icon, ev.color, 34, 11f))
        val info = Ui.vertical(this).apply {
            addView(Ui.text(this@TestBenchActivity, "TEST BENCH · ${ev.name}".uppercase(), 9.5f, Ui.MUTED, Ui.HEAVY).apply { letterSpacing = 0.08f })
            addView(status.apply { setTextColor(Ui.ON); textSize = 12.5f; setPadding(0, dp(2), 0, 0) })
        }
        topRow.addView(info, Ui.lp(0, -2, 1f).apply { marginStart = dp(10); marginEnd = dp(8) })
        val closeBtn = FrameLayout(this).apply {
            background = Ui.rounded(this@TestBenchActivity, 0x12FFFFFF, 17f)
            contentDescription = "Close"
            addView(Ui.icon(this@TestBenchActivity, R.drawable.ic_close, Ui.ON, 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { finish() }
        }
        val extra = bench.extraControl(this)
        if (extra == null) {
            topRow.addView(Ui.button(this, bench.primaryLabel, "pri", small = true) { bench.onPrimary() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            topRow.addView(closeBtn)
            bar.addView(topRow)
        } else {
            topRow.addView(closeBtn)
            bar.addView(topRow)
            val actions = Ui.horizontal(this).apply { setPadding(0, dp(8), 0, 0) }
            actions.addView(extra, Ui.lp(0, -2, 1f).apply { marginEnd = dp(8) })
            actions.addView(Ui.button(this, bench.primaryLabel, "pri", small = true) { bench.onPrimary() })
            bar.addView(actions)
        }

        val barLp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(14))
        }
        root.addView(bar, barLp)
        root.setOnApplyWindowInsetsListener { _, ins ->
            val nav = ins.getInsets(WindowInsets.Type.navigationBars())
            barLp.bottomMargin = nav.bottom + dp(14)
            bench.bottomInset = nav.bottom + dp(if (extra == null) 88 else 132)
            bench.onInsetsChanged()
            bench.invalidate()
            bar.requestLayout()
            ins
        }

        setContentView(root)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        HelperService.refreshFront()
    }

    override fun onPause() {
        visible = false
        HelperService.refreshFront()
        activeView?.onStopBench()
        super.onPause()
    }

    companion object {
        const val EXTRA_TOOL = "tool"
        /** Læses af boble-tjenesten (samme proces): testbænken tæller som Souls. */
        @Volatile var visible = false
    }
}

private abstract class BenchView(ctx: Context) : View(ctx) {
    open val primaryLabel: String = "Reset"
    var bottomInset: Int = 0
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
    private var mask = 0
    private var current: Shape = nextShape()
    private var hold: Shape? = null
    private var placements = 0
    private var previewPos: Pair<Int, Int>? = null
    private var downX = 0f
    private var downY = 0f

    init { updateStatus() }

    private val s get() = effW() / 540f
    private val xOff get() = (width - 540f * s) / 2f
    private val yOff get() = minOf((height - 1202f * s) / 2f, height - maxOf(bottomInset, context.dp(92)) - 1012f * s)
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
            n >= Board.CELLS -> "Board complete (25/25) · $placements moves"
            pv != null -> "Previewing ${current.label} · tap Choose or Cancel"
            else -> "Flipped $n/25 · $placements move${if (placements == 1) "" else "s"} · tap tile or Hold"
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.x; downY = e.y; return true }
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        if (hypot(e.x - downX, e.y - downY) > context.dp(20f)) return true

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

        if (Board.count(mask) >= Board.CELLS) return true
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

    private fun grid() = PetGrid(width / 2f, height * 0.50f, effW() / 540f)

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
            c.drawCircle(width / 2f, height * 0.22f, 34f * k, p)
            c.drawText("$countdown", width / 2f, height * 0.22f - (text.ascent() + text.descent()) / 2f, text)
        }
    }
}

// ------------------------------------------------------------------ 3. Magic Bingo

/** Syntetisk 5×5 Magic Bingo med spillertræk + spillets tilfældige felt efter 350 ms. */
private class BingoBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(SystemClock.uptimeMillis())
    private var open = 0
    private var waiting = false
    private val openCols = intArrayOf(0xFF502D67.toInt(), 0xFF433A32.toInt(), 0xFF741F10.toInt())

    init { updateStatus() }

    override fun onPrimary() {
        handler.removeCallbacksAndMessages(null)
        open = 0; waiting = false
        updateStatus(); invalidate()
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        if (waiting) {
            val closed = (0 until Bingo.CELLS).filter { open shr it and 1 == 0 }
            if (closed.isNotEmpty() && Integer.bitCount(open) % 2 == 1) open = open or (1 shl closed[rnd.nextInt(closed.size)])
            waiting = false; updateStatus(); invalidate()
        }
    }

    private fun grid() = BingoGrid(width / 2f, height * 0.50f, effW() / 540f)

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
                open = open or (1 shl i)
                waiting = true
                updateStatus(); invalidate()
                handler.postDelayed({
                    val closed = (0 until Bingo.CELLS).filter { open shr it and 1 == 0 }
                    if (closed.isNotEmpty()) open = open or (1 shl closed[rnd.nextInt(closed.size)])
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
        p.color = 0xFF645A4A.toInt()
        c.drawRect(g.cx - 178f * k, g.cy - 178f * k, g.cx + 178f * k, g.cy + 178f * k, p)
        val h = g.half
        for (i in 0 until Bingo.CELLS) {
            val x = g.x(i); val y = g.y(i)
            val isOpen = open shr i and 1 == 1
            p.color = if (isOpen) openCols[i % openCols.size] else 0xFFDCAD68.toInt()
            c.drawRect(x - h, y - h, x + h, y + h, p)
            if (isOpen) {
                // Lille ikon midt i feltet (langt inden for feltets yderkant, som BingoScanner måler).
                p.color = 0xFFD9C08C.toInt()
                c.drawCircle(x, y, 10f * k, p)
            }
        }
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

    override val primaryLabel = "New board"

    init { newBoard() }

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
            val h = Mimic.hops(open, at)
            val choices = (0 until Mimic.CELLS).filter { h and Mimic.bit(it) != 0L }
            if (choices.isNotEmpty()) at = choices[rnd.nextInt(choices.size)]
            moving = false; updateStatus(); invalidate()
        }
    }

    private fun grid() = MimicGrid(width / 2f, height * 0.50f, effW() / 540f)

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
            val choices = (0 until Mimic.CELLS).filter { h and Mimic.bit(it) != 0L }
            if (choices.isNotEmpty()) at = choices[rnd.nextInt(choices.size)]
            moving = false
            updateStatus(); invalidate()
        }, 500)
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
    private class Card(var x: Float, var y: Float, val hero: Boolean)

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

    /** Holder billedstrømmen i gang under LOOK og SHUFFLE, så VirtualDisplay leverer frames til HeroTracker. */
    private val frameTicker = object : Runnable {
        override fun run() {
            val keep = phase == "LOOK" || phase == "SHUFFLE" || SystemClock.uptimeMillis() < tickerUntil
            if (!keep) return
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun startTicker() {
        removeCallbacks(frameTicker)
        postOnAnimation(frameTicker)
    }

    override val primaryLabel = "Start round"

    init {
        onStatus("Allow screen recording, then tap Start round")
    }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Cards", 12f, Ui.MUTED, Ui.BOLD), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(8) })
        addView(Ui.segmented(ctx, listOf("3", "4", "6"), modeIdx) { i ->
            modeIdx = i
            resetIdle()
            onStatus("${modes[modeIdx]} cards selected · tap Start round")
        })
    }

    private fun heroScale() = effW() / 360f
    private fun heroXOff(k: Float) = (width - 360f * k) / 2f
    private fun heroYOff(k: Float) = minOf((height - 801f * k) / 2f, height - maxOf(bottomInset, context.dp(132)) - 662f * k)

    private fun slotCoords(n: Int): List<Pair<Float, Float>> {
        val k = heroScale()
        val xOff = heroXOff(k)
        val yOff = heroYOff(k)
        val raw = when (n) {
            3 -> listOf(86f to 531f, 180f to 531f, 273f to 531f)
            4 -> listOf(127f to 485f, 233f to 485f, 127f to 586f, 233f to 586f)
            else -> listOf(90f to 485f, 180f to 485f, 270f to 485f, 90f to 586f, 180f to 586f, 270f to 586f)
        }
        return raw.map { (x, y) -> (xOff + x * k) to (yOff + y * k) }
    }

    private fun resetIdle() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); removeCallbacks(frameTicker)
        phase = "IDLE"; faceUp = false; swapA = null; swapB = null; tickerUntil = 0L
        if (width > 0) setupCards()
        invalidate()
    }

    private fun setupCards() {
        val n = modes[modeIdx]
        val at = slotCoords(n)
        val heroIdx = rnd.nextInt(n)
        cards = at.mapIndexed { i, (x, y) -> Card(x, y, i == heroIdx) }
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
        removeCallbacks(stepAnim); removeCallbacks(frameTicker)
        if (width == 0) return
        setupCards()
        faceUp = true; phase = "LOOK"; tickerUntil = 0L
        onStatus("Remember the gold-bordered hero card (${modes[modeIdx]} cards)")
        startTicker()
        handler.postDelayed({
            faceUp = false; phase = "SHUFFLE"; swapsLeft = modes[modeIdx] * 2 + 3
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
        removeCallbacks(stepAnim); removeCallbacks(frameTicker)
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
                faceUp = true; phase = "REVEAL"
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
        val k = heroScale()
        val xOff = heroXOff(k)
        val yOff = heroYOff(k)
        // Varm beige bord (188, 169, 145) – nøjagtig farve for HeroScanner.isTable.
        p.style = Paint.Style.FILL
        p.color = 0xFFBCA991.toInt()
        c.drawRect(xOff + 24f * k, yOff + 425f * k, xOff + 336f * k, yOff + 652f * k, p)

        val cw = (if (cards.size == 3) 80f else 70f) * k
        val ch = (if (cards.size == 3) 104f else 90f) * k
        val sorted = cards.sortedBy { if (it === swapA || it === swapB) 1 else 0 }
        for (card in sorted) {
            if (faceUp && card.hero) {
                p.color = 0xFFFDD255.toInt()
                c.drawRect(card.x - cw / 2f - 3.5f * k, card.y - ch / 2f - 3.5f * k, card.x + cw / 2f + 3.5f * k, card.y + ch / 2f + 3.5f * k, p)
            }
            p.color = if (faceUp) 0xFF3C6E78.toInt() else 0xFF504439.toInt()
            c.drawRect(card.x - cw / 2f, card.y - ch / 2f, card.x + cw / 2f, card.y + ch / 2f, p)
        }
    }
}

// ------------------------------------------------------------------ 6. Sweet Gift

/** Syntetisk 6×6-bræt med bolsjer, kager, to bytter pr. runde og Golden Board, i mål som SweetGiftScanner. */
private class SweetBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    override val primaryLabel = "Draw"
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rnd = Random(SystemClock.uptimeMillis())
    private var candies = IntArray(6); private var cookies = IntArray(6)
    private val tiles = IntArray(SweetGift.CELLS)          // 0 = almindelig, 1 = guld, 2 = Golden Gate
    private var golden = false
    private var left = SweetGift.MAX_SWAPS
    private var editing = false
    private val picked = ArrayList<Int>()
    private var candy = -1; private var cookie = -1        // trukket type i denne runde
    private var busy = false
    private val candyCols = intArrayOf(0xFFF39A22.toInt(), 0xFF4FB02E.toInt(), 0xFF2D8CE8.toInt(), 0xFFD02A2A.toInt(), 0xFF7A35C8.toInt(), 0xFFF9EEF6.toInt())
    private val cookieCols = intArrayOf(0xFF9A5A28.toInt(), 0xFFF6F1EA.toInt(), 0xFF35231E.toInt(), 0xFFC02424.toInt(), 0xFF6E9A3A.toInt(), 0xFFE8B838.toInt())

    init { newRound(false) }

    private fun newRound(gold: Boolean) {
        golden = gold; left = SweetGift.MAX_SWAPS; editing = false; picked.clear(); candy = -1; cookie = -1; busy = false
        candies = IntArray(6) { rnd.nextInt(6) }; cookies = IntArray(6) { rnd.nextInt(6) }
        tiles.fill(0)
        val at = (0 until SweetGift.CELLS).shuffled(rnd)
        for (i in 0 until 4) tiles[at[i]] = 1
        if (!gold) for (i in 4 until 6) tiles[at[i]] = 2
        refresh()
    }

    private fun refresh(text: String? = null) {
        onStatus(text ?: when {
            editing -> "Pick two tiles, then Complete"
            left == 0 -> "No swaps left · tap Draw"
            else -> "Tap the bar to swap ($left/2), or Draw"
        })
        invalidate()
    }

    override fun extraControl(ctx: Context): View = Ui.button(ctx, "Golden Board", "sec", small = true) {
        handler.removeCallbacksAndMessages(null); newRound(!golden)
    }

    override fun onPrimary() {
        if (busy || editing) return
        busy = true; left = 0
        candy = candies[rnd.nextInt(6)]
        refresh("Drawing a candy…")
        handler.postDelayed({ cookie = cookies[rnd.nextInt(6)]; refresh("Drawing a cookie…") }, 900)
        handler.postDelayed({
            val won = (0 until SweetGift.CELLS).filter { cookies[it / 6] == cookie && candies[it % 6] == candy }
            val gate = won.any { tiles[it] == 2 }
            refresh(if (gate) "Golden Gate! The next board is golden" else "Won ${won.size} rewards, ${won.count { tiles[it] == 1 }} gold")
            handler.postDelayed({ newRound(gate) }, 1600)
        }, 1800)
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        if (busy) newRound(false)
    }

    private fun grid(): SweetGiftGrid {
        val k = effW() / 540f
        val pitch = SweetGiftGrid.PITCH * k
        val cx = width * 0.5f + 0.566f * pitch
        val maxCy = height - maxOf(bottomInset, context.dp(132)) - 5.2f * pitch
        val cy = minOf(height * 0.45f, maxCy).coerceAtLeast(4.3f * pitch)
        return SweetGiftGrid(cx, cy, k)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || busy) return true
        val g = grid()
        if (!editing) {
            if (left > 0 && e.x in g.cx - 3.4f * g.pitch..g.cx + 2.4f * g.pitch && e.y in g.cy + 3.3f * g.pitch..g.cy + 4f * g.pitch) {
                editing = true; refresh()
            }
            return true
        }
        if (e.y in g.cy + 3.95f * g.pitch..g.cy + 4.9f * g.pitch) {
            if (e.x < g.cx - 0.5f * g.pitch) { picked.clear(); editing = false }
            else if (picked.size == 2) {
                val (a, b) = picked
                tiles[a] = tiles[b].also { tiles[b] = tiles[a] }
                left--; picked.clear(); editing = false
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
                    box(c, x, y, 23f * k, 23f * k, 2f * k, 0xFF7A7090.toInt())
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
            editing -> {
                p.style = Paint.Style.FILL; p.color = 0xFF7A4418.toInt()
                c.drawRoundRect(g.cx - 4.1f * pitch, g.cy + 3.3f * pitch, g.cx + 3.1f * pitch, g.cy + 5.1f * pitch, 12f * k, 12f * k, p)
                label(c, "Select a reward to change:", g.cx - 0.5f * pitch, by, 13f * k)
                val y = g.cy + 4.4f * pitch
                box(c, g.cx - 2.1f * pitch, y, 1.4f * pitch, 20f * k, 20f * k, 0xFF5F5040.toInt())
                box(c, g.cx + 1.1f * pitch, y, 1.4f * pitch, 20f * k, 20f * k, 0xFF8A5626.toInt())
                label(c, "Cancel", g.cx - 2.1f * pitch, y, 15f * k); label(c, "Complete", g.cx + 1.1f * pitch, y, 15f * k)
            }
            left > 0 -> {
                box(c, g.cx - 0.5f * pitch, by, 2.75f * pitch, 17f * k, 17f * k, 0xFF5C4436.toInt())
                label(c, "Position change limit", g.cx - 0.9f * pitch, by, 13f * k)
                // Cifrene står med fast afstand som i spillet; scanneren sammenligner dem.
                val x = g.cx + 1.4f * pitch
                label(c, "$left", x - 14f * k, by, 14f * k); label(c, "/", x - 7f * k, by, 14f * k); label(c, "2", x, by, 14f * k)
            }
            // Lysebrun som i spillet: scanneren kender den låste bjælke på, at teksten næsten ikke lyser op.
            else -> label(c, "Rewards cannot be changed during drawing.", g.cx - 0.6f * pitch, by, 13f * k, 0xFFDCC4B6.toInt())
        }
    }
}

// ------------------------------------------------------------------ 7. Screenshot

/** Fem hold med hver en holdside og en gearside. Farve og tal er forskellige, så forbyttede billeder ses med det samme. */
private class TeamBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var team = 0
    private var page = 0
    private val tab get() = width / 5f
    private val tabY get() = height * 0.18f
    private val pageY get() = height - maxOf(bottomInset.toFloat(), context.dp(92f)) - context.dp(64f)

    init { status() }

    private fun status() { onStatus("Team ${team + 1} · ${if (page == 0) "Team" else "Gear"}"); invalidate() }
    override fun onPrimary() { team = 0; page = 0; status() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        if (e.y in tabY..tabY + context.dp(44f)) team = (e.x / tab).toInt().coerceIn(0, 4)
        if (e.y in pageY..pageY + context.dp(48f)) page = if (e.x < width / 2f) 0 else 1
        status(); return true
    }

    private fun tone(shift: Int, s: Float, v: Float) = Color.HSVToColor(floatArrayOf((floatArrayOf(24f, 205f, 285f, 140f, 350f)[team] + shift) % 360f, s, v))
    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) { p.color = color; c.drawRoundRect(x, y, x + w, y + h, context.dp(8f), context.dp(8f), p) }
    private fun text(c: Canvas, s: String, x: Float, y: Float, sp: Float) { p.color = Color.WHITE; p.textSize = context.dp(sp); p.textAlign = Paint.Align.CENTER; p.typeface = Ui.BOLD; c.drawText(s, x, y, p) }

    override fun onDraw(c: Canvas) {
        val g = context.dp(6f); val w = width.toFloat()
        c.drawColor(tone(0, 0.35f, 0.30f))
        for (i in 0 until 5) { box(c, i * tab + g / 2, tabY, tab - g, context.dp(44f), if (i == team) tone(0, 0.6f, 0.75f) else 0x55000000); text(c, "Team ${i + 1}", (i + 0.5f) * tab, tabY + context.dp(27f), 12f) }
        for (i in 0..1) { box(c, i * w / 2 + g, pageY, w / 2 - 2 * g, context.dp(48f), if (i == page) tone(0, 0.6f, 0.75f) else 0x55000000); text(c, if (i == 0) "Team" else "Gear", (i + 0.5f) * w / 2, pageY + context.dp(29f), 14f) }
        val top = tabY + context.dp(60f); val row = (pageY - top - g) / if (page == 0) 2 else 5
        if (page == 0) for (i in 0 until 5) {
            val n = if (i < 2) 2 else 3; val k = if (i < 2) i else i - 2; val cw = w / 3
            val x = (w - n * cw) / 2 + k * cw + g; val y = top + (if (i < 2) 0f else row)
            box(c, x, y, cw - 2 * g, row - 2 * g, tone(i * 40, 0.45f, 0.65f)); text(c, "Lv. ${210 + team * 7 - i * 4}", x + cw / 2 - g, y + row / 2, 15f)
        } else for (r in 0 until 5) for (k in 0 until 6) {
            val cw = w / 6
            box(c, k * cw + g / 2, top + r * row, cw - g, row - g, tone(k * 50 + r * 20, if (k == 0) 0.3f else 0.5f, 0.6f))
            text(c, if (k == 0) "H${r + 1}" else "+${team * 3 + r + k}", (k + 0.5f) * cw, top + (r + 0.5f) * row, 12f)
        }
        text(c, if (page == 0) "Team ${team + 1}" else "Team ${team + 1} gear", w / 2, tabY - context.dp(16f), 20f)
    }
}
