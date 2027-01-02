package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.game.Mimic.Advice
import dev.grumb13.soulshelper.game.Mimic.CELLS
import dev.grumb13.soulshelper.game.Mimic.EDGE
import dev.grumb13.soulshelper.game.Mimic.MAX_STEPS
import dev.grumb13.soulshelper.game.Mimic.MORE_STEPS
import dev.grumb13.soulshelper.game.Mimic.TRY_CELL_BASE
import dev.grumb13.soulshelper.game.Mimic.UNVISITED
import dev.grumb13.soulshelper.game.Mimic.bit
import dev.grumb13.soulshelper.game.Mimic.each
import dev.grumb13.soulshelper.game.Mimic.jump
import dev.grumb13.soulshelper.game.Mimic.near
import dev.grumb13.soulshelper.game.Mimic.reach
import dev.grumb13.soulshelper.game.Mimic.size

/**
 * Prøver alle bomber i alle rækkefølger, når mimic'en hopper, som den plejer. Er der flere adskilte veje til kanten
 * end bomber, er stillingen tabt; det skærer næsten alt væk.
 */
internal class MimicSearch(private val cancelled: () -> Boolean, private val all: Boolean = false) {
    private val seen = HashMap<Long, Int>()
    private var steps = 0
    private var limit = MAX_STEPS
    private var stopped = false

    fun plan(open: Long, at: Int, bombs: Int): Advice? {
        val first = bomb(open, at, bombs)
        return if (first < 0) null else finish(open, at, bombs, first)
    }

    private fun finish(open: Long, at: Int, bombs: Int, first: Int): Advice? {
        var best = play(open, at, bombs, first) ?: return null
        // Der er en plan. Brug lidt mere tid på at se, om en anden første bombe giver en større indhegning.
        limit = minOf(MAX_STEPS, steps + MORE_STEPS)
        each(open and bit(at).inv()) { b ->
            if (b != first && !stopped) play(open, at, bombs, b)?.let { if (it.area > best.area) best = it }
        }
        return if (cancelled()) null else best
    }

    /** Spil planen til ende fra [first] for at se, hvor stor indhegningen bliver. Null: den bombe vinder ikke. */
    private fun play(open: Long, at: Int, bombs: Int, first: Int): Advice? {
        var o = open; var a = at; var used = 0; var walls = 0L; var b = first
        var result: Advice? = null
        var running = true
        while (running) {
            o = o and bit(b).inv(); walls = walls or bit(b); used++
            val n = jump(o, a)
            if (n < 0) {
                result = Advice(first, size(reach(o, a)), 1f, used, walls, usual = true)
                running = false
            } else if (EDGE and bit(n) != 0L) {
                running = false
            } else {
                a = n; b = bomb(o, a, bombs - used)
                if (b < 0) running = false
            }
        }
        return result
    }

    /**
     * Feltet, der skal bombes for at vinde med [bombs] bomber. -1: kan ikke vindes, eller søgningen blev for lang.
     */
    private fun bomb(open: Long, at: Int, bombs: Int): Int {
        if (bombs == 0) return -1
        val key = open * CELLS + at
        val cached = seen[key]
        return if (cached != null) cached else compute(open, at, bombs, key)
    }

    private fun compute(open: Long, at: Int, bombs: Int, key: Long): Int {
        if (++steps > limit || cancelled()) stopped = true
        if (stopped) return -1
        val found = if (all || ways(open, at, bombs) <= bombs) firstBomb(open, at, bombs) else -1
        seen[key] = found
        return found
    }

    private fun firstBomb(open: Long, at: Int, bombs: Int): Int {
        val tries = ArrayList<Int>()
        var found = -1
        each(open and bit(at).inv()) { b ->
            if (found < 0) {
                val o = open and bit(b).inv(); val n = jump(o, at)
                if (n < 0) found = b
                else if (EDGE and bit(n) == 0L) {
                    val w = ways(o, n, bombs - 1)
                    if (all || w < bombs) tries += w * TRY_CELL_BASE + b
                }
            }
        }
        return if (found >= 0) found else nextTry(open, at, bombs, tries)
    }

    private fun nextTry(open: Long, at: Int, bombs: Int, tries: MutableList<Int>): Int {
        tries.sort()
        var found = -1
        for (t in tries) {
            val b = t % TRY_CELL_BASE; val o = open and bit(b).inv()
            if (bomb(o, jump(o, at), bombs - 1) >= 0) { found = b; break }
            if (stopped) return -1
        }
        return found
    }

    private val next = IntArray(CELLS); private val prev = IntArray(CELLS)
    private val by = IntArray(2 * CELLS); private val queue = IntArray(2 * CELLS)

    /** Antal veje til kanten uden fælles felter, højst [max] + 1: så mange bomber koster det mindst at lukke. */
    private fun ways(open: Long, at: Int, max: Int): Int {
        next.fill(-1); prev.fill(-1)
        var ends = 0L; var found = 0
        while (found <= max) {
            val hit = findPath(open, at, ends)
            if (hit < 0) break
            ends = ends or bit(hit / 2)
            rewrite(at, hit)
            found++
        }
        return found
    }

    /** Finder en vej til kanten, hvis endefelt ikke allerede er i [ends]; ellers -1. */
    private fun findPath(open: Long, at: Int, ends: Long): Int {
        // Hvert felt er delt i ind (2·felt) og ud (2·felt + 1), så to veje ikke kan bruge det samme.
        by.fill(UNVISITED)
        var head = 0; var tail = 0; var hit = -1
        fun go(to: Int, from: Int) { if (by[to] == UNVISITED) { by[to] = from; queue[tail++] = to } }
        each(near[at] and open) { if (prev[it] != at) go(2 * it, -1) }
        while (head < tail && hit < 0) {
            val s = queue[head++]; val u = s / 2; val used = prev[u] >= 0
            if (s and 1 == 0) {
                if (!used) go(s + 1, s) else if (prev[u] != at) go(2 * prev[u] + 1, s)
            } else if (EDGE and bit(u) != 0L && ends and bit(u) == 0L) {
                hit = s
            } else {
                if (used) go(2 * u, s)
                each(near[u] and open and bit(at).inv()) { if (next[u] != it) go(2 * it, s) }
            }
        }
        return hit
    }

    /** Først fjernes de stykker, den nye vej går baglæns ad, så lægges dens egne til. */
    private fun rewrite(at: Int, hit: Int) {
        var s = hit
        while (by[s] != -1) {
            val p = by[s]
            if (p and 1 == 0 && s and 1 == 1 && p / 2 != s / 2) { next[s / 2] = -1; prev[p / 2] = -1 }
            s = p
        }
        s = hit
        while (by[s] != -1) {
            val p = by[s]
            if (p and 1 == 1 && s and 1 == 0 && p / 2 != s / 2) { next[p / 2] = s / 2; prev[s / 2] = p / 2 }
            s = p
        }
        prev[s / 2] = at
    }
}
