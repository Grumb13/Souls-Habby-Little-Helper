package dev.grumb13.soulshelper.bubble

import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.SavedGrid

// Værktøjernes start: tjek, nulstil, kør.

/** Så længe ledes der efter pladen, før spilleren bliver spurgt, om den er åben. */
private const val STILL_LOOKING_MS = 8_000L
private const val COVERED_SLOW_RUNS = 8
private const val COVERED_QUIET_RUNS = 20
private const val COVERED_MAX_DELAY_MS = 4000L

internal fun HelperService.startTool(t: ToolId) {
    if (!canStart()) return
    // Et manuelt valg afløser kun en bestilling, som hører til denne flade.
    if (PendingStart.peek(sessions.surface) != null) PendingStart.clear()
    if (t == ToolId.COLLAGE && kept != ToolId.COLLAGE) {
        sessions.clearPaused(sessions.surface)
        stopTool()
        collage.stopped()             // et "tag om" fra et ark uden kørende værktøj må ikke følge med ind
        collage.openStart()
    } else begin(t)
}

/** En anden app er kun et gyldigt mål, når spilleren selv har slået "kun over Souls" fra. */
private fun HelperService.canStart() = prefs.bubbleOn && !asleep &&
    sessions.allowed(prefs.onlySouls) && sessions.beginCapture(prefs.onlySouls)

private fun HelperService.begin(t: ToolId) {
    val mem = kept
    kept = null
    cancelHeroAsk(); stoppedByHand = false; heroOld = false; heroLast = null; heroTable = null
    sessions.clearPaused(sessions.surface)
    main.removeCallbacksAndMessages(START)
    if (t != ToolId.HERO) endHero()
    if (t == ToolId.LUCKY) lucky.renew() else lucky.clear()
    session++; capToken++; busy = false   // som stopTool: en gammel optagelse ejer intet længere
    main.removeCallbacksAndMessages(SCAN)
    main.removeCallbacksAndMessages(HERO_GUARD)
    tool = t; toolSurface = sessions.surface; practice = toolSurface == SessionController.Surface.PRACTICE
    // Øvelsen må hverken læse eller skrive spillets kalibrering; den måler altid selv forfra.
    saved = if (practice) null else prefs.savedGrid(t)
    forgetBoards()
    marks?.clear()
    if (t != ToolId.COLLAGE) collage.toolStopped()   // et andet værktøj tager over midt i en collage
    bubble?.setBadge(Content.tools.first { it.tool == t })
    setMode(BubbleView.Mode.BUSY)
    stayAwake()
    runTool(t, mem)
}

/** Det, værktøjerne huskede om deres plader. */
private fun HelperService.forgetBoards() {
    grid = null; decider = null; touchAt = 0L; failures = 0
    pets = null; petAt = null
    bingo = null; bingoAt = null; bingoAsked = -1; bingoAdvice = null; bingoFailed = false
    mimic = null; mimicAt = null; mimicAsked = null; mimicAdvice = null; mimicFailed = false
    calibration.miss()
    sweet = null; sweetAt = null; sweetPictures = null; sweetShown = null
    sweetBase = null; sweetPlan = null
}

private fun HelperService.runTool(t: ToolId, mem: Any?) {
    when (t) {
        ToolId.LUCKY -> startLucky(mem)
        ToolId.PETS -> startPets(mem)
        ToolId.BINGO -> startBingo()
        ToolId.MIMIC -> startMimic(mem)
        ToolId.SWEET -> startSweet(mem)
        ToolId.HERO -> startHero()
        ToolId.COLLAGE -> { hideHint(); setMode(BubbleView.Mode.ACTIVE); collage.started() }
    }
}

internal fun HelperService.save(t: ToolId, at: SavedGrid) {
    // Øvelsen har sin egen kalibrering og må aldrig overskrive spillets.
    if (practice || toolSurface == SessionController.Surface.PRACTICE) return
    prefs.setSavedGrid(t, at)
}

/** Findes pladen ikke med det samme, er den nok ikke åben: sig det, længe før vi giver op. */
internal fun HelperService.stillLooking(label: String, sub: String, missing: () -> Boolean) {
    val s = session
    main.postDelayed({
        if (s == session && failures < CapturePolicy.TELL_AFTER && missing())
            showHint("spin", label, "Still looking. Is the board open?", sub)
    }, STILL_LOOKING_MS)
}

/** Pladen er dækket (popup, en anden skærm): led sjældnere og sjældnere. Et tryk sætter farten op igen. */
internal fun HelperService.coveredEvery(runs: Int): Long = when {
    runs < COVERED_SLOW_RUNS -> PET_MS
    runs < COVERED_QUIET_RUNS -> PET_QUIET_MS
    else -> COVERED_MAX_DELAY_MS
}
