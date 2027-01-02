package dev.grumb13.soulshelper.bubble

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import dev.grumb13.soulshelper.game.SweetHeroes
import dev.grumb13.soulshelper.game.Where

// Sweet Gift: beregning, råd og visning.

/** Spilleren valgte en præmie (-1 = Any) eller vil vælge om (null). */
internal fun HelperService.sweetPick(h: SweetHeroes, i: Int?, again: () -> Unit) {
    if (sweet?.heroes !== h) return       // kortet hørte til et tidligere bræt
    if (i == null) h.askAgain() else h.choose(i)
    sweetBase?.let { sweetSolve(it) }
    sweetShown = null
    again()
}

/** Kun den aktuelle rundes billeder. Kortet kan stadig vise dem efter et rundeskift. */
internal class SweetPictures(val owner: SweetHeroes) {
    private val cache = arrayOfNulls<Bitmap>(owner.pics.size)

    fun picture(i: Int): Bitmap = cache[i] ?: Bitmap.createBitmap(
        owner.pics[i], owner.size, owner.size, Bitmap.Config.ARGB_8888
    ).also { cache[i] = it }
}

private fun HelperService.sweetPicture(h: SweetHeroes, i: Int): Bitmap {
    val set = sweetPictures?.takeIf { it.owner === h } ?: SweetPictures(h).also { sweetPictures = it }
    return set.picture(i)
}

/**
 * [now] er brættet på skærmen; under redigering kan det have et bytte, der ikke er gemt endnu. [at] er præmiernes
 * pladser i samme billede, null når de ikke kunne følges.
 */
internal fun HelperService.showSweet(
    now: SweetGift.Board,
    at: List<Int>?,
    editing: Boolean,
    g: SweetGiftGrid,
    place: ShotPlace
) {
    val base = sweetBase
    val pl = sweetPlan
    if (base == null || pl == null) return
    val heroes = sweet?.heroes?.takeIf { base.isGolden }
    val key = listOf(
        now, at, editing, sweetLeft, sweet?.counted, pl, heroes, heroes?.pick, heroes?.asked, g, place.x, place.y
    )
    if (key == sweetShown) return
    sweetShown = key

    val swap = pl.nextSwap
    val preview = if (editing) base.preview(now, swap, heroes?.cells, at) else SweetGift.Preview.UNCHANGED
    val label = sweetLabel(base.isGolden)
    if (swap != null && preview == SweetGift.Preview.UNCHANGED)
        marks?.showSweet(g, place.x.toFloat(), place.y.toFloat(), swap)
    else marks?.clear()
    when {
        preview == SweetGift.Preview.MATCH ->
            showHint("ok", label, "Tap Complete", "The rewards are in the right place", spoken = "Tap Complete")
        preview != SweetGift.Preview.UNCHANGED ->
            showHint("err", label, "Not the marked swap", "Tap Cancel to undo it, or Complete to keep it",
                spoken = "Not the suggested swap. Tap Cancel to undo it")
        base.bar == SweetGift.BarState.LOCKED ->
            showHint("ok", label, "No swaps left", "Open the boxes in the game")
        else -> sweetAdvice(label, pl, heroes, editing) { showSweet(now, at, false, g, place) }
    }
}

internal fun HelperService.sweetLabel(golden: Boolean): String {
    val name = if (golden) "Golden Board" else "Sweet Gift"
    if (sweetLeft <= 0 || sweet?.counted != true) return name
    return "$name · $sweetLeft swap${if (sweetLeft == 1) "" else "s"} left"
}

