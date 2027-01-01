package dev.grumb13.soulshelper

import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.SweetGift

/** Lucky Puzzle: mål 20 (kisten) eller 25 (hele brættet). */
object LuckyPractice {
    const val GOAL_20 = 20
    const val GOAL_25 = 25

    fun goal(fullBoard: Boolean) = if (fullBoard) GOAL_25 else GOAL_20

    /** Antal felter vist mod målet. Overskydende felter tælles ikke over 100 %. */
    fun flipped(count: Int, goal: Int) = maxOf(0, count).coerceAtMost(goal)

    fun reached(count: Int, goal: Int) = count >= goal
}

/** Mimic Capture: Normal følger spillets faste regel; Challenge vælger tilfældigt mellem lige korte hop. */
object MimicPractice {
    enum class Mode(val label: String) { NORMAL("Normal"), CHALLENGE("Challenge") }

    /** Pause mellem bombe og hop, så testbænken ligner spillets MOVING-fase. */
    const val HOP_PAUSE_MS = 500L

    fun choices(open: Long, at: Int): IntArray {
        val h = Mimic.hops(open, at)
        if (h == 0L) return IntArray(0)
        var out = IntArray(0)
        for (i in 0 until Mimic.CELLS) if (h and Mimic.bit(i) != 0L) out += i
        return out
    }

    /**
     * Næste felt. Normal bruger [Mimic.jump] uanset [pick]. Challenge vælger et af [choices] ud fra [pick]
     * (negativ pick er også gyldig og slås modulo antallet). -1: mimic'en er fanget eller står på kanten.
     */
    fun next(mode: Mode, open: Long, at: Int, pick: Int): Int {
        if (mode == Mode.NORMAL) return Mimic.jump(open, at)
        val c = choices(open, at)
        if (c.isEmpty()) return -1
        return c[Math.floorMod(pick, c.size)]
    }
}

/**
 * Sweet Gift-runde uden tegning: holder bytter, redigering og det ventende trækresultat, så et nyt bræt
 * først oprettes, når spilleren accepterer resultatet.
 */
class SweetPractice {
    data class Pending(val won: Int, val gold: Int, val gate: Boolean) {
        val summary: String get() =
            if (gate) "Golden Gate! The next board is golden"
            else "Won $won rewards, $gold gold"
    }

    var left = SweetGift.MAX_SWAPS; private set
    var editing = false; private set
    var drawing = false; private set
    var pending: Pending? = null; private set
    private var savedLeft = SweetGift.MAX_SWAPS

    val awaitingAccept get() = pending != null

    fun newRound() {
        left = SweetGift.MAX_SWAPS
        editing = false
        drawing = false
        pending = null
        savedLeft = left
    }

    fun openEditing(): Boolean {
        if (drawing || awaitingAccept || left <= 0) return false
        editing = true
        return true
    }

    fun cancelEditing() { editing = false }

    /** Complete-knappen: [swapped] afgør, om et bytte faktisk blev gennemført. */
    fun finishEditing(swapped: Boolean) {
        if (!editing) return
        editing = false
        if (swapped && left > 0) left--
    }

    fun beginDraw(): Boolean {
        if (drawing || awaitingAccept) return false
        editing = false
        savedLeft = left
        drawing = true
        left = 0
        return true
    }

    fun resolve(won: Int, gold: Int, gate: Boolean) {
        if (!drawing) return
        drawing = false
        pending = Pending(won, gold, gate)
    }

    /** Afbryder en ufærdig trækning uden at røre brættet eller et allerede ventende resultat. */
    fun cancelDraw() {
        if (!drawing) return
        drawing = false
        left = savedLeft
    }

    /** Returnerer gate for næste runde, når resultatet accepteres; null hvis intet venter. */
    fun accept(): Boolean? {
        val p = pending ?: return null
        pending = null
        left = SweetGift.MAX_SWAPS
        savedLeft = left
        editing = false
        return p.gate
    }
}
