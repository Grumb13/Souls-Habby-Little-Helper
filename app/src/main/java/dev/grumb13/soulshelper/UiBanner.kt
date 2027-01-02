package dev.grumb13.soulshelper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

private const val FADE_MID_ALPHA = 0x99
private const val FADE_MID_STOP = 0.52f
private const val FADE_OPAQUE = 0xFF000000.toInt()
private const val FADE_PARTLY = 0x99000000.toInt()
private const val FADE_NEAR_CLEAR = 0x26000000
private const val FADE_STOP_ONE = 0.35f
private const val FADE_STOP_TWO = 0.68f
private const val FADE_STOP_THREE = 0.86f

/**
 * Kort-baggrund med spejlvendt bannerbillede til venstre, der fader sømløst ud i [bgColor] mod højre.
 * Faden slutter altid før billedets højre kant, så der aldrig opstår en skarp overgang.
 */
@Suppress("LongParameterList")   // kaldes fra OrbitWheelView og MainActivity med faste parametre
fun Ui.bannerCard(ctx: Context, res: Int?, bgColor: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 1f,
                  fadeStart: Float = 0.28f, fadeEnd: Float = 0.94f, bgFadeFrom: Float = -1f,
                  bufferWidth: Int = 0): Drawable {
    // [bgFadeFrom] >= 0: hele kortet (også baggrunden) fader til gennemsigtigt fra den andel af bredden mod højre.
    // [res] null: kun baggrunden (pille uden billede, fx med et ikon ovenpå).
    val bmp = res?.let { bitmap(ctx, it) }
    val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    val r = ctx.dp(radiusDp)
    val sw = if (strokeColor != 0) ctx.dp(strokeDp).coerceAtLeast(1f) else 0f
    return object : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val path = Path()
        private val rect = RectF()
        private val dst = RectF()

        // Reservér den fulde bredde én gang, men mal altid i det synlige mål uden at strække motivet.
        private var ready: Bitmap? = null
        private val surface by lazy { Canvas() }
        private val painted = Rect()
        private val out = Paint(Paint.FILTER_BITMAP_FLAG)

        override fun draw(c: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            if (bgFadeFrom < 0f) { paint(c); return }
            val bm = ready?.takeIf { it.width >= b.width() && it.height >= b.height() }
                ?: Bitmap.createBitmap(maxOf(b.width(), bufferWidth), b.height(), Bitmap.Config.ARGB_8888).also {
                    ready = it
                    surface.setBitmap(it)
                    painted.setEmpty()
                }
            if (painted.width() != b.width() || painted.height() != b.height()) {
                bm.eraseColor(0)
                surface.save()
                surface.translate(-b.left.toFloat(), -b.top.toFloat())
                paint(surface)
                surface.restore()
                painted.set(0, 0, b.width(), b.height())
            }
            c.drawBitmap(bm, painted, b, out)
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
                val clear = bgColor and COLOR_RGB_MASK
                val mid = withAlpha(bgColor, FADE_MID_ALPHA)
                p.color = 0xFF000000.toInt()
                p.shader = LinearGradient(x0, 0f, x1.coerceAtLeast(x0 + 1f), 0f,
                    intArrayOf(clear, mid, bgColor), floatArrayOf(0f, FADE_MID_STOP, 1f), Shader.TileMode.CLAMP)
                c.drawRect(x0, rect.top, rect.right, rect.bottom, p)
                p.shader = null
            }
            c.restore()   // klip af: masken skal også ramme klippets bløde kantpixels, ellers står en streg tilbage
            if (fadeOut) {
                // Blød udtoning (ease-out) af alt, så kortet ikke har nogen højre kant.
                val f0 = rect.left + rect.width() * bgFadeFrom
                mask.shader = LinearGradient(f0, 0f, rect.right, 0f,
                    // Helt gennemsigtig før kanten, så den runde ende aldrig anes.
                    intArrayOf(FADE_OPAQUE, FADE_PARTLY, FADE_NEAR_CLEAR, 0x00000000),
                    floatArrayOf(0f, FADE_STOP_ONE, FADE_STOP_TWO, FADE_STOP_THREE), Shader.TileMode.CLAMP)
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
