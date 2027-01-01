package dev.grumb13.soulshelper.game

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Line2D
import java.awt.image.BufferedImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Øvebrættets linjer må ikke farve kantprøverne så meget, at en åben brik forsvinder. */
class PracticeBingoScanTest {
    @Test fun readsCrossingLinesDuringAndAfterAnimation() {
        val middle = 1 shl 12
        val crossing = Bingo.LINES.filter { it and middle != 0 }
        assertEquals(4, crossing.size)
        for ((i, first) in crossing.withIndex()) for (second in crossing.drop(i + 1)) {
            val open = first or second
            val at = BingoScanner.find(draw(open, 0f))
            assertNotNull("Initial grid $open", at)
            for (progress in listOf(0.5f, 1f)) {
                val frame = draw(open, progress)
                assertEquals("Saved grid $open at $progress", open, BingoScanner.read(frame, at!!.first))
                assertEquals("New grid $open at $progress", open, BingoScanner.find(frame)?.second)
            }
        }
    }

    private fun draw(open: Int, progress: Float): Pixels {
        val w = 540; val h = 1080
        val grid = BingoGrid(270f, 540f, 1f)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color(0xC8A070); g.fillRect(0, 0, w, h)
        g.color = Color(0x827665); g.fillRect(92, 362, 356, 356)
        for (i in 0 until Bingo.CELLS) {
            g.color = Color(when {
                open and (1 shl i) == 0 -> 0xDCAD68
                i % 2 == 0 -> 0x62277F
                else -> 0x134678
            })
            g.fillRect(grid.x(i).toInt() - 32, grid.y(i).toInt() - 32, 64, 64)
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        for (mask in Bingo.LINES) {
            if (progress == 0f || open and mask != mask) continue
            val a = Integer.numberOfTrailingZeros(mask); val b = 31 - Integer.numberOfLeadingZeros(mask)
            val x = grid.x(a); val y = grid.y(a)
            val line = Line2D.Float(x, y, x + progress * (grid.x(b) - x), y + progress * (grid.y(b) - y))
            g.color = Color(0x38FFCC40, true); g.stroke = BasicStroke(6f); g.draw(line)
            g.color = Color(0xFFDC68); g.stroke = BasicStroke(2.4f); g.draw(line)
        }
        g.dispose()
        return Pixels(w, h, image.getRGB(0, 0, w, h, null, 0, w))
    }
}
