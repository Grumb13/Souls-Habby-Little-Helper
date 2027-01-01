package dev.grumb13.soulshelper.game

/**
 * Beslutningslogikken for scanningsløkken, udtrukket fra HelperService.onReading, så den kan
 * testes på JVM'en uden Android. Ren tilstandsmaskine: [onReading] får en aflæsning og et
 * forslag (begge null når brættet ikke kan ses) og tiden [now], og returnerer hvad der skal ske
 * på skærmen nu og hvornår næste skanning skal køre.
 *
 * Reglerne, i rækkefølge:
 * 1. Brættet væk: skjul efter [HIDE_AFTER] læsninger; tæt kadence mens det er nyt.
 * 2. Forhåndsvisning (eller tomme blok-bokse lige efter en forhåndsvisning): behold forslaget,
 *    men skan tæt lige efter et tryk i stedet for at vente [PREVIEW_MS]. Kortet siger kun
 *    "forhåndsvisning", når den faktisk ses: et Hold-byt tømmer også blok-boksene et øjeblik.
 *    Tomme blok-bokse længere end [WAIT_RUNS] læsninger: "venter på næste blok", rolig kadence.
 * 3. Tomt bræt (ny runde): skjul det gamle forslag straks.
 * 4. Uændret bræt: behold forslaget; hurtig kadence i [TOUCH_WINDOW_MS] efter tryk. Var det
 *    skjult (fx efter et nyt bræt), vises det igen med det samme.
 * 5. Forventede skridt (byt/Hold fyldt/placering): vis straks — undtagen [Suggestion.Done], som
 *    altid skal bekræftes af to ens læsninger — og aldrig når blok-boksen er ulæselig.
 * 6. Alt andet: skjul det gamle forslag straks og vis det nye efter to ens læsninger
 *    ([CONFIRM_MS] fra hinanden). Skifter læsningen hele tiden (mere end [MAX_RUNS] forskellige
 *    nøgler), vis "vent" og fortsæt med tæt kadence; den sidst accepterede aflæsning huskes som
 *    udgangspunkt for [Transition].
 *
 * Vigtigt: en læsning, der falder tilbage til det viste bræt, må ikke slette beviset for en
 * anden, ventende nøgle (A/B/A/B må ikke låse loopet fast i A).
 */
class ScanDecider(private val target: Int, shotGap: Long = 335L) {

    /** Android 11 giver kun ét billede i sekundet, så den samme nøgle ses sjældnere igen. */
    private val ttl = maxOf(PENDING_TTL_MS, 4 * shotGap)


    enum class Reason {
        /** Brættet kunne ikke ses (popup, animation, andet app-vindue). */
        COVERED,
        /** Det viste forslag passer ikke længere til det, der er på skærmen. */
        STALE,
    }

    sealed interface Step {
        val delayMs: Long
        /** Vis forslaget (opdaterer markeringer og kort). */
        data class Show(val res: Detector.Result, val sug: Suggestion, override val delayMs: Long) : Step
        /** Behold skærmen som den er. */
        data class Keep(override val delayMs: Long) : Step
        /** Ryd markeringer og skjul kortet; [reason] afgør logteksten. */
        data class Hide(val reason: Reason, override val delayMs: Long) : Step
        /** Ryd markeringer og vis "Waiting for the board to settle". */
        data class Settle(override val delayMs: Long) : Step
        /**
         * Spillets forhåndsvisning er åben: markeringerne bliver stående. [sug] er det viste forslag (afgør teksten); null, hvis brættet
         * endnu ikke er læst. [again]: forslaget blev skjult af noget, der lå over brættet, og skal tegnes igen.
         */
        data class Preview(val sug: Suggestion?, override val delayMs: Long, val again: Suggestion? = null) : Step
    }

    /** Nøglen for det viste forslag (null = intet forslag). */
    var shownKey: String? = null; private set
    /** Den accepterede aflæsning bag [shownKey], eller den sidst accepterede før "vent" (til Transition). */
    var shownRes: Detector.Result? = null; private set
    /** En anden nøgle, der mangler én bekræftende læsning. */
    var pendingKey: String? = null; private set
    /** Aflæsninger i træk med ulæselig/ingen blok-boks (uden forhåndsvisning). */
    var blockRuns = 0; private set
    /** "Dækket" i træk (efter nogle stykker: kalibrér igen i HelperService). */
    var coveredRuns = 0; private set
    /** Intet forslag er på skærmen lige nu. */
    var hidden = false; private set
    /** Forslaget er skjult, fordi noget lå over brættet, ikke fordi brættet ændrede sig. */
    private var covered = false
    /** Ubekræftede ændringer i træk (nøgler, der ikke blev bekræftet). */
    var changes = 0; private set
    var lastTouch = NO_TOUCH; private set

