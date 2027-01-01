package dev.grumb13.soulshelper.game

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Kopierer et optaget billede (RGBA, evt. med luft efter hver række) til ARGB-tal. */
class FrameCopy {
    private var row = IntArray(0)

    fun copy(buffer: ByteBuffer, rowStride: Int, w: Int, h: Int, argb: IntArray) {
        if (Native.on && Native.frame(buffer, rowStride, w, h, argb)) return
        val stride = rowStride / 4
        if (row.size != stride) row = IntArray(stride)
        val buf = buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        for (y in 0 until h) {
            buf.position(y * stride); buf.get(row, 0, minOf(stride, buf.remaining()))
            var o = y * w
            // RGBA i hukommelsen er ABGR som tal.
            for (x in 0 until w) { val v = row[x]; argb[o++] = (v and 0xff00ff00.toInt()) or ((v and 0xff) shl 16) or ((v shr 16) and 0xff) }
        }
    }
}
