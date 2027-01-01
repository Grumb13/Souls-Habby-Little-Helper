package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.Mimic
import kotlin.random.Random

private const val BINGO_GRID_CENTER_X = 270f
private const val BINGO_GRID_CENTER_Y = 235f
private const val BINGO_RANDOM_DELAY_MS = 400L
private const val BINGO_BOARD_HALF_REF = 178f
private const val BINGO_MINE_DOT_RADIUS_REF = 9f
private const val BINGO_RANDOM_ICON_HALF_REF = 8f
private const val BINGO_LAST_BIT_INDEX = 31
private const val BINGO_LINE_DRAW_MS = 300f
private const val BINGO_LINE_GLOW_WIDTH_REF = 6f
private const val BINGO_LINE_GLOW_COLOUR = 0x38FFCC40
private const val BINGO_LINE_CORE_WIDTH_REF = 2.4f
private const val BINGO_GOLD_COLOUR = 0xFFFFDC68.toInt()
private const val BINGO_LEGEND_TEXT_SIZE_REF = 19f
private const val BINGO_MINE_LEGEND_X_REF = -157f
private const val BINGO_MINE_LEGEND_Y_REF = -205f
private const val BINGO_LEGEND_DOT_RADIUS_REF = 9f
private const val BINGO_RANDOM_LEGEND_LEFT = -59f
private const val BINGO_RANDOM_LEGEND_TOP = -214f
private const val BINGO_RANDOM_LEGEND_RIGHT = -41f
private const val BINGO_RANDOM_LEGEND_BOTTOM = -196f
private const val BINGO_LEGEND_TEXT_COLOUR = 0xFF281A16.toInt()
private const val BINGO_MINE_LEGEND_TEXT_X = -139f
private const val BINGO_RANDOM_LEGEND_TEXT_X = -32f
private const val BINGO_LEGEND_TEXT_Y = -198f
private const val BINGO_TURN_TEXT_X_REF = 78f
private const val BINGO_COUNT_TEXT_SIZE_REF = 23f
private const val BINGO_COUNT_TEXT_X_REF = -175f
private const val BINGO_COUNT_TEXT_Y_REF = 226f
private const val BINGO_CHEST_PULSE_MS = 480f
private const val BINGO_CHEST_FIRST_X_REF = -30f
private const val BINGO_CHEST_STEP_X_REF = 60f
private const val BINGO_CHEST_Y_REF = 218f
private const val BINGO_CHEST_LAST_GLOW_COLOUR = 0x99FFE47AL.toInt()
private const val BINGO_CHEST_GLOW_COLOUR = 0x45FFDE54
private const val BINGO_CHEST_GLOW_RADIUS_REF = 26f
private const val BINGO_CHEST_PULSE_GROWTH_REF = 6f
private const val BINGO_CHEST_PULSE_SCALE = 0.16f
private const val BINGO_CHEST_BODY_COLOUR = 0xFF493125.toInt()
private const val BINGO_CHEST_HALF_W_REF = 21f
private const val BINGO_CHEST_TOP_REF = -17f
private const val BINGO_CHEST_BOTTOM_REF = 16f
private const val BINGO_CHEST_CORNER_REF = 6f
private const val BINGO_CHEST_LID_LEFT = -18f
private const val BINGO_CHEST_LID_TOP = -14f
private const val BINGO_CHEST_LID_RIGHT = 18f
private const val BINGO_CHEST_LID_BOTTOM = -4f
private const val BINGO_CHEST_LID_CORNER = 3f
private const val BINGO_CHEST_BASE_TOP = -1f
private const val BINGO_CHEST_BASE_BOTTOM = 13f
private const val BINGO_CHEST_LOCK_COLOUR = 0xFF8A4614.toInt()
private const val BINGO_CHEST_LOCK_HALF_W = 4f
private const val BINGO_CHEST_LOCK_TOP = -6f
private const val BINGO_CHEST_LOCK_BOTTOM = 5f

