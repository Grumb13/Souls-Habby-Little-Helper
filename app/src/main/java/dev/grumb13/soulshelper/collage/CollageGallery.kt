package dev.grumb13.soulshelper.collage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import java.io.OutputStream

/** Lægger færdige billeder i Galleri under Pictures/Souls Helper. */
internal class CollageGallery(private val ctx: Context) {
    private val cr get() = ctx.contentResolver

    /**
     * Lægger et billede i Galleri under Pictures/Souls Helper. Kræver, at MediaStore kvitterer for den færdige fil.
     */
    @Suppress("TooGenericExceptionCaught")   // bredt catch oversætter også Error til STORAGE, som før
    fun publish(b: Bitmap, name: String): Uri {
        val values = ContentValues().apply {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US)
                .format(java.util.Date())
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name $stamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Souls Helper")
            put(MediaStore.Images.Media.IS_PENDING, 1)      // først synlig, når den er skrevet færdig
        }
        val uri = insert(values)
        var failure: Throwable? = null
        try {
            write(uri, b)
            return uri
        } catch (e: CollageError) {
            failure = e
        } catch (e: OutOfMemoryError) {
            failure = CollageError(CollageError.Kind.OUT_OF_MEMORY, "publish", e)
        } catch (e: Throwable) {
            // bredt: også andre Error skal blive STORAGE, som før
            failure = CollageError(CollageError.Kind.STORAGE, e.message, e)
        }
        delete(uri)
        throw failure ?: CollageError(CollageError.Kind.STORAGE, "publish")
    }

    private fun insert(values: ContentValues): Uri {
        val uri = mediaCall("insert") {
            cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        }
        return uri ?: throw CollageError(CollageError.Kind.MEDIA_STORE, "insert")
    }

    private fun open(uri: Uri): OutputStream {
        val stream = mediaCall("open") { cr.openOutputStream(uri) }
        return stream ?: throw CollageError(CollageError.Kind.MEDIA_STORE, "open")
    }

    private fun finish(uri: Uri) {
        val updated = mediaCall("finish") {
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        }
        if (updated <= 0) throw CollageError(CollageError.Kind.MEDIA_STORE, "finish")
    }

    private fun write(uri: Uri, b: Bitmap) {
        open(uri).use {
            if (!b.compress(Bitmap.CompressFormat.JPEG, PUBLISH_QUALITY, it))
                throw CollageError(CollageError.Kind.STORAGE, "compress")
        }
        finish(uri)
    }

    /** Bredt catch bevarer den gamle indpakning af alle fejl (også Error) i MEDIA_STORE. */
    @Suppress("TooGenericExceptionCaught")
    private inline fun <T> mediaCall(what: String, block: () -> T): T =
        try { block() } catch (e: Throwable) { throw CollageError(CollageError.Kind.MEDIA_STORE, what, e) }

    fun delete(uri: Uri) { runCatching { cr.delete(uri, null, null) } }

    private companion object {
        /** JPEG-kvalitet for den færdige collage i Galleri. */
        const val PUBLISH_QUALITY = 93
    }
}
