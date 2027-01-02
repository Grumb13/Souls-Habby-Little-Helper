package dev.grumb13.soulshelper.bubble

import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.annotation.TargetApi
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.View
import android.view.accessibility.AccessibilityWindowInfo
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.TestBenchActivity
import dev.grumb13.soulshelper.ToolId

// Ét skærmbillede: bestil, tag imod, kopiér, og slip alt igen.

/** Genforsøg ved "for hurtigt" pr. skærmbillede, før det regnes som en fejl. */
private const val MAX_SHOT_RETRIES = 4
private const val CAPTURE_TIMEOUT_ERROR = -4
private const val CAPTURE_BITMAP_ERROR = -2
private const val CAPTURE_THREW_ERROR = -3
private const val OVERLAY_HIDE_DELAY_MS = 80L

/**
 * Det, der er bestilt. [over]: på ældre Android skjules kun de af vores overlays, der ligger over dette område
 * (null: alle). [direct] svarer false, når billedet skal gå den almindelige vej til [done].
 */
internal class ShotRequest(
    val session: Int,
    val onFail: (Int) -> Unit,
    val over: Rect? = null,
    val direct: ((ShotRun, ScreenshotResult, Rect) -> Boolean)? = null,
    val done: (ShotRun, Bitmap, Int, Int) -> Unit,
)

/** Ét forsøg på [req]. [tok] er optagelsens nøgle: er den skiftet, er svaret forældet. */
internal class ShotRun(
    val svc: HelperService, val req: ShotRequest, private val tok: Int, private val attempt: Int,
) {
    private val watch = Any()
    val tool: ToolId? = svc.tool          // samme måling ved bestilling og kopiering
    /** Viser de overlays igen, der blev skjult til billedet. Gør intet, hvis det er gjort. */
    var restore: () -> Unit = {}
    val mine get() = tok == svc.capToken
    val wanted get() = req.session == svc.session

    // Timeout kan ramme midt i scanningen eller mens svaret venter på main.
    val current get() = CapturePolicy.accepts(tok, svc.capToken, req.session, svc.session)

    fun postCurrent(deliver: () -> Unit) {
        svc.main.post {
            if (current) {
                svc.main.removeCallbacksAndMessages(watch)
                deliver()
            }
        }
    }

    fun start() {
        svc.main.postAtTime({ timedOut() }, watch, SystemClock.uptimeMillis() + SHOT_TIMEOUT_MS)
        val current = currentWindow()
        if (current == null) {
            Log.w(HelperService.TAG, "screenshot: window changed or unreadable")
            windowChanged()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) shootWindow(current) else shootScreen()
    }

    private fun timedOut() {
        restore()                         // også når værktøjet er stoppet imens
        if (mine && svc.busy) {
            Log.w(HelperService.TAG, "screenshot: no answer in $SHOT_TIMEOUT_MS ms")
            svc.capToken++; svc.busy = false      // kommer svaret alligevel, er det forældet
            if (wanted) req.onFail(CAPTURE_TIMEOUT_ERROR)
        }
    }

    /** Læser vinduet live og kontrollerer, at det stadig er præcis det, værktøjet startede på. */
    fun currentWindow(): AccessibilityWindowInfo? = svc.gameWindow()?.takeIf {
        svc.sessions.verifyCapture(it.id, svc.packageOf(it), TestBenchActivity.visible, svc.prefs.onlySouls)
    }

    fun release() {
        svc.main.removeCallbacksAndMessages(watch)
        if (mine) svc.busy = false
    }

    fun fail(code: Int) {
        svc.main.removeCallbacksAndMessages(watch)
        if (mine) { svc.busy = false; if (wanted) req.onFail(code) }
    }

    fun windowChanged() {
        fail(ERROR_WINDOW_CHANGED)
        svc.main.post { svc.refreshFrontState() }
    }

    fun failed(code: Int) {
        if (!mine) return
        Log.w(HelperService.TAG, "screenshot failed: $code")
        // For tæt på forrige billede: prøv igen, stadig busy, men kun nogle gange; ellers som en almindelig fejl.
        if (code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && wanted && attempt < MAX_SHOT_RETRIES) {
            svc.main.removeCallbacksAndMessages(watch)
            svc.main.postDelayed({
                if (mine) { if (wanted) svc.picture(req, attempt + 1) else svc.busy = false }
            }, RETRY_MS)
        } else fail(code)
    }
}

private class Answer(val taken: (ScreenshotResult) -> Unit, val refused: (Int) -> Unit) : TakeScreenshotCallback {
    override fun onSuccess(screenshot: ScreenshotResult) = taken(screenshot)
    override fun onFailure(errorCode: Int) = refused(errorCode)
}

/** Kun spillets vindue: vores egne overlays kommer ikke med, så intet flimmer. */
@SuppressLint("UseRequiresApi") // @RequiresApi kræver androidx, som appen ikke bruger
@TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Suppress("TooGenericExceptionCaught") // kaster Android noget, skal det ende som en almindelig fejl
private fun ShotRun.shootWindow(win: AccessibilityWindowInfo) {
    val gen = svc.sessions.generation
    svc.shotAt = SystemClock.uptimeMillis()
    try {
        val asked = System.nanoTime()
        svc.takeScreenshotOfWindow(win.id, svc.onWorker, Answer({ shot ->
            Speed.add(tool, Speed.Part.SHOT, System.nanoTime() - asked)
            read(shot, gen, win)
        }) { code -> svc.main.post { failed(code) } })
    } catch (e: Exception) { Log.w(HelperService.TAG, "screenshot threw", e); fail(CAPTURE_THREW_ERROR) }
}

