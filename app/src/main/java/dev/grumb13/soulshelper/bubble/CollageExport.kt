package dev.grumb13.soulshelper.bubble

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.util.Log
import dev.grumb13.soulshelper.collage.CollageError
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.encode

/**
 * Alt lægges i Galleri; [share] åbner bagefter Androids delemenu med netop de filer. Gem er altid den samlede
 * collage.
 */
@Suppress("TooGenericExceptionCaught")   // bredt catch holder værktøjet i live og laver fejlen om, som før
internal fun CollageTool.export(share: Boolean) {
    if (saving || taken == 0) return
    val style = prefs.collageStyle(); val split = share && split
    val key = "$split ${state.encode()} ${style.names} ${style.crop.on} ${style.crop.cut.joinToString()}"
    val was = state.encode(); val copy = CollageState.decode(was) { true }      // [state] hører til main
    val old = exported[key]
    val token = sessions.current
    saving = true; problem = null; render()
    io.execute {
        var uris: List<Uri>? = null
        var fail: CollageError? = null
        try { uris = old?.takeIf { l -> l.all { store.published(it) } } ?: store.export(copy, style, split) }
        catch (e: Throwable) {
            Log.w(HelperService.TAG, "collage", e)
            fail = e as? CollageError
        }
        val r = ExportResult(share, key, was, token, uris, fail)
        main.post { exportFinished(r) }
    }
}

/** Svaret fra filtråden, tilbage på main. */
private class ExportResult(
    val share: Boolean,
    val key: String,
    val was: String,
    val token: Int,
    val uris: List<Uri>?,
    val fail: CollageError?
)

private fun CollageTool.exportFinished(r: ExportResult) {
    // Er spillet forladt imens, ligger filen alligevel i Galleri: ryd op, men åbn intet.
    val live = sessions.isCurrent(r.token)
    saving = false
    if (r.uris == null) {
        val e = r.fail ?: CollageError(CollageError.Kind.UNKNOWN)
        problem = e.title to e.advice
        if (svc.collageOpen(host)) render() else refresh()
        return
    }
    exported[r.key] = r.uris
    // Er der rettet i imens, er det nye ikke gemt endnu og skal blive.
    val same = state.encode() == r.was
    if (!r.share && same) { state.clear(); changed(); thumbs.clear(); exported.clear() }
    when {
        r.share && live -> share(r.uris)
        !r.share && (same || live) -> svc.collageSaved(this, practice)
        svc.collageOpen(host) -> render()
        else -> refresh()
    }
}

internal fun CollageTool.share(uris: List<Uri>) {
    if (!svc.collageOpen(host)) { refresh(); return }            // spilleren er gået videre imens
    shared = true
    svc.closeLayer()
    if (!send(uris)) { shared = false; trouble("Nothing to share with", "The pictures are in your Gallery.") }
}

internal fun CollageTool.send(uris: List<Uri>): Boolean {
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.setType("image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    return runCatching {
        svc.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}
