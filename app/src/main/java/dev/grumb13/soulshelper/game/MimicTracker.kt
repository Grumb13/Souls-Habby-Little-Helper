package dev.grumb13.soulshelper.game

/**
 * Følger en plade over flere skærmbilleder. En aflæsning skal ses to gange i træk. Efter en bombe står mimic'en et
 * øjeblik, før den hopper; indtil da er fasen MOVING, så rådet altid gælder feltet, den ender på.
 */
class MimicTracker {
    enum class Phase { WAITING, PLAY, MOVING, CAUGHT, ESCAPED, NO_BOMBS, COVERED }
    data class State(val phase: Phase, val open: Long, val at: Int, val bombs: Int = Mimic.bombsLeft(open))

    var state = State(Phase.WAITING, 0L, -1); private set
    /** En ny aflæsning er set, men ikke bekræftet endnu. */
    val settling get() = seen > 0
    /**
     * Hop på denne plade, der fulgte [Mimic.jump], og hop, der ikke gjorde. Efter det første af dem stoler vi ikke på
     * reglen mere.
     */
    var asUsual = 0; private set
    var unusual = 0; private set
    val trust get() = unusual == 0

    private var next: MimicScanner.Reading? = null
    private var seen = 0
    private var unclear = 0
    private var still = 0
    private var from = -1   // hvor mimic'en stod, da bomben sprang
    private var single = false   // der er sprunget præcis én bombe siden da
    /** Så mange felter manglede, da pladen begyndte: huller og bomber giver altid det samme tilsammen. */
    private var start = Mimic.HOLES
    /** En anden startværdi, som tælleren peger på, og hvor mange gange i træk den er læst. */
    private var other: Int? = null
    private var odd = 0

    fun onReading(r: MimicScanner.Reading?): State {
        if (r != null) return reading(r)
        next = null; seen = 0; forgetCount()
        if (++unclear >= HIDE_AFTER && state.phase != Phase.WAITING) state = state.copy(phase = Phase.COVERED)
        return state
    }

    /** En læsbar plade: den tæller først, når den samme aflæsning er set nok gange i træk. */
    private fun reading(r: MimicScanner.Reading): State {
        unclear = 0
        if (r.open == next?.open && r.at == next?.at) seen++ else { next = r; seen = 1 }
        val recount = recount(r)
        val known = r.open == state.open && r.at == state.at && !recount
        if (known && state.phase != Phase.COVERED && state.phase != Phase.MOVING) { seen = 0; return state }
        // Felter kommer kun tilbage på en ny plade.
        val back = state.open != 0L && r.open and state.open.inv() != 0L
        // En bombe fjerner ét felt. Mangler der flere på én gang, skal det også ses en gang mere.
        val leap = java.lang.Long.bitCount(state.open and r.open.inv()) > 1
        return if (!recount && seen < if (back || leap) CHANGE_CONFIRM_RUNS else 2) state else move(r, back)
    }

    /** Bekræftet ændring: husk hvad der skete med bomben og hoppet, og find fasen. */
    private fun move(r: MimicScanner.Reading, back: Boolean): State {
        if (back || state.open == 0L) {
            from = -1
            asUsual = 0
            unusual = 0
            start = startOf(r) ?: maxOf(Mimic.HOLES - maxOf(0, Mimic.bombsLeft(r.open) - Mimic.BOMBS), 0)
            forgetCount()
        } else if (r.open != state.open) {
            from = state.at
            still = 0
            single = state.phase != Phase.MOVING && java.lang.Long.bitCount(state.open xor r.open) == 1
        }
        countHop(r)
        return settle(r)
    }

    /** Var hoppet fra bombefeltet det, [Mimic.jump] ville gætte? */
    private fun countHop(r: MimicScanner.Reading) {
        val valid = from >= 0 && r.at != from && single
        if (valid && Mimic.hops(r.open, from) and Mimic.bit(r.at) != 0L) {
            if (Mimic.jump(r.open, from) == r.at) asUsual++ else unusual++
        }
    }

    private fun settle(r: MimicScanner.Reading): State {
        val stuck = Mimic.hops(r.open, r.at) == 0L
        val edge = Mimic.EDGE and Mimic.bit(r.at) != 0L
        val bombs = bombs(r.open)
        val phase = when {
            edge -> Phase.ESCAPED
            stuck -> Phase.CAUGHT
            r.at == from && ++still < WAIT_HOP -> Phase.MOVING
            bombs <= 0 -> Phase.NO_BOMBS
            else -> Phase.PLAY
        }
        if (phase != Phase.MOVING) { from = -1; seen = 0 }
        state = State(phase, r.open, r.at, bombs)
        return state
    }

    private fun bombs(open: Long) = Mimic.bombsLeft(open) + start - Mimic.HOLES

    /** Antal huller ved start ifølge spillets tæller, hvis den kunne læses. */
    private fun startOf(r: MimicScanner.Reading) = r.counted?.let { Mimic.HOLES - Mimic.bombsLeft(r.open) + it }

    /**
     * Tælleren og hullet skifter ikke helt samtidig, når en bombe springer. Derfor skal tælleren vise det
     * samme andet tal mange gange i træk, før vi retter os efter den. True: antallet af bomber er lige blevet rettet.
     */
    private fun recount(r: MimicScanner.Reading): Boolean {
        val s = startOf(r)
        val resting = r.open == state.open && r.at == state.at && state.phase != Phase.MOVING
        if (s == null || s == start || !resting) { forgetCount(); return false }
        if (s == other) odd++ else { other = s; odd = 1 }
        val done = odd >= RECOUNT
        if (done) { start = s; forgetCount() }
        return done
    }

    private fun forgetCount() { other = null; odd = 0 }

    private companion object {
        const val HIDE_AFTER = 2
        /** Hopper den slet ikke, fortsætter vi efter så mange billeder i stedet for at hænge. */
        const val WAIT_HOP = 8
        const val RECOUNT = 5
        const val CHANGE_CONFIRM_RUNS = 3
    }
}