    private var pendingAt = 0L
    private var coveredSince = 0L
    private var lastPreviewAt = NO_TOUCH
    /** Kortet viser "Preview open" i stedet for forslaget (markeringerne står). */
    private var previewShown = false
    /** Forslaget bag [shownKey]. */
    private var shownSug: Suggestion? = null
    /** "Vent"-kortet står på skærmen, selv om intet forslag gør ([hidden]); det skal også kunne skjules. */
    private var waitShown = false
    /** Nøglen fra forrige læsning (null når brættet ikke kunne ses): Done kræver to ens i træk. */
    private var lastKey: String? = null

    fun reset() {
        shownKey = null; shownRes = null; pendingKey = null; pendingAt = 0
        blockRuns = 0; coveredRuns = 0; coveredSince = 0; hidden = false; covered = false; changes = 0
        lastTouch = NO_TOUCH; lastPreviewAt = NO_TOUCH; previewShown = false
        shownSug = null; waitShown = false; lastKey = null
    }

    /** Spilleren rørte skærmen: kig tæt på i [TOUCH_WINDOW_MS]; en ventende nøgle skal ses igen. */
    fun onTouch(now: Long) {
        lastTouch = now; pendingKey = null; changes = 0
    }

    fun onReading(res: Detector.Result?, sug: Suggestion?, now: Long): Step {
        if (res == null) {
            if (coveredRuns++ == 0) coveredSince = now
            pendingKey = null; changes = 0; blockRuns = 0; lastKey = null
            if (coveredRuns == HIDE_AFTER && (!hidden || waitShown)) return hide(Reason.COVERED, coveredDelay(now))
            return Step.Keep(coveredDelay(now))
        }
        coveredRuns = 0
        val key = "$target ${res.key}"
        val same = key == lastKey
        lastKey = key
        if (res.isPreview) lastPreviewAt = now

        if (res.current == null) {
            val preview = res.isPreview || now - lastPreviewAt < PREVIEW_MEMORY_MS
            if (preview) {
                blockRuns = 0
                val recent = now - lastTouch < TOUCH_WINDOW_MS
                val delay = if (recent) CONFIRM_MS else PREVIEW_MS
                // Kortet skiftes én gang, og kun når forhåndsvisningen ses i dette billede.
                val s = shownSug
                if (res.isPreview && s != null && shownKey != null && !hidden && !previewShown) { previewShown = true; return Step.Preview(s, delay) }
                // En notifikation skjulte forslaget, mens forhåndsvisningen var åben: det er stadig det samme bræt.
                if (res.isPreview && s != null && shownKey != null && hidden && covered) { hidden = false; previewShown = true; return Step.Preview(s, delay, s) }
                // Værktøjet er startet midt i en forhåndsvisning: brættet kan først læses bagefter.
                if (res.isPreview && s == null && shownRes == null && !previewShown) { previewShown = true; return Step.Preview(null, delay) }
                if (res.isPreview && waitShown) return hide(Reason.STALE, delay)
                return Step.Keep(delay)
            }
            pendingKey = null; changes = 0
            if (res.mask == 0) {
                // Tomt bræt: ny runde eller nyt event. Det gamle forslag passer ikke længere.
                // NoBlock-kortet hører til dette bræt og må blive stående.
                if ((!hidden || waitShown) && !(shownSug == Suggestion.NoBlock && shownRes?.mask == 0)) return hide(Reason.STALE, CONFIRM_MS)
            }
            blockRuns++
            // Felterne er vendt, men næste blok er ikke kommet: det gamle forslag peger på vendte felter.
            if (blockRuns == HIDE_AFTER && !hidden && shownRes?.mask != res.mask) return hide(Reason.STALE, CONFIRM_MS)
            if (blockRuns <= WAIT_RUNS) return Step.Keep(CONFIRM_MS)
            return noBlock(res, sug, now, same)
        }
        blockRuns = 0

        if (sug == null) return Step.Keep(CONFIRM_MS)

        if (hidden && key == shownKey) {
            // Efter en forhåndsvisning (Cancel) er brættet allerede bekræftet én gang.
            if (sug == Suggestion.Done && !same && !previewShown) return Step.Keep(CONFIRM_MS)
            if (pendingKey != null && now - pendingAt > ttl) { pendingKey = null; changes = 0 }
            if (pendingKey != null) {
                // En anden nøgle venter: vis det kendte bræt igen, men bliv ved at kigge tæt.
                return show(res, sug, CONFIRM_MS)
            }
            return show(res, sug)
        }
        val old = shownRes
        val step = if (key != shownKey && old != null) Transition.classify(old, res) else Transition.Kind.OTHER
        if (key == shownKey) {
            // Cancel: samme bræt som før forhåndsvisningen; vis forslaget på kortet igen.
            if (previewShown) { pendingKey = null; changes = 0; return show(res, sug, CONFIRM_MS) }
            if (pendingKey != null && now - pendingAt > ttl) { pendingKey = null; changes = 0 }
            if (pendingKey == null) changes = 0
            // En anden nøgle venter stadig: bliv ved at kigge tæt, så A/B/A/B ikke låser fast i A.
            if (pendingKey != null || now - lastTouch < TOUCH_WINDOW_MS) return Step.Keep(CONFIRM_MS)
            return Step.Keep(idleDelay(sug))
        }
        // Et forventet skridt vises straks — men aldrig Done, og aldrig når blok-boksen er ulæselig.
        if (step != Transition.Kind.OTHER && sug != Suggestion.Done) {
            pendingKey = null; changes = 0
            return show(res, sug, CONFIRM_MS)
        }
        if (pendingKey != key || now - pendingAt > ttl) {
            pendingKey = key; pendingAt = now
            if (++changes > MAX_RUNS) {
                // Læsningen bliver ved med at skifte: ryd det gamle, vis "vent", behold [shownRes]
                // som udgangspunkt for Transition, og kig igen om [CONFIRM_MS].
                pendingKey = null; changes = 0; shownKey = null; shownSug = null; hidden = true; waitShown = true; previewShown = false
                return Step.Settle(CONFIRM_MS)
            }
            if (!hidden) return hide(Reason.STALE, CONFIRM_MS)
            return Step.Keep(CONFIRM_MS)
        }
        // Set to gange, men med noget andet imellem: nok til et forslag, ikke til Done.
        if (sug == Suggestion.Done && !same) { pendingAt = now; return Step.Keep(CONFIRM_MS) }
        pendingKey = null; changes = 0
        return show(res, sug)
    }

