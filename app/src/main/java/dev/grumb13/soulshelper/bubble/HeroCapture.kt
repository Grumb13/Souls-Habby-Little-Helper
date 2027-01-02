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
import dev.grumb13.soulshelper.TestBenchActivity
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.FrameCopy
import dev.grumb13.soulshelper.game.HeroIdle
import dev.grumb13.soulshelper.game.HeroTable
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.Pixels

/** Ekstra til HeroConsentActivity/HeroCapture: hvilken samtykke-anmodning svaret hører til. */
internal const val EXTRA_ASK = "ask"

/** Tid før samtykkevinduet lukkes, så appen stadig er i forgrunden efter tjenestestart. */
private const val CONSENT_CLOSE_DELAY_MS = 150L

/** Antal billedbuffere optagelsen kan holde på én gang. */
private const val IMAGE_BUFFER_COUNT = 4

/** Nanosekunder pr. millisekund til billedtiderskift. */

/** Usynlig: viser kun Androids eget "må appen optage skærmen?"-vindue og lukker igen. */
class HeroConsentActivity : Activity() {
    private var ask = -1
    private var handled = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ask = intent?.getIntExtra(EXTRA_ASK, -1) ?: -1
        if (ask < 0 || HelperService.heroAskIdCurrent() != ask) { handled = true; finish(); return }
        HelperService.heroConsentOpened(ask)
        if (b != null) return                 // vinduet er allerede vist
        val m = getSystemService(MediaProjectionManager::class.java)
        // Hele skærmen: så passer billedets mål altid med overlayets.
        val askIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) m.createScreenCaptureIntent(
            MediaProjectionConfig.createConfigForDefaultDisplay()
        )
            else m.createScreenCaptureIntent()
        @Suppress("DEPRECATION") startActivityForResult(askIntent, 1)
    }

    @Deprecated("Activity uden AndroidX")
    override fun onActivityResult(req: Int, code: Int, data: Intent?) {
        if (handled) { finish(); return }
        if (code != RESULT_OK || data == null) {
            handled = true
            HelperService.heroRefused(ask, "Screen recording not allowed", "The helper needs it to follow the cards")
            finish()
            return
        }
        // Appen er i forgrunden her, så startService er nok, og et nej til startForeground giver kun en besked.
        // Vinduet lukkes lidt efter, så appen stadig er i forgrunden, når tjenesten starter.
        val started = runCatching {
            startService(
                Intent(this, HeroCapture::class.java).putExtra("code", code).putExtra("data", data).putExtra(
                    EXTRA_ASK,
                    ask
                )
            )
        }.onFailure {
            Log.w("SoulsHelper", "hero: start", it)
            HelperService.heroRefused(ask, "Couldn't start screen recording", null)
        }.isSuccess
        if (started) {
            handled = true
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isFinishing && !isDestroyed) finish()
            }, CONSENT_CLOSE_DELAY_MS)
        } else {
            handled = true
            finish()
        }
    }

    override fun onDestroy() {
        // Hurtig tilbage/annullering, hvor Android lukker dialogen uden at levere et resultat.
        if (!handled && !isChangingConfigurations) {
            handled = true
            HelperService.heroRefused(ask, "Screen recording not allowed", "The helper needs it to follow the cards")
        }
        super.onDestroy()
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
    private var loop: Loop? = null
    private var consentId = -1

    override fun onBind(i: Intent?) = null

    @Suppress("TooGenericExceptionCaught")   // bredt catch holder tjenesten i live ved startfejl
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val ask = i?.getIntExtra(EXTRA_ASK, -1) ?: -1
        if (ask < 0 || HelperService.heroAskIdCurrent() != ask) {
            if (current !== this) stopSelf(id)
            return START_NOT_STICKY
        }
        consentId = ask
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("hero", "Find a Hero", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "hero").setSmallIcon(R.drawable.ic_hero).setContentTitle(
            "Find a Hero is reading the screen"
        )
            .setContentText("Tap the bubble to stop").setOngoing(true).build()
        current = this                        // før begin(), så stop() også rammer en optagelse på vej
        try {
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            @Suppress("DEPRECATION") val data: Intent = i?.getParcelableExtra("data") ?: error("no consent")
            begin(i.getIntExtra("code", 0), data, ask)
        } catch (e: Exception) {
            Log.w(TAG, "hero: capture", e)
            HelperService.heroRefused(i?.getIntExtra(EXTRA_ASK, -1) ?: -1, "Couldn't start screen recording", null)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("TooGenericExceptionCaught")   // bredt catch holder optagelsen i live ved fejl i ét billede
    private fun begin(code: Int, data: Intent, ask: Int) {
        close()
        latest = null
        // Svar fra en annulleret eller forældet samtykke-dialog må ikke starte optagelsen.
        if (HelperService.heroAskIdCurrent() != ask) { HelperService.heroAllowed(ask); return }
        val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            ?: error("no projection")
        projection = mp
        val b = HelperService.screen() ?: getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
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
        val r = ImageReader.newInstance(WIDTH, h, PixelFormat.RGBA_8888, IMAGE_BUFFER_COUNT)
        reader = r
        val loop = Loop(WIDTH, h, w)
        this.loop = loop
        r.setOnImageAvailableListener({
            try { loop.onImage(it) } catch (e: Throwable) {
                Log.w(TAG, "hero: frame", e)
                it.setOnImageAvailableListener(null, null); main.post { if (projection === mp) stopSelf() }
            }
        }, w)
        display = mp.createVirtualDisplay(
            "hero",
            WIDTH,
            h,
            resources.configuration.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface,
            null,
            w
        ) ?: error("no display")      // Android må svare null; uden skærm kommer der aldrig et billede
        w.postDelayed(loop.quiet, QUIET_MS)
        running = true
        Log.i(TAG, "hero: capture ${WIDTH}x$h")
        HelperService.heroAllowed(ask)
    }

    private fun close() {
        loop?.end(); loop = null
        display?.release(); display = null
        reader?.setOnImageAvailableListener(null, null)
        val r = reader; reader = null
        val th = thread; thread = null
        val w = work; work = null
        // Læseren lukkes på sin egen tråd, så et billede i brug ikke forsvinder under den.
        if (th != null && w != null) {
            w.removeCallbacksAndMessages(null)
            w.post { r?.close() }
            th.quitSafely()
        } else r?.close()
        val mp = projection; projection = null
        stopped?.let { cb -> mp?.unregisterCallback(cb) }; stopped = null
        mp?.stop()
    }

    override fun onDestroy() {
        val mine = current === this || current == null
        if (mine) { running = false; listener = null; latest = null; current = null }
        close()
        if (mine) HelperService.heroStopped(consentId)
        super.onDestroy()
    }

    /** Kører på optagelsens tråd. */
    private class Loop(val w: Int, val h: Int, val work: Handler) {
        private val tracker = HeroTracker()
        private val arr = IntArray(w * h)
        private val px = Pixels(w, h, arr)
        private val frames = FrameCopy()
        private var last = tracker.state
        private var ended = false
        val idle = HeroIdle(SystemClock.uptimeMillis())

        /** Tråden kan være midt i et billede, når optagelsen lukkes; det må ikke blive svaret i den næste. */
        fun end() = synchronized(this) { ended = true }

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
                val im = try { r.acquireNextImage() } catch (e: IllegalStateException) {
                    Log.w(TAG, "hero: acquire", e)
                    return
                } ?: return
                if (listener == null) im.close() else trade(im)
            }
        }

        /** Ét billede: kopiér, giv det straks fri til skærmoptagelsen, og regn først derefter. */
        private fun trade(im: Image) {
            val ts = im.timestamp / NANOS_PER_MILLI
            val want = tracker.wantsFrame(ts)
            val shuffle = tracker.state.phase == HeroTracker.Phase.SHUFFLE
            val shown = im.timestamp; val t0 = System.nanoTime()
            try {
                if (!want) return
                copy(im)
                // Står kortene stille, kommer der ingen billeder; de pauser er ikke forsinkelser.
                if (shuffle && ts - frameAt < STILL_MS)
                    Speed.add(ToolId.HERO, Speed.Part.GAP, (ts - frameAt) * NANOS_PER_MILLI)
                frameAt = ts; seenAt = SystemClock.uptimeMillis()
            } finally { im.close() }
            val st = tracker.onFrame(px, frameAt)
            val t1 = System.nanoTime()
            Speed.add(ToolId.HERO, Speed.Part.FRAME, t1 - t0)
            if (shuffle) Speed.add(ToolId.HERO, Speed.Part.LATE, t1 - shown)
            report(st)
        }

        private fun copy(im: Image) {
            val p = im.planes[0]
            frames.copy(p.buffer, p.rowStride, w, h, arr)
        }

        private fun report(st: HeroTracker.State) {
            val l = last
            idle.see(st, SystemClock.uptimeMillis())   // før filteret: bytter vises ikke, men de er fremdrift
            // Kun øvelsen viser de enkelte registrerede bytter.
            val samePhase = st.phase == l.phase
            val quietShuffle = st.phase == HeroTracker.Phase.SHUFFLE && !TestBenchActivity.visible
            if (samePhase && (st == l || quietShuffle)) {
                last = st
                return
            }
            last = st
            val snap = Snapshot(st, tracker.table, tracker.rate, tracker.maxGap, tracker.lastPair)
            synchronized(this) {
                if (ended) return
                latest = snap
                listener?.invoke(snap.state, snap.table, snap.rate, snap.maxGap, snap.pair)
            }
        }
    }

    private data class Snapshot(
        val state: HeroTracker.State,
        val table: HeroTable?,
        val rate: Int,
        val maxGap: Long,
        val pair: Pair<Int, Int>?
    )

    companion object {
        private const val TAG = "SoulsHelper"
        const val WIDTH = 360
        private const val QUIET_MS = 200L
        private const val STILL_MS = 200L

        @Volatile var running = false; private set
        @Volatile private var listener: ((HeroTracker.State, HeroTable?, Int, Long, Pair<Int, Int>?) -> Unit)? = null
        @Volatile private var latest: Snapshot? = null
        private var current: HeroCapture? = null

        fun listen(l: (HeroTracker.State, HeroTable?, Int, Long, Pair<Int, Int>?) -> Unit) {
            listener = l
            latest?.let { l(it.state, it.table, it.rate, it.maxGap, it.pair) }
        }

        /** Hvornår der sidst skete noget i runden ([SystemClock.uptimeMillis]); 0 uden optagelse (kun main-tråden). */
        val progressAt: Long get() = current?.loop?.idle?.at ?: 0L

        /** Slukker optagelsen (kun main-tråden). */
        fun stop() { listener = null; latest = null; running = false; current?.stopSelf(); current = null }
    }
}
