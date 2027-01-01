package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.MarkView
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.PetGrid
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.Shape
import dev.grumb13.soulshelper.game.Suggestion
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid

private const val HERO_GRID_COLS = 3
private const val HERO_CARD_STEP_X_REF = 112f
private const val HERO_CARD_ROW_CENTRE_OFFSET = 0.5f
private const val HERO_CARD_STEP_Y_REF = 138f
private const val HERO_CARD_HALF_W_REF = 48f
private const val HERO_CARD_HALF_H_REF = 62f

/** Kort [i] i Find a Hero, tegnet omkring ([mx], [my]) i størrelsen [s]. */
private fun heroCard(mx: Float, my: Float, s: Float, i: Int): RectF {
    val x = mx + (i % HERO_GRID_COLS - 1) * HERO_CARD_STEP_X_REF * s
    val y = my + (i / HERO_GRID_COLS - HERO_CARD_ROW_CENTRE_OFFSET) * HERO_CARD_STEP_Y_REF * s
    return RectF(x - HERO_CARD_HALF_W_REF * s, y - HERO_CARD_HALF_H_REF * s,
        x + HERO_CARD_HALF_W_REF * s, y + HERO_CARD_HALF_H_REF * s)
}

/**
 * Et lille eksempel på, hvordan et værktøj viser sit forslag. Brættet er tegnet her (ingen spilbilleder),
 * men mærkerne tegnes af den samme [MarkView] som over spillet, så eksemplet altid passer med virkeligheden.
 */
@SuppressLint("ViewConstructor")
class HelperPreview(ctx: Context, private val tool: ToolId) : FrameLayout(ctx) {
    private val marks = MarkView(ctx).apply { local = true }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var s = 1f
    private var mx = 0f
    private var my = 0f

    private val luckyGrid get() =
        BoardGrid(mx - 2 * BoardGrid.REF_PITCH * s, my - 2 * BoardGrid.REF_PITCH * s, BoardGrid.REF_PITCH * s)
    private val mimicGrid get() = MimicGrid(mx, my - MimicGrid.ROW / MIMIC_ROW_QUARTERS * s, s)
    private val sweetGrid get() =
        SweetGiftGrid(mx + SWEET_ORIGIN_SHIFT_REF * s, my + SWEET_ORIGIN_SHIFT_REF * s, s)

    init {
        background = Ui.rounded(ctx, Ui.PANEL, radiusDp = 18f, strokeColor = Ui.LINE)
        setWillNotDraw(false)
        addView(marks, LayoutParams(-1, -1))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Example of the helper's marks on the board"
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        // Brættets mål i referencepunkter (skærm på 540), så det fylder kortet med lidt luft omkring.
        val size = refSize() ?: return
        s = minOf((w - context.dp(BOARD_INSET_DP)) / size.first,
            (h - context.dp(BOARD_INSET_DP)) / size.second)
        mx = w / 2f; my = h / 2f
        showMarks()
    }

    private fun refSize(): Pair<Float, Float>? = when (tool) {
        ToolId.LUCKY -> LUCKY_REF_WIDTH to LUCKY_REF_HEIGHT
        ToolId.PETS -> PETS_REF_WIDTH to PETS_REF_HEIGHT
        ToolId.BINGO -> BINGO_REF_WIDTH to BINGO_REF_HEIGHT
        ToolId.MIMIC -> MIMIC_REF_WIDTH to MIMIC_REF_HEIGHT
        ToolId.SWEET -> SWEET_REF_WIDTH to SWEET_REF_HEIGHT
        ToolId.HERO -> HERO_REF_WIDTH to HERO_REF_HEIGHT
        ToolId.COLLAGE -> null
    }

    private fun showMarks() {
        when (tool) {
            ToolId.LUCKY -> marks.showSuggestion(
                luckyGrid,
                ox = 0f,
                oy = 0f,
                Suggestion.Place(
                    useHold = false,
                    shape = Shape.T,
                    row = 2,
                    col = 2,
                    newCells = Board.cover(Shape.T, 2, 2),
                    gain = 4
                )
            )
            ToolId.PETS -> marks.showPets(
                PetGrid(mx, my, s),
                ox = 0f,
                oy = 0f,
                PetMemory.State(
                    phase = PetMemory.Phase.PLAY,
                    pair = listOf(0, 1, 2, PET_PAIR_ID_3, 1, PET_PAIR_ID_4, 0, PET_PAIR_ID_5,
                        PET_PAIR_ID_3, PET_PAIR_ID_5, 2, PET_PAIR_ID_4),
                    done = emptySet(),
                    open = emptySet(),
                    next = 0,
                    partner = -1
                )
            )
            ToolId.BINGO -> marks.showBingo(BingoGrid(mx, my, s), ox = 0f, oy = 0f, cell = 12)
            ToolId.MIMIC -> marks.showMimic(mimicGrid, ox = 0f, oy = 0f, cell = 17)
            ToolId.SWEET -> marks.showSweet(sweetGrid, ox = 0f, oy = 0f, swap = SweetGift.Swap(from = 28, to = 7))
            ToolId.HERO -> marks.showHero(heroCard(mx, my, s, HERO_SAMPLE_CARD_INDEX), sure = true)
            ToolId.COLLAGE -> Unit
        }
    }

    private fun Canvas.tile(x: Float, y: Float, hw: Float, hh: Float, r: Float) {
        drawRoundRect(x - hw, y - hh, x + hw, y + hh, r, r, p)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        when (tool) {
            ToolId.LUCKY -> drawLucky(c)
            ToolId.PETS -> drawPets(c)
            ToolId.BINGO -> drawBingo(c)
            ToolId.MIMIC -> drawMimic(c)
            ToolId.SWEET -> drawSweet(c)
            ToolId.HERO -> {
                p.color = SHUT
                for (i in 0 until HERO_CARD_COUNT) heroCard(mx, my, s, i).let {
                    c.tile(it.centerX(), it.centerY(), it.width() / 2, it.height() / 2, HERO_TILE_RADIUS_REF * s)
                }
            }
            ToolId.COLLAGE -> Unit
        }
    }

