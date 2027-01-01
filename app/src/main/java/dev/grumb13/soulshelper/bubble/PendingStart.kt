package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import dev.grumb13.soulshelper.ToolId

/** Så længe venter en start fra appen på, at spillet er åbnet. */
private const val PENDING_MS = 120_000L

/** En start fra appen, der venter på, at den rigtige flade kommer frem. Kun main-tråden. */
internal object PendingStart {
    private data class Pending(val tool: ToolId, val at: Long, val surface: SessionController.Surface)
    private var pending: Pending? = null

    fun set(t: ToolId, surface: SessionController.Surface = SessionController.Surface.UNKNOWN) {
        pending = Pending(t, SystemClock.uptimeMillis(), surface)
    }

    fun clear(t: ToolId? = null) {
        if (t == null || pending?.tool == t) pending = null
    }

    fun take(surface: SessionController.Surface): ToolId? {
        val p = pending ?: return null
        val old = SystemClock.uptimeMillis() - p.at >= PENDING_MS
        // En start, der hører til den anden flade, ligger urørt til den flade kommer frem.
        val here = p.surface == SessionController.Surface.UNKNOWN || p.surface == surface
        if (old || here) pending = null
        return if (!old && here) p.tool else null
    }
}
