package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Shape
import kotlin.math.hypot
import kotlin.random.Random

private const val WRAP_CONTENT_SIZE = -2
private const val GOAL_MARGIN_END_DP = 8
private const val LUCKY_SHAPE_TEXT_COLOUR = 0xFFD8D4EA.toInt()
private const val TAP_SLOP_DP = 20f
private const val LUCKY_CANCEL_LEFT = 96f
private const val LUCKY_CANCEL_RIGHT = 232f
private const val LUCKY_CHOOSE_LEFT = 246f
private const val LUCKY_CHOOSE_RIGHT = 382f
private const val LUCKY_ACTION_TOP = 896f
private const val LUCKY_ACTION_BOTTOM = 972f
private const val LUCKY_HOLD_LEFT = 84f
private const val LUCKY_HOLD_TOP = 876f
private const val LUCKY_HOLD_RIGHT = 218f
private const val LUCKY_HOLD_BOTTOM = 988f
private const val LUCKY_BOARD_LEFT = 96f
private const val LUCKY_BOARD_TOP = 559f
private const val LUCKY_BOARD_RIGHT = 380f
private const val LUCKY_BOARD_BOTTOM = 843f
private const val LUCKY_TILE_HALF_REF = 25.5f
private const val LUCKY_TILE_CORNER_REF = 6.5f
private const val LUCKY_TILE_DOT_RATIO = 0.34f
private const val LUCKY_BUTTON_LEFT = 96f
private const val LUCKY_BUTTON_TOP = 900f
private const val LUCKY_BUTTON_BOTTOM = 964f
private const val LUCKY_BUTTON_CORNER_REF = 14f
private const val LUCKY_BUTTON_TEXT_SIZE_REF = 16f
private const val LUCKY_CANCEL_TEXT_X = 164f
private const val LUCKY_CHOOSE_TEXT_X = 314f
private const val LUCKY_BUTTON_TEXT_Y = 938f
private const val LUCKY_HOLD_BOX_LEFT = 97f
private const val LUCKY_HOLD_BOX_TOP = 888f
private const val LUCKY_HOLD_BOX_RIGHT = 178f
private const val LUCKY_HOLD_BOX_BOTTOM = 968f
private const val LUCKY_HOLD_BOX_CORNER_REF = 12f
private const val LUCKY_CURRENT_BOX_LEFT = 205f
private const val LUCKY_CURRENT_BOX_TOP = 880f
private const val LUCKY_CURRENT_BOX_RIGHT = 335f
private const val LUCKY_CURRENT_BOX_BOTTOM = 980f
private const val LUCKY_CURRENT_BOX_CORNER_REF = 14f
private const val LUCKY_SWAP_TEXT_SIZE_REF = 18f
private const val LUCKY_SWAP_TEXT_X = 191f
private const val LUCKY_SWAP_TEXT_Y = 934f
private const val LUCKY_LABEL_TEXT_SIZE_REF = 11f
private const val LUCKY_HOLD_TEXT_X = 137.5f
private const val LUCKY_HOLD_TEXT_Y = 984f
private const val LUCKY_CURRENT_TEXT_X = 270f
private const val LUCKY_CURRENT_TEXT_Y = 996f
private const val LUCKY_CURRENT_CENTER_X = 270f
private const val LUCKY_CURRENT_CENTER_Y = 930f
private const val LUCKY_CURRENT_SHAPE_PITCH_REF = 26f
private const val LUCKY_CURRENT_COLOUR = 0xFF3FE0C5.toInt()
private const val LUCKY_HOLD_CENTER_Y = 928f
private const val LUCKY_HOLD_SHAPE_PITCH_REF = 18.5f
private const val LUCKY_HOLD_COLOUR = 0xFF56948F.toInt()
private const val LUCKY_SHAPE_GAP_REF = 2.5f
private const val LUCKY_SHAPE_CELL_CORNER_REF = 4f

