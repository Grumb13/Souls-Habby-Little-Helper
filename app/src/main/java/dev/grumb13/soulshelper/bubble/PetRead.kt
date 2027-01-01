package dev.grumb13.soulshelper.bubble

import android.graphics.Rect
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.PetGrid
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.PetScanner
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.SavedGrid

// Pet Memory: aflæsning af ét billede på worker-tråden.

/** Det område, der aflæses: kun overlays, der ligger over det, behøver skjules på ældre Android. */
internal fun HelperService.petArea(at: PetScanner.Found?): Rect {
    if (at == null) return searchArea()
    val g = at.grid; val last = PetGrid.CARDS - 1
    return Rect(
        (g.x(0) - g.cardW / 2).toInt(),
        (g.y(0) - g.cardH / 2).toInt(),
        (g.x(last) + g.cardW / 2).toInt(),
        (g.y(last) + g.cardH / 2).toInt()
    )
}

/** Det, der gjaldt, da billedet blev bestilt. */
internal class PetLook(val s: Int, val mem: PetMemory, val at: PetScanner.Found?, val search: Boolean)

/** Det, ét billede gav. Kun resultatet krydser til hovedtråden, aldrig pixelbufferen. */
internal class PetFrame(
    val found: PetScanner.Found?, val cards: PetScanner.Reading?,
    val fresh: Boolean = false, val cached: Boolean = false,
)

/** Blev kortene fundet, mens de var på vej ind, ligger stedet lidt skævt, og så ligner dyrene hinanden: led videre. */
internal fun isRough(at: PetScanner.Found?) = at == null || !at.clear

/** Læser kortene dér, hvor de sidst lå, og leder efter et bedre sted, når det er nødvendigt (worker-tråden). */
internal fun petFrame(px: Pixels, look: PetLook, known: SavedGrid?): PetFrame {
    val at = look.at
    val cards = at?.let { Speed.time(ToolId.PETS, Speed.Part.READ) { PetScanner.read(px, it) } }
    val old = known?.takeIf { it.fits(px) }?.let { PetScanner.findAt(px, PetGrid(it.a, it.b, it.c)) }
    val unsure = cards == null || isRough(at)
    val better = if (old == null && look.search && unsure)
        Speed.time(ToolId.PETS, Speed.Part.FIND) { PetScanner.find(px) }
            ?.takeIf { at == null || cards == null || it.first.fit > at.fit }
        else null
    return when {
        old != null -> PetFrame(old.first, old.second, cached = true)
        better != null -> PetFrame(better.first, better.second, fresh = better.first.clear)
        else -> PetFrame(at, cards)
    }
}
