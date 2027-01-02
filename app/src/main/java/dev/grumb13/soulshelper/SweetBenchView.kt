package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import kotlin.random.Random

private const val SWEET_KIND_COUNT = 6
private const val SWEET_GOLD_TILE_COUNT = 4
private const val SWEET_COOKIE_DRAW_MS = 900L
private const val SWEET_RESOLVE_MS = 1800L
private const val SWEET_GRID_CENTER_X_REF = 270f
private const val SWEET_GRID_PITCH_SHIFT = 0.566f
private const val SWEET_GRID_CENTER_Y_REF = 260f
private const val SWEET_BAR_LEFT_EXTENT = 3.4f
private const val SWEET_BAR_RIGHT_EXTENT = 2.4f
private const val SWEET_BAR_TOP_EXTENT = 3.3f
private const val SWEET_BAR_BOTTOM_EXTENT = 4f
private const val SWEET_BUTTON_TOP_EXTENT = 3.95f
private const val SWEET_BUTTON_BOTTOM_EXTENT = 4.9f
private const val SWEET_BUTTON_SPLIT_OFFSET = 0.5f
private const val SWEET_FRAME_NEG_EXTENT = 4.15f
private const val SWEET_FRAME_POS_EXTENT = 3.2f
private const val SWEET_FRAME_CORNER_REF = 14f
private const val SWEET_BOARD_EXTENT = 3.05f
private const val SWEET_CANDY_WRAP_X_REF = 25f
private const val SWEET_CANDY_WRAP_Y_REF = 9f
private const val SWEET_CANDY_RADIUS_REF = 15f
private const val SWEET_CANDY_HIGHLIGHT_COLOUR = 0xAAFFFFFF.toInt()
private const val SWEET_CANDY_HIGHLIGHT_DX_REF = 5f
private const val SWEET_CANDY_HIGHLIGHT_DY_REF = 6f
private const val SWEET_CANDY_HIGHLIGHT_R_REF = 5f
private const val SWEET_CANDY_STRIPE_COLOUR = 0x66000000
private const val SWEET_CANDY_STRIPE_HALF_W_REF = 11f
private const val SWEET_CANDY_STRIPE_TOP_REF = 3f
private const val SWEET_CANDY_STRIPE_BOTTOM_REF = 9f
private const val SWEET_COOKIE_RADIUS_REF = 17f
private const val SWEET_COOKIE_CRUMB_HALF_W_REF = 13f
private const val SWEET_COOKIE_CRUMB_TOP_REF = 9f
private const val SWEET_COOKIE_CRUMB_BOTTOM_REF = 17f
private const val SWEET_TILE_HALF_REF = 28f
private const val SWEET_TILE_CORNER_REF = 3f
private const val SWEET_GATE_TILE_COLOUR = 0xFFB0804E.toInt()
private const val SWEET_GATE_SLOT_COLOUR = 0xFF5A3A1C.toInt()
private const val SWEET_GATE_SLOT_HALF_W_REF = 0.8f
private const val SWEET_GATE_SLOT_HALF_H_REF = 22f
private const val SWEET_GATE_HINGE_DX_REF = 5f
private const val SWEET_GATE_HINGE_R_REF = 2.2f
private const val SWEET_GOLD_TILE_COLOUR = 0xFFFFD35A.toInt()
private const val SWEET_FACE_HALF_REF = 23f
private const val SWEET_FACE_CORNER_REF = 2f
private const val SWEET_FACE_GEM_HALF_REF = 9f
private const val SWEET_FACE_GEM_COLOUR = 0xFFB9E4FF.toInt()
private const val SWEET_PLAIN_TILE_COLOUR = 0xFF9A8E80.toInt()
private const val SWEET_FACE_INNER_COLOUR = 0xFF6C6660.toInt()
private const val SWEET_FACE_DOT_HALF_REF = 6f
private const val SWEET_FACE_DOT_COLOUR = 0xFF5AA8C8.toInt()
private const val SWEET_DIM_COLOUR = 0x99000000.toInt()
private const val SWEET_PICK_STROKE_REF = 3f
private const val SWEET_PICK_COLOUR = 0xFFFF9AB4.toInt()
private const val SWEET_BAR_Y_EXTENT = 3.62f
private const val SWEET_EDIT_BAR_LEFT = 4.1f
private const val SWEET_EDIT_BAR_TOP = 3.3f
private const val SWEET_EDIT_BAR_RIGHT = 3.1f
private const val SWEET_EDIT_BAR_BOTTOM = 5.1f
private const val SWEET_EDIT_BAR_CORNER_REF = 12f
private const val SWEET_BAR_LABEL_OFFSET_X = 0.5f
private const val SWEET_BAR_LABEL_SIZE_REF = 13f
private const val SWEET_EDIT_BUTTON_Y_EXTENT = 4.4f
private const val SWEET_CANCEL_BUTTON_OFFSET = 2.1f
private const val SWEET_BUTTON_HALF_W = 1.4f
private const val SWEET_BUTTON_HALF_H_REF = 20f
private const val SWEET_CANCEL_BUTTON_COLOUR = 0xFF5F5040.toInt()
private const val SWEET_COMPLETE_BUTTON_OFFSET = 1.1f
private const val SWEET_COMPLETE_BUTTON_COLOUR = 0xFF8A5626.toInt()
private const val SWEET_EDIT_BUTTON_TEXT_SIZE_REF = 15f
private const val SWEET_LIMIT_BAR_OFFSET = 0.5f
private const val SWEET_LIMIT_BAR_HALF_W = 2.75f
private const val SWEET_LIMIT_BAR_HALF_H_REF = 17f
// Lysstyrke 98 som i spillet (94-104); under 80 tror scanneren, at bjælken er trykket ned, og læser ikke tallet.
private const val SWEET_LIMIT_BAR_COLOUR = 0xFF765D4C.toInt()
private const val SWEET_LIMIT_LABEL_OFFSET = 0.9f
private const val SWEET_DIGIT_START_OFFSET = 1.4f
private const val SWEET_DIGIT_DX_REF = 14f
private const val SWEET_SLASH_DX_REF = 7f
private const val SWEET_DIGIT_TEXT_SIZE_REF = 14f
private const val SWEET_LOCK_TEXT_OFFSET = 0.6f
private const val SWEET_LOCK_TEXT_COLOUR = 0xFFDCC4B6.toInt()

