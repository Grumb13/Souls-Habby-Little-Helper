package dev.grumb13.soulshelper.collage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Billedfilerne i appens egen mappe, og den færdige collage i Galleri. Alt her må tage tid: kald det ikke på UI-tråden. */
class CollageStore(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "collage")
    private fun file(id: Long) = File(dir, "$id.jpg")

    fun exists(id: Long) = file(id).length() > 0

    /** Gemmer billedet (højst [MAX_W] bredt) og svarer med en lille udgave til skærmen. */
    fun save(id: Long, shot: Bitmap): Bitmap {
        dir.mkdirs()
        val pic = scaled(shot, MAX_W)
        try {
            val tmp = File(dir, "$id.tmp")
            try {
                tmp.outputStream().use { if (!pic.compress(Bitmap.CompressFormat.JPEG, 96, it)) throw IOException("compress") }
                if (!tmp.renameTo(file(id))) throw IOException("rename")
            } finally { tmp.delete() }
            // En kopi, også når billedet er lille nok i forvejen: kalderen slipper [shot] bagefter.
            return scaled(pic, THUMB_W).let { if (it === pic) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        } finally { if (pic !== shot) pic.recycle() }
    }

    private fun scaled(b: Bitmap, w: Int) = if (b.width <= w) b else Bitmap.createScaledBitmap(b, w, maxOf(1, b.height * w / b.width), true)

    fun thumb(id: Long): Bitmap? {
        val b = BitmapFactory.decodeFile(file(id).path, BitmapFactory.Options().apply { inSampleSize = maxOf(1, (size(id)?.first ?: 0) / THUMB_W) }) ?: return null
        return scaled(b, THUMB_W).also { if (it !== b) b.recycle() }
    }

    private fun size(id: Long): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file(id).path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    /** Sletter alle billeder, der ikke bruges mere. */
    fun clean(keep: Set<Long>) { dir.listFiles()?.forEach { if (it.name.substringBefore('.').toLongOrNull() !in keep) it.delete() } }

    /** Lægger collagen i Galleri, samlet eller (med [split]) som ét billede pr. hold. Enten kommer alle med, eller ingen. */
    fun export(state: CollageState, style: CollageStyle, split: Boolean): List<Uri> {
        val done = ArrayList<Uri>()
        try {
            if (split) for (t in state.filled) done += draw(state, style, listOf(t), "Team ${t + 1}") else done += draw(state, style, state.filled, "Team Collage")
            return done
        } catch (e: Throwable) { done.forEach { delete(it) }; throw e }
    }

    /** Er der for lidt hukommelse, prøves en mindre udgave. */
    private fun draw(state: CollageState, style: CollageStyle, teams: List<Int>, name: String): Uri {
        val sizes = teams.flatMap { state.team(it) }.associateWith { s -> state.shot(s)?.let { size(it) } }
        val widest = sizes.values.mapNotNull { it?.first }.maxOrNull() ?: throw IOException("no pictures")
        var w = minOf(widest, MAX_W).toFloat()
        CollageRenderer.layout(state, style, w, teams) { sizes[it] }.let { w *= CollageLayout.shrink(it.width, it.height) }
        while (true) {
            val l = CollageRenderer.layout(state, style, w, teams) { sizes[it] }
            val out = try { Bitmap.createBitmap(l.width.toInt(), l.height.toInt(), Bitmap.Config.ARGB_8888) }
                catch (e: OutOfMemoryError) { if (w < 400) throw e; w /= 2; continue }
            try {
                CollageRenderer.draw(Canvas(out), l, style.crop, { s -> state.shot(s)?.let { id ->
                    BitmapFactory.decodeFile(file(id).path, BitmapFactory.Options().apply { inSampleSize = CollageLayout.sample(sizes[s]?.first ?: 0, w) })
                } }) { it.recycle() }
                return publish(out, name)
            } finally { out.recycle() }
        }
    }

    private fun delete(uri: Uri) { runCatching { ctx.contentResolver.delete(uri, null, null) } }

    /** Lægger et billede i Galleri under Pictures/Souls Helper. */
    fun publish(b: Bitmap, name: String): Uri {
        val cr = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name ${java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Souls Helper")
            put(MediaStore.Images.Media.IS_PENDING, 1)      // først synlig, når den er skrevet færdig
        }
        val uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: throw IOException("insert")
        try {
            (cr.openOutputStream(uri) ?: throw IOException("open")).use { if (!b.compress(Bitmap.CompressFormat.JPEG, 93, it)) throw IOException("compress") }
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) { delete(uri); throw e }
    }

    /** Ligger den gemte collage der stadig? Spilleren kan have slettet den i Galleri. */
    fun published(uri: Uri) = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } }.getOrNull() == true

    private companion object {
        const val MAX_W = 1080
        const val THUMB_W = 540
    }
}
