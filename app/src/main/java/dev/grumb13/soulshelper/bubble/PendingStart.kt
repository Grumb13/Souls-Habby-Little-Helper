package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import dev.grumb13.soulshelper.ToolId

/** Så længe venter en start fra appen på, at spillet er åbnet. */
private const val PENDING_MS = 120_000L

/** En start fra appen, der venter på, at den rigtige flade kommer frem. Kun main-tråden. */
internal object PendingStart {
    // Fristen følger bestillingen gennem dvale, vinduesskift og ventetid på åbne menuer.
    class Request(val tool: ToolId, val surface: SessionController.Surface, private val at: Long) {
        fun expired(now: Long) = now - at >= PENDING_MS
    }

    private var pending: Request? = null

    fun set(t: ToolId, surface: SessionController.Surface) {
        pending = Request(t, surface, SystemClock.elapsedRealtime())
    }

    fun clear(t: ToolId? = null) {
        if (t == null || pending?.tool == t) pending = null
    }

    fun peek(surface: SessionController.Surface): Request? {
        val p = pending ?: return null
        val old = p.expired(SystemClock.elapsedRealtime())
        // En start, der hører til den anden flade, ligger urørt til den flade kommer frem.
        val here = p.surface == SessionController.Surface.UNKNOWN || p.surface == surface
        if (old) pending = null
        return if (!old && here) p else null
    }
}
