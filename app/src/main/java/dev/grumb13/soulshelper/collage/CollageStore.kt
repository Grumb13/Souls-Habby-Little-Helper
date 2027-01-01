package dev.grumb13.soulshelper.collage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.provider.MediaStore
import java.io.File

/** Billedfilerne i appens egen mappe, og den færdige collage i Galleri. Alt her må tage tid: kald det ikke på UI-tråden. */
class CollageStore(private val ctx: Context, practice: Boolean = false) {
    private val dir = if (practice) File(ctx.cacheDir, "practice-collage") else File(ctx.filesDir, "collage")
    private fun file(id: Long) = File(dir, "$id.jpg")

    fun exists(id: Long) = file(id).length() > 0

    /** Gemmer billedet (højst [MAX_W] bredt) og svarer med en lille udgave til skærmen. */
    fun save(id: Long, shot: Bitmap): Bitmap {
        dir.mkdirs()
        val pic = scaled(shot, MAX_W)
        try {
            val tmp = File(dir, "$id.tmp")
            try {
                tmp.outputStream().use { if (!pic.compress(Bitmap.CompressFormat.JPEG, 96, it)) throw CollageError(CollageError.Kind.STORAGE, "compress") }
                if (!tmp.renameTo(file(id))) throw CollageError(CollageError.Kind.STORAGE, "rename")
            } catch (e: Throwable) {
                if (e is CollageError) throw e
                if (e is OutOfMemoryError) throw e
                throw CollageError(CollageError.Kind.STORAGE, "write", e)
            } finally { tmp.delete() }
            return thumbCopy(pic)
        } finally { if (pic !== shot) pic.recycle() }
    }

    private fun scaled(b: Bitmap, w: Int) = if (b.width <= w) b else Bitmap.createScaledBitmap(b, w, maxOf(1, b.height * w / b.width), true)

    /** En lille udgave i RGB_565 (ingen gennemsigtighed i JPEG), så mange miniaturebilleder ikke fylder dobbelt. */
    private fun thumbCopy(b: Bitmap): Bitmap {
        val s = scaled(b, THUMB_W)
        if (s.config == Bitmap.Config.RGB_565) return s
        val out = s.copy(Bitmap.Config.RGB_565, false) ?: throw CollageError(CollageError.Kind.OUT_OF_MEMORY, "thumb")
        if (s !== b) s.recycle()
        return out
    }

    fun thumb(id: Long): Bitmap? {
        val path = file(id).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = maxOf(1, bounds.outWidth / THUMB_W)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val b = BitmapFactory.decodeFile(path, opts) ?: return null
        return if (b.width <= THUMB_W) b else scaled(b, THUMB_W).also { if (it !== b) b.recycle() }
    }

    private fun size(id: Long): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file(id).path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    /** Sletter alle billeder, der ikke bruges mere. */
    fun clean(keep: Set<Long>, asked: Long) {
        // Navnet er tidspunktet: et billede taget, efter at der blev bedt om oprydning, står ikke i [keep] og må ikke slettes.
        dir.listFiles()?.forEach { f -> val id = f.name.substringBefore('.').toLongOrNull(); if (id == null || id < asked && id !in keep) f.delete() }
    }

    /** Lægger collagen i Galleri, samlet eller (med [split]) som ét billede pr. hold. Enten kommer alle med, eller ingen. */
    fun export(state: CollageState, style: CollageStyle, split: Boolean): List<Uri> {
        val done = ArrayList<Uri>()
        try {
            if (split) for (t in state.filled) done += draw(state, style, listOf(t), "Team ${t + 1}") else done += draw(state, style, state.filled, "Team Collage")
            return done
        } catch (e: Throwable) {
            done.forEach { delete(it) }
            if (e is CollageError) throw e
            if (e is OutOfMemoryError) throw CollageError(CollageError.Kind.OUT_OF_MEMORY, "export", e)
            throw CollageError(CollageError.Kind.UNKNOWN, e.message, e)
        }
    }

    /** Er der for lidt hukommelse, prøves en mindre udgave. */
    private fun draw(state: CollageState, style: CollageStyle, teams: List<Int>, name: String): Uri {
        val sizes = teams.flatMap { state.team(it) }.associateWith { s -> state.shot(s)?.let { size(it) } }
        val widest = sizes.values.mapNotNull { it?.first }.maxOrNull() ?: throw CollageError(CollageError.Kind.EMPTY, "no pictures")
        var w = minOf(widest, MAX_W).toFloat()
        CollageRenderer.layout(state, style, w, teams) { sizes[it] }.let { w *= CollageLayout.shrink(it.width, it.height) }
        while (true) {
            val l = CollageRenderer.layout(state, style, w, teams) { sizes[it] }
            var out: Bitmap? = null
            try {
                out = Bitmap.createBitmap(l.width.toInt(), l.height.toInt(), Bitmap.Config.ARGB_8888)
                CollageRenderer.draw(Canvas(out), l, style.crop, { s -> state.shot(s)?.let { id ->
                    BitmapFactory.decodeFile(file(id).path, BitmapFactory.Options().apply { inSampleSize = CollageLayout.sample(sizes[s]?.first ?: 0, w) })
                        ?: throw CollageError(CollageError.Kind.MISSING_PICTURE, "picture $id")      // hellere en fejl end en collage med et hul: billederne slettes, når den er gemt
                } }) { it.recycle() }
                return publish(out, name)
            } catch (e: OutOfMemoryError) {
                if (w < 200) throw CollageError(CollageError.Kind.OUT_OF_MEMORY, "collage", e)
                w /= 2
            } finally { out?.recycle() }
        }
    }

    private fun delete(uri: Uri) { runCatching { ctx.contentResolver.delete(uri, null, null) } }

    /** Lægger et billede i Galleri under Pictures/Souls Helper. Kræver, at MediaStore kvitterer for den færdige fil. */
    fun publish(b: Bitmap, name: String): Uri {
        val cr = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name ${java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Souls Helper")
            put(MediaStore.Images.Media.IS_PENDING, 1)      // først synlig, når den er skrevet færdig
        }
        val uri = try {
            cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        } catch (e: Throwable) {
            throw CollageError(CollageError.Kind.MEDIA_STORE, "insert", e)
        }
        if (uri == null) throw CollageError(CollageError.Kind.MEDIA_STORE, "insert")
        try {
            val stream = try { cr.openOutputStream(uri) } catch (e: Throwable) { throw CollageError(CollageError.Kind.MEDIA_STORE, "open", e) }
            if (stream == null) throw CollageError(CollageError.Kind.MEDIA_STORE, "open")
            stream.use { if (!b.compress(Bitmap.CompressFormat.JPEG, 93, it)) throw CollageError(CollageError.Kind.STORAGE, "compress") }
            val updated = try {
                cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) { throw CollageError(CollageError.Kind.MEDIA_STORE, "finish", e) }
            if (updated <= 0) throw CollageError(CollageError.Kind.MEDIA_STORE, "finish")
            return uri
        } catch (e: Throwable) {
            delete(uri)
            if (e is CollageError) throw e
            if (e is OutOfMemoryError) throw CollageError(CollageError.Kind.OUT_OF_MEMORY, "publish", e)
            throw CollageError(CollageError.Kind.STORAGE, e.message, e)
        }
    }

    /** Ligger den gemte collage der stadig? Spilleren kan have slettet den i Galleri. */
    fun published(uri: Uri) = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } }.getOrNull() == true

    private companion object {
        const val MAX_W = 1080
        const val THUMB_W = 540
    }
}