@SuppressLint("ViewConstructor")
private class SweetBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val round = SweetPractice()
    override val primaryLabel get() = if (round.awaitingAccept) "Accept" else "Draw"
    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rnd = Random(SystemClock.uptimeMillis())
    private var candies = IntArray(SWEET_KIND_COUNT); private var cookies = IntArray(SWEET_KIND_COUNT)
    private val tiles = IntArray(SweetGift.CELLS)          // 0 = almindelig, 1 = guld, 2 = Golden Gate
    // hvilken af de fire præmier et guldfelt viser på Golden Board
    private val face = IntArray(SweetGift.CELLS)
    private val faceCols = intArrayOf(0xFF7A7090.toInt(), 0xFFC8508C.toInt(), 0xFF2F8F6A.toInt(), 0xFF2F6FC0.toInt())
    private var golden = false
    private val picked = ArrayList<Int>()
    private var candy = -1; private var cookie = -1        // trukket type i denne runde
    private val candyCols = intArrayOf(
        0xFFF39A22.toInt(),
        0xFF4FB02E.toInt(),
        0xFF2D8CE8.toInt(),
        0xFFD02A2A.toInt(),
        0xFF7A35C8.toInt(),
        0xFFF9EEF6.toInt()
    )
    private val cookieCols = intArrayOf(
        0xFF9A5A28.toInt(),
        0xFFF6F1EA.toInt(),
        0xFF35231E.toInt(),
        // Tydeligt fra den brune; ligner to kager hinanden for meget, afviser scanneren brættet.
        0xFFC8203C.toInt(),
        0xFF6E9A3A.toInt(),
        0xFFE8B838.toInt()
    )

    private var kind: android.widget.TextView? = null                     // knappen, der skifter mellem de to bræt
    private val painter = SweetPainter()
    private val touch = SweetTouch()

    init { newRound(false) }

    private fun newRound(gold: Boolean) {
        golden = gold
        kind?.text = kindLabel()
        round.newRound()
        picked.clear(); candy = -1; cookie = -1
        candies = IntArray(SWEET_KIND_COUNT) { rnd.nextInt(SWEET_KIND_COUNT) };
                cookies = IntArray(SWEET_KIND_COUNT) { rnd.nextInt(SWEET_KIND_COUNT) }
        tiles.fill(0)
        val at = (0 until SweetGift.CELLS).shuffled(rnd)
        for (i in 0 until SWEET_GOLD_TILE_COUNT) { tiles[at[i]] = 1; face[at[i]] = if (gold) i else 0 }
        if (!gold) for (i in SWEET_GOLD_TILE_COUNT until SWEET_KIND_COUNT) tiles[at[i]] = 2
        refresh()
    }

    private fun refresh(text: String? = null) {
        val pending = round.pending
        onStatus(text ?: when {
            pending != null -> "${pending.summary} · Tap Accept to continue"
            round.editing -> "Pick two tiles, then Complete"
            round.left == 0 -> "No swaps left · tap Draw"
            else -> "Tap the bar to swap (${round.left}/2), or Draw"
        })
        invalidate()
    }

    private fun kindLabel() = if (golden) "Normal Board" else "Golden Board"

    override fun extraControl(ctx: Context): View = Ui.button(ctx, kindLabel(), "sec", small = true) {
        handler.removeCallbacksAndMessages(null); newRound(!golden)
        PracticePanel.forTool(ToolId.SWEET)?.reset()       // forklaringen gjaldt det gamle bræt
    }.also { kind = it }

    override fun onPrimary() {
        if (round.drawing) return
        if (round.awaitingAccept) {
            val gate = round.accept()
            if (gate != null) newRound(gate)
        } else if (round.beginDraw()) {
            beginDrawAnimation()
        }
    }

    private fun beginDrawAnimation() {
        candy = candies[rnd.nextInt(SWEET_KIND_COUNT)]
        refresh("Drawing a candy…")
        handler.postDelayed({ cookie = cookies[rnd.nextInt(SWEET_KIND_COUNT)]; refresh("Drawing a cookie…") },
                SWEET_COOKIE_DRAW_MS)
        handler.postDelayed({
            val won = (0 until SweetGift.CELLS).filter { cookies[it / SWEET_KIND_COUNT] == cookie &&
                    candies[it % SWEET_KIND_COUNT] == candy }
            val gate = won.any { tiles[it] == 2 }
            round.resolve(won.size, won.count { tiles[it] == 1 }, gate)
            refresh()
        }, SWEET_RESOLVE_MS)
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        val wasDrawing = round.drawing
        round.cancelDraw()
        if (wasDrawing) { candy = -1; cookie = -1 }
        if (!round.awaitingAccept && !round.editing) refresh()
    }

    private fun grid(): SweetGiftGrid {
        val fit = PracticeGeometry.fit(area(), PracticeGeometry.SWEET)
        return SweetGiftGrid(fit.x(SWEET_GRID_CENTER_X_REF + SWEET_GRID_PITCH_SHIFT * SweetGiftGrid.PITCH),
                fit.y(SWEET_GRID_CENTER_Y_REF), fit.scale)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        touch.handle(e)
        return true
    }

    override fun onDraw(c: Canvas) {
        painter.draw(c)
    }

    private inner class SweetTouch {
        fun handle(e: MotionEvent) {
            if (e.actionMasked != MotionEvent.ACTION_UP || round.drawing) return
            val g = grid()
            if (round.editing) tapEditing(e, g) else tapIdle(e, g)
        }

        private fun tapIdle(e: MotionEvent, g: SweetGiftGrid) {
            if (round.awaitingAccept || round.left <= 0) return
            val onBar = e.x in g.cx - SWEET_BAR_LEFT_EXTENT * g.pitch..
                    g.cx + SWEET_BAR_RIGHT_EXTENT * g.pitch &&
                    e.y in g.cy + SWEET_BAR_TOP_EXTENT * g.pitch..g.cy + SWEET_BAR_BOTTOM_EXTENT * g.pitch
            if (onBar && round.openEditing()) refresh()
        }

        private fun tapEditing(e: MotionEvent, g: SweetGiftGrid) {
            if (e.y in g.cy + SWEET_BUTTON_TOP_EXTENT * g.pitch..g.cy + SWEET_BUTTON_BOTTOM_EXTENT * g.pitch) {
                tapButton(e, g)
            } else {
                tapTile(e, g)
            }
        }

        private fun tapButton(e: MotionEvent, g: SweetGiftGrid) {
            if (e.x < g.cx - SWEET_BUTTON_SPLIT_OFFSET * g.pitch) {
                picked.clear(); round.cancelEditing()
            } else {
                val swapped = picked.size == 2
                if (swapped) {
                    val (a, b) = picked
                    tiles[a] = tiles[b].also { tiles[b] = tiles[a] }
                    face[a] = face[b].also { face[b] = face[a] }
                }
                picked.clear()
                round.finishEditing(swapped)
            }
            refresh()
        }

        private fun tapTile(e: MotionEvent, g: SweetGiftGrid) {
            val i = (0 until SweetGift.CELLS).firstOrNull {
                kotlin.math.abs(e.x - g.x(it)) < g.half && kotlin.math.abs(e.y - g.y(it)) < g.half
            }
            if (i == null) return
            if (!picked.remove(i) && picked.size < 2) picked.add(i)
            refresh()
        }
    }

    private inner class SweetPainter {
        private lateinit var cv: Canvas
        private lateinit var g: SweetGiftGrid
        private var k = 0f
        private var pitch = 0f

        fun draw(c: Canvas) {
            cv = c
            cv.drawColor(0xFFC09A88.toInt())
            g = grid()
            k = g.scale
            pitch = g.pitch
            drawFrame()
            drawCandies()
            drawTiles()
            drawBar()
        }

        private fun drawFrame() {
            val frame = if (golden) 0xFFF5E59A.toInt() else 0xFFD9CBB2.toInt()
            p.style = Paint.Style.FILL; p.color = frame
            cv.drawRoundRect(
                g.cx - SWEET_FRAME_NEG_EXTENT * pitch,
                g.cy - SWEET_FRAME_NEG_EXTENT * pitch,
                g.cx + SWEET_FRAME_POS_EXTENT * pitch,
                g.cy + SWEET_FRAME_POS_EXTENT * pitch,
                SWEET_FRAME_CORNER_REF * k,
                SWEET_FRAME_CORNER_REF * k,
                p
            )
            p.color = 0xFF46352A.toInt()
            cv.drawRect(g.cx - SWEET_BOARD_EXTENT * pitch, g.cy - SWEET_BOARD_EXTENT * pitch,
                    g.cx + SWEET_BOARD_EXTENT * pitch, g.cy + SWEET_BOARD_EXTENT * pitch, p)
        }

        private fun drawCandies() {
            for (i in 0 until SWEET_KIND_COUNT) {
                val x = g.candyX(i); val y = g.candyY
                p.color = candyCols[candies[i]]
                path.rewind()
                path.moveTo(x - SWEET_CANDY_WRAP_X_REF * k, y - SWEET_CANDY_WRAP_Y_REF * k)
                path.lineTo(x, y)
                path.lineTo(x - SWEET_CANDY_WRAP_X_REF * k, y + SWEET_CANDY_WRAP_Y_REF * k)
                path.close()
                path.moveTo(x + SWEET_CANDY_WRAP_X_REF * k, y - SWEET_CANDY_WRAP_Y_REF * k); path.lineTo(x, y);
                        path.lineTo(x + SWEET_CANDY_WRAP_X_REF * k, y + SWEET_CANDY_WRAP_Y_REF * k); path.close()
                cv.drawPath(path, p); cv.drawCircle(x, y, SWEET_CANDY_RADIUS_REF * k, p)
                // Mønster som i spillet; scanneren afviser ensfarvede ikoner.
                p.color = SWEET_CANDY_HIGHLIGHT_COLOUR; cv.drawCircle(x - SWEET_CANDY_HIGHLIGHT_DX_REF * k,
                        y - SWEET_CANDY_HIGHLIGHT_DY_REF * k, SWEET_CANDY_HIGHLIGHT_R_REF * k, p)
                p.color = SWEET_CANDY_STRIPE_COLOUR; cv.drawRect(x - SWEET_CANDY_STRIPE_HALF_W_REF * k,
                        y + SWEET_CANDY_STRIPE_TOP_REF * k, x + SWEET_CANDY_STRIPE_HALF_W_REF * k,
                        y + SWEET_CANDY_STRIPE_BOTTOM_REF * k, p)
                val cy = g.cookieY(i)
                p.color = cookieCols[cookies[i]]; cv.drawCircle(g.cookieX, cy, SWEET_COOKIE_RADIUS_REF * k, p)
                p.color = 0xFF7A4A20.toInt()
                cv.drawRect(g.cookieX - SWEET_COOKIE_CRUMB_HALF_W_REF * k, cy + SWEET_COOKIE_CRUMB_TOP_REF * k,
                        g.cookieX + SWEET_COOKIE_CRUMB_HALF_W_REF * k, cy + SWEET_COOKIE_CRUMB_BOTTOM_REF * k, p)
            }
        }

        private fun drawTiles() {
            for (i in 0 until SweetGift.CELLS) {
                val x = g.x(i); val y = g.y(i); val h = SWEET_TILE_HALF_REF * k
                drawTileFace(i, x, y, h)
                drawTileMarks(i, x, y, h)
            }
        }

        private fun drawTileFace(i: Int, x: Float, y: Float, h: Float) {
            when (tiles[i]) {
                2 -> {
                    p.style = Paint.Style.FILL; p.color = SWEET_GATE_TILE_COLOUR
                    box(x, y, h, h, SWEET_TILE_CORNER_REF * k)
                    p.color = SWEET_GATE_SLOT_COLOUR; cv.drawRect(x - SWEET_GATE_SLOT_HALF_W_REF * k,
                            y - SWEET_GATE_SLOT_HALF_H_REF * k, x + SWEET_GATE_SLOT_HALF_W_REF * k,
                            y + SWEET_GATE_SLOT_HALF_H_REF * k, p)
                    p.color = 0xFFF2D9A0.toInt()
                    cv.drawCircle(x - SWEET_GATE_HINGE_DX_REF * k, y, SWEET_GATE_HINGE_R_REF * k, p)
                    cv.drawCircle(x + SWEET_GATE_HINGE_DX_REF * k, y, SWEET_GATE_HINGE_R_REF * k, p)
                }
                1 -> {
                    p.style = Paint.Style.FILL; p.color = SWEET_GOLD_TILE_COLOUR
                    box(x, y, h, h, SWEET_TILE_CORNER_REF * k)
                    p.style = Paint.Style.FILL; p.color = faceCols[face[i]]
                    box(x, y, SWEET_FACE_HALF_REF * k, SWEET_FACE_HALF_REF * k, SWEET_FACE_CORNER_REF * k)
                    p.style = Paint.Style.FILL; p.color = SWEET_FACE_GEM_COLOUR
                    box(x, y, SWEET_FACE_GEM_HALF_REF * k, SWEET_FACE_GEM_HALF_REF * k,
                            SWEET_FACE_GEM_HALF_REF * k)
                }
                else -> {
                    p.style = Paint.Style.FILL; p.color = SWEET_PLAIN_TILE_COLOUR
                    box(x, y, h, h, SWEET_TILE_CORNER_REF * k)
                    p.style = Paint.Style.FILL; p.color = SWEET_FACE_INNER_COLOUR
                    box(x, y, SWEET_FACE_HALF_REF * k, SWEET_FACE_HALF_REF * k, SWEET_FACE_CORNER_REF * k)
                    p.style = Paint.Style.FILL; p.color = SWEET_FACE_DOT_COLOUR
                    box(x, y, SWEET_FACE_DOT_HALF_REF * k, SWEET_FACE_DOT_HALF_REF * k,
                            SWEET_FACE_DOT_HALF_REF * k)
                }
            }
        }

        private fun drawTileMarks(i: Int, x: Float, y: Float, h: Float) {
            val won = if (candy < 0) {
                false
            } else if (candies[i % SWEET_KIND_COUNT] != candy) {
                false
            } else {
                cookie < 0 || cookies[i / SWEET_KIND_COUNT] == cookie
            }
            val selectedElsewhere = picked.isNotEmpty() && i !in picked
            val wrongCandy = candy >= 0 && !won
            if (selectedElsewhere || wrongCandy) {
                p.style = Paint.Style.FILL; p.color = SWEET_DIM_COLOUR
                box(x, y, h, h, SWEET_TILE_CORNER_REF * k)
            }
            if (i in picked) {
                p.style = Paint.Style.STROKE; p.strokeWidth = SWEET_PICK_STROKE_REF * k; p.color = SWEET_PICK_COLOUR
                cv.drawRect(x - h, y - h, x + h, y + h, p)
            }
        }

        private fun drawBar() {
            val by = g.cy + SWEET_BAR_Y_EXTENT * pitch
            when {
                round.editing -> {
                    p.style = Paint.Style.FILL; p.color = 0xFF7A4418.toInt()
                    cv.drawRoundRect(
                        g.cx - SWEET_EDIT_BAR_LEFT * pitch,
                        g.cy + SWEET_EDIT_BAR_TOP * pitch,
                        g.cx + SWEET_EDIT_BAR_RIGHT * pitch,
                        g.cy + SWEET_EDIT_BAR_BOTTOM * pitch,
                        SWEET_EDIT_BAR_CORNER_REF * k,
                        SWEET_EDIT_BAR_CORNER_REF * k,
                        p
                    )
                    label("Select a reward to change:", g.cx - SWEET_BAR_LABEL_OFFSET_X * pitch, by,
                            SWEET_BAR_LABEL_SIZE_REF * k)
                    val y = g.cy + SWEET_EDIT_BUTTON_Y_EXTENT * pitch
                    p.style = Paint.Style.FILL; p.color = SWEET_CANCEL_BUTTON_COLOUR
                    box(g.cx - SWEET_CANCEL_BUTTON_OFFSET * pitch, y, SWEET_BUTTON_HALF_W * pitch,
                            SWEET_BUTTON_HALF_H_REF * k, SWEET_BUTTON_HALF_H_REF * k)
                    p.style = Paint.Style.FILL; p.color = SWEET_COMPLETE_BUTTON_COLOUR
                    box(g.cx + SWEET_COMPLETE_BUTTON_OFFSET * pitch, y, SWEET_BUTTON_HALF_W * pitch,
                            SWEET_BUTTON_HALF_H_REF * k, SWEET_BUTTON_HALF_H_REF * k)
                    label("Cancel", g.cx - SWEET_CANCEL_BUTTON_OFFSET * pitch, y, SWEET_EDIT_BUTTON_TEXT_SIZE_REF * k)
                    label("Complete", g.cx + SWEET_COMPLETE_BUTTON_OFFSET * pitch, y,
                            SWEET_EDIT_BUTTON_TEXT_SIZE_REF * k)
                }
                round.left > 0 -> {
                    p.style = Paint.Style.FILL; p.color = SWEET_LIMIT_BAR_COLOUR
                    box(g.cx - SWEET_LIMIT_BAR_OFFSET * pitch, by, SWEET_LIMIT_BAR_HALF_W * pitch,
                            SWEET_LIMIT_BAR_HALF_H_REF * k, SWEET_LIMIT_BAR_HALF_H_REF * k)
                    label("Position change limit", g.cx - SWEET_LIMIT_LABEL_OFFSET * pitch, by,
                            SWEET_BAR_LABEL_SIZE_REF * k)
                    // Cifrene står med fast afstand som i spillet; scanneren sammenligner dem.
                    val x = g.cx + SWEET_DIGIT_START_OFFSET * pitch
                    label("${round.left}", x - SWEET_DIGIT_DX_REF * k, by, SWEET_DIGIT_TEXT_SIZE_REF * k)
                    label("/", x - SWEET_SLASH_DX_REF * k, by, SWEET_DIGIT_TEXT_SIZE_REF * k)
                    label("2", x, by, SWEET_DIGIT_TEXT_SIZE_REF * k)
                }
                // Lysebrun som i spillet: scanneren kender den låste bjælke på, at teksten næsten ikke lyser op.
                else -> label(
                    if (round.awaitingAccept) "Tap Accept to continue" else "Rewards cannot be changed during drawing.",
                    g.cx - SWEET_LOCK_TEXT_OFFSET * pitch, by, SWEET_BAR_LABEL_SIZE_REF * k, SWEET_LOCK_TEXT_COLOUR)
            }
        }

        private fun box(x: Float, y: Float, w: Float, h: Float, r: Float) {
            cv.drawRoundRect(x - w, y - h, x + w, y + h, r, r, p)
        }

        private fun label(s: String, x: Float, y: Float, size: Float, col: Int = Color.WHITE) {
            p.style = Paint.Style.FILL
            p.color = col
            p.textSize = size
            p.textAlign = Paint.Align.CENTER
            p.typeface = Ui.BOLD
            cv.drawText(s, x, y - (p.ascent() + p.descent()) / 2, p)
        }
    }
}

// ------------------------------------------------------------------ 7. Screenshot

internal fun sweetBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    SweetBenchView(ctx, onStatus)
