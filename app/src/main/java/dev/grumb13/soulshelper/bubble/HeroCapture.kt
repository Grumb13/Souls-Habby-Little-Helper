package dev.grumb13.soulshelper.bubble

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.HeroTable
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.Pixels

/** Usynlig: viser kun Androids eget "må appen optage skærmen?"-vindue og lukker igen. */
class HeroConsentActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        HelperService.heroConsentOpened()
        if (b != null) return                 // vinduet er allerede vist
        val m = getSystemService(MediaProjectionManager::class.java)
        // Hele skærmen: så passer billedets mål altid med overlayets.
        val ask = if (Build.VERSION.SDK_INT >= 34) m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else m.createScreenCaptureIntent()
        @Suppress("DEPRECATION") startActivityForResult(ask, 1)
    }

    @Deprecated("Activity uden AndroidX")
    override fun onActivityResult(req: Int, code: Int, data: Intent?) {
        if (code != RESULT_OK || data == null) {
            HelperService.heroRefused("Screen recording not allowed", "The helper needs it to follow the cards")
            finish()
            return
        }
        // Appen er i forgrunden her, så startService er nok, og et nej til startForeground giver kun en besked.
        // Vinduet lukkes lidt efter, så appen stadig er i forgrunden, når tjenesten starter.
        val started = runCatching {
            startService(Intent(this, HeroCapture::class.java).putExtra("code", code).putExtra("data", data))
        }.onFailure {
            Log.w("SoulsHelper", "hero: start", it)
            HelperService.heroRefused("Couldn't start screen recording", null)
        }.isSuccess
        if (started) Handler(Looper.getMainLooper()).postDelayed({ if (!isFinishing && !isDestroyed) finish() }, 150)
        else finish()
    }
}

/**
 * Skærmoptagelsen bag Find a Hero. Billederne er små, bliver i hukommelsen og læses med det samme;
 * intet gemmes eller sendes. Findes kun, mens værktøjet kører.
 */
