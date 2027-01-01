package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import kotlin.math.hypot
import kotlin.random.Random

private const val WRAP_CONTENT_SIZE = -2
private const val MIMIC_CENTER_CELL = 24
private const val MIMIC_MODE_MARGIN_END_DP = 8
private const val MIMIC_GRID_CENTER_X = 270f
private const val MIMIC_GRID_CENTER_Y = 240f
private const val MIMIC_HIT_RADIUS_REF = 27f
private const val MIMIC_TILE_STROKE_REF = 3.5f
private const val MIMIC_TILE_STROKE_COLOUR = 0xFF282622.toInt()
private const val MIMIC_FACE_OFFSET_Y_REF = 14f
private const val MIMIC_TOKEN_HALF_W_REF = 19f
private const val MIMIC_TOKEN_HALF_H_REF = 16f
private const val MIMIC_TOKEN_CORNER_REF = 6f
private const val MIMIC_MOUTH_HALF_W_REF = 12f
private const val MIMIC_MOUTH_TOP_REF = 10f
private const val MIMIC_MOUTH_BOTTOM_REF = 4f

@SuppressLint("ViewConstructor")
private class MimicBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hex = Path()
    private val rnd = Random(SystemClock.uptimeMillis())
    private var open = Mimic.ALL
    private var at = MIMIC_CENTER_CELL
    private var moving = false
    private var mode = MimicPractice.Mode.NORMAL

    override val primaryLabel = "New board"

    init { newBoard() }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Mimic", sp = 12f, color = Ui.MUTED, face = Ui.BOLD),
                LinearLayout.LayoutParams(WRAP_CONTENT_SIZE, WRAP_CONTENT_SIZE).apply {
            marginEnd = ctx.dp(MIMIC_MODE_MARGIN_END_DP)
        })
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
                if (t != MIMIC_CENTER_CELL) m = m and Mimic.bit(t).inv()
            }
        } while (Mimic.hops(m, MIMIC_CENTER_CELL) == 0L)
        open = m; at = MIMIC_CENTER_CELL; moving = false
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
        return MimicGrid(fit.x(MIMIC_GRID_CENTER_X), fit.y(MIMIC_GRID_CENTER_Y), fit.scale)
    }

    private fun updateStatus() {
        val left = maxOf(0, Mimic.bombsLeft(open))
        onStatus(when {
            Mimic.EDGE and Mimic.bit(at) != 0L -> "Mimic escaped!"
            Mimic.hops(open, at) == 0L ->
                "Mimic trapped! ${java.lang.Long.bitCount(Mimic.reach(open, at))} tiles inside"
            left == 0 -> "No bombs left"
            moving -> "Mimic jumping…"
            else -> "$left bombs left · tap a stone tile to bomb"
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (canTap(e)) handleTap(e)
        return true
    }

    private fun canTap(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || moving) return false
        val playable = Mimic.bombsLeft(open) > 0 && Mimic.EDGE and Mimic.bit(at) == 0L
        return playable && Mimic.hops(open, at) != 0L
    }

    private fun handleTap(e: MotionEvent) {
        val g = grid(); val rHit = MIMIC_HIT_RADIUS_REF * g.scale
        var best = -1; var bestD = rHit
        for (i in 0 until Mimic.CELLS) {
            if (i == at || open and Mimic.bit(i) == 0L) continue
            val d = hypot(e.x - g.x(i), e.y - g.y(i))
            if (d < bestD) { bestD = d; best = i }
        }
        if (best < 0) return
        open = open and Mimic.bit(best).inv()
        val h = Mimic.hops(open, at)
        if (h == 0L) { updateStatus(); invalidate(); return }
        moving = true
        updateStatus(); invalidate()
        handler.postDelayed({
            val to = MimicPractice.next(mode, open, at, rnd.nextInt())
            if (to >= 0) at = to
            moving = false
            updateStatus(); invalidate()
        }, MimicPractice.HOP_PAUSE_MS)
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
            p.style = Paint.Style.STROKE; p.strokeWidth = MIMIC_TILE_STROKE_REF * k; p.color = MIMIC_TILE_STROKE_COLOUR
            c.drawPath(hex, p)
        }
        // Mimic: guldmaske + røde detaljer ved (x, y - 14*k), præcis som MimicScanner.mimic() leder efter.
        val mx = g.x(at); val my = g.y(at) - MIMIC_FACE_OFFSET_Y_REF * k
        p.style = Paint.Style.FILL
        p.color = 0xFFE6BE45.toInt()
        c.drawRoundRect(mx - MIMIC_TOKEN_HALF_W_REF * k, my - MIMIC_TOKEN_HALF_H_REF * k,
                mx + MIMIC_TOKEN_HALF_W_REF * k, my + MIMIC_TOKEN_HALF_H_REF * k, MIMIC_TOKEN_CORNER_REF * k,
                MIMIC_TOKEN_CORNER_REF * k, p)
        p.color = 0xFFC83232.toInt()
        c.drawRect(mx - MIMIC_MOUTH_HALF_W_REF * k, my - MIMIC_MOUTH_TOP_REF * k, mx + MIMIC_MOUTH_HALF_W_REF * k,
                my + MIMIC_MOUTH_BOTTOM_REF * k, p)
    }
}

// ------------------------------------------------------------------ 5. Find a Hero

internal fun mimicBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    MimicBenchView(ctx, onStatus)
