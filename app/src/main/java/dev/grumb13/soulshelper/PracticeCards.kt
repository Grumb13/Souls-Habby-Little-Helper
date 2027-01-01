package dev.grumb13.soulshelper

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

private const val FIGURE_PETAL = 3
private const val FIGURE_STAR = 4
private const val CARD_REF_WIDTH = 70f
private const val CARD_REF_HEIGHT = 90f
private const val CARD_HALF_W = 35f
private const val CARD_HALF_H = 45f
private const val CARD_INNER_HALF_W = 32f
private const val CARD_INNER_HALF_H = 42f
private const val CARD_CORNER_REF = 6f
private const val CARD_BELLY_HALF_W = 26f
private const val CARD_BELLY_TOP = 21f
private const val CARD_BELLY_BOTTOM = 40f
private const val CARD_FACE_HALF_W = 21f
private const val CARD_FACE_TOP = -15f
private const val CARD_FACE_BOTTOM = 25f
private const val CARD_FACE_CORNER = 14f
private const val CARD_COLLAR_HALF_W = 19f
private const val CARD_COLLAR_HEIGHT = 13f
private const val CARD_COLLAR_CORNER = 6f
private const val CARD_EYE_X = 9f
private const val CARD_EYE_Y = 6f
private const val CARD_EYE_RADIUS = 3f
private const val CARD_BEAK_HALF_W = 6f
private const val CARD_BEAK_TOP = 15f
private const val CARD_BEAK_BOTTOM = 21f
private const val CARD_BIB_TOP = 26f
private const val CARD_BIB_SIDE_X = 5f
private const val CARD_BIB_MID = 32f
private const val CARD_BIB_BOTTOM = 38f

// Kronemasken (figure 0).
private const val CROWN_X_OUTER = 24f
private const val CROWN_Y_TOP = -33f
private const val CROWN_X_INNER = 9f
private const val CROWN_Y_DIP = -22f
private const val CROWN_Y_SIDE = 0f
private const val CROWN_X_LOW = 20f
private const val CROWN_Y_NOTCH = -9f
private const val CROWN_X_BOTTOM = -20f
// Vandremasken (figure 1).
private const val WING_X_OUTER = 29f
private const val WING_Y_LOW = -6f
private const val WING_X_MID = 14f
private const val WING_Y_MID = -11f
private const val WING_X_INNER = 3f
private const val WING_Y_TIP = -37f
private const val WING_X_HIGH = 20f
private const val WING_Y_HIGH = -31f
private const val WING_X_STEP = 10f
private const val WING_Y_STEP = -28f
private const val WING_X_TOP = 17f
// Øremasken (figure 2).
private const val EAR_X_OUTER = 27f
private const val EAR_Y_LOW = -10f
private const val EAR_X_MID = 13f
private const val EAR_Y_MID = -18f
private const val EAR_X_INNER = 16f
private const val EAR_Y_TIP = -32f
private const val EAR_Y_DIP = -21f
// Bladmasken (figure 3).
private const val PETAL_X_OUTER = 29f
private const val PETAL_Y_TOP = -30f
private const val PETAL_X_MID = 17f
private const val PETAL_Y_MID = -17f
private const val PETAL_Y_VALLEY = -26f
private const val PETAL_X_LOW = 22f
private const val PETAL_Y_LOW = -4f
private const val PETAL_Y_BOTTOM = -10f
// Stjernemasken (figure 4).
private const val STAR_X_OUTER = 22f
private const val STAR_Y_TOP = -32f
private const val STAR_X_MID = 10f
private const val STAR_Y_MID = -21f
private const val STAR_Y_POINT = -36f
private const val STAR_X_LOW = 20f
private const val STAR_Y_LOW = -7f
// Maske 5 (øjne) og pandebånd.
private const val EYE_OFFSET_X = 10f
private const val EYE_HALF_W = 6f
private const val EYE_TOP = -36f
private const val EYE_BOTTOM = -5f

