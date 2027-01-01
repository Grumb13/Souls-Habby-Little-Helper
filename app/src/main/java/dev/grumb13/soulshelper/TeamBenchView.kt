package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import dev.grumb13.soulshelper.Ui.dp

private const val TEAM_TAB_COUNT = 5
private const val TEAM_TAB_COUNT_F = 5f
private const val TEAM_TAB_TOP_DP = 42f
private const val TEAM_PAGE_BOTTOM_DP = 56f
private const val TEAM_TAB_HEIGHT_DP = 44f
private const val TEAM_LAST_INDEX = 4
private const val TEAM_PAGE_HEIGHT_DP = 48f
private const val TEAM_HUE_0 = 24f
private const val TEAM_HUE_1 = 205f
private const val TEAM_HUE_2 = 285f
private const val TEAM_HUE_3 = 140f
private const val TEAM_HUE_4 = 350f
private const val TEAM_HUE_CIRCLE = 360f
private const val TEAM_BOX_CORNER_DP = 8f
private const val TEAM_GAP_DP = 6f
private const val TEAM_BG_SATURATION = 0.35f
private const val TEAM_BG_VALUE = 0.30f
private const val TEAM_SELECTED_SATURATION = 0.6f
private const val TEAM_SELECTED_VALUE = 0.75f
private const val TEAM_UNSELECTED_COLOUR = 0x55000000
private const val TEAM_CENTER_OFFSET = 0.5f
private const val TEAM_TAB_TEXT_Y_DP = 27f
private const val TEAM_TAB_TEXT_SIZE = 12f
private const val TEAM_PAGE_TEXT_Y_DP = 29f
private const val TEAM_PAGE_TEXT_SIZE = 14f
private const val TEAM_CONTENT_TOP_DP = 60f
private const val TEAM_TEAM_ROWS = 2
private const val TEAM_GEAR_ROWS = 5
private const val TEAM_DOUBLE_LINE_TEAMS = 2
private const val TEAM_TRIPLE_LINE_CARDS = 3
private const val TEAM_TEAM_HUE_STEP = 40
private const val TEAM_TEAM_SATURATION = 0.45f
private const val TEAM_TEAM_VALUE = 0.65f
private const val TEAM_LEVEL_BASE = 210
private const val TEAM_LEVEL_PER_TEAM = 7
private const val TEAM_LEVEL_PER_INDEX = 4
private const val TEAM_LEVEL_TEXT_SIZE = 15f
private const val TEAM_GEAR_COLS = 6
private const val TEAM_GEAR_HUE_X_STEP = 50
private const val TEAM_GEAR_HUE_Y_STEP = 20
private const val TEAM_GEAR_LABEL_SATURATION = 0.3f
private const val TEAM_GEAR_SLOT_SATURATION = 0.5f
private const val TEAM_GEAR_VALUE = 0.6f
private const val TEAM_GEAR_TEAM_STEP = 3
private const val TEAM_GEAR_TEXT_SIZE = 12f
private const val TEAM_TITLE_TOP_GAP_DP = 16f
private const val TEAM_TITLE_TEXT_SIZE = 20f

/**
 * Fem hold med hver en holdside og en gearside. Farve og tal er forskellige, så forbyttede billeder ses med det samme.
 */
