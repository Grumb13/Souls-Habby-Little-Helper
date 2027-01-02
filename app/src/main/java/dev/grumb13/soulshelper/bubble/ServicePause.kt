package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.PetMemory

// Pause, stop og oprydning: det, et værktøj har husket, og det, der skal slippes.

private val AWAKE = Any()
/** Så længe efter seneste tryk holdes skærmen tændt, mens et værktøj kører. */
private const val AWAKE_MS = 600_000L

/** Slukket skærm: ingen skærmbilleder, optagelse eller animationer. Værktøjet sættes på pause. */
internal fun HelperService.onSleep() {
    asleep = true
    val asking = heroAsk && tool == null
    cancelHeroAsk()
    if (asking) stopTool()
    pause()
    // Vinduesskiftet kan have sat pausen, før skærmen slukkede: alle huskede runder efterprøves bagefter.
    (sessions.pausedMemories() + kept).forEach { (it as? PetMemory)?.doubt() }
    sessions.observe(-1, null, false) // samme vindue efter oplåsning skal stadig genoptage pausen
    HeroCapture.stop()
    refreshVisibility()
}

/**
 * Skærmen er slukket, eller fladen er forladt: stop, men husk værktøjet og runden i fladens egen
 * pause-plads. Øvelsen og det rigtige spil deler aldrig pause, så en pause fra spillet ikke kan
 * genoptages i testbænken (og omvendt).
 */
internal fun HelperService.pause(slot: SessionController.Surface = sessions.surface) {
    val t = tool ?: (if (heroOld) ToolId.HERO else null) ?: return
    val mem = if (heroOld) kept else memory()
    val table = lucky.slot
    val at = SystemClock.elapsedRealtime()   // tæller også dvale
    stopTool()
    lucky.renew(table)                // Lucky Puzzle: et sekunds indlæsning; onTrimMemory slipper den
    sessions.pause(slot, SessionController.Paused(t.name, at, mem))
    Log.i(HelperService.TAG, "paused $t on $slot")
}

/** Brættet blev ikke fundet: stop, men lad Try again fortsætte med det, der var husket. */
internal fun HelperService.stopKeeping() { val mem = memory(); stopTool(); kept = mem }

/** Det, et værktøj har husket i runden, og som ikke kan aflæses igen. */
internal fun HelperService.memory(): Any? = tool?.takeIf {
    it == ToolId.COLLAGE || it == ToolId.LUCKY
} ?: pets ?: sweet ?: mimic ?: heroAnswer()

internal fun HelperService.heroAnswer(): HeroAnswer? {
    val st = heroLast?.takeIf {
        it.phase == HeroTracker.Phase.PICK || it.phase == HeroTracker.Phase.COVERED
    } ?: return null
    return heroTable?.let { HeroAnswer(st, it) }
}

/** Kaldes både ved onUnbind og onDestroy, og kan være før onServiceConnected: så findes prefs/wm ikke endnu. */
internal fun HelperService.tearDown() {
    if (HelperService.instance === this) HelperService.instance = null
    HeroCapture.stop()
    // Som stopTool: en optagelse/beregning på vej må ikke starte løkken igen bagefter.
    session++; capToken++
    tool = null; grid = null; busy = false; lucky.clear()
    toolSurface = SessionController.Surface.UNKNOWN; practice = false
    // Glem også fronten: forbindes den samme tjeneste igen, skal spillet tælle som nyt (ventende start).
    cancelHeroAsk(); sessions.clearAllPaused(); sessions.observe(-1, null, false); sessions.clearCapture()
    kept = null; heroBubbleY = -1
    pets = null
    petAt = null
    bingo = null
    bingoAt = null
    bingoRuns.cancel(); mimicRuns.cancel()
    bingoAsked = -1
    bingoAdvice = null
    bingoFailed = false
    mimic = null; mimicAt = null; mimicAsked = null; mimicAdvice = null
    sweet = null; sweetAt = null; sweetPictures = null; sweetShown = null
    sweetBase = null; sweetPlan = null
    snapAnim?.cancel(); snapAnim = null
    main.removeCallbacksAndMessages(null)
    runOnWorker { room.clear() }   // 10-25 MB; Android kan beholde tjenesten i hukommelsen
    if (screenRegistered) { runCatching { unregisterReceiver(screenReceiver) }; screenRegistered = false }
    if (hasPrefs) prefs.sp.unregisterOnSharedPreferenceChangeListener(this)
    if (hasWindows) removeOverlays()
}

internal fun HelperService.stopTool() {
    endHero()
    letSleep()
    val slot = toolSurface
    cancelHeroAsk()
    sessions.clearPaused(slot)
    sessions.clearCapture()
    kept = null; lucky.clear()
    stoppedByHand = false; heroOld = false; heroLast = null; heroTable = null
    toolSurface = SessionController.Surface.UNKNOWN; practice = false
    main.removeCallbacksAndMessages(START)
    session++
    capToken++                        // en optagelse på vej må ikke frigive busy for den næste
    tool = null; grid = null; decider = null; busy = false
    pets = null
    petAt = null
    bingo = null
    bingoAt = null
    bingoRuns.cancel(); mimicRuns.cancel()
    bingoAsked = -1
    bingoAdvice = null
    bingoFailed = false
    mimic = null; mimicAt = null; mimicAsked = null; mimicAdvice = null; mimicFailed = false; calibration.miss()
    sweet = null; sweetAt = null; sweetPictures = null; sweetShown = null
    sweetBase = null; sweetPlan = null
    main.removeCallbacksAndMessages(SCAN)
    main.removeCallbacksAndMessages(HERO_GUARD)
    marks?.clear(); hideHint(); placeHint()
    if (layer == null) setMode(BubbleView.Mode.IDLE)
    collage.toolStopped()
    runOnWorker { room.clear() }
}

/** Skærmen må ikke slukke midt i en runde. Uden tryk i [AWAKE_MS] gælder telefonens egen tid igen. */
internal fun HelperService.stayAwake(always: Boolean = false) {
    if (tool == null && !always) return
    marks?.keepScreenOn = true
    main.removeCallbacksAndMessages(AWAKE)
    main.postAtTime({ marks?.keepScreenOn = false }, AWAKE, SystemClock.uptimeMillis() + AWAKE_MS)
}

internal fun HelperService.letSleep() { main.removeCallbacksAndMessages(AWAKE); marks?.keepScreenOn = false }