    private fun drawLucky(c: Canvas) {
        val g = luckyGrid
        for (i in 0 until LUCKY_TILE_COUNT) {
            p.color = if (i in FLIPPED) OPEN else SHUT
            c.tile(g.cx(i % LUCKY_GRID_COLS), g.cy(i / LUCKY_GRID_COLS), g.tileSize / 2,
                g.tileSize / 2, g.tileRadius)
        }
    }

    private fun drawPets(c: Canvas) {
        val g = PetGrid(mx, my, s)
        p.color = SHUT
        for (i in 0 until PetGrid.CARDS) c.tile(g.x(i), g.y(i), g.cardW / 2, g.cardH / 2,
            PET_CARD_RADIUS_REF * s)
    }

    private fun drawBingo(c: Canvas) {
        val g = BingoGrid(mx, my, s)
        for (i in 0 until Bingo.CELLS) {
            p.color = if (i in LIT) OPEN else SHUT
            c.tile(g.x(i), g.y(i), g.half, g.half, BINGO_TILE_RADIUS_REF * s)
        }
    }

    private fun drawMimic(c: Canvas) {
        val g = mimicGrid
        val w = MimicGrid.HALF_W * s * MIMIC_TILE_FILL
        val h = MimicGrid.HALF_H * s * MIMIC_TILE_FILL
        for (i in 0 until Mimic.CELLS) if (i !in GAPS) {
            val x = g.x(i); val y = g.y(i)
            path.rewind(); path.moveTo(x - w, y); path.lineTo(x - w / 2, y - h); path.lineTo(x + w / 2, y - h)
            path.lineTo(x + w, y); path.lineTo(x + w / 2, y + h); path.lineTo(x - w / 2, y + h); path.close()
            p.color = SHUT; c.drawPath(path, p)
        }
        p.color = MIMIC_COLOUR
        c.drawCircle(g.x(MIMIC_CENTER_CELL), g.y(MIMIC_CENTER_CELL), MIMIC_TOKEN_RADIUS_REF * s, p)
    }

    private fun drawSweet(c: Canvas) {
        val g = sweetGrid
        for (i in 0 until SweetGift.CELLS) {
            p.color = if (i == SWEET_OPEN_MAIN || i == SWEET_OPEN_EXTRA) OPEN else SHUT
            c.tile(g.x(i), g.y(i), g.half, g.half, SWEET_TILE_RADIUS_REF * s)
        }
        for (k in 0 until SweetGift.N) {
            p.color = KINDS[k]
            c.drawCircle(g.candyX(k), g.candyY, SWEET_ITEM_RADIUS_REF * s, p)
            c.drawCircle(g.cookieX, g.cookieY(k), SWEET_ITEM_RADIUS_REF * s, p)
        }
    }

    private companion object {
        const val SHUT = 0xFF2A2A48.toInt()
        const val OPEN = 0xFFB98A4A.toInt()
        const val LUCKY_REF_WIDTH = 273f
        const val LUCKY_REF_HEIGHT = 273f
        const val PETS_REF_WIDTH = 406f
        const val PETS_REF_HEIGHT = 355f
        const val BINGO_REF_WIDTH = 344f
        const val BINGO_REF_HEIGHT = 344f
        const val MIMIC_REF_WIDTH = 450f
        const val MIMIC_REF_HEIGHT = 442f
        const val SWEET_REF_WIDTH = 430f
        const val SWEET_REF_HEIGHT = 430f
        const val HERO_REF_WIDTH = 330f
        const val HERO_REF_HEIGHT = 270f
        const val BOARD_INSET_DP = 28f
        const val PET_PAIR_ID_3 = 3
        const val PET_PAIR_ID_4 = 4
        const val PET_PAIR_ID_5 = 5
        const val MIMIC_ROW_QUARTERS = 4
        const val SWEET_ORIGIN_SHIFT_REF = 28f
        const val LUCKY_TILE_COUNT = 25
        const val LUCKY_GRID_COLS = 5
        const val PET_CARD_RADIUS_REF = 8f
        const val BINGO_TILE_RADIUS_REF = 7f
        const val MIMIC_TILE_FILL = 0.94f
        const val MIMIC_COLOUR = 0xFFFF7A6B.toInt()
        const val MIMIC_CENTER_CELL = 24
        const val MIMIC_TOKEN_RADIUS_REF = 17f
        const val SWEET_TILE_RADIUS_REF = 5f
        const val SWEET_OPEN_MAIN = 28
        const val SWEET_OPEN_EXTRA = 14
        const val SWEET_ITEM_RADIUS_REF = 17f
        const val HERO_CARD_COUNT = 6
        const val HERO_SAMPLE_CARD_INDEX = 4
        const val HERO_TILE_RADIUS_REF = 8f
        val FLIPPED = setOf(0, 1, 5, 6, 10, 15, 16, 20, 21, 22)
        val LIT = setOf(0, 6, 18, 24, 3, 15, 22)              // midten giver en bingo på skrå
        val GAPS = setOf(1, 9, 12, 20, 22, 29, 33, 37, 39, 46)
        val KINDS = intArrayOf(
            0xFFFF8FB8.toInt(),
            0xFFFF8FB8.toInt(),
            0xFFFF8FB8.toInt(),
            0xFF6FB4FF.toInt(),
            0xFF6FB4FF.toInt(),
            0xFFFFD65C.toInt()
        )
    }
}