@SuppressLint("ViewConstructor")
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
            if (closed.isNotEmpty() && Integer.bitCount(open) % 2 == 1)
                round.mark(closed.random(rnd), false, SystemClock.uptimeMillis())
            waiting = false; updateStatus(); invalidate()
        }
    }

    private fun grid(): BingoGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.BINGO)
        return BingoGrid(fit.x(BINGO_GRID_CENTER_X), fit.y(BINGO_GRID_CENTER_Y), fit.scale)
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
        if (e.actionMasked == MotionEvent.ACTION_UP && !waiting && Integer.bitCount(open) < Bingo.OPENED) {
            tapSlot(e)
        }
        return true
    }

    private fun tapSlot(e: MotionEvent) {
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
                }, BINGO_RANDOM_DELAY_MS)
                return
            }
        }
    }

    override fun onDraw(c: Canvas) {
        val g = drawBoard(c)
        val now = SystemClock.uptimeMillis()
        val lineAnimating = drawLines(c, g, now)
        val panelAnimating = drawPanel(c, g, now)
        if (lineAnimating || panelAnimating) postInvalidateOnAnimation()
    }

    private fun drawBoard(c: Canvas): BingoGrid {
        c.drawColor(0xFFC8A070.toInt())
        val g = grid(); val k = g.scale
        p.style = Paint.Style.FILL
        p.color = 0xFF827665.toInt()
        c.drawRect(g.cx - BINGO_BOARD_HALF_REF * k, g.cy - BINGO_BOARD_HALF_REF * k,
                g.cx + BINGO_BOARD_HALF_REF * k, g.cy + BINGO_BOARD_HALF_REF * k, p)
        val h = g.half
        for (i in 0 until Bingo.CELLS) {
            val x = g.x(i); val y = g.y(i)
            val isOpen = open shr i and 1 == 1
            p.color = if (isOpen) (if (round.mine(i)) mine else randomTile) else 0xFFDCAD68.toInt()
            c.drawRect(x - h, y - h, x + h, y + h, p)
            if (isOpen) {
                // Lille ikon midt i feltet (langt inden for feltets yderkant, som BingoScanner måler).
                p.color = 0xFFD9C08C.toInt()
                if (round.mine(i)) c.drawCircle(x, y, BINGO_MINE_DOT_RADIUS_REF * k, p)
                else c.drawRect(x - BINGO_RANDOM_ICON_HALF_REF*k, y - BINGO_RANDOM_ICON_HALF_REF*k,
                        x + BINGO_RANDOM_ICON_HALF_REF*k, y + BINGO_RANDOM_ICON_HALF_REF*k, p)
            }
        }
        return g
    }

    private fun drawLines(c: Canvas, g: BingoGrid, now: Long): Boolean {
        val k = g.scale
        var animating = false
        p.strokeCap = Paint.Cap.ROUND
        // Tynd streg: kantprøverne skal stadig se det mørke felt, også ved en krydsning.
        Bingo.LINES.forEachIndexed { j, line ->
            val start = round.since[j]
            if (start >= 0) {
                val a = Integer.numberOfTrailingZeros(line)
                val b = BINGO_LAST_BIT_INDEX - Integer.numberOfLeadingZeros(line)
                val f = ((now - start) / BINGO_LINE_DRAW_MS).coerceIn(0f, 1f)
                if (f < 1f) animating = true
                val x = g.x(a) + f * (g.x(b) - g.x(a)); val y = g.y(a) + f * (g.y(b) - g.y(a))
                p.strokeWidth = BINGO_LINE_GLOW_WIDTH_REF*k; p.color = BINGO_LINE_GLOW_COLOUR
                c.drawLine(g.x(a), g.y(a), x, y, p)
                p.strokeWidth = BINGO_LINE_CORE_WIDTH_REF*k; p.color = BINGO_GOLD_COLOUR
                c.drawLine(g.x(a), g.y(a), x, y, p)
            }
        }
        return animating
    }

    private fun drawPanel(c: Canvas, g: BingoGrid, now: Long): Boolean {
        val k = g.scale
        var animating = false
        c.save(); c.translate(g.cx, g.cy); c.scale(k, k)
        p.typeface = Ui.HEAVY; p.textSize = BINGO_LEGEND_TEXT_SIZE_REF; p.textAlign = Paint.Align.LEFT
        p.color = mine; c.drawCircle(BINGO_MINE_LEGEND_X_REF, BINGO_MINE_LEGEND_Y_REF, BINGO_LEGEND_DOT_RADIUS_REF, p)
        p.color = randomTile; c.drawRect(BINGO_RANDOM_LEGEND_LEFT, BINGO_RANDOM_LEGEND_TOP,
                BINGO_RANDOM_LEGEND_RIGHT, BINGO_RANDOM_LEGEND_BOTTOM, p)
        p.color = BINGO_LEGEND_TEXT_COLOUR; c.drawText("You", BINGO_MINE_LEGEND_TEXT_X, BINGO_LEGEND_TEXT_Y, p)
        c.drawText("Random", BINGO_RANDOM_LEGEND_TEXT_X, BINGO_LEGEND_TEXT_Y, p)
        val n = Integer.bitCount(open)
        c.drawText("Turn ${minOf(n / 2 + 1, Bingo.TURNS)}/${Bingo.TURNS}", BINGO_TURN_TEXT_X_REF,
                BINGO_LEGEND_TEXT_Y, p)
        val times = round.since.filter { it >= 0 }.sorted()
        p.textSize = BINGO_COUNT_TEXT_SIZE_REF; c.drawText("Bingos: ${times.size}", BINGO_COUNT_TEXT_X_REF,
                BINGO_COUNT_TEXT_Y_REF, p)
        for (i in 0 until Bingo.TOP) {
            val lit = i < times.size
            val pulse = if (lit) (1f - (now - times[i]) / BINGO_CHEST_PULSE_MS).coerceIn(0f, 1f) else 0f
            if (pulse > 0) animating = true
            c.save(); c.translate(BINGO_CHEST_FIRST_X_REF + i * BINGO_CHEST_STEP_X_REF, BINGO_CHEST_Y_REF)
            if (lit) {
                p.color = if (i == Bingo.TOP - 1) BINGO_CHEST_LAST_GLOW_COLOUR else BINGO_CHEST_GLOW_COLOUR
                c.drawCircle(0f, 0f, BINGO_CHEST_GLOW_RADIUS_REF + BINGO_CHEST_PULSE_GROWTH_REF * pulse, p)
            }
            c.scale(1f + pulse * BINGO_CHEST_PULSE_SCALE, 1f + pulse * BINGO_CHEST_PULSE_SCALE)
            p.color = BINGO_CHEST_BODY_COLOUR
            c.drawRoundRect(-BINGO_CHEST_HALF_W_REF, BINGO_CHEST_TOP_REF, BINGO_CHEST_HALF_W_REF,
                    BINGO_CHEST_BOTTOM_REF, BINGO_CHEST_CORNER_REF, BINGO_CHEST_CORNER_REF, p)
            p.color = if (lit) BINGO_GOLD_COLOUR else 0xFF99765D.toInt()
            c.drawRoundRect(BINGO_CHEST_LID_LEFT, BINGO_CHEST_LID_TOP, BINGO_CHEST_LID_RIGHT,
                    BINGO_CHEST_LID_BOTTOM, BINGO_CHEST_LID_CORNER, BINGO_CHEST_LID_CORNER, p)
            c.drawRect(BINGO_CHEST_LID_LEFT, BINGO_CHEST_BASE_TOP, BINGO_CHEST_LID_RIGHT,
                    BINGO_CHEST_BASE_BOTTOM, p)
            p.color = if (lit) BINGO_CHEST_LOCK_COLOUR else BINGO_CHEST_BODY_COLOUR
            c.drawRect(-BINGO_CHEST_LOCK_HALF_W, BINGO_CHEST_LOCK_TOP, BINGO_CHEST_LOCK_HALF_W,
                    BINGO_CHEST_LOCK_BOTTOM, p)
            c.restore()
        }
        c.restore()
        return animating
    }
}

// ------------------------------------------------------------------ 4. Mimic Capture

/** Syntetisk 7×7 hex-plade i farver og mål, der passer præcis med MimicScanner + Mimic.hops. */

internal fun bingoBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    BingoBenchView(ctx, onStatus)
