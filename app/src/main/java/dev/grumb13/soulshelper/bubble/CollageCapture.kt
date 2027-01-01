package dev.grumb13.soulshelper.bubble

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import dev.grumb13.soulshelper.collage.CollageError
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.Slot
import dev.grumb13.soulshelper.collage.encode

/** Antal miniaturebilleder, der højst huskes på én gang. */
private const val MAX_THUMBS = 12

@Suppress("TooGenericExceptionCaught")   // bredt catch holder værktøjet i live og laver fejlen om, som før
internal fun CollageTool.snap() {
    if (svc.busy || saving || state.current == null) return
    land(); problem = null; confirmStartOver = false
    val id = System.currentTimeMillis(); pending = id
    val token = sessions.current
    svc.takePicture({
        if (pending == id) pending = 0
        trouble("Android refused the picture", "Wait a moment and tap the camera again.")
    }) { shot, still ->
        var small: Bitmap? = null
        var fail: CollageError? = null
        try { small = store.save(id, shot) } catch (e: Throwable) {
            Log.w(HelperService.TAG, "collage picture", e)
            fail = e as? CollageError
        } finally { shot.recycle() }
        main.post {
            if (pending == id) pending = 0       // fra nu af holder [state] på det
            if (!still() || !sessions.isCurrent(token)) { clean(state); return@post }
            val saved = small
            if (saved == null) {
                val e = fail
                trouble(e?.title ?: "The picture wasn't saved", e?.advice ?: "Is the phone's storage full?")
                return@post
            }
            remember(id, saved)
            val back = state.take(id)
            changed()
            if (back) open(CollageTool.Page.PICTURES) else { refresh(); fly(saved) }
        }
    }
}

internal fun CollageTool.trouble(title: String, sub: String) { problem = title to sub; refresh() }

// ------------------------------------------------------------------ ét skærmbillede

/** Billedet tages med det samme og lægges i Galleri i fuld størrelse. En collage i gang røres ikke. */
@Suppress("TooGenericExceptionCaught")   // bredt catch holder værktøjet i live og laver fejlen om, som før
internal fun CollageTool.single() {
    if (svc.busy) return
    svc.closeLayer()
    svc.takePicture({ svc.screenshotFailed("Screenshot failed", "Android refused the picture") }) { shot, still ->
        var uri: Uri? = null
        var fail: CollageError? = null
        try { uri = store.publish(shot, "Screenshot") } catch (e: Throwable) {
            Log.w(HelperService.TAG, "screenshot", e)
            fail = e as? CollageError
        } finally { shot.recycle() }
        main.post {
            if (!still()) return@post
            val saved = uri
            if (saved == null) {
                val e = fail
                svc.screenshotFailed("The screenshot wasn't saved", e?.hint ?: "Is the phone's storage full?")
            } else svc.screenshotSaved {
                if (!send(listOf(saved)))
                    svc.screenshotFailed("Nothing to share with", "The screenshot is in your Gallery")
            }
        }
    }
}

// ------------------------------------------------------------------ billeder og byggeklodser

/** Gemmer tilstanden og sletter de billeder, ingen bruger mere. */
internal fun CollageTool.changed() { prefs.collageState = state.encode(); clean(state) }

internal fun CollageTool.clean(st: CollageState) {
    val keep = st.refs() + pending
    thumbs.keys.retainAll(keep)
    val now = System.currentTimeMillis()
    runCatching { io.execute { store.clean(keep, now) } }
}

/** Det lille billede, eller null mens det hentes; så opdateres kun det, der viser billedet. */
internal fun CollageTool.thumb(s: Slot): Bitmap? {
    val id = state.shot(s) ?: return null
    val cached = thumbs[id]
    if (cached == null) startThumbLoad(id)
    return cached
}

private fun CollageTool.startThumbLoad(id: Long) {
    val token = sessions.current
    if (loading.add(id)) runCatching { io.execute {
        val b = runCatching { store.thumb(id) }.getOrNull()
        main.post {
            loading.remove(id)
            if (b == null) return@post
            if (id !in state.refs() || (!sessions.isCurrent(token) && !svc.collageOpen(host))) {
                b.recycle()
                return@post
            }
            remember(id, b)
            if (svc.collageOpen(host)) picturesLoaded(id)
        }
    } }
}

/** Et nyt miniaturebillede er klar: sæt det direkte i felterne, eller tegn collagen om uden at nulstille zoom. */
internal fun CollageTool.picturesLoaded(id: Long) {
    val b = thumbs[id] ?: return
    val slot = if (page == CollageTool.Page.COLLAGE) null else state.slots.firstOrNull { state.shot(it) == id }
    when {
        page == CollageTool.Page.COLLAGE -> preview?.picturesChanged()
        slot != null -> {
            slotImages[slot]?.setImageBitmap(b)
            if (pictureSlot == slot) pictureView?.setImageBitmap(b)
        }
    }
}

private fun CollageTool.remember(id: Long, b: Bitmap) {
    thumbs[id] = b
    while (thumbs.size > MAX_THUMBS) {
        val old = thumbs.keys.iterator().next()
        thumbs.remove(old)
    }
}
