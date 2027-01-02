package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.widget.LinearLayout
import dev.grumb13.soulshelper.Ui.GRAD
import dev.grumb13.soulshelper.Ui.ON
import dev.grumb13.soulshelper.Ui.SUBTLE_STROKE
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Shape

private const val CELL_GAP_DP = 3f
private const val CELL_COUNT = 3
private const val CELL_GAPS_TOTAL = 6
private const val CELL_RADIUS_DP = 5f
private const val ON_TILE_COLOR = 0x8C7B5CFF.toInt()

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

fun Ui.shapeName(s: Shape) = when (s) {
    Shape.H3 -> "3-Tile Horizontal" to "Left & right"
    Shape.L -> "L-shape (┌)" to "Right & down"
    Shape.O -> "2×2" to "Right, down & bottom right"
    Shape.T -> "T-shape" to "Left, right & down"
    Shape.PLUS -> "Cross" to "Up, down, left & right"
}
