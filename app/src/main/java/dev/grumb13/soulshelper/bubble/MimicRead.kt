package dev.grumb13.soulshelper.bubble

import android.graphics.Rect
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.MimicScanner
import dev.grumb13.soulshelper.game.MimicTracker
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.SavedGrid

// Mimic Capture: aflæsning af ét billede, og hvornår den gælder.

private const val MIMIC_AREA_PADDING_SCALE = 1.6f
private const val MIMIC_BOMB_HEADER = 210
private const val MIMIC_AREA_BOTTOM_SCALE = 1.4f

internal fun HelperService.mimicArea(at: MimicScanner.Found?): Rect {
    if (at == null) return searchArea()
    val g = at.grid; val last = Mimic.CELLS - 1; val e = MimicGrid.HALF_W * MIMIC_AREA_PADDING_SCALE * g.scale
    // Spillets bombetæller over pladen skal kun være fri, når en ny stilling læses. Ellers ville kortet blinke hele
    // tiden.
    val up = if (mimic?.let {
        it.settling || it.state.phase == MimicTracker.Phase.WAITING
    } == true) MIMIC_BOMB_HEADER * g.scale else e
    return Rect(
        (g.x(0) - e).toInt(),
        maxOf(0, (g.y(0) - up).toInt()),
        (g.x(last) + e).toInt(),
        (g.y(last) + e * MIMIC_AREA_BOTTOM_SCALE).toInt()
    )
}

/** Det, der gjaldt, da billedet blev bestilt. */
internal class MimicLook(val s: Int, val tr: MimicTracker, val at: MimicScanner.Found?, val search: Boolean)

/** Det, ét billede gav. Kun resultatet krydser til hovedtråden, aldrig pixelbufferen. */
internal class MimicFrame(
    val found: MimicScanner.Found?, val seen: MimicScanner.Reading?,
    val fresh: Boolean = false, val cached: Boolean = false,
)

/** Læser pladen dér, hvor den lå eller er gemt, og leder ellers efter den (worker-tråden). */
internal fun mimicFrame(px: Pixels, look: MimicLook, known: SavedGrid?): MimicFrame {
    // Den gemte kalibrering bruges kun, når pladen kan læses dér. Ellers måles der forfra.
    val old = known?.takeIf { it.fits(px) }?.let { MimicScanner.Found(MimicGrid(it.a, it.b, it.c)) }
    val here = old ?: look.at
    val seen = here?.let { Speed.time(ToolId.MIMIC, Speed.Part.READ) { MimicScanner.read(px, it) } }
    val new = if (seen == null && look.search)
        Speed.time(ToolId.MIMIC, Speed.Part.FIND) { MimicScanner.find(px) }
        else null
    return when {
        seen != null -> MimicFrame(here, seen, cached = old != null)
        new != null -> MimicFrame(new.first, new.second, fresh = true)
        else -> MimicFrame(look.at, null)
    }
}

/** Et nyt gitter gælder først, når to billeder er enige om det. */
internal fun HelperService.mimicAgreed(look: MimicLook, frame: MimicFrame): Boolean {
    val g = frame.found?.grid
    val sure = !frame.fresh || (g != null && calibration.confirm(g.cx, g.cy, g.scale))
    if (look.search && !frame.fresh) calibration.miss()
    return sure
}
