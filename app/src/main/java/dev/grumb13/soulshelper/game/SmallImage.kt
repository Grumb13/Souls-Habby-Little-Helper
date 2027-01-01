package dev.grumb13.soulshelper.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val CHANNELS = 3
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val BYTE_MASK = 0xff

/**
 * Skærmbilledet i lille udgave (ca. [target] px effektiv bredde) med summer, så et rektangels middelfarve er gratis.
 */
internal class SmallImage(px: Pixels, target: Float = 270f, old: SmallImage? = null) {
    // effW = min(width, height * 9/16): identisk med width på alle portrættelefoner (16:9..23:9),
    // men bevarer fuld kantopløsning på brede foldables og landscape-tablets.
    val factor = max(1, Math.round(min(px.width.toFloat(), px.height * SCREEN_ASPECT_W / SCREEN_ASPECT_H) / target))
    val w = px.width / factor
    val h = px.height / factor
    private val sum: Array<IntArray> = old?.takeIf { it.w == w && it.h == h }?.sum ?: Array(CHANNELS) {
        IntArray((w + 1) * (h + 1))
    }

    init {
        if (!Native.on || !Native.shrink(px.argb, px.width, px.height, factor, sum[0], sum[1], sum[2])) shrink(px)
    }

    /** Se [Native.best]. */
    fun best(kind: Int, g: Grids, above: Float) = Native.best(kind, sum[0], sum[1], sum[2], w, h, g.at, g.n, above)

    /** Se [Native.mimicFaces]. */
    fun mimicFaces(
        g: MimicGrid,
        out: IntArray
    ) = Native.mimicFaces(sum[0], sum[1], sum[2], w, h, g.cx, g.cy, g.scale, out)

    private fun shrink(px: Pixels) {
        val n = factor * factor
        val row = IntArray(CHANNELS)
        for (y in 0 until h) {
            row[0] = 0; row[1] = 0; row[2] = 0
            for (x in 0 until w) {
                var r = 0; var g = 0; var b = 0
                for (dy in 0 until factor) {
                    var i = (y * factor + dy) * px.width + x * factor
                    repeat(factor) {
                        val p = px.argb[i++]
                        r += (p shr RED_SHIFT) and BYTE_MASK
                        g += (p shr GREEN_SHIFT) and BYTE_MASK
                        b += p and BYTE_MASK
                    }
                }
                row[0] += r / n; row[1] += g / n; row[2] += b / n
                val at = (y + 1) * (w + 1) + x + 1
                for (ch in 0 until CHANNELS) sum[ch][at] = sum[ch][at - w - 1] + row[ch]
            }
        }
    }

    /** Middelværdi af farvekanal [ch] i rektanglet (mindst én pixel, klippet til billedet). */
    fun mean(ch: Int, l: Float, t: Float, r: Float, b: Float): Int {
        if (w <= 0 || h <= 0) return 0
        val x0 = Math.round(l).coerceIn(0, w - 1); val x1 = Math.round(r).coerceIn(x0 + 1, w)
        val y0 = Math.round(t).coerceIn(0, h - 1); val y1 = Math.round(b).coerceIn(y0 + 1, h)
        val s = sum[ch]; val k = w + 1
        return (s[y1 * k + x1] - s[y0 * k + x1] - s[y1 * k + x0] + s[y0 * k + x0]) / ((x1 - x0) * (y1 - y0))
    }

    /** Farveforskel mellem to lige store rektangler. */
    @Suppress("LongParameterList") // rektangel (l, t, r, b) plus forskydning (dx, dy): samme form som Rust
    fun diff(l: Float, t: Float, r: Float, b: Float, dx: Float, dy: Float): Int =
        (0 until CHANNELS).sumOf { abs(mean(it, l, t, r, b) - mean(it, l + dx, t + dy, r + dx, b + dy)) } / CHANNELS
}

/**
 * Hukommelsen til ét skærmbillede, brugt igen til det næste. Ellers smides 20-40 MB ud pr. billede, og på en ældre
 * telefon hakker alt, mens Android rydder op. Kun til én tråd, og et billede er kun gyldigt, til det næste tages.
 */
class PictureRoom {
    private var argb = IntArray(0)
    private var small: SmallImage? = null
    private var made = 0f            // målet for [small], eller 0 når den hører til et gammelt billede

    fun argb(size: Int): IntArray {
        made = 0f
        if (argb.size != size) argb = IntArray(size)
        return argb
    }
    fun clear() { argb = IntArray(0); small = null; made = 0f }

    /** Samme billede læses tit flere gange (læs, led, led efter bjælken): gør kun arbejdet én gang. */
    internal fun small(px: Pixels, target: Float): SmallImage =
        small?.takeIf { made == target } ?: SmallImage(px, target, small).also { small = it; made = target }
}
