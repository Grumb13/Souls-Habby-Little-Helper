package dev.grumb13.soulshelper.bubble

import android.graphics.Rect
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.BingoScanner
import dev.grumb13.soulshelper.game.BingoTracker
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.SavedGrid

// Magic Bingo: aflæsning af ét billede, og hvornår den gælder.

internal fun HelperService.bingoArea(at: BingoScanner.Found?): Rect {
    if (at == null) return searchArea()
    val g = at.grid; val last = Bingo.CELLS - 1; val e = g.half * AREA_PADDING_SCALE
    return Rect((g.x(0) - e).toInt(), (g.y(0) - e).toInt(), (g.x(last) + e).toInt(), (g.y(last) + e).toInt())
}

/** Det, der gjaldt, da billedet blev bestilt. */
internal class BingoLook(val s: Int, val tr: BingoTracker, val at: BingoScanner.Found?, val search: Boolean)

/** Det, ét billede gav. Kun resultatet krydser til hovedtråden, aldrig pixelbufferen. */
internal class BingoFrame(
    val found: BingoScanner.Found?, val open: Int?,
    val fresh: Boolean = false, val cached: Boolean = false,
)

/** Læser pladen dér, hvor den lå eller er gemt, og leder ellers efter den (worker-tråden). */
internal fun bingoFrame(px: Pixels, look: BingoLook, known: SavedGrid?): BingoFrame {
    // Den gemte kalibrering bruges kun, når pladen kan læses dér. Ellers måles der forfra.
    val old = known?.takeIf { it.fits(px) }?.let { BingoScanner.Found(BingoGrid(it.a, it.b, it.c), 0f) }
    val here = old ?: look.at
    val open = here?.let { Speed.time(ToolId.BINGO, Speed.Part.READ) { BingoScanner.read(px, it) } }
    val new = if (open == null && look.search)
        Speed.time(ToolId.BINGO, Speed.Part.FIND) { BingoScanner.find(px) }
        else null
    return when {
        open != null -> BingoFrame(here, open, cached = old != null)
        new != null -> BingoFrame(new.first, new.second, fresh = true)
        else -> BingoFrame(look.at, null)
    }
}

/** Et nyt gitter gælder først, når to billeder er enige om det. */
internal fun HelperService.bingoAgreed(look: BingoLook, frame: BingoFrame): Boolean {
    val g = frame.found?.grid
    val sure = !frame.fresh || (g != null && calibration.confirm(g.cx, g.cy, g.scale))
    if (look.search && !frame.fresh) calibration.miss()
    return sure
}
