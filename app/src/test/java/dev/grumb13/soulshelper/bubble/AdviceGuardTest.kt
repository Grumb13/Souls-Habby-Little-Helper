package dev.grumb13.soulshelper.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sene svar fra afbrudte beregninger. */
class AdviceGuardTest {
    /** Som Magic Bingo: et svar uden råd fra den nyeste beregning betyder, at hukommelsen slap op. */
    private class Desk {
        val guard = AdviceGuard()
        var advice: String? = null
        var failed = false
        fun deliver(run: Int, answer: String?) {
            if (guard.isLatest(run)) { advice = answer; failed = answer == null }
        }
    }

    @Test fun anAbandonedAnswerForTheSameBoardIsIgnored() {
        val d = Desk()
        val a1 = d.guard.order(); val b2 = d.guard.order(); val a3 = d.guard.order()
        d.deliver(a1, null)
        assertFalse(d.failed)
        d.deliver(a1, "old"); d.deliver(b2, "other goal")
        assertEquals(null, d.advice)
        d.deliver(a3, "right")
        assertEquals("right", d.advice)
        d.deliver(a1, null)
        assertEquals("right", d.advice)
        assertFalse(d.failed)
    }

    @Test fun theLatestWithoutAnAnswerIsARealFailure() {
        val d = Desk()
        d.deliver(d.guard.order(), null)
        assertTrue(d.failed)
    }

    @Test fun cancelLeavesNothingToDeliver() {
        val d = Desk()
        val run = d.guard.order()
        d.guard.cancel()
        d.deliver(run, null)
        assertFalse(d.failed)
    }
}
