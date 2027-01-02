package dev.grumb13.soulshelper.bubble

import dev.grumb13.soulshelper.bubble.SessionController.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionControllerTest {
    private val souls = "com.habby.souls"
    private val own = "dev.grumb13.soulshelper.rust"
    private val other = "com.example.other"
    private fun controller() = SessionController(souls, own)

    @Test fun separatesPracticeFromSoulsAndOther() {
        val c = controller()

        // Ulæselig pakke er ukendt — også når testbænken siger, at den er synlig.
        assertEquals(Surface.UNKNOWN, c.observe(1, null, true).surface)
        assertFalse(c.allowed(true))
        assertFalse(c.allowed(false))

        assertEquals(Surface.SOULS, c.observe(2, souls, false).surface)
        assertTrue(c.allowed(true))

        assertEquals(Surface.OTHER, c.observe(3, other, false).surface)
        assertFalse(c.allowed(true))
        assertTrue(c.allowed(false))

        val practice = c.observe(4, own, true)
        assertEquals(Surface.OTHER, practice.previous)
        assertEquals(Surface.PRACTICE, practice.surface)
        assertTrue(practice.changed)
        assertTrue(c.allowed(true))

        // En gammel synlig-flag fra testbænken gør ikke Souls til øvelse.
        assertEquals(Surface.SOULS, c.observe(5, souls, true).surface)

        // Vores egen app uden testbænken er bare en anden app.
        assertEquals(Surface.OTHER, c.observe(6, own, false).surface)
    }

    @Test fun captureNeedsAReadableTarget() {
        val c = controller()
        assertEquals(Surface.UNKNOWN, c.observe(-1, souls, false).surface)
        assertFalse(c.beginCapture(false))
        c.observe(10, null, false)
        assertFalse(c.beginCapture(false))
        assertNull(c.captureTarget)
    }

    @Test fun captureVerificationFailsClosedOnUnknownOrChangedWindow() {
        val c = controller()
        c.observe(10, souls, false)
        assertTrue(c.beginCapture(true))
        assertTrue(c.verifyCapture(10, souls, false, true))

        // Vinduet kan ikke læses i et øjeblik: kun dette billede afvises, og de næste virker igen.
        assertFalse(c.verifyCapture(10, null, false, true))
        assertFalse(c.verifyCapture(-1, souls, false, true))
        assertTrue(c.verifyCapture(10, souls, false, true))

        // Nyt vindue id selv for samme pakke er en ændring.
        assertFalse(c.verifyCapture(11, souls, false, true))
        assertNull(c.captureTarget)
    }

    @Test fun oneWrongLookupDoesNotLockTheToolOut() {
        val c = controller()
        c.observe(10, souls, false)
        assertTrue(c.beginCapture(true))
        assertFalse(c.verifyCapture(99, other, false, true))
        assertNull(c.captureTarget)

        // Fronten læses igen og er den samme som før, så der meldes ingen ændring.
        assertFalse(c.observe(10, souls, false).targetChanged)
        c.restoreCapture(Surface.PRACTICE, true)   // et værktøj fra øvelsen må ikke få lov at læse spillet
        assertNull(c.captureTarget)
        c.restoreCapture(Surface.SOULS, true)
        assertTrue(c.verifyCapture(10, souls, false, true))
    }

    @Test fun otherAppCaptureIsAllowedOnlyWhenDeliberatelyEnabled() {
        val c = controller()
        c.observe(20, other, false)
        assertFalse(c.beginCapture(true))
        assertTrue(c.beginCapture(false))
        assertTrue(c.verifyCapture(20, other, false, false))

        // Slås "kun over Souls" til midt i kørslen, må det gamle mål ikke læses videre.
        assertFalse(c.verifyCapture(20, other, false, true))
        assertNull(c.captureTarget)
    }

    @Test fun windowOrSurfaceChangeInvalidatesCapture() {
        val c = controller()
        c.observe(30, souls, false)
        assertTrue(c.beginCapture(true))
        val before = c.generation

        val obs = c.observe(30, other, false)
        assertTrue(obs.changed)
        assertTrue(obs.targetChanged)
        assertNull(c.captureTarget)
        assertTrue(c.generation > before)
    }

    @Test fun interruptedResumeKeepsTheOriginalRoundAndDeadline() {
        val c = controller()
        val saved = SessionController.Paused("PETS", 1_000L, Any())
        c.pause(Surface.SOULS, saved)
        c.observe(1, souls, false)
        assertTrue(c.peekPaused(Surface.SOULS, 2_000L, 60_000L) === saved)
        c.observe(2, other, false)
        c.observe(3, souls, false)
        assertTrue(c.peekPaused(Surface.SOULS, 2_200L, 60_000L) === saved)
        assertNull(c.peekPaused(Surface.SOULS, 61_000L, 60_000L))
        assertTrue(c.pausedMemories().isEmpty())
    }

    @Test fun pendingStartExpiresEvenWhileWaitingForTheLayerToClose() {
        val request = PendingStart.Request(dev.grumb13.soulshelper.ToolId.PETS, Surface.SOULS, 1_000L)
        assertFalse(request.expired(120_999L))
        assertTrue(request.expired(121_000L))
    }

    @Test fun practicePauseNeverConsumesTheRealPausedSession() {
        val c = controller()
        c.observe(1, souls, false)
        c.pause(Surface.SOULS, SessionController.Paused("PETS", 1_000L, "remembered"))

        val obs = c.observe(2, own, true)
        assertEquals(Surface.SOULS, obs.previous)
        assertEquals(Surface.PRACTICE, obs.surface)
        assertNull(c.takePaused(Surface.PRACTICE, 2_000L, 60_000L))
        assertNull(c.takePaused(Surface.OTHER, 2_000L, 60_000L))

        val real = c.takePaused(Surface.SOULS, 2_000L, 60_000L)
        assertNotNull(real)
        assertEquals("PETS", real!!.tool)
        assertEquals("remembered", real.memory)
        assertNull(c.takePaused(Surface.SOULS, 2_000L, 60_000L))
    }

    @Test fun practiceAndRealPauseSlotsStaySeparateInBothDirections() {
        val c = controller()
        c.observe(1, souls, false)
        c.pause(Surface.SOULS, SessionController.Paused("SWEET", 100L, "game"))

        c.observe(2, own, true)
        c.pause(Surface.PRACTICE, SessionController.Paused("BINGO", 200L, "practice"))

        val practice = c.takePaused(Surface.PRACTICE, 300L, 60_000L)
        assertEquals("BINGO", practice!!.tool)
        val real = c.takePaused(Surface.SOULS, 300L, 60_000L)
        assertEquals("SWEET", real!!.tool)
        assertEquals("game", real.memory)
    }

    @Test fun pausedSessionExpiresAndCanBeForgottenByTool() {
        val c = controller()
        c.observe(1, souls, false)
        c.pause(Surface.SOULS, SessionController.Paused("LUCKY", 1_000L, null))
        assertNull(c.takePaused(Surface.SOULS, 61_000L, 60_000L))

        c.pause(Surface.OTHER, SessionController.Paused("COLLAGE", 2_000L, "pics"))
        c.pause(Surface.PRACTICE, SessionController.Paused("COLLAGE", 2_000L, "practice"))
        c.forgetPaused("COLLAGE", practice = false)
        assertNull(c.takePaused(Surface.SOULS, 3_000L, 60_000L))
        assertEquals("practice", c.takePaused(Surface.PRACTICE, 3_000L, 60_000L)!!.memory)
    }

    @Test fun pauseIsKeptForJustUnderThirtyMinutes() {
        val keep = 1_800_000L
        for ((away, kept) in listOf(keep - 1 to true, keep to false, keep + 1 to false)) {
            val c = controller()
            c.pause(Surface.SOULS, SessionController.Paused("PETS", 1_000L, "pets"))
            assertEquals("$away ms", kept, c.takePaused(Surface.SOULS, 1_000L + away, keep) != null)
        }
    }

    @Test fun pausedMemoriesCoverBothSurfaces() {
        val c = controller()
        assertEquals(emptyList<Any>(), c.pausedMemories())
        c.pause(Surface.SOULS, SessionController.Paused("PETS", 1L, "game"))
        c.pause(Surface.PRACTICE, SessionController.Paused("PETS", 2L, "practice"))
        assertEquals(listOf<Any>("game", "practice"), c.pausedMemories())
        c.pause(Surface.SOULS, SessionController.Paused("LUCKY", 3L, null))
        assertEquals(listOf<Any>("practice"), c.pausedMemories())
    }

    @Test fun knownWindowSurvivesAMomentWithoutFocus() {
        val c = controller()
        assertFalse(c.stillInFront(7, foreignFocus = false)) // intet kendt vindue endnu
        c.observe(7, souls, false)
        assertTrue(c.stillInFront(7, foreignFocus = false))
        assertFalse(c.stillInFront(7, foreignFocus = true))  // notifikationer eller låseskærm har fokus
        assertFalse(c.stillInFront(8, foreignFocus = false)) // en anden app ligger øverst
    }

    @Test fun releaseBuildNeverWritesDebugImages() {
        assertFalse(debugImageAllowed(debuggable = false, loggable = true))
        assertFalse(debugImageAllowed(debuggable = false, loggable = false))
        assertFalse(debugImageAllowed(debuggable = true, loggable = false))
        assertTrue(debugImageAllowed(debuggable = true, loggable = true))
    }
}
