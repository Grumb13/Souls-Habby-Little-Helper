package dev.grumb13.soulshelper.game

/**
 * Trinnene i [ScanDecider.onReading]: én navngiven funktion pr. regel i beskrivelsen af
 * [ScanDecider], kaldt i samme rækkefølge som før. Al tilstand ligger stadig i [ScanDecider].
 */
internal class ScanFlow(private val d: ScanDecider) {

    /** Brættet kunne ikke ses (res == null): skjul efter [ScanDecider.HIDE_AFTER] læsninger. */
    fun covered(now: Long): ScanDecider.Step {
        if (d.coveredRuns++ == 0) d.coveredSince = now
        d.pendingKey = null; d.changes = 0; d.blockRuns = 0; d.lastKey = null
        val hideNow = d.coveredRuns == ScanDecider.HIDE_AFTER && (!d.hidden || d.preview.waitShown)
        return if (hideNow) d.hide(ScanDecider.Reason.COVERED, d.coveredDelay(now))
            else ScanDecider.Step.Keep(d.coveredDelay(now))
    }

    /** En aflæsning med bræt (res != null): nøglen huskes, og blok-boksen afgør vejen. */
    fun reading(res: Detector.Result, sug: Suggestion?, now: Long): ScanDecider.Step {
        d.coveredRuns = 0
        val key = d.keyOf(res)
        val same = key == d.lastKey
        d.lastKey = key
        d.preview.note(res.isPreview, now)
        if (res.current == null) return withoutBlock(res, sug, now, same)
        d.blockRuns = 0
        return if (sug == null) ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
            else withBlock(res, sug, now, same, key)
    }

    /** Blok-boksen kan ikke læses (res.current == null). */
    private fun withoutBlock(res: Detector.Result, sug: Suggestion?, now: Long, same: Boolean): ScanDecider.Step {
        if (res.isPreview || d.preview.recent(now)) return d.preview.step(res, now)
        d.pendingKey = null; d.changes = 0
        // Tomt bræt: ny runde eller nyt event. Det gamle forslag passer ikke længere.
        // NoBlock-kortet hører til dette bræt og må blive stående.
        val somethingShown = !d.hidden || d.preview.waitShown
        val noBlockCard = d.shownSug == Suggestion.NoBlock && d.shownRes?.mask == 0
        val emptyHide = res.mask == 0 && somethingShown && !noBlockCard
        if (!emptyHide) d.blockRuns++
        // Felterne er vendt, men næste blok er ikke kommet: det gamle forslag peger på vendte felter.
        val turnsHide = d.blockRuns == ScanDecider.HIDE_AFTER && !d.hidden && d.shownRes?.mask != res.mask
        return if (emptyHide || turnsHide) d.hide(ScanDecider.Reason.STALE, ScanDecider.CONFIRM_MS)
        else if (d.blockRuns <= ScanDecider.WAIT_RUNS) ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
        else noBlock(res, sug, now, same)
    }

    /** Blok-boksen kan læses: vis, behold eller bekræft forslaget. */
    private fun withBlock(
        res: Detector.Result,
        sug: Suggestion,
        now: Long,
        same: Boolean,
        key: String,
    ): ScanDecider.Step {
        if (d.hidden && key == d.shownKey) return showHidden(res, sug, now, same)
        val old = d.shownRes
        val kind = if (key != d.shownKey && old != null) Transition.classify(old, res) else Transition.Kind.OTHER
        return when {
            key == d.shownKey -> keepShownBoard(res, sug, now)
            // Et forventet skridt vises straks — men aldrig Done, og aldrig når blok-boksen er ulæselig.
            kind != Transition.Kind.OTHER && sug != Suggestion.Done -> {
                d.pendingKey = null; d.changes = 0
                d.show(res, sug, ScanDecider.CONFIRM_MS)
            }
            else -> awaitConfirm(res, sug, now, same, key)
        }
    }

    /** Brættet var skjult, men er det samme som det viste forslag: vis det igen. */
    private fun showHidden(res: Detector.Result, sug: Suggestion, now: Long, same: Boolean): ScanDecider.Step {
        // Efter en forhåndsvisning (Cancel) er brættet allerede bekræftet én gang.
        if (sug == Suggestion.Done && !same && !d.preview.shown) return ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
        if (d.pendingKey != null && now - d.pendingAt > d.ttl) { d.pendingKey = null; d.changes = 0 }
        // En anden nøgle venter: vis det kendte bræt igen, men bliv ved at kigge tæt.
        return if (d.pendingKey != null) d.show(res, sug, ScanDecider.CONFIRM_MS) else d.show(res, sug)
    }