/** Vis samme valg i øvelsen og i spillet. Markeringerne gælder også uden svar. */
internal fun HelperService.sweetAdvice(
    label: String,
    pl: SweetGift.Plan,
    heroes: SweetHeroes?,
    editing: Boolean,
    again: () -> Unit
) {
    val swap = pl.nextSwap
    val selectable = heroes?.takeIf { !editing && sweetLeft > 0 }
    if (selectable != null && !selectable.asked) {
        val pictures = selectable.pics.indices.map { sweetPicture(selectable, it) }
        val choices = HintCard.Picks(pictures, selectable.pick) { sweetPick(selectable, it, again) }
        showHint(
            "ok",
            label,
            "Which one do you want most?",
            "Tap it, or Any for the most gold tiles",
            choose = choices,
            spoken = "Choose the reward you want most"
        )
        return
    }
    val change = if (selectable != null) "Change" else null
    val picture = heroes?.takeIf { it.pick >= 0 }?.let { sweetPicture(it, it.pick) }
    val spoken = swap?.let { "Swap ${Where.swap(it)}" }
        ?: if (editing) "No better swap. Tap Cancel" else "Ready to draw"
    fun say(title: String, sub: String) =
        showHint("ok", label, title, sub, action = change, picture = picture, spoken = spoken) {
            heroes?.let { sweetPick(it, null, again) }
        }
    when {
        swap != null && editing -> say("Swap the two marked tiles", "Pick both, then tap Complete")
        swap != null ->
            say("Swap the two marked tiles", "Tap the change limit bar first · ${sweetChance(pl, true)}")
        editing -> say("No better swap", "Tap Cancel, then open the boxes")
        else -> say("Ready to draw", "No better swap · ${sweetChance(pl, false)}")
    }
    if (swap != null) sweetPractice(pl, swap, editing)
}

internal fun HelperService.sweetPractice(pl: SweetGift.Plan, swap: SweetGift.Swap, editing: Boolean) {
    val panel = PracticePanel.forTool(ToolId.SWEET) ?: return
    val count = pl.swaps.size
    val unit = if (count == 1) "swap" else "swaps"
    val step = if (editing) "Pick both, then tap Complete." else "Tap the change limit bar first."
    panel.hint("Swap the two marked tiles", "${sweetChance(pl, true)} after $count $unit. $step")
    panel.swap(swap.from, swap.to)
}

/** Det tal, planen forbedrer: chancen for favoritten, for en Golden Gate eller det ventede antal guldfelter. */
internal fun HelperService.sweetChance(pl: SweetGift.Plan, change: Boolean): String {
    val p0 = pl.pickBefore; val p1 = pl.pickAfter
    // Når kun de andre guldfelter bliver bedre, er det dét tal, byttet handler om.
    val pick = p0 != null && p1 != null && (!change || p1 > p0)
    if (pick)
        return "your pick " + (if (change) "%.1f → ".format(p0 * PERCENT) else "") + "%.1f %%".format(p1 * PERCENT)
    val gate = pl.effectiveGoal == SweetGift.Goal.GOLDEN_GATE && (!change || pl.gateAfter > pl.gateBefore)
    fun f(v: Double) = if (gate) "${Math.round(v * PERCENT)} %" else "%.1f".format(v)
    val a = if (gate) pl.gateBefore else pl.goldBefore
    val b = if (gate) pl.gateAfter else pl.goldAfter
    return (if (gate) "gate " else "gold tiles ≈") + (if (change) "${f(a)} → " else "") + f(b)
}

internal fun HelperService.sweetSolve(b: SweetGift.Board) {
    val t0 = SystemClock.uptimeMillis()
    val pick = sweet?.heroes?.pickCell?.takeIf { it >= 0 && b.golds and SweetGift.bit(it) != 0L } ?: -1
    val pl = Speed.time(ToolId.SWEET, Speed.Part.SOLVE) {
        SweetGift.solve(
            b,
            sweetLeft,
            if (prefs.sweetGold) SweetGift.Goal.GOLD_ITEMS else SweetGift.Goal.GOLDEN_GATE,
            favorite = pick
        )
    }
    sweetPlan = pl
    Log.i(
        HelperService.TAG,
        "sweet: $b left=$sweetLeft pick=$pick swaps=${pl.swaps} gate=${pl.gateBefore}>${pl.gateAfter} " +
            "gold=${pl.goldBefore}>${pl.goldAfter} in ${SystemClock.uptimeMillis() - t0} ms"
    )
}

/** Målet er skiftet (guldfelter eller Golden Gate): regn om med det samme. */
internal fun HelperService.sweetGoalChanged() {
    if (sweet == null) return
    sweetBase?.let {
        sweetSolve(it)
        sweetShown = null
        sweet?.confirm(null)
        if (sweetAt != null && !busy) sweetNext(session, PET_MS)
    }
}