    /**
     * Blok-boksen har været tom i mere end [WAIT_RUNS] læsninger uden forhåndsvisning. Under målet:
     * sig "venter på næste blok". Ser målet nået ud, siges det samme og ikke Done: det kan være en
     * forhåndsvisning, der læses som vendte felter. Undtagelsen er et helt fuldt bræt (fx efter
     * Flip All): der kommer ingen næste blok at vente på, så det er Done (to ens læsninger i træk).
     */
    private fun noBlock(res: Detector.Result, sug: Suggestion?, now: Long, same: Boolean): Step {
        val delay = if (now - lastTouch < TOUCH_WINDOW_MS) CONFIRM_MS else PREVIEW_MS
        if (sug == null || (!hidden && !previewShown && shownKey == "$target ${res.key}")) return Step.Keep(delay)
        if (sug == Suggestion.Done && Board.count(res.mask) == Board.CELLS)
            return if (same) show(res, sug) else Step.Keep(CONFIRM_MS)
        return show(res, Suggestion.NoBlock, delay)
    }

    private fun hide(reason: Reason, delay: Long): Step {
        hidden = true; waitShown = false; previewShown = false; covered = reason == Reason.COVERED
        return Step.Hide(reason, delay)
    }

    private fun show(res: Detector.Result, sug: Suggestion, delay: Long = idleDelay(sug)): Step {
        hidden = false; previewShown = false; waitShown = false
        shownKey = "$target ${res.key}"; shownRes = res; shownSug = sug
        return Step.Show(res, sug, delay)
    }

    private fun idleDelay(sug: Suggestion): Long = if (sug == Suggestion.Done) DONE_MS else IDLE_MS

    private fun coveredDelay(now: Long): Long {
        val away = now - coveredSince
        return when {
            coveredRuns < WAIT_RUNS -> CONFIRM_MS
            away < AWAY_AFTER_MS -> IDLE_MS
            else -> AWAY_MS
        }
    }

    companion object {
        /** Efter et tryk: spillet skal nå at reagere (tryk-ned meldes, før fingeren slipper). */
        const val AFTER_TOUCH_MS = 150L
        /** Næste scanning, mens noget ændrer sig (lige over Androids grænse på ca. 3 billeder/s). */
        const val CONFIRM_MS = 350L
        /** Så mange hurtige aflæsninger med tomme blok-bokse eller dækket bræt, før vi skruer ned. */
        const val WAIT_RUNS = 8
        /** Brættet væk så mange aflæsninger i træk: skjul forslaget. */
        const val HIDE_AFTER = 3
        /** Brættet væk så længe: kig kun hvert [AWAY_MS]. */
        const val AWAY_AFTER_MS = 60_000L
        const val AWAY_MS = 5000L
        /** Mens forhåndsvisningen står (og intet tryk er nyligt). */
        const val PREVIEW_MS = 1000L
        /** Så længe efter et tryk scannes der hurtigt, selv om intet har ændret sig endnu. */
        const val TOUCH_WINDOW_MS = 2000L
        /** En forhåndsvisning, der ikke blev genkendt i et enkelt billede, huskes så længe. */
        const val PREVIEW_MEMORY_MS = 2000L
        /** Højst så mange ubekræftede ændringer i træk, før vi viser "vent". */
        const val MAX_RUNS = 4
        /** En ventende nøgle, der ikke er set så længe, er opgivet. */
        const val PENDING_TTL_MS = 2000L
        /** Sikkerhedsnet ved nået mål: spillet kan selv gå videre til næste runde. */
        const val DONE_MS = 4000L
        /** Sikkerhedsnet-scanning, når brættet står stille. */
        const val IDLE_MS = 2000L
        /** Ingen tidligere berøring (før tiden starter). */
        const val NO_TOUCH = Long.MIN_VALUE / 4
    }
}
