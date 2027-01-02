package dev.grumb13.soulshelper.bubble

/**
 * Tabellen til Lucky Puzzle, med én ejer pr. kørsel. Main udskifter [slot] ved start og stop; worker ændrer kun den
 * plads, bestillingen fik med. Et svar, der lander efter et stop, ender derfor i en plads, ingen længere bruger.
 */
internal class LuckyCache<T : Any> {
    class Slot<T : Any> internal constructor(@Volatile internal var ready: Pair<Int, T>?) {
        internal var failed = -1          // målet, hvis tabel ikke kunne indlæses (kun worker-tråden)
    }

    /** Den nuværende kørsels plads. Hent den på main, når arbejdet bestilles. */
    @Volatile var slot = Slot<T>(null)
        private set

    fun clear() { slot = Slot(null) }

    /** Ny kørsel, der genbruger en færdig tabel. En gammel fejl følger ikke med. */
    fun renew(from: Slot<T> = slot) { slot = Slot(from.ready) }

    /** Kun worker-tråden. Null: bestillingen er forældet, eller tabellen kunne ikke indlæses. */
    fun get(from: Slot<T>, target: Int, load: () -> T?): T? {
        val ready = from.ready?.takeIf { it.first == target }
        return when {
            ready != null -> ready.second
            from !== slot || from.failed == target -> null
            else -> fill(from, target, load)
        }
    }

    private fun fill(into: Slot<T>, target: Int, load: () -> T?): T? {
        into.ready = null                 // to tabeller på én gang er 10 MB for meget på en lille telefon
        val t = load()
        if (t == null) into.failed = target else if (into === slot) into.ready = target to t
        return t
    }
}
