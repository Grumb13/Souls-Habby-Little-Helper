package dev.grumb13.soulshelper.bubble

import dev.grumb13.soulshelper.bubble.CapturePolicy.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/** Tekniske billedfejl i træk: prøv igen, sig det, stop. */
class CapturePolicyTest {
    @Test fun timeoutInvalidatesEvenAnAnswerFromTheSameSession() {
        assertEquals(true, CapturePolicy.accepts(7, 7, 3, 3))
        assertEquals(false, CapturePolicy.accepts(7, 8, 3, 3))
        assertEquals(false, CapturePolicy.accepts(7, 7, 3, 4))
    }

    @Test fun everyLimit() {
        val steps = (1..7).map { CapturePolicy.step(it) }
        assertEquals(
            listOf(Step.RETRY, Step.RETRY, Step.SLOW, Step.SLOW, Step.SLOW, Step.STOP, Step.STOP), steps
        )
    }

    @Test fun aWindowChangeIsNotARefusal() {
        var failures = 5
        repeat(100) { failures = CapturePolicy.count(failures, windowChanged = true) }
        assertEquals(Step.SLOW, CapturePolicy.step(failures))
        failures = CapturePolicy.count(failures, windowChanged = false)
        assertEquals(Step.STOP, CapturePolicy.step(failures))
    }
}
