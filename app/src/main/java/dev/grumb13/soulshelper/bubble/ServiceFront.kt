package dev.grumb13.soulshelper.bubble

import android.app.KeyguardManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import dev.grumb13.soulshelper.TestBenchActivity
import dev.grumb13.soulshelper.ToolId

// Hvad der er i front: spillet, øvelsen eller en anden app, og hvad det betyder for værktøjet.

/** Så længe efter en pause starter værktøjet selv igen, når spillet er fremme. */
private const val PAUSE_KEEP_MS = 1_800_000L
private const val PENDING_START_DELAY_MS = 1200L
private const val PAUSE_RESUME_DELAY_MS = 400L
private const val LAYER_RETRY_MS = 400L

internal fun HelperService.isAsleep() = !getSystemService(PowerManager::class.java).isInteractive ||
    getSystemService(KeyguardManager::class.java).isKeyguardLocked

internal fun HelperService.refreshFrontState() {
    if (!hasPrefs) return
    if (isAsleep()) {
        // Vinduesskiftet kan komme før ACTION_SCREEN_OFF; værktøjet skal også her pauses og ikke bare stoppes.
        if (!asleep) onSleep() else HeroCapture.stop()
    } else {
        asleep = false
        // Samtykkevinduet dækker midlertidigt spillet. Ingen billeder behandles før målet er bekræftet igen.
        if (!heroAsk || tool != null) applyFront(detectFront())
    }
}

/**
 * Læser den faktiske front fra vindueslisten: øvelsen, Souls eller en anden app. En pakke, der ikke
 * kan læses, er UNKNOWN og aldrig tilladt — vi gætter ikke på, at det stadig er spillet.
 */
internal fun HelperService.detectFront(): SessionController.Observation {
    val w = gameWindow() ?: return sessions.observe(-1, null, TestBenchActivity.visible)
    return sessions.observe(w.id, packageOf(w), TestBenchActivity.visible)
}

internal fun HelperService.applyFront(obs: SessionController.Observation) {
    if (obs.targetChanged) leaveSurface(obs)
    refreshVisibility()
    if (!obs.targetChanged) {
        if (tool != null) sessions.restoreCapture(toolSurface, prefs.onlySouls)
    } else if (sessions.allowed(prefs.onlySouls)) resumeOn(obs.surface)
}

/** Flade- eller vindueskifte: værktøjet pauses på den flade, vi forlod, aldrig på den nye. */
private fun HelperService.leaveSurface(obs: SessionController.Observation) {
    HeroCapture.stop()                // optagelsen må ikke læse videre på den nye flade
    cancelHeroAsk()
    if (tool != null || heroOld) pause(obs.previous)
    kept = null; stoppedByHand = false; heroOld = false
    closeLayer(); hideHint(); marks?.clear()
    collage = if (obs.surface == SessionController.Surface.PRACTICE) practiceCollage else gameCollage
}

/** Kun denne flades egen pause må genoptages; spillets pause ligger urørt, mens øvelsen kører. */
private fun HelperService.resumeOn(surface: SessionController.Surface) {
    val request = PendingStart.peek(surface)
    if (request != null) {
        startLater(request, PENDING_START_DELAY_MS)
        return
    }
    val saved = sessions.peekPaused(surface, SystemClock.elapsedRealtime(), PAUSE_KEEP_MS) ?: return
    resumeLater(surface, saved)
}

/** Vent på selve starten. Et hurtigt vinduesskift efterlader den oprindelige pause på dens egen flade. */
private fun HelperService.resumeLater(surface: SessionController.Surface, saved: SessionController.Paused) {
    val s = session
    main.removeCallbacksAndMessages(START)
    main.postAtTime({
        if (s != session || sessions.surface != surface || !shouldShow() || tool != null || heroAsk) return@postAtTime
        val now = SystemClock.elapsedRealtime()
        if (sessions.peekPaused(surface, now, PAUSE_KEEP_MS) !== saved) return@postAtTime
        if (layer != null) { resumeLater(surface, saved); return@postAtTime }
        val t = runCatching { ToolId.valueOf(saved.tool) }.getOrNull() ?: return@postAtTime
        if (t == ToolId.HERO) {
            // Kun det gemte svar; en ny optagelse kræver samtykke.
            kept = sessions.takePaused(surface, now, PAUSE_KEEP_MS)?.memory
            resumeHero()
        } else {
            kept = saved.memory
            startTool(t)   // begin() rydder først pausen efter canStart()
        }
    }, START, SystemClock.uptimeMillis() + PAUSE_RESUME_DELAY_MS)
}

/** En ny bestilling erstatter den gamle. Handler bruger uptime, men fristen tæller også dvale. */
internal fun HelperService.startLater(request: PendingStart.Request, delay: Long) {
    main.removeCallbacksAndMessages(START)
    main.postAtTime({
        if (PendingStart.peek(sessions.surface) !== request || !shouldShow()) return@postAtTime
        if (layer != null) { startLater(request, LAYER_RETRY_MS); return@postAtTime }
        startTool(request.tool)
    }, START, SystemClock.uptimeMillis() + delay)
}

internal fun HelperService.shouldShow() = prefs.bubbleOn && !asleep && sessions.allowed(prefs.onlySouls)

internal fun HelperService.refreshVisibility() {
    val show = shouldShow()
    bubble?.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) { closeLayer(); hideHint(); marks?.clear() }
    collage.refresh()
}
