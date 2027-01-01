package dev.grumb13.soulshelper.bubble

import android.os.SystemClock
import android.util.Log
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.SavedGrid

// Pet Memory: scanningsløkken.

/** Fra en rundes slutning til næste nedtælling går der mindst 8 s i spillet. */
private const val PET_AWAY_MS = 4000L
private const val COVERED_MAX_INTERVAL_MS = 1000L
internal const val PET_PAIR_COUNT = 6

/**
 * Venter på kortene i stedet for at give op: værktøjet skal være i gang, FØR runden starter,
 * for kortene ligger kun åbne i de 3 sekunders nedtælling.
 */
internal fun HelperService.startPets(mem: Any?) {
    if (mem !is PetMemory) petSeenAt = 0L
    pets = mem as? PetMemory ?: PetMemory(); petAt = null; petCovered = 0; petShown = null; petTouchAt = 0L
    petGiveUpAt = SystemClock.uptimeMillis() + PET_WAIT_MS
    showHint(
        "spin",
        "Pet Memory",
        "Waiting for the cards",
        "Start the round now. The cards are read during the countdown"
    )
    petScan(session)
}

/**
 * Næste billede [every] ms efter, at det forrige blev bestilt (ikke efter, at det var regnet færdigt):
 * så ses også et kort, der kun ligger åbent et øjeblik.
 */
internal fun HelperService.petNext(s: Int, every: Long) {
    main.removeCallbacksAndMessages(SCAN)
    main.postAtTime({ petScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + NEXT_SHOT_MIN_DELAY_MS, shotAt + every))
}

/** På ældre Android er der ro på mellem trykkene ([petEvery]): kom straks op i fart igen. */
internal fun HelperService.onPetTouch() {
    petTouchAt = SystemClock.uptimeMillis()
    if (petAt != null && !busy) petNext(session, PET_MS)
}

/**
 * Ældre Android skal skjule mærkerne ved hvert billede, så de blinker. Når alt er husket, og spilleren
 * ikke har trykket for nylig, ændrer kortene sig ikke: tag færre billeder.
 */
internal fun HelperService.petEvery(st: PetMemory.State): Long = when {
    st.phase == PetMemory.Phase.DONE -> PET_SLOW_MS
    SystemClock.uptimeMillis() - petTouchAt < PET_AWAKE_MS -> PET_MS
    // Nedtællingen varer 3 s, så der skal stadig ses efter mindst hvert sekund.
    st.phase == PetMemory.Phase.COVERED -> minOf(coveredEvery(petCovered), COVERED_MAX_INTERVAL_MS)
    ownWindowShots || st.phase == PetMemory.Phase.WAITING -> PET_MS
    st.phase == PetMemory.Phase.LOOK -> if (st.known < PET_PAIR_COUNT) PET_MS else PET_SLOW_MS
    else -> PET_QUIET_MS
}

internal fun HelperService.petScan(s: Int) {
    val mem = pets ?: return
    if (s != session) return
    if (busy) petNext(s, PET_MS)          // slippes af optagelsen selv eller af SHOT_TIMEOUT_MS
    else petShoot(s, mem)
}

private fun HelperService.petShoot(s: Int, mem: PetMemory) {
    val at = petAt
    // Kortene kan ligge et andet sted end før, også når baggrunden er den samme. find() er dyr: ikke hver gang.
    val rough = isRough(at)
    val look = PetLook(s, mem, at, rough || petCovered % SEARCH_EVERY_COVERED == 2)
    val known = if (rough) saved else null
    capture(s, over = petArea(if (look.search) null else at), onFail = {
        if (s == session && pets === mem) petShotFailed(s, at == null)
    }) { px, ox, oy ->
        val place = ShotPlace(px.width, px.height, ox, oy)
        val frame = petFrame(px, look, known)
        main.post { if (s == session && pets === mem) petSeen(look, frame, place) }
    }
}

private fun HelperService.petShotFailed(s: Int, searching: Boolean) {
    if (++failures >= MAX_CAPTURE_FAILURES) {
        petShown = null
        marks?.clear()
        showHint("err", "Pet Memory", "Screenshot failed", "Android refused the picture. Retrying")
    }
    if (searching && SystemClock.uptimeMillis() >= petGiveUpAt) petGiveUp()
    else petNext(s, if (failures >= MAX_CAPTURE_FAILURES) PET_SLOW_MS else PET_MS)
}

private fun HelperService.petSeen(look: PetLook, frame: PetFrame, place: ShotPlace) {
    failures = 0
    val now = SystemClock.uptimeMillis()
    val found = frame.found
    if (found == null) {
        if (now < petGiveUpAt) petNext(look.s, PET_MS) else petGiveUp()
        return
    }
    val g = found.grid
    if (frame.fresh) save(ToolId.PETS, SavedGrid(place.width, place.height, g.cx, g.cy, g.scale))
    if (look.at == null) {
        Log.i(
            HelperService.TAG,
            "pets: ${if (frame.cached) "saved calibration" else "cards found"} ${place.width}x${place.height} $g " +
                "fit=${found.fit}"
        )
        setMode(BubbleView.Mode.ACTIVE)
    }
    petAt = found
    if (frame.cards != null) petCardsSeen(look.mem, now)
    val st = look.mem.onReading(frame.cards?.cards)
    petCovered = if (st.phase == PetMemory.Phase.COVERED) petCovered + 1 else 0
    showPets(st, found, place.x, place.y)
    petNext(look.s, petEvery(st))
}

/** Har kortene været ude af syne længe nok til, at en ny runde kan være begyndt? */
private fun HelperService.petCardsSeen(mem: PetMemory, now: Long) {
    if (petSeenAt > 0 && now - petSeenAt > PET_AWAY_MS) {
        mem.resumed()
        Log.i(HelperService.TAG, "pets: away ${now - petSeenAt} ms, checking the round")
    }
    petSeenAt = now
}

internal fun HelperService.petGiveUp() {
    stopKeeping()
    showHint("err", "Can't start", "No pet cards found", "Open Pet Memory, then try again", action = "Try again") {
        startTool(ToolId.PETS)
    }
}
