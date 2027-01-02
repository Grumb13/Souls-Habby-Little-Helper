package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.HeroIdle
import dev.grumb13.soulshelper.game.HeroTable
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.Where

// Find a Hero: markering af kortet og det gemte svar.

private const val OLD_HERO_FORGET_MS = 700L

internal fun HelperService.showHero(st: HeroTracker.State, t: HeroTable?, rate: Int, gap: Long) {
    Log.i(HelperService.TAG, "hero: $st rate=$rate gap=$gap")
    heroLast = st; heroTable = t
    stayAwake()
    when (st.phase) {
        HeroTracker.Phase.SEEK -> {
            marks?.clear()
            showHint("spin", "Find a Hero", "Waiting for the round", "Start the round in the game")
        }
        HeroTracker.Phase.LOOK, HeroTracker.Phase.FLIP -> {
            marks?.clear()
            showHint("ok", "Find a Hero", "Hero card found", "Following it when the cards move")
        }
        HeroTracker.Phase.SHUFFLE -> {
            marks?.clear()
            showHint("spin", "Find a Hero", "Following the hero card", "Wait until the cards stop")
        }
        HeroTracker.Phase.PICK -> {
            t ?: return
            markHero(st, t)
            if (st.sure) showHint(
                "ok",
                "Find a Hero",
                "Pick the marked card",
                "Followed it through ${st.swaps} swaps",
                spoken = heroSpoken(st, t)
            )
            else showHint(
                "err",
                "Find a Hero",
                "Not sure · this is a guess",
                "Some moves were too fast to see. Use the slowest speed",
                spoken = heroSpoken(st, t)
            )
        }
        HeroTracker.Phase.COVERED -> {
            marks?.clear()
            showHint("spin", "Find a Hero", "Something covers the cards", "The answer is remembered")
        }
    }
}

internal fun heroSpoken(st: HeroTracker.State, t: HeroTable) =
    (if (st.sure) "Pick " else "Guess: ") + Where.hero(t, st.slot)

internal fun HelperService.markHero(st: HeroTracker.State, t: HeroTable) {
    val k = wm.maximumWindowMetrics.bounds.width() / HeroCapture.WIDTH.toFloat()   // optagelsen er hele skærmen
    val x = t.xs[st.slot] * k; val y = t.ys[st.slot] * k; val w = t.cardW * k / 2; val h = t.cardH * k / 2
    marks?.showHero(android.graphics.RectF(x - w, y - h, x + w, y + h), st.sure)
}

internal fun HelperService.forgetOldHero() { if (heroOld) { heroOld = false; kept = null; marks?.clear(); hideHint() } }

/** Uden optagelse ses det ikke, når runden er slut, så det gamle svar må ikke blive stående efter valget. */
internal fun HelperService.onOldHeroTouch() {
    val s = session
    // Lidt senere, så et tryk på kortets egen knap når frem.
    main.postDelayed({ if (s == session) forgetOldHero() }, OLD_HERO_FORGET_MS)
}

/** Glemt tændt: optagelsen skal ikke køre videre, når der ikke sker noget i runden, uanset hvor langt den er nået. */
internal fun HelperService.heroIdle(s: Int) {
    if (s != session || tool != ToolId.HERO) return
    val now = SystemClock.uptimeMillis()
    val left = HeroIdle.left(heroFrom, HeroCapture.progressAt, now, PET_WAIT_MS)
    if (left > 0) { main.postAtTime({ heroIdle(s) }, SCAN, now + left); return }
    val a = heroAnswer()
    stopTool()
    if (a != null) { kept = a; resumeHero() }   // svaret bliver stående, selv om optagelsen slukkes
    else heroTrouble("Stopped after 3 quiet minutes", "Screen recording is off again")
}
