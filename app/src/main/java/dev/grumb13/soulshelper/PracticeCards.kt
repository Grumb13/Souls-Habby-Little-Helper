package dev.grumb13.soulshelper

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Egne masker på forsiderne. Bagsiden får aldrig figurens id. */
internal class PracticeCards {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val colours = intArrayOf(0xFFBA543C.toInt(), 0xFF537CB5.toInt(), 0xFF3B927B.toInt(),
        0xFF925CC3.toInt(), 0xFFAD7732.toInt(), 0xFFBF517B.toInt())
    val count get() = colours.size
    private val ink = 0xFF182039.toInt()
    private val ivory = 0xFFFFF3CE.toInt()

    private fun polygon(c: Canvas, color: Int, vararg xy: Float) {
        path.rewind(); path.moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) path.lineTo(xy[i], xy[i + 1])
        path.close(); paint.color = color; c.drawPath(path, paint)
    }

    fun front(c: Canvas, x: Float, y: Float, w: Float, h: Float, id: Int) {
        val figure = if (id in colours.indices) id else 0
        c.save(); c.translate(x, y); c.scale(w / 70f, h / 90f)
        c.clipRect(-35f, -45f, 35f, 45f)
        paint.style = Paint.Style.FILL
        val tone = colours[figure]
        paint.color = ink; c.drawRect(-35f,-45f,35f,45f,paint)
        paint.color = tone; c.drawRoundRect(-32f,-42f,32f,42f,6f,6f,paint)
        paint.color = ink; c.drawOval(-26f,21f,26f,40f,paint)
        paint.color = ivory; c.drawRoundRect(-21f,-15f,21f,25f,14f,14f,paint)
        when (figure) {
            0 -> polygon(c, ink, -24f,-33f,-9f,-22f,9f,-22f,24f,-33f,20f,0f,0f,-9f,-20f,0f)
            1 -> polygon(c, ink, -29f,-6f,-14f,-11f,3f,-37f,20f,-31f,10f,-28f,17f,-11f,29f,-6f)
            2 -> polygon(c, ink, -27f,-10f,-13f,-18f,-16f,-32f,0f,-21f,16f,-32f,13f,-18f,27f,-10f,0f,0f)
            3 -> polygon(c, ink, -29f,-30f,-17f,-17f,0f,-26f,17f,-17f,29f,-30f,22f,-4f,0f,-10f,-22f,-4f)
            4 -> polygon(c, ink, -22f,-32f,-10f,-21f,0f,-36f,10f,-21f,22f,-32f,20f,-7f,-20f,-7f)
            else -> {
                paint.color = ink
                for (d in listOf(-1f, 1f)) c.drawOval(10f*d-6f,-36f,10f*d+6f,-5f,paint)
            }
        }
        paint.color = ink; c.drawRoundRect(-19f,0f,19f,13f,6f,6f,paint)
        paint.color = ivory; c.drawCircle(-9f,6f,3f,paint); c.drawCircle(9f,6f,3f,paint)
        polygon(c,tone,-6f,15f,6f,15f,0f,21f)
        polygon(c,ivory,0f,26f,5f,32f,0f,38f,-5f,32f)
        c.restore()
    }

    fun back(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        c.save(); c.translate(x, y); c.scale(w / 70f, h / 90f)
        c.clipRect(-35f, -45f, 35f, 45f)
        paint.style = Paint.Style.FILL
        paint.color = 0xFF504439.toInt(); c.drawRect(-35f,-45f,35f,45f,paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = 0xFFAC8860.toInt()
        c.drawRoundRect(-31f,-41f,31f,41f,5f,5f,paint)
        paint.style = Paint.Style.FILL
        polygon(c,0xFF967553.toInt(),0f,-16f,4f,-4f,12f,0f,4f,4f,0f,16f,-4f,4f,-12f,0f,-4f,-4f)
        paint.color = ink; c.drawCircle(0f,0f,3f,paint)
        c.restore()
    }
}
