package dev.grumb13.soulshelper.bubble

/**
 * Kun den nyeste beregning må aflevere et råd. Stillingen alene er ikke nok: skifter den fra A til B og tilbage til A,
 * ligner det afbrudte svar på den første A et rigtigt svar. Bestilles kun på main-tråden; [isLatest] må læses fra alle.
 */
internal class AdviceGuard {
    @Volatile private var latest = 0

    /** Bestiller en ny beregning; den forrige er dermed forældet. */
    fun order(): Int { latest += 1; return latest }

    /** Forkaster beregningen, der er i gang, uden at bestille en ny. */
    fun cancel() { latest += 1 }

    fun isLatest(run: Int) = run == latest
}
