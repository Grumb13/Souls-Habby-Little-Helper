package dev.grumb13.soulshelper.game

/** Hopreglen: hvilken side mimic'en vælger, når flere veje er lige korte. */
internal object MimicPath {
    fun path(open: Long, at: Int): Int {
        val front = edgeFronts(open, at)
        val goal = goal(front)
        if (goal < 0) return -1
        val to = nearest(at, goal, open)
        return if (to and (to - 1) == 0L) java.lang.Long.numberOfTrailingZeros(to) else pickSide(at, to)
    }

    /** De yderste felter på den korteste vej til kanten; 0 hvis kanten ikke kan nås. */
    private fun edgeFronts(open: Long, at: Int): Long {
        var seen = Mimic.bit(at); var front = seen
        do {
            front = Mimic.around(front) and open and seen.inv(); seen = seen or front
            if (front == 0L) return 0L
        } while (front and Mimic.EDGE == 0L)
        return front
    }

    private fun goal(front: Long): Int {
        var goal = -1
        Mimic.each(front and Mimic.EDGE) { if (goal < 0 || Mimic.rank[it] < Mimic.rank[goal]) goal = it }
        return goal
    }

    private fun nearest(at: Int, goal: Int, open: Long): Long {
        var back = Mimic.bit(goal)
        while (back and Mimic.near[at] == 0L) back = Mimic.around(back) and open and Mimic.bit(at).inv()
        return back and Mimic.near[at]
    }

    private fun pickSide(at: Int, to: Long): Int {
        val s = Mimic.sides[at]
        fun free(d: Int) = d >= 0 && s[d] >= 0 && to and Mimic.bit(s[d]) != 0L
        if (free(Mimic.SIDE_UP_LEFT) && free(Mimic.SIDE_UP_RIGHT) && !free(Mimic.SIDE_UP)) {
            return s[Mimic.SIDE_UP_RIGHT]
        }
        val a = (if (at % Mimic.N % 2 == 1) Mimic.LOW else Mimic.HIGH).first { free(it) }
        val b = Mimic.THEN[a]; val c = if (b < 0) -1 else Mimic.THEN[b]
        return s[if (free(c)) c else if (free(b)) b else a]
    }
}
