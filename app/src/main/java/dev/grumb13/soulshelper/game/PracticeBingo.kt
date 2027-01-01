package dev.grumb13.soulshelper.game

/** Testpladens facit bruges kun til tegning, aldrig til hjælperens forslag. */
internal class PracticeBingo {
    var open = 0; private set
    private var player = 0
    val since = LongArray(Bingo.LINES.size) { -1L }

    fun reset() { open = 0; player = 0; since.fill(-1L) }
    fun mine(i: Int) = player and (1 shl i) != 0
    fun mark(i: Int, mine: Boolean, now: Long) {
        val bit = 1 shl i
        if (open and bit != 0) return
        open = open or bit
        if (mine) player = player or bit
        Bingo.LINES.forEachIndexed { j, line -> if (since[j] < 0 && open and line == line) since[j] = now }
    }
}
