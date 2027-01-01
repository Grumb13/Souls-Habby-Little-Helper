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
    internal val ttl = maxOf(PENDING_TTL_MS, TTL_SHOT_FACTOR * shotGap)

    /** Forhåndsvisningen og "vent"-kortet; ejer sine egne felter, tildeles samme sted som før. */
    internal val preview = ScanPreview(this)
    /** Trinnene i [onReading], i samme rækkefølge som reglerne ovenfor. */
    private val flow = ScanFlow(this)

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
         * Spillets forhåndsvisning er åben: markeringerne bliver stående. [sug] er det viste forslag (afgør teksten);
         * null, hvis brættet
         * endnu ikke er læst. [again]: forslaget blev skjult af noget, der lå over brættet, og skal tegnes igen.
         */
        data class Preview(val sug: Suggestion?, override val delayMs: Long, val again: Suggestion? = null) : Step
    }

    /** Nøglen for det viste forslag (null = intet forslag). */
    var shownKey: String? = null; internal set
    /** Den accepterede aflæsning bag [shownKey], eller den sidst accepterede før "vent" (til Transition). */
    var shownRes: Detector.Result? = null; internal set
    /** En anden nøgle, der mangler én bekræftende læsning. */
    var pendingKey: String? = null; internal set
    /** Aflæsninger i træk med ulæselig/ingen blok-boks (uden forhåndsvisning). */
    var blockRuns = 0; internal set
    /** "Dækket" i træk (efter nogle stykker: kalibrér igen i HelperService). */
    var coveredRuns = 0; internal set
    /** Intet forslag er på skærmen lige nu. */
    var hidden = false; internal set
    /** Forslaget er skjult, fordi noget lå over brættet, ikke fordi brættet ændrede sig. */
    internal var covered = false
    /** Ubekræftede ændringer i træk (nøgler, der ikke blev bekræftet). */
    var changes = 0; internal set
    var lastTouch = NO_TOUCH; internal set

    internal var pendingAt = 0L
    internal var coveredSince = 0L
    /** Forslaget bag [shownKey]. */
    internal var shownSug: Suggestion? = null
    /** Nøglen fra forrige læsning (null når brættet ikke kunne ses): Done kræver to ens i træk. */
    internal var lastKey: String? = null

    fun reset() {
        shownKey = null; shownRes = null; pendingKey = null; pendingAt = 0
        blockRuns = 0; coveredRuns = 0; coveredSince = 0; hidden = false; covered = false; changes = 0
        lastTouch = NO_TOUCH
        preview.reset()
        shownSug = null; lastKey = null
    }

    /** Spilleren rørte skærmen: kig tæt på i [TOUCH_WINDOW_MS]; en ventende nøgle skal ses igen. */
    fun onTouch(now: Long) {
        lastTouch = now; pendingKey = null; changes = 0
    }

    fun onReading(res: Detector.Result?, sug: Suggestion?, now: Long): Step =
        if (res == null) flow.covered(now) else flow.reading(res, sug, now)

    /** Nøglen for en aflæsning: målet og brættets egen nøgle. */
    internal fun keyOf(res: Detector.Result) = "$target ${res.key}"

    internal fun hide(reason: Reason, delay: Long): Step {
        hidden = true; preview.waitShown = false; preview.shown = false; covered = reason == Reason.COVERED
        return Step.Hide(reason, delay)
    }

    internal fun show(res: Detector.Result, sug: Suggestion, delay: Long = idleDelay(sug)): Step {
        hidden = false; preview.shown = false; preview.waitShown = false
        shownKey = keyOf(res); shownRes = res; shownSug = sug
        return Step.Show(res, sug, delay)
    }

    internal fun idleDelay(sug: Suggestion): Long = if (sug == Suggestion.Done) DONE_MS else IDLE_MS

    internal fun coveredDelay(now: Long): Long {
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
        private const val TTL_SHOT_FACTOR = 4
        /** Sikkerhedsnet ved nået mål: spillet kan selv gå videre til næste runde. */
        const val DONE_MS = 4000L
        /** Sikkerhedsnet-scanning, når brættet står stille. */
        const val IDLE_MS = 2000L
        /** Ingen tidligere berøring (før tiden starter). */
        const val NO_TOUCH = Long.MIN_VALUE / 4
    }
}
