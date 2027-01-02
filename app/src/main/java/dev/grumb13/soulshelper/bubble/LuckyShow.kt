package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.shapeName
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.Detector
import dev.grumb13.soulshelper.game.Suggestion
import dev.grumb13.soulshelper.game.Where

// Lucky Puzzle: forslag og status.

private const val FULL_BOARD_TILES = 25

/** Rådet i ord. Navnet på blokken er det samme som på kortet, og stedet er feltet med prikken. */
private fun luckySpoken(sug: Suggestion?): String? = when (sug) {
    is Suggestion.Place -> if (sug.useHold) "Swap with the held block first"
        else "Place ${Ui.shapeName(sug.shape).first} on ${Where.cell(Board.N * sug.row + sug.col, Board.N)}"
    is Suggestion.PutInHold -> "Tap Hold to store the block"
    is Suggestion.FlipAll -> "Claim the Round Reward, then Flip All"
    Suggestion.Done -> "Goal reached. Claim the reward"
    Suggestion.NoBlock, null -> null
}

/** Spillets forhåndsvisning er åben. "Choose" er kun rigtigt, når den aktuelle blok er den foreslåede. */
internal fun HelperService.showPreviewHint(sug: Suggestion?) {
    val sub = when {
        sug == null -> "Tap Cancel to see the best move"
        sug is Suggestion.PutInHold -> "Tap Cancel, then store the block in Hold first"
        sug is Suggestion.Place && sug.useHold -> "Tap Cancel and swap with ⇌ first"
        sug is Suggestion.Place -> "Matches the dot? Tap Choose. Otherwise Cancel"
        sug is Suggestion.FlipAll -> "Tap Cancel. Flip All is cheaper here"
        else -> null
    }
    val here = (sug as? Suggestion.Place)?.takeIf { !it.useHold }
    val spoken = here?.let { "Preview open. Choose only if it is on ${Where.cell(Board.N * it.row + it.col, Board.N)}" }
        ?: sub?.let { "Preview open. $it" }
    showHint("shape", "Lucky Puzzle", "Preview open", sub, null, spoken = spoken)
}

internal fun HelperService.showReading(at: LuckyPlace, res: Detector.Result, sug: Suggestion?) {
    if (sug == null) return
    if (!Board.isPossible(res.mask)) Log.w(
        HelperService.TAG,
        "impossible board ${res.key}: misread tile, valuing with core " +
            "${Integer.toBinaryString(Board.core(res.mask))}"
    )
    val since = if (touchAt > 0) " ${SystemClock.uptimeMillis() - touchAt} ms after touch" else ""
    Log.i(HelperService.TAG, "scan ${res.key} suggestion=$sug$since")
    touchAt = 0
    show(at, res, sug)
}

private fun HelperService.show(at: LuckyPlace, res: Detector.Result, sug: Suggestion) {
    // Over målet (fx 21 af 20) vises målet, ikke et tal over 100 %.
    val label = "Lucky Puzzle · ${minOf(Integer.bitCount(res.mask), at.target)}/${at.target}"
    marks?.showSuggestion(at.grid, at.x.toFloat(), at.y.toFloat(), sug)
    when (sug) {
        is Suggestion.Place -> showPlace(label, res, sug)
        is Suggestion.PutInHold -> showHint(
            "shape",
            label,
            "Tap Hold to store the ${Ui.shapeName(sug.shape).first}",
            "An empty Hold gives you a free extra block",
            sug.shape,
            spoken = luckySpoken(sug)
        )
        is Suggestion.FlipAll -> showHint("ok", label, "Claim the Round Reward, then Flip All",
            "About ${sug.tickets} tickets for the rest. Cheaper than placing more blocks",
            spoken = luckySpoken(sug))
        Suggestion.Done ->
            if (at.target == FULL_BOARD_TILES) showHint("ok", label, "Board complete", "Claim the rewards",
                spoken = luckySpoken(sug))
            else showHint("ok", label, "Goal reached", "Claim the round reward. More tiles can still finish a line",
                spoken = luckySpoken(sug))
        Suggestion.NoBlock -> showHint("spin", label, "Waiting for the next block", null)
    }
}

private fun HelperService.showPlace(label: String, res: Detector.Result, sug: Suggestion.Place) {
    val name = Ui.shapeName(sug.shape).first
    val misread = if (!Board.isPossible(res.mask)) " · a tile may be misread" else ""
    // Ukendt Hold: tallet bygger på et gæt om Hold-blokken, så det vises ikke.
    val left = if (res.holdUnknown) " · Hold unreadable, using current block"
        else sug.movesLeft?.let { " · ≈${"%.1f".format(it)} moves left" } ?: ""
    if (PracticePanel.forTool(ToolId.LUCKY) != null) showPracticePlace(label, name, misread, res, sug)
    else if (sug.useHold) showHint(
        "shape",
        label,
        "Tap ⇌ to swap first",
        "The held $name fits better. Its tiles are shown after the swap$misread",
        sug.shape,
        spoken = luckySpoken(sug)
    )
    else showHint(
        "shape",
        label,
        "Place $name on the dot",
        "Flips ${sug.gain} new tile${if (sug.gain == 1) "" else "s"}$left$misread",
        sug.shape,
        sug.gain,
        spoken = luckySpoken(sug)
    )
}

private fun HelperService.showPracticePlace(
    label: String,
    name: String,
    misread: String,
    res: Detector.Result,
    sug: Suggestion.Place
) {
    val why = when {
        res.holdUnknown -> "Hold unreadable · current only"
        sug.movesLeft == null -> "Based on the visible board"
        else -> "Lowest estimated moves to goal: ≈${"%.1f".format(sug.movesLeft)}"
    }
    showHint(
        "shape",
        label,
        if (sug.useHold) "Swap first · held $name" else "Place $name on the dot",
        "+${sug.gain} new tiles · $why$misread",
        spoken = luckySpoken(sug)
    )
    PracticePanel.forTool(ToolId.LUCKY)?.tiles(res.mask, sug.newCells, "$name adds ${sug.gain} new tiles")
}
