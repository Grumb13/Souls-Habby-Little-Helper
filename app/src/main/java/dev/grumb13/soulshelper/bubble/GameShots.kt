package dev.grumb13.soulshelper.bubble

import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.game.Native
import dev.grumb13.soulshelper.game.Pixels
import java.io.File

// Skærmbilleder af spillet.

private const val PIXEL_RGB_MASK = 0xFFFFFF
private const val DEBUG_SAVE_INTERVAL_MS = 1500L
private const val PNG_QUALITY = 100

/** Billedets mål og plads på skærmen. Ikke billedet selv: det holder 10-18 MB i live. */
internal class ShotPlace(val width: Int, val height: Int, val x: Int, val y: Int)

/** Det område, der skal være frit, mens der ledes efter et bræt. */
internal fun HelperService.searchArea() =
    Rect(0, (screenH * AREA_TOP_FRACTION).toInt(), screenW, (screenH * AREA_BOTTOM_FRACTION).toInt())

/**
 * Tager et skærmbillede og kalder [done] på worker-tråden. Alle fejl ender i [onFail] (main),
 * så ingen kalder står og venter for evigt. [busy] gælder hele vejen, også under et genforsøg,
 * og frigives kun af denne optagelse (token), ikke af en gammel, der lander efter et stop.
 * [over]: på ældre Android skjules kun de af vores overlays, der ligger over dette område (null: alle).
 */
internal fun HelperService.capture(
    s: Int,
    onFail: (Int) -> Unit,
    over: Rect? = null,
    done: (ShotRun, Pixels, Int, Int) -> Unit
) = picture(ShotRequest(s, onFail, over, { run, shot, r -> direct(run, shot, r, done) }) { run, bmp, x, y ->
    val px = try {
        val arr = room.argb(bmp.width * bmp.height)
        bmp.getPixels(arr, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        Pixels(bmp.width, bmp.height, arr, room)
    } finally { bmp.recycle() }
    Speed.add(run.tool, Speed.Part.COPY, System.nanoTime() - copyFrom)
    if (run.current) done(run, px, x, y)
})

/**
 * Læser billedet uden om Bitmap (Rust). False: brug den almindelige vej, fordi farverne skal regnes om, spillet er
 * skaleret, eller telefonen ikke lader os læse billedet direkte.
 */
private fun HelperService.direct(
    run: ShotRun,
    shot: ScreenshotResult,
    r: Rect,
    done: (ShotRun, Pixels, Int, Int) -> Unit
): Boolean {
    val hw = shot.hardwareBuffer; val w = hw.width; val h = hw.height
    if (!Native.on || !shot.colorSpace.isSrgb || isScaled(r, w, h)) return false
    val arr = room.argb(w * h)
    val read = Native.picture(hw, w, h, arr)
    if (read) {
        Speed.add(run.tool, Speed.Part.COPY, System.nanoTime() - copyFrom)
        if (Log.isLoggable(HelperService.TAG, Log.DEBUG)) checkDirect(shot, arr)
        hw.close()                        // 10-18 MB, som aflæsningen ikke bruger
        if (run.current) done(run, Pixels(w, h, arr, room), r.left, r.top)
    }
    return read
}

/** Fejlsøgning: giver den direkte vej præcis de samme farver som Bitmap? */
private fun HelperService.checkDirect(shot: ScreenshotResult, arr: IntArray) {
    val hard = Bitmap.wrapHardwareBuffer(shot.hardwareBuffer, shot.colorSpace) ?: return
    val b = try { hard.copy(Bitmap.Config.ARGB_8888, false) } finally { hard.recycle() } ?: return
    val a = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    b.recycle()
    Log.d(
        HelperService.TAG,
        "direct picture: ${a.indices.count { (a[it] xor arr[it]) and PIXEL_RGB_MASK != 0 }} of ${a.size} pixels differ"
    )
}

/** Som [capture], men [ShotRequest.done] får selve billedet og skal slippe det igen. */
internal fun HelperService.picture(req: ShotRequest, attempt: Int = 0) {
    val tok = ++capToken
    busy = true
    val run = ShotRun(this, req, tok, attempt)
    // For tidligt efter forrige billede siger Android nej, og på ældre Android har overlays så blinket forgæves.
    val wait = shotAt + SHOT_GAP_MS - SystemClock.uptimeMillis()
    if (wait > 0) main.postAtTime({ if (run.mine) run.start() }, SystemClock.uptimeMillis() + wait)
    else run.start()
}

internal fun HelperService.debugImagesOn() =
    debugImageAllowed(debuggableBuild, Log.isLoggable(HelperService.TAG, Log.DEBUG))

internal fun HelperService.saveDebug(px: Pixels, text: String) {
    val now = SystemClock.uptimeMillis()
    if (!debugImagesOn() || now - lastSave < DEBUG_SAVE_INTERVAL_MS) return
    lastSave = now
    // Bitmap'en kopierer pixels her (hurtigt); kun komprimering og skrivning sker på [saver].
    val bmp = runCatching {
        Bitmap.createBitmap(px.argb, px.width, px.height, Bitmap.Config.ARGB_8888)
    }.getOrNull() ?: return
    if (saver.isShutdown || runCatching { saver.execute {
            runCatching {
                val dir = File(getExternalFilesDir(null), "scans").apply { mkdirs() }
                File(dir, "last.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
                File(dir, "last.txt").writeText(text + "\n")
            }
            bmp.recycle()
        } }.isFailure) bmp.recycle()
}

internal fun HelperService.runOnWorker(job: () -> Unit) { runCatching { worker.execute(job) } }

internal fun HelperService.runOnSolver(job: () -> Unit) { if (!solver.isShutdown) runCatching { solver.execute(job) } }
