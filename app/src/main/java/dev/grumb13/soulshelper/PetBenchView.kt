package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.PetGrid

private const val PET_PAIR_COUNT = 6
private const val PET_COUNTDOWN_SECONDS = 3
private const val PET_COUNTDOWN_TICK_MS = 1000L
private const val PET_GRID_CENTER_X = 270f
private const val PET_GRID_CENTER_Y = 265f
private const val PET_MISMATCH_DELAY_MS = 700L
private const val PET_CARD_BACK_COLOUR = 0xFF9A8070.toInt()
private const val PET_CARD_W_REF = 88f
private const val PET_CARD_H_REF = 105f
private const val PET_CARD_INNER_OFFSET_REF = 6f
private const val PET_CARD_INNER_W_REF = 76f
private const val PET_CARD_INNER_H_REF = 93f
private const val PET_FACE_COLOUR = 0xFFF4F4F4.toInt()
private const val PET_FACE_LEFT_REF = 14f
private const val PET_FACE_SPACING_REF = 6f
private const val PET_FACE_TOP_REF = 30f
private const val PET_FACE_W_REF = 26f
private const val PET_FACE_H_REF = 40f
private const val PET_MARK_COLOUR = 0xFF1A1A2A.toInt()
private const val PET_MARK_X_REF = 30f
private const val PET_MARK_TOP_REF = 14f
private const val PET_MARK_SPACING_REF = 9f
private const val PET_MARK_W_REF = 34f
private const val PET_MARK_H_REF = 14f
private const val PET_BACK_INNER_COLOUR = 0xFF4A2F5E.toInt()
private const val PET_BACK_ICON_COLOUR = 0xFFE0C070.toInt()
private const val PET_BACK_ICON_X_REF = 26f
private const val PET_BACK_ICON_Y_REF = 34f
private const val PET_BACK_ICON_SIZE_REF = 36f
private const val PET_COUNTDOWN_TEXT_SIZE_REF = 44f
private const val PET_TIMER_OFFSET_Y_REF = 223f
private const val PET_TIMER_RADIUS_REF = 34f

@SuppressLint("ViewConstructor")
private class PetBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Ui.HEAVY
    }
    private val hues = intArrayOf(
        0xFFB03A2E.toInt(),
        0xFF2E86C1.toInt(),
        0xFF28B463.toInt(),
        0xFFD4AC0D.toInt(),
        0xFF7D3C98.toInt(),
        0xFFE67E22.toInt()
    )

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
        val deck = (0 until PET_PAIR_COUNT).flatMap { listOf(it, it) }.shuffled()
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
        countdown = PET_COUNTDOWN_SECONDS
        tickCountdown()
    }

    private fun tickCountdown() {
        if (countdown > 0) {
            onStatus("Memorise the cards · $countdown s")
            invalidate()
            val next = countdown - 1
            handler.postDelayed({ countdown = next; tickCountdown() }, PET_COUNTDOWN_TICK_MS)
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
            onStatus(if (donePairs == PET_PAIR_COUNT) "All 6 pairs found!"
                    else "$donePairs/6 pairs · tap two matching cards")
            invalidate()
        }
    }

    private fun grid(): PetGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.PETS)
        return PetGrid(fit.x(PET_GRID_CENTER_X), fit.y(PET_GRID_CENTER_Y), fit.scale)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && !locked && started) tapCard(e)
        return true
    }

    private fun tapCard(e: MotionEvent) {
        val g = grid(); val hw = g.cardW / 2f; val hh = g.cardH / 2f
        for (i in 0 until PetGrid.CARDS) {
            if (matched[i] || open[i]) continue
            if (e.x in g.x(i) - hw..g.x(i) + hw && e.y in g.y(i) - hh..g.y(i) + hh) {
                open[i] = true
                if (picked < 0) picked = i else matchCard(i)
                invalidate()
                return
            }
        }
    }

    private fun matchCard(i: Int) {
        val first = picked; picked = -1
        if (order[first] == order[i]) {
            matched[first] = true; matched[i] = true
            val donePairs = matched.count { it } / 2
            onStatus(if (donePairs == PET_PAIR_COUNT) "All 6 pairs found!" else "$donePairs/6 pairs found")
        } else {
            locked = true
            handler.postDelayed({ open[first] = false; open[i] = false; locked = false; invalidate() },
                    PET_MISMATCH_DELAY_MS)
        }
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
            rect(PET_CARD_BACK_COLOUR, 0f, 0f, PET_CARD_W_REF, PET_CARD_H_REF)
            if (open[i] || matched[i]) {
                val m = order[i]
                rect(hues[m], PET_CARD_INNER_OFFSET_REF, PET_CARD_INNER_OFFSET_REF, PET_CARD_INNER_W_REF,
                        PET_CARD_INNER_H_REF)
                rect(PET_FACE_COLOUR, PET_FACE_LEFT_REF + m * PET_FACE_SPACING_REF, PET_FACE_TOP_REF,
                        PET_FACE_W_REF, PET_FACE_H_REF)
                rect(PET_MARK_COLOUR, PET_MARK_X_REF, PET_MARK_TOP_REF + m * PET_MARK_SPACING_REF, PET_MARK_W_REF,
                        PET_MARK_H_REF)
            } else {
                rect(PET_BACK_INNER_COLOUR, PET_CARD_INNER_OFFSET_REF, PET_CARD_INNER_OFFSET_REF,
                        PET_CARD_INNER_W_REF, PET_CARD_INNER_H_REF)
                rect(PET_BACK_ICON_COLOUR, PET_BACK_ICON_X_REF, PET_BACK_ICON_Y_REF, PET_BACK_ICON_SIZE_REF,
                        PET_BACK_ICON_SIZE_REF)
            }
        }
        if (countdown > 0) {
            text.textSize = PET_COUNTDOWN_TEXT_SIZE_REF * k
            p.color = 0xAA0B0B1A.toInt()
            val timerX = g.cx
            val timerY = g.cy - PET_TIMER_OFFSET_Y_REF * k
            c.drawCircle(timerX, timerY, PET_TIMER_RADIUS_REF * k, p)
            c.drawText("$countdown", timerX, timerY - (text.ascent() + text.descent()) / 2f, text)
        }
    }
}

// ------------------------------------------------------------------ 3. Magic Bingo

/** Syntetisk 5×5 Magic Bingo med spillertræk + spillets tilfældige felt efter 350 ms. */

internal fun petBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    PetBenchView(ctx, onStatus)
