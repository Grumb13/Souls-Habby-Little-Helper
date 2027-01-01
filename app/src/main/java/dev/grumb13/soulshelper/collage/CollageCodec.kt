package dev.grumb13.soulshelper.collage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Bredden, en gemt eller vist collage højst skaleres til. */
internal const val COLLAGE_MAX_W = 1080

/** Bredden af de små billeder på skærmen. */
internal const val COLLAGE_THUMB_W = 540

/** Fil- og bitmaparbejde for [CollageStore]. */
internal class CollageCodec(private val dir: File) {
    fun file(id: Long) = File(dir, "$id.jpg")

    fun scaled(b: Bitmap, w: Int) =
        if (b.width <= w) b else Bitmap.createScaledBitmap(b, w, maxOf(1, b.height * w / b.width), true)

    /** En lille udgave i RGB_565 (ingen gennemsigtighed i JPEG), så mange miniaturebilleder ikke fylder dobbelt. */
    fun thumbCopy(b: Bitmap): Bitmap {
        val s = scaled(b, COLLAGE_THUMB_W)
        if (s.config == Bitmap.Config.RGB_565) return s
        val out = s.copy(Bitmap.Config.RGB_565, false) ?: throw CollageError(CollageError.Kind.OUT_OF_MEMORY, "thumb")
        if (s !== b) s.recycle()
        return out
    }

    fun size(id: Long): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file(id).path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    fun decode(id: Long, sizes: Map<Slot, Pair<Int, Int>?>, s: Slot, w: Float): Bitmap =
        BitmapFactory.decodeFile(file(id).path, BitmapFactory.Options().apply {
            inSampleSize = CollageLayout.sample(sizes[s]?.first ?: 0, w)
        })
            // hellere en fejl end en collage med et hul: billederne slettes, når den er gemt
            ?: throw CollageError(CollageError.Kind.MISSING_PICTURE, "picture $id")
}
