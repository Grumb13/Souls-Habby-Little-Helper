package dev.grumb13.soulshelper.collage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import java.io.File

/**
 * Billedfilerne i appens egen mappe, og den færdige collage i Galleri. Alt her må tage tid: kald det ikke på UI-tråden.
 */
class CollageStore(private val ctx: Context, practice: Boolean = false) {
    private val dir = if (practice) File(ctx.cacheDir, "practice-collage") else File(ctx.filesDir, "collage")
    private val files = CollageCodec(dir)
    private val gallery = CollageGallery(ctx)

    fun exists(id: Long) = files.file(id).length() > 0

    /** Gemmer billedet (højst [COLLAGE_MAX_W] bredt) og svarer med en lille udgave til skærmen. */
    fun save(id: Long, shot: Bitmap): Bitmap {
        dir.mkdirs()
        val pic = files.scaled(shot, COLLAGE_MAX_W)
        try {
            writePicture(id, pic)
            return files.thumbCopy(pic)
        } finally { if (pic !== shot) pic.recycle() }
    }

    /** Skriver først til en midlertidig fil og omdøber den, så en halv fil aldrig bliver et billede. */
    @Suppress("TooGenericExceptionCaught")   // skal fange alt (også Error) og lave det om til STORAGE, som før
    private fun writePicture(id: Long, pic: Bitmap) {
        val tmp = File(dir, "$id.tmp")
        var failure: Throwable? = null
        try {
            tmp.outputStream().use {
                ensure(pic.compress(Bitmap.CompressFormat.JPEG, SAVE_QUALITY, it), CollageError.Kind.STORAGE,
                    "compress")
            }
            ensure(tmp.renameTo(files.file(id)), CollageError.Kind.STORAGE, "rename")
        } catch (e: CollageError) {
            failure = e
        } catch (e: OutOfMemoryError) {
            failure = e
        } catch (e: Throwable) {
            failure = CollageError(CollageError.Kind.STORAGE, "write", e)
        } finally { tmp.delete() }
        if (failure != null) throw failure
    }

    private fun ensure(ok: Boolean, kind: CollageError.Kind, what: String) {
        if (!ok) throw CollageError(kind, what)
    }

    fun thumb(id: Long): Bitmap? {
        val path = files.file(id).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val opts = if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else BitmapFactory.Options().apply {
            inSampleSize = maxOf(1, bounds.outWidth / COLLAGE_THUMB_W)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val b = opts?.let { BitmapFactory.decodeFile(path, it) } ?: return null
        return if (b.width <= COLLAGE_THUMB_W) b
        else files.scaled(b, COLLAGE_THUMB_W).also { if (it !== b) b.recycle() }
    }

    /** Sletter alle billeder, der ikke bruges mere. */
    fun clean(keep: Set<Long>, asked: Long) {
        // Navnet er tidspunktet: et billede taget, efter at der blev bedt om oprydning, står ikke i [keep] og må ikke
        // slettes.
        dir.listFiles()?.forEach { f ->
            val id = f.name.substringBefore('.').toLongOrNull()
            if (id == null || id < asked && id !in keep) f.delete()
        }
    }

    /**
     * Lægger collagen i Galleri, samlet eller (med [split]) som ét billede pr. hold. Enten kommer alle med, eller
     * ingen.
     */
    @Suppress("TooGenericExceptionCaught")   // bredt catch oversætter også Error til UNKNOWN/OUT_OF_MEMORY, som før
    fun export(state: CollageState, style: CollageStyle, split: Boolean): List<Uri> {
        val done = ArrayList<Uri>()
        var failure: Throwable? = null
        try {
            if (split) for (t in state.filled) done += draw(state, style, listOf(t), "Team ${t + 1}")
            else done += draw(state, style, state.filled, "Team Collage")
        } catch (e: CollageError) {
            done.forEach { gallery.delete(it) }; failure = e
        } catch (e: OutOfMemoryError) {
            done.forEach { gallery.delete(it) }; failure = CollageError(CollageError.Kind.OUT_OF_MEMORY, "export", e)
        } catch (e: Throwable) {
            done.forEach { gallery.delete(it) }; failure = CollageError(CollageError.Kind.UNKNOWN, e.message, e)
        }
        return if (failure == null) done else throw failure
    }

    /** Er der for lidt hukommelse, prøves en mindre udgave. */
    private fun draw(state: CollageState, style: CollageStyle, teams: List<Int>, name: String): Uri {
        val sizes = teams.flatMap { state.team(it) }.associateWith { s -> state.shot(s)?.let { files.size(it) } }
        val widest = sizes.values.mapNotNull {
            it?.first
        }.maxOrNull() ?: throw CollageError(CollageError.Kind.EMPTY, "no pictures")
        var w = minOf(widest, COLLAGE_MAX_W).toFloat()
        CollageRenderer.layout(state, style, w, teams) { sizes[it] }.let {
            w *= CollageLayout.shrink(it.width, it.height)
        }
        while (true) {
            val l = CollageRenderer.layout(state, style, w, teams) { sizes[it] }
            var out: Bitmap? = null
            try {
                out = Bitmap.createBitmap(l.width.toInt(), l.height.toInt(), Bitmap.Config.ARGB_8888)
                CollageRenderer.draw(
                    Canvas(out), l, style.crop,
                    { s -> state.shot(s)?.let { id -> files.decode(id, sizes, s, w) } }
                ) { it.recycle() }
                return publish(out, name)
            } catch (e: OutOfMemoryError) {
                if (w < MIN_RETRY_WIDTH) throw CollageError(CollageError.Kind.OUT_OF_MEMORY, "collage", e)
                w /= 2
            } finally { out?.recycle() }
        }
    }

    /** Ligger den gemte collage der stadig? Spilleren kan have slettet den i Galleri. */
    fun published(uri: Uri) = runCatching {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true }
    }.getOrNull() == true

    fun publish(b: Bitmap, name: String): Uri = gallery.publish(b, name)

    private companion object {
        /** JPEG-kvalitet for de gemte enkeltbilleder. */
        private const val SAVE_QUALITY = 96
        /** Mindste bredde, der prøves, før en for stor collage giver op. */
        private const val MIN_RETRY_WIDTH = 200
    }
}