class HeroCapture : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var stopped: MediaProjection.Callback? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var work: Handler? = null

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("hero", "Find a Hero", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "hero").setSmallIcon(R.drawable.ic_hero).setContentTitle("Find a Hero is reading the screen")
            .setContentText("Tap the bubble to stop").setOngoing(true).build()
        current = this                        // før begin(), så stop() også rammer en optagelse på vej
        try {
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            @Suppress("DEPRECATION") val data: Intent = i?.getParcelableExtra("data") ?: error("no consent")
            begin(i.getIntExtra("code", 0), data)
        } catch (e: Exception) { Log.w(TAG, "hero: capture", e); HelperService.heroRefused("Couldn't start screen recording", null); stopSelf() }
        return START_NOT_STICKY
    }

    private fun begin(code: Int, data: Intent) {
        close()
        latest = null
        val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data) ?: error("no projection")
        projection = mp
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        // Lige højde undgår stride-/buffer-fejl på enkelte Mali/PowerVR GPU'er.
        val h = ((Math.round(WIDTH.toFloat() * b.height() / b.width()) + 1) and 1.inv()).coerceAtLeast(2)
        val th = HandlerThread("hero", android.os.Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        thread = th
        val w = Handler(th.looper)
        work = w
        // En gammel optagelses stop kan lande efter, at en ny er startet; det må ikke lukke den nye.
        val cb = object : MediaProjection.Callback() { override fun onStop() { if (projection === mp) stopSelf() } }
        stopped = cb
        mp.registerCallback(cb, main)
        val r = ImageReader.newInstance(WIDTH, h, PixelFormat.RGBA_8888, 4)
        reader = r
        val loop = Loop(WIDTH, h, w)
        r.setOnImageAvailableListener({
            try { loop.onImage(it) } catch (e: Throwable) {
                Log.w(TAG, "hero: frame", e)
                it.setOnImageAvailableListener(null, null); main.post { if (projection === mp) stopSelf() }
            }
        }, w)
        display = mp.createVirtualDisplay("hero", WIDTH, h, resources.configuration.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, w)
        w.postDelayed(loop.quiet, QUIET_MS)
        running = true
        Log.i(TAG, "hero: capture ${WIDTH}x$h")
        HelperService.heroAllowed()
    }

    private fun close() {
        display?.release(); display = null
        reader?.setOnImageAvailableListener(null, null)
        val r = reader; reader = null
        val th = thread; thread = null
        val w = work; work = null
        // Læseren lukkes på sin egen tråd, så et billede i brug ikke forsvinder under den.
        if (th != null && w != null) { w.removeCallbacksAndMessages(null); w.post { r?.close() }; th.quitSafely() } else r?.close()
        val mp = projection; projection = null
        stopped?.let { cb -> mp?.unregisterCallback(cb) }; stopped = null
        mp?.stop()
    }

    override fun onDestroy() {
        val mine = current === this || current == null
        if (mine) { running = false; listener = null; latest = null; current = null }
        close()
        if (mine) HelperService.heroStopped()
        super.onDestroy()
    }

    /** Kører på optagelsens tråd. */
    private class Loop(val w: Int, val h: Int, val work: Handler) {
        private val tracker = HeroTracker()
        private val arr = IntArray(w * h)
        private val px = Pixels(w, h, arr)
        private var row = IntArray(0)
        private var last = tracker.state
        private var frameAt = 0L; private var seenAt = 0L

        val quiet = object : Runnable {
            override fun run() {
                val now = SystemClock.uptimeMillis()
                if (now - seenAt >= QUIET_MS && seenAt > 0) report(tracker.onQuiet(frameAt + now - seenAt))
                work.postDelayed(this, QUIET_MS)
            }
        }

        fun onImage(r: ImageReader) {
            // Alle billeder i køen læses; et sprunget over kunne være et bytte.
            while (true) {
                val im = try { r.acquireNextImage() } catch (e: IllegalStateException) { return } ?: return
                val ts = im.timestamp / 1_000_000
                val want = tracker.wantsFrame(ts)
                val shuffle = tracker.state.phase == HeroTracker.Phase.SHUFFLE
                val shown = im.timestamp; val t0 = System.nanoTime()
                try {
                    if (!want) continue
                    copy(im)
                    // Står kortene stille, kommer der ingen billeder; de pauser er ikke forsinkelser.
                    if (shuffle && ts - frameAt < STILL_MS) Speed.add(ToolId.HERO, Speed.Part.GAP, (ts - frameAt) * 1_000_000)
                    frameAt = ts; seenAt = SystemClock.uptimeMillis()
                } finally { im.close() }
                val st = tracker.onFrame(px, frameAt)
                val t1 = System.nanoTime()
                Speed.add(ToolId.HERO, Speed.Part.FRAME, t1 - t0)
                if (shuffle) Speed.add(ToolId.HERO, Speed.Part.LATE, t1 - shown)
                report(st)
            }
        }

        private fun copy(im: Image) {
            val p = im.planes[0]; val stride = p.rowStride / 4
            if (row.size != stride) row = IntArray(stride)
            val buf = p.buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            for (y in 0 until h) {
                buf.position(y * stride); buf.get(row, 0, minOf(stride, buf.remaining()))
                var o = y * w
                // RGBA i hukommelsen er ABGR som tal.
                for (x in 0 until w) { val v = row[x]; arr[o++] = (v and 0xff00ff00.toInt()) or ((v and 0xff) shl 16) or ((v shr 16) and 0xff) }
            }
        }

        private fun report(st: HeroTracker.State) {
            val l = last
            // Under blandingen ændrer pladsen sig hele tiden; det skal ikke vises.
            if (st.phase == l.phase && (st.phase == HeroTracker.Phase.SHUFFLE || st == l)) { last = st; return }
            last = st
            val snap = Snapshot(st, tracker.table, tracker.rate, tracker.maxGap)
            latest = snap
            listener?.invoke(snap.state, snap.table, snap.rate, snap.maxGap)
        }
    }

    private data class Snapshot(val state: HeroTracker.State, val table: HeroTable?, val rate: Int, val maxGap: Long)

    companion object {
        private const val TAG = "SoulsHelper"
        const val WIDTH = 360
        private const val QUIET_MS = 200L
        private const val STILL_MS = 200L

        @Volatile var running = false; private set
        @Volatile private var listener: ((HeroTracker.State, HeroTable?, Int, Long) -> Unit)? = null
        @Volatile private var latest: Snapshot? = null
        private var current: HeroCapture? = null

        fun listen(l: (HeroTracker.State, HeroTable?, Int, Long) -> Unit) {
            listener = l
            latest?.let { l(it.state, it.table, it.rate, it.maxGap) }
        }

        /** Slukker optagelsen (kun main-tråden). */
        fun stop() { listener = null; latest = null; running = false; current?.stopSelf(); current = null }
    }
}
