package dev.grumb13.soulshelper.collage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import dev.grumb13.soulshelper.Ui

/** Valgene på collagesiden. */
class CollageStyle(val names: Boolean, val crop: Crop)

/** Tegner collagen, både det lille eksempel på skærmen og den færdige fil, så de altid er ens. */
object CollageRenderer {
    /** Tekststørrelser og hjørneradius i layoutets enheder. */
    private const val LABEL_TEXT_DP = 24
    private const val EMPTY_TEXT_DP = 16
    private const val EMPTY_CORNER_DP = 8
    private const val BOX_W_INDEX = 2
    private const val BOX_H_INDEX = 3

    /** Fyld i en tom plads (0xFF16162A som negativ Int). */
    private const val EMPTY_FILL = -0x00E9E9D6
    /** [size]: billedets bredde og højde, eller null på en tom plads. Kun holdene i [teams] er med. */
    fun layout(state: CollageState, style: CollageStyle, picture: Float, teams: List<Int> = state.filled.ifEmpty {
        listOf(0)
    }, size: (Slot) -> Pair<Int, Int>?): CollageLayout {
        val pages = state.pages
        fun tallest(p: Int) = teams.mapNotNull { t ->
            size(Slot(t, p))?.let { (w, h) -> style.crop.rows(p, h).let { (a, b) -> (b - a) / w.toFloat() } }
        }.maxOrNull()
        val spare = pages.firstNotNullOfOrNull { tallest(it) } ?: 2f
        return CollageLayout.of(teams, pages, { tallest(it) ?: spare }, style.names, picture)
    }

    /** [picture] kaldes for ét billede ad gangen; [after] kan slippe det igen, før det næste hentes. */
    fun draw(c: Canvas, l: CollageLayout, crop: Crop, picture: (Slot) -> Bitmap?, after: (Bitmap) -> Unit = {}) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = Ui.BG; c.drawRect(0f, 0f, l.width, l.height, p)
        p.typeface = Ui.HEAVY; p.textSize = LABEL_TEXT_DP * l.unit; p.color = Ui.ON
        for (t in l.labels) c.drawText("Team ${t.team + 1}", t.x, t.y, p)
        val dst = RectF(); val src = Rect()
        for (cell in l.cells) {
            val b = picture(cell.slot)
            if (b == null) {
                p.color = EMPTY_FILL
                c.drawRoundRect(
                    cell.x, cell.y, cell.x + cell.w, cell.y + cell.h,
                    EMPTY_CORNER_DP * l.unit, EMPTY_CORNER_DP * l.unit, p
                )
                p.color = Ui.DIM; p.typeface = Ui.BOLD; p.textSize = EMPTY_TEXT_DP * l.unit
                p.textAlign = Paint.Align.CENTER
                c.drawText("No picture", cell.x + cell.w / 2, cell.y + cell.h / 2, p); p.textAlign = Paint.Align.LEFT
                continue
            }
            val (top, end) = crop.rows(cell.slot.page, b.height)
            val box = cell.fit(b.width.toFloat(), (end - top).toFloat())
            val x = box[0]; val y = box[1]; val w = box[BOX_W_INDEX]; val h = box[BOX_H_INDEX]
            src.set(0, top, b.width, end); dst.set(x, y, x + w, y + h)
            p.color = Ui.ON; c.drawBitmap(b, src, dst, p)
            after(b)
        }
    }
}
