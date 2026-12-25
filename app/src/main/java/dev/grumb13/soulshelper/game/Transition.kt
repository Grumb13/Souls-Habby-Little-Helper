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
        // Ukendt form eller manglende blok: ingen genvej.
        if (old.holdUnknown || new.holdUnknown || old.current == null || new.current == null) return Kind.OTHER
        if (new.mask == old.mask) {
            if (old.hold != null && new.current == old.hold && new.hold == old.current) return Kind.SWAP
            if (old.hold == null && new.hold == old.current) return Kind.HOLD_FILLED
            return Kind.OTHER
        }
        if (new.mask and old.mask != old.mask) return Kind.OTHER   // et vendt felt kan ikke blive uvendt
        val tries = buildList {
            add(old.current to old.hold)                            // aktuel lagt, Hold uændret
            if (old.hold != null) add(old.hold to old.current)      // byttet og lagt: den gamle aktuelle i Hold
        }
        var matched = false
        for ((shape, holdAfter) in tries) {
            if (new.hold != holdAfter) continue
            for (r in 0 until Board.N) for (c in 0 until Board.N)
                if (Board.isValid(old.mask, shape, r, c) && Board.place(old.mask, shape, r, c) == new.mask) matched = true
        }
        // En rigtig placering forbruger den aktuelle blok; spillet tegner en ny. Står der samme
        // form igen, er det som oftest den samme blok + en fejlaflæst flise (en glint), og så må
        // skridtet bekræftes som alt andet. En ægte placering med samme form koster blot 350 ms.
        return if (matched && new.current != old.current) Kind.PLACED else Kind.OTHER
    }
}
