package dev.grumb13.soulshelper.collage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageSafetyTest {
    private fun full(teams: Int = 3, gear: Boolean = true) = CollageState(teams, gear).apply {
        var id = 1L
        while (current != null) take(id++)
    }

    @Test fun hiddenPicturesAreCountedAndKept() {
        val c = full(3, true)                       // 6 billeder: 3 hold + gear
        assertEquals(6, c.stored); assertEquals(0, c.hidden)

        c.setup(3, false)                           // gear slået fra: 3 skjules, men ligger stadig
        assertEquals(3, c.taken); assertEquals(6, c.stored); assertEquals(3, c.hidden)
        assertEquals(6, c.refs().size)

        c.setup(2, true)                            // 3. hold skjules oveni
        assertEquals(4, c.taken); assertEquals(6, c.stored); assertEquals(2, c.hidden)
    }

    @Test fun startOverClearsHiddenPicturesToo() {
        val c = full(3, true)
        c.setup(1, false)
        assertEquals(1, c.taken); assertEquals(5, c.hidden)
        c.clear()
        assertEquals(0, c.stored); assertEquals(0, c.hidden); assertEquals(0, c.taken)
        assertTrue(c.refs().isEmpty())
        assertEquals(1, c.teams)
    }

    @Test fun allHiddenStillHasPicturesToWarnAbout() {
        val c = CollageState(1, true)
        c.aim(Slot(0, 1)); c.take(7)                // kun gear-billedet
        c.setup(1, false)
        assertEquals(0, c.taken); assertEquals(1, c.stored); assertEquals(1, c.hidden)
    }

    @Test fun lateResultsFromAnOldSessionAreRejected() {
        val guard = SessionGuard()
        val first = guard.current
        assertTrue(guard.isCurrent(first))

        val second = guard.next()
        assertFalse("et gammelt svar må ikke bruges", guard.isCurrent(first))
        assertTrue(guard.isCurrent(second))

        guard.next()
        assertFalse(guard.isCurrent(second))
    }

    @Test fun everyErrorHasAUsableMessage() {
        for (kind in CollageError.Kind.values()) {
            val e = CollageError(kind)
            assertTrue(e.title.isNotBlank()); assertTrue(e.hint.isNotBlank()); assertTrue(e.advice.isNotBlank())
        }
        val storage = CollageError(CollageError.Kind.STORAGE, "disk")
        assertTrue(storage.advice.contains("kept"))
        assertTrue(CollageError(CollageError.Kind.EMPTY).advice.contains("at least one"))
        val cause = IllegalStateException("x")
        assertSame(cause, CollageError(CollageError.Kind.MEDIA_STORE, "insert", cause).cause)
    }
}