    /** Brættet er det samme som det viste forslag (fx efter Cancel af en forhåndsvisning). */
    private fun keepShownBoard(res: Detector.Result, sug: Suggestion, now: Long): ScanDecider.Step {
        // Cancel: samme bræt som før forhåndsvisningen; vis forslaget på kortet igen.
        if (d.preview.shown) {
            d.pendingKey = null; d.changes = 0
            return d.show(res, sug, ScanDecider.CONFIRM_MS)
        }
        if (d.pendingKey != null && now - d.pendingAt > d.ttl) { d.pendingKey = null; d.changes = 0 }
        if (d.pendingKey == null) d.changes = 0
        // En anden nøgle venter stadig: bliv ved at kigge tæt, så A/B/A/B ikke låser fast i A.
        return if (d.pendingKey != null || now - d.lastTouch < ScanDecider.TOUCH_WINDOW_MS)
            ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
        else ScanDecider.Step.Keep(d.idleDelay(sug))
    }

    /** Ny nøgle: vent på to ens læsninger, eller vis "vent" når læsningen bliver ved med at skifte. */
    private fun awaitConfirm(
        res: Detector.Result,
        sug: Suggestion,
        now: Long,
        same: Boolean,
        key: String,
    ): ScanDecider.Step {
        if (d.pendingKey == key && now - d.pendingAt <= d.ttl) return confirmDone(res, sug, now, same)
        d.pendingKey = key; d.pendingAt = now
        return if (++d.changes > ScanDecider.MAX_RUNS) settle()
        else if (!d.hidden) d.hide(ScanDecider.Reason.STALE, ScanDecider.CONFIRM_MS)
        else ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
    }

    /** Læsningen bliver ved med at skifte: ryd det gamle og vis "vent". */
    private fun settle(): ScanDecider.Step {
        // Læsningen bliver ved med at skifte: ryd det gamle, vis "vent", behold [shownRes]
        // som udgangspunkt for Transition, og kig igen om [CONFIRM_MS].
        d.pendingKey = null
        d.changes = 0
        d.shownKey = null
        d.shownSug = null
        d.hidden = true
        d.preview.waitShown = true
        d.preview.shown = false
        return ScanDecider.Step.Settle(ScanDecider.CONFIRM_MS)
    }

    /** Samme nøgle ventede allerede: to ens læsninger er nok til et forslag, ikke til Done. */
    private fun confirmDone(res: Detector.Result, sug: Suggestion, now: Long, same: Boolean): ScanDecider.Step {
        // Set to gange, men med noget andet imellem: nok til et forslag, ikke til Done.
        if (sug == Suggestion.Done && !same) {
            d.pendingAt = now
            return ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
        }
        d.pendingKey = null; d.changes = 0
        return d.show(res, sug)
    }

    /**
     * Blok-boksen har været tom i mere end [ScanDecider.WAIT_RUNS] læsninger uden forhåndsvisning. Under målet:
     * sig "venter på næste blok". Ser målet nået ud, siges det samme og ikke Done: det kan være en
     * forhåndsvisning, der læses som vendte felter. Undtagelsen er et helt fuldt bræt (fx efter
     * Flip All): der kommer ingen næste blok at vente på, så det er Done (to ens læsninger i træk).
     */
    private fun noBlock(res: Detector.Result, sug: Suggestion?, now: Long, same: Boolean): ScanDecider.Step {
        val delay = if (now - d.lastTouch < ScanDecider.TOUCH_WINDOW_MS) ScanDecider.CONFIRM_MS
            else ScanDecider.PREVIEW_MS
        if (sug == null) return ScanDecider.Step.Keep(delay)
        // Samme forslag står allerede på kortet.
        val unchanged = !d.hidden && !d.preview.shown && d.shownKey == d.keyOf(res)
        val done = sug == Suggestion.Done && Board.count(res.mask) == Board.CELLS
        return when {
            unchanged -> ScanDecider.Step.Keep(delay)
            done -> if (same) d.show(res, sug) else ScanDecider.Step.Keep(ScanDecider.CONFIRM_MS)
            else -> d.show(res, Suggestion.NoBlock, delay)
        }
    }
}
