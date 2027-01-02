package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.game.HeroTracker.Phase
import dev.grumb13.soulshelper.game.HeroTracker.State
import org.junit.Assert.assertEquals
import org.junit.Test

class HeroIdleTest {
    private val limit = 180_000L
    private fun HeroIdle.left(now: Long, startedAt: Long = 0L) = HeroIdle.left(startedAt, at, now, limit)

    @Test fun everyPhaseRunsOutWithoutProgress() {
        for (phase in Phase.entries) {
            val idle = HeroIdle(1_000L)
            idle.see(State(phase, 0), 1_000L)
            for (t in 2_000L..180_000L step 1_000L) idle.see(State(phase, 0), t)   // ens billeder fornyer ikke
            assertEquals("$phase lige før", 1L, idle.left(180_999L))
            assertEquals("$phase ved grænsen", 0L, idle.left(181_000L))
        }
    }

    @Test fun aSwapAndANewPhaseAreProgress() {
        val idle = HeroIdle(0L)
        idle.see(State(Phase.SHUFFLE, 0, 0), 10L)
        idle.see(State(Phase.SHUFFLE, 1, 1), 5_000L)
        assertEquals(5_000L, idle.at)
        idle.see(State(Phase.SHUFFLE, 1, 1, sure = false), 6_000L)
        assertEquals("kun usikkerheden ændret", 5_000L, idle.at)
        idle.see(State(Phase.PICK, 1, 1), 7_000L)
        assertEquals(7_000L, idle.at)
        idle.see(State(Phase.SEEK), 8_000L)
        assertEquals("runden er slut", 8_000L, idle.at)
    }

    @Test fun noPicturesAtAllStillRunsOut() = assertEquals(0L, HeroIdle(500L).left(180_500L))

    @Test fun aNewStartGetsTheFullTime() = assertEquals(limit, HeroIdle(0L).left(200_000L, startedAt = 200_000L))

    /** Som i spillet: kortene vendes om, men blandingen begynder aldrig, og billederne bliver ved med at komme. */
    @Test fun aShuffleThatNeverMovesRunsOut() {
        val tracker = HeroTracker(); val idle = HeroIdle(0L); val backs = floatArrayOf(0.5f, 0.5f, 0.5f)
        idle.see(tracker.startSynthetic(3, 1, 1, backs, 0L), 0L)
        for (t in 16L..limit step 16L) idle.see(tracker.stepLevels(backs, t), t)
        assertEquals(Phase.SHUFFLE, tracker.state.phase)
        assertEquals(0L, idle.left(limit))
    }
}
