package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Calibrator
import dev.grumb13.soulshelper.game.Detector
import dev.grumb13.soulshelper.game.LuckyTable
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.Solver
import dev.grumb13.soulshelper.game.Suggestion

// Lucky Puzzle: aflæsning og beregning på worker-tråden.

/** Det, ét billede gav. [keep]: brættet er flyttet, og det nye sted er sikkert nok til at blive gemt. */
internal class LuckyFrame(val grid: BoardGrid, val res: Detector.Result?, val keep: Boolean)

/** Hvor brættet ligger på skærmen, og hvilket mål der spilles efter. */
internal class LuckyPlace(val grid: BoardGrid, val x: Int, val y: Int, val target: Int)

/**
 * Læser brættet, hvor det lå. Har det set dækket ud et stykke tid ([recalibrate]), kan det også være flyttet (andet
 * layout): prøv at finde det igen i stedet for at vente for evigt. Kun et frit bræt godtages.
 */
internal fun luckyFrame(px: Pixels, g: BoardGrid, recalibrate: Boolean): LuckyFrame {
    val here = Speed.time(ToolId.LUCKY, Speed.Part.READ) {
        if (Calibrator.verify(px, g)) Detector.read(px, g) else null
    }
    val moved = if (here == null && recalibrate) Speed.time(ToolId.LUCKY, Speed.Part.FIND) { Calibrator.find(px) }
        ?.takeIf { Calibrator.verify(px, it) }
        else null
    return if (moved == null) LuckyFrame(g, here, keep = false)
        else LuckyFrame(moved, Detector.read(px, moved), keep = Calibrator.sits(px, moved))
}

/**
 * Under forhåndsvisningen er felterne malet og blokkene skjult: ingen løsning (den kunne ellers fejlagtigt sige
 * "færdig").
 */
internal fun HelperService.luckySuggestion(res: Detector.Result?, target: Int): Suggestion? =
    res?.takeUnless { it.isPreview }?.let {
        val values = table(target)   // indlæses første gang; tælles ikke med i beregningen
        Speed.time(ToolId.LUCKY, Speed.Part.SOLVE) {
            Solver.suggest(it.mask, it.current, it.hold, target, values, it.holdUnknown)
        }
    }

/**
 * Den eksakte værditabel for [target] fra assets (indlæses første gang, ~1 s). Null ved fejl: så bruges grådig
 * reserve, og der prøves igen, næste gang værktøjet startes.
 */
internal fun HelperService.table(target: Int): LuckyTable? =
    tableCache?.takeIf { it.target == target } ?: if (tableFailed == session) null else loadTable(target)

@Suppress("TooGenericExceptionCaught")   // også for lidt hukommelse: værktøjet kører videre uden tabellen
private fun HelperService.loadTable(target: Int): LuckyTable? = try {
    tableCache = null                 // to tabeller på én gang er 10 MB for meget på en lille telefon
    val t0 = SystemClock.uptimeMillis()
    val t = Speed.time(ToolId.LUCKY, Speed.Part.LOAD) {
        assets.open(LuckyTable.asset(target)).use { LuckyTable.read(it) }
    }
    Log.i(HelperService.TAG, "table $target: ${t.states} states in ${SystemClock.uptimeMillis() - t0} ms")
    tableCache = t
    t
} catch (e: Throwable) {
    tableFailed = session
    Log.w(HelperService.TAG, "table $target failed", e)
    null
}
