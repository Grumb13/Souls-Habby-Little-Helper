package dev.grumb13.soulshelper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.MarkView
import dev.grumb13.soulshelper.game.*

/**
 * Et lille eksempel på, hvordan et værktøj viser sit forslag. Brættet er tegnet her (ingen spilbilleder),
 * men mærkerne tegnes af den samme [MarkView] som over spillet, så eksemplet altid passer med virkeligheden.
 */
class HelperPreview(ctx: Context, private val tool: ToolId) : FrameLayout(ctx) {
    private val marks = MarkView(ctx).apply { local = true }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var s = 1f
    private var mx = 0f
    private var my = 0f

    init {
        background = Ui.rounded(ctx, Ui.PANEL, 18f, Ui.LINE)
        setWillNotDraw(false)
        addView(marks, LayoutParams(-1, -1))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Example of the helper's marks on the board"
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        // Brættets mål i referencepunkter (skærm på 540), så det fylder kortet med lidt luft omkring.
        val (rw, rh) = when (tool) {
            ToolId.LUCKY -> 273f to 273f
            ToolId.PETS -> 406f to 355f
            ToolId.BINGO -> 344f to 344f
            ToolId.MIMIC -> 450f to 442f
            ToolId.SWEET -> 430f to 430f
            ToolId.HERO -> 330f to 270f
            ToolId.COLLAGE -> return               // har ingen guide
        }
        s = minOf((w - context.dp(28f)) / rw, (h - context.dp(28f)) / rh); mx = w / 2f; my = h / 2f
        when (tool) {
            ToolId.LUCKY -> marks.showSuggestion(lucky(), 0f, 0f, Suggestion.Place(false, Shape.T, 2, 2, Board.cover(Shape.T, 2, 2), 4))
            ToolId.PETS -> marks.showPets(pets(), 0f, 0f, PetMemory.State(PetMemory.Phase.PLAY, listOf(0, 1, 2, 3, 1, 4, 0, 5, 3, 5, 2, 4), emptySet(), emptySet(), 0, -1))
            ToolId.BINGO -> marks.showBingo(bingo(), 0f, 0f, 12)
            ToolId.MIMIC -> marks.showMimic(mimic(), 0f, 0f, 17)
            ToolId.SWEET -> marks.showSweet(sweet(), 0f, 0f, SweetGift.Swap(28, 7))
            ToolId.HERO -> marks.showHero(heroCard(4), true)
            ToolId.COLLAGE -> Unit
        }
    }

    private fun lucky() = BoardGrid(mx - 2 * BoardGrid.REF_PITCH * s, my - 2 * BoardGrid.REF_PITCH * s, BoardGrid.REF_PITCH * s)
    private fun pets() = PetGrid(mx, my, s)
    private fun bingo() = BingoGrid(mx, my, s)
    private fun mimic() = MimicGrid(mx, my - MimicGrid.ROW / 4 * s, s)
    private fun sweet() = SweetGiftGrid(mx + 28f * s, my + 28f * s, s)
    private fun heroCard(i: Int): RectF {
        val x = mx + (i % 3 - 1) * 112f * s; val y = my + (i / 3 - 0.5f) * 138f * s
        return RectF(x - 48f * s, y - 62f * s, x + 48f * s, y + 62f * s)
    }

    private fun tile(c: Canvas, x: Float, y: Float, hw: Float, hh: Float, r: Float, color: Int) {
        p.color = color; c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, r, r, p)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        when (tool) {
            ToolId.LUCKY -> lucky().let { g ->
                for (i in 0 until 25) tile(c, g.cx(i % 5), g.cy(i / 5), g.tileSize / 2, g.tileSize / 2, g.tileRadius, if (i in FLIPPED) OPEN else SHUT)
            }
            ToolId.PETS -> pets().let { g -> for (i in 0 until PetGrid.CARDS) tile(c, g.x(i), g.y(i), g.cardW / 2, g.cardH / 2, 8f * s, SHUT) }
            ToolId.BINGO -> bingo().let { g -> for (i in 0 until Bingo.CELLS) tile(c, g.x(i), g.y(i), g.half, g.half, 7f * s, if (i in LIT) OPEN else SHUT) }
            ToolId.MIMIC -> mimic().let { g ->
                val w = MimicGrid.HALF_W * s * 0.94f; val h = MimicGrid.HALF_H * s * 0.94f
                for (i in 0 until Mimic.CELLS) if (i !in GAPS) {
                    val x = g.x(i); val y = g.y(i)
                    path.rewind(); path.moveTo(x - w, y); path.lineTo(x - w / 2, y - h); path.lineTo(x + w / 2, y - h)
                    path.lineTo(x + w, y); path.lineTo(x + w / 2, y + h); path.lineTo(x - w / 2, y + h); path.close()
                    p.color = SHUT; c.drawPath(path, p)
                }
                p.color = 0xFFFF7A6B.toInt(); c.drawCircle(g.x(24), g.y(24), 17f * s, p)   // mimic'en
            }
            ToolId.SWEET -> sweet().let { g ->
                for (i in 0 until SweetGift.CELLS) tile(c, g.x(i), g.y(i), g.half, g.half, 5f * s, if (i == 28 || i == 14) OPEN else SHUT)
                for (k in 0 until SweetGift.N) {
                    p.color = KINDS[k]; c.drawCircle(g.candyX(k), g.candyY, 17f * s, p); c.drawCircle(g.cookieX, g.cookieY(k), 17f * s, p)
                }
            }
            ToolId.HERO -> for (i in 0 until 6) heroCard(i).let { tile(c, it.centerX(), it.centerY(), it.width() / 2, it.height() / 2, 8f * s, SHUT) }
            ToolId.COLLAGE -> Unit
        }
    }

    private companion object {
        const val SHUT = 0xFF2A2A48.toInt()
        const val OPEN = 0xFFB98A4A.toInt()
        val FLIPPED = setOf(0, 1, 5, 6, 10, 15, 16, 20, 21, 22)
        val LIT = setOf(0, 6, 18, 24, 3, 15, 22)              // midten giver en bingo på skrå
        val GAPS = setOf(1, 9, 12, 20, 22, 29, 33, 37, 39, 46)
        val KINDS = intArrayOf(0xFFFF8FB8.toInt(), 0xFFFF8FB8.toInt(), 0xFFFF8FB8.toInt(), 0xFF6FB4FF.toInt(), 0xFF6FB4FF.toInt(), 0xFFFFD65C.toInt())
    }
}
