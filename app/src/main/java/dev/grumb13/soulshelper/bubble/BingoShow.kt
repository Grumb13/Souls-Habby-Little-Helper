package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.BingoScanner
import dev.grumb13.soulshelper.game.BingoTracker
import dev.grumb13.soulshelper.game.Where

// Magic Bingo: forslag og status.

internal fun HelperService.showBingo(st: BingoTracker.State, g: BingoGrid, ox: Int, oy: Int) {
    val a = bingoAdvice?.takeIf { st.phase == BingoTracker.Phase.PLAY && bingoAsked == st.open }
    val now = listOf(st, a, bingoFailed, g, ox, oy)
    if (now == bingoShown) return
    bingoShown = now
    if (a != null) marks?.showBingo(g, ox.toFloat(), oy.toFloat(), a.cell) else marks?.clear()
    val turn = Integer.bitCount(st.open) / 2
    val n = Bingo.bingos(st.open)
    val have = "$n bingo${if (n == 1) "" else "s"}"
    val label = "Magic Bingo · turn ${minOf(turn + 1, Bingo.TURNS)}/${Bingo.TURNS}"
    when (st.phase) {
        BingoTracker.Phase.COVERED -> hideHint()
        BingoTracker.Phase.WAITING -> showHint("spin", "Magic Bingo", "Reading the board", null)
        BingoTracker.Phase.TURNING -> showHint("spin", label, "Waiting for the random slot", null)
        BingoTracker.Phase.DONE ->
            showHint("ok", "Magic Bingo", "Board finished with $have", "The helper is ready for the next board")
        BingoTracker.Phase.PLAY -> when {
            a != null -> bingoPlay(st.open, a, label, have)
            bingoFailed -> showHint(
                "err",
                label,
                "Not enough memory for this turn",
                "Open any slot. The helper continues after it"
            )
            else -> showHint("spin", label, "Working out the best slot", null)
        }
    }
}

private fun HelperService.bingoPlay(open: Int, a: Bingo.Advice, label: String, have: String) {
    val chance = Math.round(a.expected * PERCENT).coerceAtMost(PERCENT)
    val average = "≈${"%.1f".format(a.expected)}"
    val panel = PracticePanel.forTool(ToolId.BINGO)
    val where = Where.cell(a.cell, Bingo.N)
    if (panel == null) {
        val estimate = if (prefs.bingoFour) "$chance % chance of four" else "$average at the end on average"
        showHint("ok", label, "Open the marked slot", "$have now · $estimate", spoken = "Open $where")
        return
    }
    val estimate = if (prefs.bingoFour) "$chance% chance of four" else "$average bingos on average"
    showHint(
        "ok",
        label,
        "Open the dot · $estimate",
        "The + marks your move. The estimate includes the game's random picks.",
        spoken = "Open $where"
    )
    panel.tiles(
        open,
        1 shl a.cell,
        "Suggested $where"
    )
}

/** Vis kort, hvad der blev målt, så spilleren kan se, at det ligger rigtigt. */
internal fun HelperService.bingoCalibrated(s: Int, f: BingoScanner.Found, place: ShotPlace) {
    Log.i(HelperService.TAG, "bingo: calibrated ${place.width}x${place.height} ${f.grid} fit=${f.fit}")
    setMode(BubbleView.Mode.ACTIVE)
    marks?.showCalibration(f.grid, place.x.toFloat(), place.y.toFloat())
    showHint("ok", "Magic Bingo", "Calibrated", "The outlines should match the tiles")
    bingoNext(s, CALIBRATION_MS)
}

/** Regner på [solver]: med to åbne felter tager det mærkbar tid på en telefon og må ikke blokere skærmbilleder. */
internal fun HelperService.bingoAdvise(s: Int, tr: BingoTracker, open: Int, place: ShotPlace) {
    bingoAsked = open; bingoAdvice = null; bingoFailed = false
    val four = prefs.bingoFour; val run = bingoRuns.order()
    runOnSolver {
        val t0 = SystemClock.uptimeMillis()
        val a = try {
            Bingo.advise(open, if (four) Bingo.Goal.CHEST_4 else Bingo.Goal.MOST_BINGOS) {
                s != session || bingoAsked != open || !bingoRuns.isLatest(run)
            }
        } catch (e: OutOfMemoryError) { Log.w(HelperService.TAG, "bingo: out of memory", e); null }
        if (a != null) Speed.add(ToolId.BINGO, Speed.Part.SOLVE, (SystemClock.uptimeMillis() - t0) * NANOS_PER_MILLI)
        Log.i(
            HelperService.TAG,
            "bingo: open=${Integer.toBinaryString(open)} four=$four advice=$a in " +
                "${SystemClock.uptimeMillis() - t0} ms"
        )
        main.post {
            if (s != session || bingo !== tr || !bingoRuns.isLatest(run)) return@post
            if (bingoAsked != open || four != prefs.bingoFour) return@post
            // Afbrudte svar er sorteret fra, så intet råd betyder her for lidt hukommelse.
            // Samme plade ville løbe tør igen: vent på, at den ændrer sig.
            bingoAdvice = a; bingoFailed = a == null
            bingoAt?.let { showBingo(tr.state, it.grid, place.x, place.y) }
        }
    }
}

/** Målet er skiftet (flest bingoer eller fire på stribe): regn om med det samme. */
internal fun HelperService.bingoGoalChanged() {
    if (bingo == null) return
    bingoRuns.cancel()
    bingoAsked = -1
    bingoAdvice = null
    bingoShown = null
    if (bingoAt != null && !busy) bingoNext(session, PET_MS)
}
