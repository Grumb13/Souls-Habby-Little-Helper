package dev.grumb13.soulshelper.bubble

/**
 * Hvad der sker efter tekniske billedfejl i træk. Et billede uden et genkendeligt bræt er ikke en fejl, og Androids
 * "for hurtigt" tæller først, når [ShotRun] har opgivet sine egne genforsøg.
 */
internal object CapturePolicy {
    fun accepts(token: Int, current: Int, session: Int, active: Int) = token == current && session == active

    enum class Step { RETRY, SLOW, STOP }

    /** Fra denne fejl får spilleren besked, og der prøves langsommere. */
    const val TELL_AFTER = 3
    /** Ved denne fejl stopper værktøjet, til spilleren selv prøver igen. */
    const val STOP_AFTER = 6

    /** Et vinduesskifte er ikke Androids afvisning: fronten læses igen, og den afgør, om værktøjet holder pause. */
    fun count(failures: Int, windowChanged: Boolean) = if (windowChanged) failures else failures + 1

    fun step(failures: Int) = when {
        failures >= STOP_AFTER -> Step.STOP
        failures >= TELL_AFTER -> Step.SLOW
        else -> Step.RETRY
    }
}