/**
 * Ældre Android: skjul egne overlays et øjeblik og tag hele skærmen. Bagefter vises kun det, vi selv skjulte og som
 * stadig er skjult (er det lukket/gemt imens, forbliver det).
 */
private fun ShotRun.shootScreen() {
    val views = listOfNotNull(svc.marks, svc.bubble, svc.hint, svc.layer, svc.collage.overlay).filter {
        it.visibility == View.VISIBLE && (req.over == null || onScreen(it, req.over))
    }
    views.forEach { it.visibility = View.INVISIBLE }
    restore = {
        restore = {}
        views.forEach {
            if (it.visibility == View.INVISIBLE && (it !== svc.hint || wanted)) it.visibility = View.VISIBLE
        }
    }
    svc.main.postDelayed({ shootHidden() }, if (views.isEmpty()) 0 else OVERLAY_HIDE_DELAY_MS)
}

/** Vores overlays er skjult nu. */
@Suppress("TooGenericExceptionCaught") // kaster Android noget, skal overlays vises igen
private fun ShotRun.shootHidden() {
    // Stoppet i de 80 ms: tag intet billede, og vis kun det, der stadig hører til.
    if (!mine || !wanted) { restore(); release(); return }
    // Vinduet kan nå at skifte, mens vores overlays var skjult: kontrollér lige før udløseren.
    if (currentWindow() == null) { restore(); windowChanged(); return }
    val gen = svc.sessions.generation
    svc.shotAt = SystemClock.uptimeMillis()
    try {
        // Svaret kommer på main, så overlays vises igen med det samme, også når [worker] er optaget.
        val asked = System.nanoTime()
        svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.mainExecutor, Answer({ shot ->
            Speed.add(tool, Speed.Part.SHOT, System.nanoTime() - asked)
            restore()
            screenTaken(shot, gen)
        }) { code -> restore(); failed(code) })
    } catch (e: Exception) {
        Log.w(HelperService.TAG, "screenshot threw", e)
        restore()
        fail(CAPTURE_THREW_ERROR)
    }
}

private fun ShotRun.screenTaken(shot: ScreenshotResult, gen: Int) {
    val stale = !wanted || !mine || gen != svc.sessions.generation
    if (stale || currentWindow() == null) {
        shot.hardwareBuffer.close()
        fail(ERROR_WINDOW_CHANGED)
        svc.main.post(svc.frontCheck)
        return
    }
    if (runCatching { svc.worker.execute { read(shot, gen, null) } }.isFailure) {
        runCatching { shot.hardwareBuffer.close() }
        release()
    }
}

/** Kopien fra grafikkortet er 10-25 MB og sker derfor på [HelperService.worker], aldrig på UI-tråden. */
@Suppress("TooGenericExceptionCaught") // også OutOfMemoryError: værktøjet skal prøve igen og ikke vælte
private fun ShotRun.read(shot: ScreenshotResult, gen: Int, win: AccessibilityWindowInfo?) {
    svc.copyFrom = System.nanoTime()
    val hw = shot.hardwareBuffer
    try {
        copy(shot, gen, win)
    } catch (e: Throwable) {
        Log.w(HelperService.TAG, "scan failed", e)
        svc.main.post { fail(CAPTURE_BITMAP_ERROR) }
    } finally { runCatching { hw.close() }; svc.main.post { release() } }
}

private fun ShotRun.copy(shot: ScreenshotResult, gen: Int, win: AccessibilityWindowInfo?) {
    if (!mine || !wanted || svc.sessions.generation != gen) return
    val r = Rect().also { rr -> if (win != null) runCatching { win.getBoundsInScreen(rr) } }
    if (req.direct != null && req.direct.invoke(this, shot, r)) return
    val hw = shot.hardwareBuffer
    val hard = Bitmap.wrapHardwareBuffer(hw, shot.colorSpace)
    val raw = try { hard?.copy(Bitmap.Config.ARGB_8888, false) } finally { hard?.recycle() }
    hw.close()                            // 10-18 MB, som aflæsningen ikke bruger
    if (raw == null) {
        Log.w(HelperService.TAG, "screenshot: no bitmap")
        svc.main.post { fail(-1) }
    } else {
        val bmp = fitted(raw, r)
        if (wanted && mine && svc.sessions.generation == gen) req.done(this, bmp, r.left, r.top) else bmp.recycle()
    }
}

/**
 * Renderes spillet i skaleret opløsning (fx Samsung Game Booster / compat-mode), skaleres billedet til
 * skærmkoordinater.
 */
private fun fitted(raw: Bitmap, r: Rect): Bitmap =
    if (isScaled(r, raw.width, raw.height)) {
        try { Bitmap.createScaledBitmap(raw, r.width(), r.height(), false) } finally { raw.recycle() }
    } else raw

/** Har billedet andre mål end vinduet [r]? Et tomt [r] betyder, at vinduets plads ikke kendes. */
internal fun isScaled(r: Rect, w: Int, h: Int) =
    r.width() > 0 && r.height() > 0 && (w != r.width() || h != r.height())

private fun onScreen(v: View, area: Rect): Boolean {
    val p = IntArray(2).also { v.getLocationOnScreen(it) }
    return Rect.intersects(area, Rect(p[0], p[1], p[0] + v.width, p[1] + v.height))
}
