package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.game.Mimic.CANCEL_CHECK_MASK
import dev.grumb13.soulshelper.game.Mimic.CELLS
import dev.grumb13.soulshelper.game.Mimic.EDGE
import dev.grumb13.soulshelper.game.Mimic.bit
import dev.grumb13.soulshelper.game.Mimic.each
import dev.grumb13.soulshelper.game.Mimic.hops
import dev.grumb13.soulshelper.game.Mimic.size

/** Chancen for at nå at lukke, når mimic'en vælger tilfældigt mellem lige korte veje. */
internal class MimicOdds(private val start: Long, private val cancelled: () -> Boolean) {
    private val seen = HashMap<Long, Float>()
    private var walls = 0L
    private var steps = 0
    fun of(left: Long, at: Int): Float { walls = left; return value(left, at) }

    private fun value(left: Long, at: Int): Float {
        if ((++steps and CANCEL_CHECK_MASK) == 0 && cancelled()) return 0f
        val open = start and (walls and left.inv()).inv()
        return when {
            EDGE and bit(at) != 0L -> 0f
            left == 0L -> if (hops(open, at) == 0L) 1f else 0f
            else -> seen.getOrPut(left * CELLS + at) {
                var v = 0f
                each(left and bit(at).inv()) { v = maxOf(v, after(left, at, it)) }
                v
            }
        }
    }

    private fun after(left: Long, at: Int, b: Int): Float {
        val rest = left and bit(b).inv()
        val h = hops(start and (walls and rest.inv()).inv(), at)
        if (h == 0L) return 1f
        var sum = 0f
        each(h) { sum += value(rest, it) }
        return sum / size(h)
    }

    fun first(left: Long, at: Int): Int {
        var c = -1
        var v = -1f
        each(left and bit(at).inv()) { val a = after(left, at, it); if (a > v) { v = a; c = it } }
        return c
    }
}
