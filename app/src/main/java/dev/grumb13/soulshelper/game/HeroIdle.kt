package dev.grumb13.soulshelper.game

/**
 * Hvornår der sidst skete noget i Find a Hero. Nye billeder tæller ikke i sig selv: kun et faseskift eller et bytte
 * mere er fremdrift. Ellers kunne optagelsen køre videre på kort, der bare ligger stille.
 *
 * [see] kaldes på optagelsens tråd; [at] læses også fra hovedtråden. Alle tider er fra samme ur.
 */
internal class HeroIdle(start: Long) {
    @Volatile var at = start; private set
    private var last = HeroTracker.State(HeroTracker.Phase.SEEK)

    fun see(st: HeroTracker.State, now: Long) {
        if (st.phase != last.phase || st.swaps > last.swaps) at = now
        last = st
    }

    companion object {
        /** Tid tilbage, før optagelsen skal slukkes. Nul eller mindre: nu. */
        fun left(startedAt: Long, progressAt: Long, now: Long, limit: Long) = maxOf(startedAt, progressAt) + limit - now
    }
}