/** Syntetisk 5×5 Lucky Puzzle-bræt i nøjagtige referencekoordinater og farver for Calibrator + Detector. */
@SuppressLint("ViewConstructor")
private class LuckyBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LUCKY_SHAPE_TEXT_COLOUR
        textAlign = Paint.Align.CENTER
        typeface = Ui.BOLD
    }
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
    private val tap = TapHandler()

    init { updateStatus() }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Goal", sp = 12f, color = Ui.MUTED, face = Ui.BOLD),
                LinearLayout.LayoutParams(WRAP_CONTENT_SIZE, WRAP_CONTENT_SIZE).apply {
            marginEnd = ctx.dp(GOAL_MARGIN_END_DP)
        })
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

    override val luckyGoalValue: Int? get() = goal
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
            else ->
                "Flipped ${LuckyPractice.flipped(n, goal)}/$goal · $placements " +
                    "move${if (placements == 1) "" else "s"} · tap tile or Hold"
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = e.x; downY = e.y
        } else if (e.actionMasked == MotionEvent.ACTION_UP) {
            tap.handle(e)
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF1E1B28.toInt())
        val g = grid

        // Brætramme + fuger i nøjagtig fugefarve (104, 90, 72) så både indre fuger og ydre ramme ses af Calibrator.
        p.style = Paint.Style.FILL
        p.color = 0xFF685A48.toInt()
        c.drawRect(x(LUCKY_BOARD_LEFT), y(LUCKY_BOARD_TOP), x(LUCKY_BOARD_RIGHT), y(LUCKY_BOARD_BOTTOM), p)

        // 25 felter (51 px ud af 55 px pitch → 4 px rene fuger i reference-skala).
        val half = LUCKY_TILE_HALF_REF * s
        val rad = LUCKY_TILE_CORNER_REF * s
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
                c.drawCircle(cx, cy, half * LUCKY_TILE_DOT_RATIO, p)
            } else {
                // Brunt kløverfelt (122, 91, 65) – præcis i Detector.classify's brune bånd.
                p.color = 0xFF7A5B41.toInt()
                c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, rad, rad, p)
            }
        }

        if (pv != null) {
            p.color = 0xFF5A4E44.toInt()
            c.drawRoundRect(x(LUCKY_BUTTON_LEFT), y(LUCKY_BUTTON_TOP), x(LUCKY_CANCEL_RIGHT),
                    y(LUCKY_BUTTON_BOTTOM), LUCKY_BUTTON_CORNER_REF * s, LUCKY_BUTTON_CORNER_REF * s, p)
            // Varm smaragdgrøn (b - r = 6 <= 30), så knappen aldrig forveksles med Detector.isTeal() i CURRENT-boksen.
            p.color = 0xFF3A8A40.toInt()
            c.drawRoundRect(x(LUCKY_CHOOSE_LEFT), y(LUCKY_BUTTON_TOP), x(LUCKY_CHOOSE_RIGHT),
                    y(LUCKY_BUTTON_BOTTOM), LUCKY_BUTTON_CORNER_REF * s, LUCKY_BUTTON_CORNER_REF * s, p)
            text.textSize = LUCKY_BUTTON_TEXT_SIZE_REF * s
            c.drawText("Cancel", x(LUCKY_CANCEL_TEXT_X), y(LUCKY_BUTTON_TEXT_Y), text)
            c.drawText("Choose", x(LUCKY_CHOOSE_TEXT_X), y(LUCKY_BUTTON_TEXT_Y), text)
        } else {
            // Hold-boks, byt-knap (⇌) og aktuel blok-boks (R+G+B = 206 >= 150, så tomme celler ikke rammer
            // Detector.isUnknown).
            p.color = 0xFF423A52.toInt()
            c.drawRoundRect(x(LUCKY_HOLD_BOX_LEFT), y(LUCKY_HOLD_BOX_TOP), x(LUCKY_HOLD_BOX_RIGHT),
                    y(LUCKY_HOLD_BOX_BOTTOM), LUCKY_HOLD_BOX_CORNER_REF * s, LUCKY_HOLD_BOX_CORNER_REF * s, p)
            c.drawRoundRect(x(LUCKY_CURRENT_BOX_LEFT), y(LUCKY_CURRENT_BOX_TOP), x(LUCKY_CURRENT_BOX_RIGHT),
                    y(LUCKY_CURRENT_BOX_BOTTOM), LUCKY_CURRENT_BOX_CORNER_REF * s, LUCKY_CURRENT_BOX_CORNER_REF * s, p)
            text.textSize = LUCKY_SWAP_TEXT_SIZE_REF * s
            c.drawText("⇌", x(LUCKY_SWAP_TEXT_X), y(LUCKY_SWAP_TEXT_Y), text)
            text.textSize = LUCKY_LABEL_TEXT_SIZE_REF * s
            c.drawText("HOLD", x(LUCKY_HOLD_TEXT_X), y(LUCKY_HOLD_TEXT_Y), text)
            c.drawText("CURRENT", x(LUCKY_CURRENT_TEXT_X), y(LUCKY_CURRENT_TEXT_Y), text)

            p.color = LUCKY_CURRENT_COLOUR
            drawShape(c, current, x(LUCKY_CURRENT_CENTER_X), y(LUCKY_CURRENT_CENTER_Y),
                    LUCKY_CURRENT_SHAPE_PITCH_REF)
            hold?.let {
                p.color = LUCKY_HOLD_COLOUR
                drawShape(c, it, x(LUCKY_HOLD_TEXT_X), y(LUCKY_HOLD_CENTER_Y), LUCKY_HOLD_SHAPE_PITCH_REF)
            }
        }
    }

    private fun drawShape(c: Canvas, sh: Shape, cx: Float, cy: Float, refPitch: Float) {
        val pitch = refPitch * s; val size = (refPitch - LUCKY_SHAPE_GAP_REF) * s
        val rows = sh.pattern.maxOf { it.first } + 1
        val cols = sh.pattern.maxOf { it.second } + 1
        val ox = cx - cols * pitch / 2f; val oy = cy - rows * pitch / 2f
        for ((r, colIdx) in sh.pattern) {
            val px = ox + colIdx * pitch; val py = oy + r * pitch
            c.drawRoundRect(px, py, px + size, py + size, LUCKY_SHAPE_CELL_CORNER_REF * s,
                    LUCKY_SHAPE_CELL_CORNER_REF * s, p)
        }
    }

    private inner class TapHandler {
        fun handle(e: MotionEvent) {
            if (hypot(e.x - downX, e.y - downY) > context.dp(TAP_SLOP_DP)) return
            if (LuckyPractice.reached(Board.count(mask), goal)) return
            val pv = previewPos
            if (pv != null) handlePreview(e, pv) else handleBoard(e)
        }

        private fun handlePreview(e: MotionEvent, pv: Pair<Int, Int>) {
            val cancelBox = RectF(x(LUCKY_CANCEL_LEFT), y(LUCKY_ACTION_TOP), x(LUCKY_CANCEL_RIGHT),
                    y(LUCKY_ACTION_BOTTOM))
            val chooseBox = RectF(x(LUCKY_CHOOSE_LEFT), y(LUCKY_ACTION_TOP), x(LUCKY_CHOOSE_RIGHT),
                    y(LUCKY_ACTION_BOTTOM))
            if (cancelBox.contains(e.x, e.y)) {
                previewPos = null; updateStatus(); invalidate()
            } else if (chooseBox.contains(e.x, e.y)) {
                mask = Board.place(mask, current, pv.first, pv.second)
                placements++
                current = nextShape()
                previewPos = null
                updateStatus(); invalidate()
            } else {
                tryPlacePreview(e)
            }
        }

        private fun tryPlacePreview(e: MotionEvent) {
            val idx = findTile(e)
            if (idx < 0) return
            val r = idx / Board.N; val c = idx % Board.N
            if (Board.isValid(mask, current, r, c)) {
                previewPos = r to c
                updateStatus(); invalidate()
            }
        }

        private fun handleBoard(e: MotionEvent) {
            val idx = findTile(e)
            if (idx >= 0) {
                val r = idx / Board.N; val c = idx % Board.N
                if (Board.isValid(mask, current, r, c)) {
                    previewPos = r to c
                    updateStatus(); invalidate()
                }
            } else {
                val holdSwapBox = RectF(x(LUCKY_HOLD_LEFT), y(LUCKY_HOLD_TOP),
                        x(LUCKY_HOLD_RIGHT), y(LUCKY_HOLD_BOTTOM))
                if (holdSwapBox.contains(e.x, e.y)) {
                    swapHold()
                    updateStatus(); invalidate()
                }
            }
        }

        private fun findTile(e: MotionEvent): Int {
            val g = grid; val h = g.tileSize / 2f
            for (idx in 0 until Board.N * Board.N) {
                val r = idx / Board.N; val c = idx % Board.N
                if (e.x in g.cx(c) - h..g.cx(c) + h && e.y in g.cy(r) - h..g.cy(r) + h) return idx
            }
            return -1
        }

        private fun swapHold() {
            val held = hold
            if (held == null) {
                hold = current; current = nextShape()
            } else {
                hold = current; current = held
            }
        }
    }
}

// ------------------------------------------------------------------ 2. Pet Memory

/** Syntetisk 4×3 Pet Memory med 3 sek. nedtælling og fuldt spilbar par-matching. */

internal fun luckyBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    LuckyBenchView(ctx, onStatus)
