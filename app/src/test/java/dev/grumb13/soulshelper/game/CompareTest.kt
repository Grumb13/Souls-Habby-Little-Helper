package dev.grumb13.soulshelper.game

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compare skal kunne tegne og måle i landskab og ekstreme skærmformater uden at gå uden for billedet. */
class CompareTest {
    private fun lucky() = File("src/main/assets/${LuckyTable.asset(Board.CELLS)}").readBytes()

    @Test fun landscapeAndExtremeAspectsStayInBounds() {
        val lucky = lucky()
        for ((w, h) in listOf(2400 to 1080, 3120 to 1440, 1920 to 1080, 1080 to 2400)) {
            val rows = Compare.run(w, h, lucky, 1)
            assertEquals(14, rows.size)
            assertTrue("Negativ tid ved ${w}x$h", rows.all { it.kotlin >= 0f && it.rust >= 0f })
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroSizeIsRejected() {
        Compare.run(0, 1080, lucky(), 1)
    }
}
