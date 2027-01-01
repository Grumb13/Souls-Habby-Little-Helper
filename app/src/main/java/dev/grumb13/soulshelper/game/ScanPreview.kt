package dev.grumb13.soulshelper.game

/**
 * Tilstanden og kort-skiftet for spillets forhåndsvisning under scanningen. Ejer sine egne felter
 * ([shown], [waitShown]) og tidspunktet for sidste forhåndsvisning; [ScanDecider] tildeler dem
 * samme sted i forløbet som før.
 */
internal class ScanPreview(private val d: ScanDecider) {
    /** Kortet viser "Preview open" i stedet for forslaget (markeringerne står). */
    var shown = false
    /** "Vent"-kortet står på skærmen, selv om intet forslag gør ([ScanDecider.hidden]); det skal også kunne skjules. */
    var waitShown = false
    private var lastAt = ScanDecider.NO_TOUCH

    /** Nulstil alt (ny runde eller [ScanDecider.reset]). */
    fun reset() {
        lastAt = ScanDecider.NO_TOUCH
        shown = false
        waitShown = false
    }

    /** En aflæsning med forhåndsvisning i sig selv huskes til [ScanDecider.PREVIEW_MEMORY_MS]. */
    fun note(isPreview: Boolean, now: Long) {
        if (isPreview) lastAt = now
    }

    /** Var en forhåndsvisning lige her (inden for [ScanDecider.PREVIEW_MEMORY_MS])? */
    fun recent(now: Long): Boolean = now - lastAt < ScanDecider.PREVIEW_MEMORY_MS

    /**
     * Forhåndsvisning (eller tomme blok-bokse lige efter en): behold forslaget, men skan tæt lige
     * efter et tryk i stedet for at vente [ScanDecider.PREVIEW_MS]. Kortet skiftes én gang, og kun
     * når forhåndsvisningen ses i dette billede.
     */
    fun step(res: Detector.Result, now: Long): ScanDecider.Step {
        d.blockRuns = 0
        val recentTouch = now - d.lastTouch < ScanDecider.TOUCH_WINDOW_MS
        val delay = if (recentTouch) ScanDecider.CONFIRM_MS else ScanDecider.PREVIEW_MS
        // Kortet skiftes én gang, og kun når forhåndsvisningen ses i dette billede.
        val s = d.shownSug
        val preview = res.isPreview
        val noBoard = s == null && d.shownRes == null
        return when {
            preview && s != null && d.shownKey != null -> known(s, delay)
            preview && noBoard && !shown -> {
                // Værktøjet er startet midt i en forhåndsvisning: brættet kan først læses bagefter.
                shown = true
                ScanDecider.Step.Preview(null, delay)
            }
            preview && waitShown -> d.hide(ScanDecider.Reason.STALE, delay)
            else -> ScanDecider.Step.Keep(delay)
        }
    }

    /** Forslaget er kendt: vis forhåndsvisningen, også når et notifikationskort har skjult det. */
    private fun known(s: Suggestion, delay: Long): ScanDecider.Step = when {
        !d.hidden && !shown -> {
            shown = true
            ScanDecider.Step.Preview(s, delay)
        }
        d.hidden && d.covered -> {
            // En notifikation skjulte forslaget, mens forhåndsvisningen var åben: det er stadig det samme bræt.
            d.hidden = false
            shown = true
            ScanDecider.Step.Preview(s, delay, s)
        }
        waitShown -> d.hide(ScanDecider.Reason.STALE, delay)
        else -> ScanDecider.Step.Keep(delay)
    }
}