@SuppressLint("ViewConstructor")
private class TeamBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var team = 0
    private var page = 0
    private val tab get() = area().width / TEAM_TAB_COUNT_F
    private val tabY get() = area().top + context.dp(TEAM_TAB_TOP_DP) // plads til overskriften over fanerne
    private val pageY get() = area().bottom - context.dp(TEAM_PAGE_BOTTOM_DP)
    private val contentTop get() = tabY + context.dp(TEAM_CONTENT_TOP_DP)
    private val contentRow get() =
        ((pageY - contentTop - context.dp(TEAM_GAP_DP)) /
            if (page == 0) TEAM_TEAM_ROWS else TEAM_GEAR_ROWS).coerceAtLeast(1f)

    init { status() }

    private fun status() { onStatus("Team ${team + 1} · ${if (page == 0) "Team" else "Gear"}"); invalidate() }
    override fun onPrimary() { team = 0; page = 0; status() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val a = area()
        if (a.width > 0 &&
                e.y in tabY..tabY + context.dp(TEAM_TAB_HEIGHT_DP)) team = ((e.x - a.left) / tab).toInt().coerceIn(0,
                TEAM_LAST_INDEX)
        if (a.width > 0 &&
                e.y in pageY..pageY + context.dp(TEAM_PAGE_HEIGHT_DP)) page = if (e.x < a.left + a.width / 2f) 0 else 1
        status(); return true
    }

    private fun tone(shift: Int, s: Float, v: Float) =
        Color.HSVToColor(floatArrayOf((floatArrayOf(TEAM_HUE_0, TEAM_HUE_1, TEAM_HUE_2, TEAM_HUE_3,
                TEAM_HUE_4)[team] + shift) % TEAM_HUE_CIRCLE, s, v))
    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        c.drawRoundRect(x, y, x + w, y + h, context.dp(TEAM_BOX_CORNER_DP), context.dp(TEAM_BOX_CORNER_DP), p)
    }
    private fun text(c: Canvas, s: String, x: Float, y: Float, sp: Float) {
        p.color = Color.WHITE
        p.textSize = context.dp(sp)
        p.textAlign = Paint.Align.CENTER
        p.typeface = Ui.BOLD
        c.drawText(s, x, y, p)
    }

    override fun onDraw(c: Canvas) {
        val a = area()
        if (a.width <= 0f || a.height <= 0f) return
        val g = context.dp(TEAM_GAP_DP); val w = a.width; val left = a.left
        c.drawColor(tone(0, TEAM_BG_SATURATION, TEAM_BG_VALUE))
        drawTabsAndPages(c, left, w, g)
        if (page == 0) drawTeamCards(c, left, w, g) else drawGearCards(c, left, w, g)
        text(
            c,
            if (page == 0) "Team ${team + 1}" else "Team ${team + 1} gear",
            left + w / 2,
            tabY - context.dp(TEAM_TITLE_TOP_GAP_DP),
            TEAM_TITLE_TEXT_SIZE
        )
    }

    private fun drawTabsAndPages(c: Canvas, left: Float, w: Float, g: Float) {
        for (i in 0 until TEAM_TAB_COUNT) {
            p.color = if (i == team) tone(0, TEAM_SELECTED_SATURATION, TEAM_SELECTED_VALUE)
                    else TEAM_UNSELECTED_COLOUR
            box(c, left + i * tab + g / 2, tabY, tab - g, context.dp(TEAM_TAB_HEIGHT_DP))
            text(c, "Team ${i + 1}", left + (i + TEAM_CENTER_OFFSET) * tab, tabY + context.dp(TEAM_TAB_TEXT_Y_DP),
                    TEAM_TAB_TEXT_SIZE)
        }
        for (i in 0..1) {
            p.color = if (i == page) tone(0, TEAM_SELECTED_SATURATION, TEAM_SELECTED_VALUE)
                    else TEAM_UNSELECTED_COLOUR
            box(c, left + i * w / 2 + g, pageY, w / 2 - 2 * g, context.dp(TEAM_PAGE_HEIGHT_DP))
            text(c, if (i == 0) "Team" else "Gear", left + (i + TEAM_CENTER_OFFSET) * w / 2,
                    pageY + context.dp(TEAM_PAGE_TEXT_Y_DP), TEAM_PAGE_TEXT_SIZE)
        }
    }

    private fun drawTeamCards(c: Canvas, left: Float, w: Float, g: Float) {
        val top = contentTop
        val row = contentRow
        for (i in 0 until TEAM_TAB_COUNT) {
            val n = if (i < TEAM_DOUBLE_LINE_TEAMS) 2 else TEAM_TRIPLE_LINE_CARDS
            val k = if (i < TEAM_DOUBLE_LINE_TEAMS) i else i - 2
            val cw = w / TEAM_TRIPLE_LINE_CARDS
            val x = left + (w - n * cw) / 2 + k * cw + g
            val y = top + (if (i < 2) 0f else row)
            p.color = tone(i * TEAM_TEAM_HUE_STEP, TEAM_TEAM_SATURATION, TEAM_TEAM_VALUE)
            box(c, x, y, cw - 2 * g, row - 2 * g)
            text(c, "Lv. ${TEAM_LEVEL_BASE + team * TEAM_LEVEL_PER_TEAM - i * TEAM_LEVEL_PER_INDEX}",
                    x + cw / 2 - g, y + row / 2, TEAM_LEVEL_TEXT_SIZE)
        }
    }

    private fun drawGearCards(c: Canvas, left: Float, w: Float, g: Float) {
        val top = contentTop
        val row = contentRow
        for (r in 0 until TEAM_GEAR_ROWS) for (k in 0 until TEAM_GEAR_COLS) {
            val cw = w / TEAM_GEAR_COLS
            val saturation = if (k == 0) TEAM_GEAR_LABEL_SATURATION else TEAM_GEAR_SLOT_SATURATION
            p.color = tone(k * TEAM_GEAR_HUE_X_STEP + r * TEAM_GEAR_HUE_Y_STEP,
                    saturation, TEAM_GEAR_VALUE)
            box(c, left + k * cw + g / 2, top + r * row, cw - g, row - g)
            text(
                c,
                if (k == 0) "H${r + 1}" else "+${team * TEAM_GEAR_TEAM_STEP + r + k}",
                left + (k + TEAM_CENTER_OFFSET) * cw,
                top + (r + TEAM_CENTER_OFFSET) * row,
                TEAM_GEAR_TEXT_SIZE
            )
        }
    }
}

internal fun teamBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    TeamBenchView(ctx, onStatus)
