package dev.grumb13.soulshelper.bubble

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.Display
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.TestBenchActivity
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.HeroTracker

// Find a Hero: samtykke og optagelse.

private const val HERO_POPUP_BLOCKED_MS = 4_000L
private const val HERO_DODGE_TOP_FRACTION = 0.48f
private const val HERO_DODGE_BOTTOM_FRACTION = 0.86f
private const val HERO_DODGE_Y_FRACTION = 0.34f
private const val HERO_WAIT_POLL_MS = 200L

/**
 * Blandingen er for hurtig til skærmbilleder (Android tillader ca. 3 i sekundet), så dette værktøj
 * bruger Androids skærmoptagelse. Den kræver spillerens ja hver gang og stopper med værktøjet.
 */
internal fun HelperService.startHero() { if (HeroCapture.running) followHero() else askHero() }

/** Ja-vinduet lægger sig over spillet; værktøjet startes igen fra [HelperService.heroAllowed]. */
private fun HelperService.askHero() {
    val s = session
    val ask = ++heroAskId
    tool = null; letSleep(); setMode(BubbleView.Mode.IDLE); hideHint(); heroAsk = true
    sessions.clearCapture()
    main.removeCallbacksAndMessages(HERO_GUARD)
    val consent = Intent(this, HeroConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val ok = runCatching { startActivity(consent.putExtra(EXTRA_ASK, ask)) }
        .onFailure {
            Log.w(HelperService.TAG, "hero: consent", it)
            heroAsk = false
            heroTrouble("Couldn't ask for screen recording", null)
        }
        .isSuccess
    // Xiaomi/MIUI og ColorOS kan blokere startActivity lydløst fra baggrunden: giv klar besked efter 4 s,
    // hvis HeroConsentActivity.onCreate() aldrig nåede at åbne (annulleres straks i heroConsentOpened()).
    if (ok) main.postAtTime({
        val waiting = s == session && heroAsk && heroAskId == ask
        if (waiting && !HeroCapture.running && tool == null) {
            heroAsk = false
            heroTrouble(
                "Permission popup was blocked",
                "Allow 'Display pop-up windows in background' in phone settings"
            )
        }
    }, HERO_GUARD, SystemClock.uptimeMillis() + HERO_POPUP_BLOCKED_MS)
}

private fun HelperService.followHero() {
    val s = session
    val b = bubble
    // Overlays kommer med på optagelsen, så boblen må ikke ligge på bordet.
    if (b != null && bubbleCy > screenH * HERO_DODGE_TOP_FRACTION &&
        bubbleCy < screenH * HERO_DODGE_BOTTOM_FRACTION) {
        heroBubbleY = bubbleLp.y
        bubbleLp.y = (screenH * HERO_DODGE_Y_FRACTION).toInt()
        runCatching { wm.updateViewLayout(b, bubbleLp) }
    }
    heroFrom = SystemClock.uptimeMillis()
    placeHint()
    setMode(BubbleView.Mode.ACTIVE)
    showHint("spin", "Find a Hero", "Waiting for the round", "Start the round in the game")
    HeroCapture.listen { st, table, rate, gap, pair -> main.post {
        if (s != session || tool != ToolId.HERO) return@post
        showHero(st, table, rate, gap)
        if (table != null && st.phase != HeroTracker.Phase.COVERED) {
            PracticePanel.forTool(ToolId.HERO)?.hero(st, table.size, if (st.swaps > 0) pair else null)
        }
    } }
    main.postAtTime({ heroIdle(s) }, SCAN, SystemClock.uptimeMillis() + PET_WAIT_MS)
}

/** Optagelsen kører. Nogle telefoner er længe om at lukke Androids dialog, så vi venter på spillet til [until]. */
internal fun HelperService.heroWait(ask: Int, until: Long) {
    if (!heroAsk || heroAskId != ask || tool != null) return
    if (backInGame()) { startTool(ToolId.HERO); return }
    val now = SystemClock.uptimeMillis()
    if (now < until) main.postAtTime({ heroWait(ask, until) }, HERO_GUARD, now + HERO_WAIT_POLL_MS)
    else {
        PendingStart.clear(ToolId.HERO)
        cancelHeroAsk(); HeroCapture.stop(); refreshFrontState()
        if (tool == null && layer == null && shouldShow())
            heroTrouble("Couldn't get back to the game", "Open the event, then start again")
    }
}

/** Det samme vindue, som der blev spurgt fra, er fremme igen, og intet af vores ligger foran. */
private fun HelperService.backInGame(): Boolean {
    val w = gameWindow()
    val target = sessions.window
    val same = w != null && target != null && w.id == target.id && packageOf(w) == target.packageName &&
        sessions.classify(w.id, target.packageName, TestBenchActivity.visible) == toolSurface
    return same && HeroCapture.running && shouldShow() && !isAsleep() && layer == null
}

internal fun HelperService.cancelHeroAsk() {
    heroAsk = false
    heroAskId++                       // ugyldiggør sene svar fra en tidligere dialog
}

/** Tilbage i spillet uden optagelse: var svaret fundet, vises det igen. Ellers er blandingen ikke set til ende. */
internal fun HelperService.resumeHero() {
    val a = kept as? HeroAnswer
    if (a == null) { heroTrouble("Paused", "Screen recording stops when you leave the game"); return }
    heroOld = true
    markHero(a.state, a.table)
    showHint(if (a.state.sure) "ok"
        else "err", "Find a Hero", if (a.state.sure) "Pick the marked card" else "Not sure · this is a guess",
        "Found before screen recording stopped", action = "Start again",
        spoken = heroSpoken(a.state, a.table)) { startTool(ToolId.HERO) }
}

/** Android stopper også optagelsen, når telefonen låses. Er svaret fundet, må det ikke forsvinde af den grund. */
internal fun HelperService.onHeroStopped() {
    if (isAsleep()) { onSleep(); return }
    val a = heroAnswer()
    stopTool()
    if (a != null) { kept = a; resumeHero() }
    else heroTrouble("Screen recording stopped", "The helper can't follow the cards without it")
}

internal fun HelperService.endHero() {
    HeroCapture.stop()
    if (heroBubbleY < 0) return
    bubbleLp.y = heroBubbleY; heroBubbleY = -1
    bubble?.let { runCatching { wm.updateViewLayout(it, bubbleLp) } }
}

internal fun HelperService.heroTrouble(title: String, sub: String?) =
    showHint("err", "Find a Hero", title, sub, action = "Start again") { startTool(ToolId.HERO) }
