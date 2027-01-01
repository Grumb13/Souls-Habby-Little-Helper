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
private const val HERO_RESUME_DELAY_MS = 400L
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
    val p = sessions.takePaused(surface, SystemClock.uptimeMillis(), PAUSE_KEEP_MS)
        ?.let { saved -> runCatching { ToolId.valueOf(saved.tool) }.getOrNull()?.let { it to saved.memory } }
    val t = PendingStart.take(surface)
    when {
        t != null -> startLater(t, PENDING_START_DELAY_MS, surface)
        // Optagelsen kræver et nyt ja; det spørger vi først om, når spilleren selv vil.
        p?.first == ToolId.HERO -> { kept = p.second; resumeHeroLater(surface) }
        p != null -> { kept = p.second; startLater(p.first, PAUSE_RESUME_DELAY_MS, surface) }
        else -> kept = null
    }
}

private fun HelperService.resumeHeroLater(surface: SessionController.Surface) {
    val s = session
    main.removeCallbacksAndMessages(START)
    main.postAtTime({
        val here = s == session && sessions.surface == surface && shouldShow()
        val free = layer == null && tool == null && !heroAsk
        if (here && free) resumeHero()
    }, START, SystemClock.uptimeMillis() + HERO_RESUME_DELAY_MS)
}

/** Vælger spilleren selv et værktøj imens, falder den ventede start væk (se [startTool]). */
internal fun HelperService.startLater(
    t: ToolId,
    delay: Long,
    target: SessionController.Surface = SessionController.Surface.UNKNOWN
) {
    main.removeCallbacksAndMessages(START)
    main.postAtTime({
        val current = sessions.surface
        // En start fra appen er bundet til den flade, spilleren bad om (Souls eller øvelse).
        if (target != SessionController.Surface.UNKNOWN && current != target) {
            PendingStart.set(t, target)
            return@postAtTime
        }
        // Et åbent lag (vifte, ark, guidekort) må ikke dækkes af et værktøj, der starter under det.
        if (layer != null) { startLater(t, LAYER_RETRY_MS, target); return@postAtTime }
        if (sessions.allowed(prefs.onlySouls)) startTool(t) else PendingStart.set(t, target)
    }, START, SystemClock.uptimeMillis() + delay)
}

internal fun HelperService.shouldShow() = prefs.bubbleOn && !asleep && sessions.allowed(prefs.onlySouls)

internal fun HelperService.refreshVisibility() {
    val show = shouldShow()
    bubble?.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) { closeLayer(); hideHint(); marks?.clear() }
    collage.refresh()
}
