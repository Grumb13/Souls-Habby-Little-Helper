package dev.grumb13.soulshelper.game

import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val BYTES_PER_PIXEL = 4
private const val BYTE_MASK = 0xff
private const val RED_SHIFT = 16
private const val ALPHA_GREEN_MASK = 0xff00ff00.toInt()

/** Kopierer et optaget billede (RGBA, evt. med luft efter hver række) til ARGB-tal. */
class FrameCopy {
    private var row = IntArray(0)

    fun copy(buffer: ByteBuffer, rowStride: Int, w: Int, h: Int, argb: IntArray) {
        if (Native.on && Native.frame(buffer, rowStride, w, h, argb)) return
        val stride = rowStride / BYTES_PER_PIXEL
        if (row.size != stride) row = IntArray(stride)
        val buf = buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        for (y in 0 until h) {
            buf.position(y * stride); buf.get(row, 0, minOf(stride, buf.remaining()))
            var o = y * w
            // RGBA i hukommelsen er ABGR som tal.
            for (x in 0 until w) {
                val v = row[x]
                argb[o++] = (v and ALPHA_GREEN_MASK) or
                    ((v and BYTE_MASK) shl RED_SHIFT) or ((v shr RED_SHIFT) and BYTE_MASK)
            }
        }
    }
}
