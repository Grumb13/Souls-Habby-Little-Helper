package dev.grumb13.soulshelper.game

/**
 * Hvad er der sket mellem det viste forslag og en ny aflæsning? Bruges til at vise et forventet
 * skridt med det samme i stedet for at vente på en ekstra bekræftende aflæsning.
 *
 * Et tryk i spillet ændrer ofte intet på brættet (et felt vælges til forhåndsvisning, Confirm før
 * blokken lander, reward-vinduet). Det fanges af, at aflæsningen er uændret. Ændrer den sig, er
 * kun tre skridt "forventede" og vises straks; alt andet skal ses to gange som før.
 */
object Transition {
    enum class Kind {
        /** Aktuel blok og Hold har byttet plads; brættet er det samme. */
        SWAP,
        /** Den tomme Hold er fyldt med den aktuelle blok, og en ny blok er kommet. */
        HOLD_FILLED,
        /** Den aktuelle blok eller Hold-blokken er lagt lovligt og præcis dens nye felter er vendt. */
        PLACED,
        /** Noget andet (animation midt i, fejlaflæsning, ny runde): bekræft med en ny aflæsning. */
        OTHER,
    }

    fun classify(old: Detector.Result, new: Detector.Result): Kind {
        val now = old.current
        val next = new.current
        return when {
            // Ukendt form eller manglende blok: ingen genvej.
            old.holdUnknown || new.holdUnknown -> Kind.OTHER
            now == null || next == null -> Kind.OTHER
            new.mask == old.mask -> sameBoard(old, new)
            new.mask and old.mask != old.mask -> Kind.OTHER   // et vendt felt kan ikke blive uvendt
            // En rigtig placering forbruger den aktuelle blok; spillet tegner en ny. Står der samme
            // form igen, er det som oftest den samme blok + en fejlaflæst flise (en glint), og så må
            // skridtet bekræftes som alt andet. En ægte placering med samme form koster blot 350 ms.
            next != now && placed(old, now, new) -> Kind.PLACED
            else -> Kind.OTHER
        }
    }

    private fun sameBoard(old: Detector.Result, new: Detector.Result): Kind = when {
        new.hold != old.current -> Kind.OTHER
        old.hold == null -> Kind.HOLD_FILLED
        new.current == old.hold -> Kind.SWAP
        else -> Kind.OTHER
    }

    /** Er den aktuelle blok lagt (Hold uændret), eller er der byttet og lagt (den gamle aktuelle i Hold)? */
    private fun placed(old: Detector.Result, now: Shape, new: Detector.Result): Boolean {
        val hold = old.hold
        return new.hold == hold && fits(old.mask, now, new.mask) ||
            hold != null && new.hold == now && fits(old.mask, hold, new.mask)
    }

    private fun fits(before: Int, shape: Shape, after: Int): Boolean {
        for (r in 0 until Board.N) for (c in 0 until Board.N)
            if (Board.isValid(before, shape, r, c) && Board.place(before, shape, r, c) == after) return true
        return false
    }
}