private const val BACK_BASE_COLOUR = 0xFF504439.toInt()
private const val BACK_BORDER_COLOUR = 0xFFAC8860.toInt()
private const val BACK_BORDER_STROKE = 1.5f
private const val BACK_INNER_HALF_W = 31f
private const val BACK_INNER_HALF_H = 41f
private const val BACK_INNER_CORNER = 5f
private const val BACK_PATTERN_COLOUR = 0xFF967553.toInt()
private const val BACK_STAR_REACH_Y = 16f
private const val BACK_STAR_INNER = 4f
private const val BACK_STAR_REACH_X = 12f
private const val BACK_BUTTON_RADIUS = 3f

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

    @Suppress("LongParameterList")   // lærred, kortets rektangel og dyr: kaldes i onDraw, så intet pakkes ind
    fun front(c: Canvas, x: Float, y: Float, w: Float, h: Float, id: Int) {
        val figure = if (id in colours.indices) id else 0
        c.save(); c.translate(x, y); c.scale(w / CARD_REF_WIDTH, h / CARD_REF_HEIGHT)
        c.clipRect(-CARD_HALF_W, -CARD_HALF_H, CARD_HALF_W, CARD_HALF_H)
        paint.style = Paint.Style.FILL
        val tone = colours[figure]
        paint.color = ink; c.drawRect(-CARD_HALF_W,-CARD_HALF_H,CARD_HALF_W,CARD_HALF_H,paint)
        paint.color = tone; c.drawRoundRect(-CARD_INNER_HALF_W,-CARD_INNER_HALF_H,CARD_INNER_HALF_W,
            CARD_INNER_HALF_H,CARD_CORNER_REF,CARD_CORNER_REF,paint)
        paint.color = ink; c.drawOval(-CARD_BELLY_HALF_W,CARD_BELLY_TOP,CARD_BELLY_HALF_W,
            CARD_BELLY_BOTTOM,paint)
        paint.color = ivory; c.drawRoundRect(-CARD_FACE_HALF_W,CARD_FACE_TOP,CARD_FACE_HALF_W,
            CARD_FACE_BOTTOM,CARD_FACE_CORNER,CARD_FACE_CORNER,paint)
        when (figure) {
            0 -> polygon(c, ink, -CROWN_X_OUTER,CROWN_Y_TOP,-CROWN_X_INNER,CROWN_Y_DIP,CROWN_X_INNER,
                CROWN_Y_DIP,CROWN_X_OUTER,CROWN_Y_TOP,CROWN_X_LOW,CROWN_Y_SIDE,0f,CROWN_Y_NOTCH,
                CROWN_X_BOTTOM,CROWN_Y_SIDE)
            1 -> polygon(c, ink, -WING_X_OUTER,WING_Y_LOW,-WING_X_MID,WING_Y_MID,WING_X_INNER,
                WING_Y_TIP,WING_X_HIGH,WING_Y_HIGH,WING_X_STEP,WING_Y_STEP,WING_X_TOP,WING_Y_MID,
                WING_X_OUTER,WING_Y_LOW)
            2 -> polygon(c, ink, -EAR_X_OUTER,EAR_Y_LOW,-EAR_X_MID,EAR_Y_MID,-EAR_X_INNER,
                EAR_Y_TIP,0f,EAR_Y_DIP,EAR_X_INNER,EAR_Y_TIP,EAR_X_MID,EAR_Y_MID,EAR_X_OUTER,EAR_Y_LOW,
                0f,0f)
            FIGURE_PETAL -> polygon(c, ink, -PETAL_X_OUTER,PETAL_Y_TOP,-PETAL_X_MID,PETAL_Y_MID,0f,PETAL_Y_VALLEY,
                PETAL_X_MID,PETAL_Y_MID,PETAL_X_OUTER,PETAL_Y_TOP,PETAL_X_LOW,PETAL_Y_LOW,0f,
                PETAL_Y_BOTTOM,-PETAL_X_LOW,PETAL_Y_LOW)
            FIGURE_STAR -> polygon(c, ink, -STAR_X_OUTER,STAR_Y_TOP,-STAR_X_MID,STAR_Y_MID,0f,STAR_Y_POINT,
                STAR_X_MID,STAR_Y_MID,STAR_X_OUTER,STAR_Y_TOP,STAR_X_LOW,STAR_Y_LOW,-STAR_X_LOW,
                STAR_Y_LOW)
            else -> {
                paint.color = ink
                for (d in listOf(-1f, 1f)) {
                    c.drawOval(EYE_OFFSET_X*d-EYE_HALF_W,EYE_TOP,EYE_OFFSET_X*d+EYE_HALF_W,EYE_BOTTOM,paint)
                }
            }
        }
        paint.color = ink; c.drawRoundRect(-CARD_COLLAR_HALF_W,0f,CARD_COLLAR_HALF_W,
            CARD_COLLAR_HEIGHT,CARD_COLLAR_CORNER,CARD_COLLAR_CORNER,paint)
        paint.color = ivory; c.drawCircle(-CARD_EYE_X,CARD_EYE_Y,CARD_EYE_RADIUS,paint)
        c.drawCircle(CARD_EYE_X,CARD_EYE_Y,CARD_EYE_RADIUS,paint)
        polygon(c,tone,-CARD_BEAK_HALF_W,CARD_BEAK_TOP,CARD_BEAK_HALF_W,CARD_BEAK_TOP,0f,CARD_BEAK_BOTTOM)
        polygon(c,ivory,0f,CARD_BIB_TOP,CARD_BIB_SIDE_X,CARD_BIB_MID,0f,CARD_BIB_BOTTOM,
            -CARD_BIB_SIDE_X,CARD_BIB_MID)
        c.restore()
    }

    fun back(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        c.save(); c.translate(x, y); c.scale(w / CARD_REF_WIDTH, h / CARD_REF_HEIGHT)
        c.clipRect(-CARD_HALF_W, -CARD_HALF_H, CARD_HALF_W, CARD_HALF_H)
        paint.style = Paint.Style.FILL
        paint.color = BACK_BASE_COLOUR; c.drawRect(-CARD_HALF_W,-CARD_HALF_H,CARD_HALF_W,CARD_HALF_H,paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = BACK_BORDER_STROKE; paint.color = BACK_BORDER_COLOUR
        c.drawRoundRect(-BACK_INNER_HALF_W,-BACK_INNER_HALF_H,BACK_INNER_HALF_W,BACK_INNER_HALF_H,
            BACK_INNER_CORNER,BACK_INNER_CORNER,paint)
        paint.style = Paint.Style.FILL
        polygon(c,BACK_PATTERN_COLOUR,0f,-BACK_STAR_REACH_Y,BACK_STAR_INNER,-BACK_STAR_INNER,
            BACK_STAR_REACH_X,0f,BACK_STAR_INNER,BACK_STAR_INNER,0f,BACK_STAR_REACH_Y,
            -BACK_STAR_INNER,BACK_STAR_INNER,-BACK_STAR_REACH_X,0f,-BACK_STAR_INNER,-BACK_STAR_INNER)
        paint.color = ink; c.drawCircle(0f,0f,BACK_BUTTON_RADIUS,paint)
        c.restore()
    }
}
