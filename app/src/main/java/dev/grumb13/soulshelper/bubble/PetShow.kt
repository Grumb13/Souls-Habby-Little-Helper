package dev.grumb13.soulshelper.bubble

import android.util.Log
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.PetScanner
import dev.grumb13.soulshelper.game.Where

// Pet Memory: mærker og kort.

internal fun HelperService.showPets(st: PetMemory.State, at: PetScanner.Found, ox: Int, oy: Int) {
    if (st.phase == PetMemory.Phase.COVERED && petCovered < 2) return   // et enkelt genskin: lad mærkerne stå
    val now = Triple(st, at.grid, ox to oy)
    if (now == petShown) return
    petShown = now
    Log.i(
        HelperService.TAG,
        "pets: ${st.phase} known=${st.known} done=${st.done.size / 2} open=${st.open} next=${st.next} " +
            "partner=${st.partner} pair=${st.pair}"
    )
    if (st.phase == PetMemory.Phase.COVERED) { marks?.clear(); hideHint() } else petAdvice(st, at, ox, oy)
}

private fun HelperService.petAdvice(st: PetMemory.State, at: PetScanner.Found, ox: Int, oy: Int) {
    if (st.phase == PetMemory.Phase.DONE) marks?.clear()
    else marks?.showPets(at.grid, ox.toFloat(), oy.toFloat(), st)
    val label = "Pet Memory · ${st.done.size / 2}/6"
    when {
        st.phase == PetMemory.Phase.DONE ->
            showHint("ok", label, "All pairs found", "Start the next round when you're ready",
                spoken = "All pairs found")
        st.phase == PetMemory.Phase.LOOK && st.known < PET_PAIR_COUNT ->
            showHint("ok", label, "${st.known} of 6 pairs remembered", "The rest are learned as you turn them")
        st.phase == PetMemory.Phase.LOOK ->
            showHint("ok", label, "All 6 pairs remembered", "The marks stay when the cards turn over")
        st.phase == PetMemory.Phase.WAITING -> showHint("spin", label, "Waiting for the cards", null)
        st.checking -> showHint("spin", "Pet Memory", "Turn two cards", "The marks return when they fit this round")
        // Mærkerne siger resten, og mange spiller hurtigere, end en besked kan læses.
        st.next >= 0 -> showHint("ok", "Pet Memory", "${st.done.size / 2} of 6 pairs found", null,
            spoken = Where.pets(st))
        else -> showHint("spin", label, "Turn a new card", "Every card you turn is remembered",
            spoken = "Turn a new card")
    }
    PracticePanel.forTool(ToolId.PETS)?.pets(st)
}
