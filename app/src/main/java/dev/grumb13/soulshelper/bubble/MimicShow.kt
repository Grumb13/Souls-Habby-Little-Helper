package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.MimicScanner
import dev.grumb13.soulshelper.game.MimicTracker
import dev.grumb13.soulshelper.game.Where

// Mimic Capture: forslag og status.

private const val MAX_PERCENT_PROBABILITY = 99

internal fun HelperService.showMimic(st: MimicTracker.State, g: MimicGrid, ox: Int, oy: Int) {
    val a = mimicAdvice?.takeIf { st.phase == MimicTracker.Phase.PLAY && mimicAsked == st }
    val now = listOf(st, a, mimicFailed, g, ox, oy)
    if (now == mimicShown) return
    mimicShown = now
    if (a != null && a.cell >= 0) marks?.showMimic(g, ox.toFloat(), oy.toFloat(), a.cell) else marks?.clear()
    mimicStatus(st, a)
    if (a != null && st.phase == MimicTracker.Phase.PLAY) PracticePanel.forTool(ToolId.MIMIC)?.mimic(st, a)
}

private fun HelperService.mimicStatus(st: MimicTracker.State, a: Mimic.Advice?) {
    val left = maxOf(0, st.bombs)
    val label = "Mimic Capture · $left bomb${if (left == 1) "" else "s"} left"
    when (st.phase) {
        MimicTracker.Phase.COVERED -> hideHint()
        MimicTracker.Phase.WAITING -> showHint("spin", "Mimic Capture", "Reading the board", null)
        MimicTracker.Phase.MOVING -> showHint("spin", label, "Waiting for the Mimic to move", null)
        MimicTracker.Phase.CAUGHT -> mimicCaught(st)
        MimicTracker.Phase.ESCAPED -> mimicLost("The Mimic reached the edge")
        MimicTracker.Phase.NO_BOMBS -> mimicLost("No bombs left")
        MimicTracker.Phase.PLAY -> mimicPlay(a, label)
    }
}

private fun HelperService.mimicPlay(a: Mimic.Advice?, label: String) = when {
    a == null && mimicFailed -> showHint(
        "err",
        label,
        "Not enough memory for this turn",
        "Bomb a tile near the edge. The helper continues after it"
    )
    a == null -> showHint("spin", label, "Working out the best tile", null)
    a.cell < 0 -> showHint(
        "err",
        label,
        "No way to trap it from here",
        "You can still try, but every plan the helper knows fails"
    )
    else -> mimicBomb(a, label)
}

private fun HelperService.mimicBomb(a: Mimic.Advice, label: String) {
    val sub = when {
        a.chance == 1f && a.usual -> "Traps it if it jumps as it usually does · ${a.area} tiles inside"
        a.chance == 1f -> "Safe plan · at least ${a.area} tiles inside"
        mimic?.trust == true -> "No sure plan from here. This only works if it takes another way than usual"
        else -> {
            val percent = (a.chance * PERCENT).toInt().coerceIn(1, MAX_PERCENT_PROBABILITY)
            "≈$percent % chance · depends on where it jumps"
        }
    }
    val unsure = a.chance != 1f && mimic?.trust == true
    val spoken = (if (unsure) "Not sure: bomb " else "Bomb ") + Where.mimic(a.cell)
    showHint(if (unsure) "err" else "ok", label, "Bomb the marked tile", sub, spoken = spoken)
}

/** Vis kort, hvad der blev målt, så spilleren kan se, at det ligger rigtigt. */
internal fun HelperService.mimicCalibrated(s: Int, f: MimicScanner.Found, place: ShotPlace) {
    Log.i(HelperService.TAG, "mimic: calibrated ${place.width}x${place.height} ${f.grid}")
    setMode(BubbleView.Mode.ACTIVE)
    marks?.showCalibration(f.grid, place.x.toFloat(), place.y.toFloat())
    showHint("ok", "Mimic Capture", "Calibrated", "The outlines should match the tiles")
    mimicNext(s, CALIBRATION_MS)
}

internal fun HelperService.mimicAdvise(s: Int, tr: MimicTracker, st: MimicTracker.State, place: ShotPlace) {
    mimicAsked = st; mimicAdvice = null; mimicFailed = false
    val jumps = "${tr.asUsual}/${tr.unusual}"
    val trust = tr.trust; val run = mimicRuns.order()
    runOnSolver {
        val t0 = SystemClock.uptimeMillis()
        var failed = false
        val a = try {
            Mimic.advise(st.open, st.at, st.bombs, trust) {
                s != session || mimicAsked != st || !mimicRuns.isLatest(run)
            }
        } catch (e: OutOfMemoryError) { Log.w(HelperService.TAG, "mimic: out of memory", e); failed = true; null }
        if (a != null) Speed.add(ToolId.MIMIC, Speed.Part.SOLVE, (SystemClock.uptimeMillis() - t0) * NANOS_PER_MILLI)
        Log.i(
            HelperService.TAG,
            "mimic: at=${st.at} bombs=${st.bombs} jumps=$jumps advice=$a in " +
                "${SystemClock.uptimeMillis() - t0} ms"
        )
        main.post {
            // Et afbrudt svar er også uden råd og må ikke vises som "ingen vej".
            if (s != session || mimic !== tr || !mimicRuns.isLatest(run)) return@post
            // Samme stilling ville løbe tør igen: vent på, at den ændrer sig.
            mimicFailed = failed
            mimicAdvice = if (failed) null else a ?: Mimic.Advice(-1, 0, 0f, 0, 0L)
            mimicAt?.let { showMimic(tr.state, it.grid, place.x, place.y) }
        }
    }
}

private fun HelperService.mimicCaught(st: MimicTracker.State) {
    val inside = java.lang.Long.bitCount(Mimic.reach(st.open, st.at))
    showHint("ok", "Mimic Capture", "The Mimic is trapped", "$inside tiles inside. Ready for the next board")
}

private fun HelperService.mimicLost(title: String) =
    showHint("err", "Mimic Capture", title, "The helper is ready for the next board")
