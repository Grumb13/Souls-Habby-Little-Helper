package dev.grumb13.soulshelper.bubble

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.eventRow
import dev.grumb13.soulshelper.opacityRow
import dev.grumb13.soulshelper.toolList

// Guidekortet og arket med værktøjer og indstillinger.

private const val CARD_HEAD_PADDING_DP = 10
private const val CARD_ICON_TILE_DP = 34
private const val CARD_ICON_TILE_RADIUS = 11f
private const val CARD_TITLE_TEXT_SP = 15f
private const val CARD_SUB_TEXT_SP = 11.5f
private const val CARD_ICON_GAP_DP = 10
private const val CARD_SUB_GAP_DP = 2
private const val ICON_BUTTON_BG = 0x12FFFFFF
private const val ICON_BUTTON_RADIUS_DP = 17f
private const val ICON_BUTTON_ICON_DP = 18
private const val ICON_BUTTON_SIZE_DP = 34
private const val GUIDE_RADIUS_DP = 24f
private const val GUIDE_PADDING_DP = 14
private const val CARD_ELEVATION_DP = 12f
private const val TAB_SELECTED_BG = 0x387B5CFF
private const val TAB_RADIUS_DP = 15f
/** Kant om den valgte fane (0x8C8B5CFF som negativ Int). */
private const val TAB_SELECTED_STROKE = -0x7374A301
private const val TAB_BG = 0x0DFFFFFF
private const val TAB_TEXT_SP = 12f
private const val TAB_PADDING_H_DP = 12
private const val TAB_MIN_HEIGHT_DP = 30
private const val TAB_GAP_DP = 6
private const val TAB_ROW_BOTTOM_GAP_DP = 10
private const val GUIDE_MAX_HEIGHT_FRACTION = 0.55f
private const val GUIDE_BUTTON_TOP_GAP_DP = 4
private const val GUIDE_WIDTH_DP = 400
private const val SHEET_RADIUS_DP = 26f
private const val SHEET_PADDING_H_DP = 14
private const val SHEET_PADDING_TOP_DP = 10
private const val GRABBER_COLOR = 0x33FFFFFF
private const val GRABBER_RADIUS_DP = 2f
private const val GRABBER_WIDTH_DP = 36
private const val GRABBER_HEIGHT_DP = 4
private const val GRABBER_BOTTOM_GAP_DP = 10
private const val CLOSE_BUTTON_GAP_DP = 6
private const val TOOLS_HINT_TEXT_SP = 11.5f
private const val TOOLS_HINT_PADDING_START_DP = 4
private const val TOOLS_HINT_PADDING_TOP_DP = 10
private const val SHEET_MAX_HEIGHT_FRACTION = 0.60f
private const val SETTINGS_ROW_TOP_PADDING_DP = 10
private const val SETTINGS_BUTTON_GAP_DP = 8

internal fun HelperService.cardHead(
    icon: Int,
    color: Int,
    title: String,
    sub: String?,
    right: View?
): LinearLayout = Ui.horizontal(this).apply {
    setPadding(0, 0, 0, dp(CARD_HEAD_PADDING_DP))
    addView(Ui.iconTile(this@cardHead, icon, color, CARD_ICON_TILE_DP, CARD_ICON_TILE_RADIUS))
    val col = Ui.vertical(this@cardHead)
    col.addView(Ui.text(this@cardHead, title, CARD_TITLE_TEXT_SP, Ui.ON, Ui.HEAVY))
    sub?.let { col.addView(Ui.text(this@cardHead, it, CARD_SUB_TEXT_SP, Ui.MUTED).apply {
        setPadding(0, dp(CARD_SUB_GAP_DP), 0, 0)
    }) }
    addView(col, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(CARD_ICON_GAP_DP) })
    right?.let { addView(it) }
}

internal fun HelperService.iconButton(res: Int, desc: String, onClick: () -> Unit) = FrameLayout(this).apply {
    background = Ui.rounded(this@iconButton, ICON_BUTTON_BG, ICON_BUTTON_RADIUS_DP)
    contentDescription = desc
    addView(
        Ui.icon(this@iconButton, res, Ui.ON, ICON_BUTTON_ICON_DP),
        FrameLayout.LayoutParams(dp(ICON_BUTTON_ICON_DP), dp(ICON_BUTTON_ICON_DP), Gravity.CENTER)
    )
    layoutParams = LinearLayout.LayoutParams(dp(ICON_BUTTON_SIZE_DP), dp(ICON_BUTTON_SIZE_DP))
    setOnClickListener { onClick() }
}

/** Guidekortet: et event uden værktøj åbner sin guide her, ovenpå spillet. */
internal fun HelperService.openGuide(ev: Event) {
    val card = Ui.vertical(this).apply {
        background = Ui.rounded(this@openGuide, Ui.SHEET, GUIDE_RADIUS_DP, Ui.LINE)
        setPadding(
            dp(GUIDE_PADDING_DP), dp(GUIDE_PADDING_DP), dp(GUIDE_PADDING_DP), dp(GUIDE_PADDING_DP)
        )
        elevation = dp(CARD_ELEVATION_DP)
    }
    card.addView(Ui.eventRow(this, ev, "Guide", iconButton(R.drawable.ic_close, "Close") { closeLayer() }))
    val body = Ui.vertical(this)
    val tabs = ev.tabs.filter { it.sections.isNotEmpty() }
    val fill = { i: Int ->
        body.removeAllViews()
        tabs[i].sections.forEach { body.addView(Ui.section(this, it)) }
    }
    if (tabs.size > 1) card.addView(
        guideTabs(tabs.map { it.name }, fill),
        Ui.lp().apply { bottomMargin = dp(TAB_ROW_BOTTOM_GAP_DP) }
    )
    fill(0)
    card.addView(scroller(body, GUIDE_MAX_HEIGHT_FRACTION))
    card.addView(Ui.button(this, "Open in app", "sec", small = true) {
        closeLayer()
        openApp(ev.id)
    }, Ui.lp().apply { topMargin = dp(GUIDE_BUTTON_TOP_GAP_DP) })
    showLayer(scrim(card, Gravity.CENTER, GUIDE_WIDTH_DP))
}

private fun HelperService.guideTabs(names: List<String>, onPick: (Int) -> Unit): View {
    val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
    val row = Ui.horizontal(this)
    names.forEachIndexed { i, name ->
        row.addView(Ui.text(this, name, TAB_TEXT_SP, Ui.MUTED, Ui.HEAVY).apply {
            gravity = Gravity.CENTER; setPadding(dp(TAB_PADDING_H_DP), 0, dp(TAB_PADDING_H_DP), 0)
            minHeight = dp(TAB_MIN_HEIGHT_DP)
            setOnClickListener { paintTabs(row, i); onPick(i) }
        }, LinearLayout.LayoutParams(wrap, wrap).apply { marginEnd = dp(TAB_GAP_DP) })
    }
    paintTabs(row, 0)
    return HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }
}

private fun HelperService.paintTabs(row: LinearLayout, selected: Int) {
    for (k in 0 until row.childCount) (row.getChildAt(k) as TextView).apply {
        background = if (k == selected) Ui.rounded(
                this@paintTabs, TAB_SELECTED_BG, TAB_RADIUS_DP, TAB_SELECTED_STROKE
            )
            else Ui.rounded(this@paintTabs, TAB_BG, TAB_RADIUS_DP)
        setTextColor(if (k == selected) Color.WHITE else Ui.MUTED)
    }
}

/** Ruller, når indholdet fylder mere end [fraction] af skærmens højde. */
private fun HelperService.scroller(content: View, fraction: Float): ScrollView = object : ScrollView(this) {
    override fun onMeasure(w: Int, h: Int) =
        super.onMeasure(w, MeasureSpec.makeMeasureSpec((screenH * fraction).toInt(), MeasureSpec.AT_MOST))
}.apply { isVerticalScrollBarEnabled = false; addView(content) }

/** Arket fra tandhjulet: Tools-fanen, og tandhjulet i arket skifter til Settings. */
internal fun HelperService.openSheet(settings: Boolean) {
    val card = Ui.vertical(this).apply {
        background = Ui.rounded(this@openSheet, Ui.SHEET, SHEET_RADIUS_DP, Ui.LINE)
        setPadding(dp(SHEET_PADDING_H_DP), dp(SHEET_PADDING_TOP_DP), dp(SHEET_PADDING_H_DP), dp(SHEET_PADDING_H_DP))
        elevation = dp(CARD_ELEVATION_DP)
    }
    card.addView(View(this).apply { background = Ui.rounded(this@openSheet, GRABBER_COLOR, GRABBER_RADIUS_DP) },
        LinearLayout.LayoutParams(dp(GRABBER_WIDTH_DP), dp(GRABBER_HEIGHT_DP)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(GRABBER_BOTTOM_GAP_DP)
        })
    card.addView(
        cardHead(
            if (settings) R.drawable.ic_gear else R.drawable.ic_grid,
            Ui.VIOLET,
            if (settings) "Settings" else "Tools",
            null,
            sheetButtons(settings)
        )
    )
    card.addView(scroller(if (settings) sheetSettings() else sheetTools(), SHEET_MAX_HEIGHT_FRACTION))
    showLayer(scrim(card, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, SHEET_WIDTH_DP))
}

/** Skift mellem Tools og Settings, og luk. */
private fun HelperService.sheetButtons(settings: Boolean) = Ui.horizontal(this).apply {
    addView(iconButton(
        if (settings) R.drawable.ic_grid else R.drawable.ic_gear,
        if (settings) "Tools" else "Settings"
    ) {
        openSheet(!settings)
    })
    addView(iconButton(R.drawable.ic_close, "Close") {
        closeLayer()
    }, LinearLayout.LayoutParams(dp(ICON_BUTTON_SIZE_DP), dp(ICON_BUTTON_SIZE_DP)).apply {
        marginStart = dp(CLOSE_BUTTON_GAP_DP)
    })
}

private fun HelperService.sheetTools(): View {
    val body = Ui.vertical(this)
    body.addView(Ui.toolList(this, prefs, inApp = false) { closeLayer(); startTool(it) })
    body.addView(Ui.text(
        this,
        "Guides open from the bubble. Turn them on or off in the app under Tools.",
        TOOLS_HINT_TEXT_SP,
        Ui.MUTED
    ).apply {
        val side = dp(TOOLS_HINT_PADDING_START_DP)
        setPadding(side, dp(TOOLS_HINT_PADDING_TOP_DP), side, 0)
    })
    return body
}

private fun HelperService.sheetSettings(): View {
    val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
    val box = Ui.vertical(this)
    box.addView(Ui.group(this,
        Ui.row(this, "Size", null, Ui.segmented(this, listOf("S", "M", "L"), prefs.bubbleSize) {
            prefs.bubbleSize = it
        }),
        Ui.opacityRow(this, prefs),
        Ui.row(this, "Only over Souls", "Hidden in other apps", Ui.Switch(this, prefs.onlySouls) {
            prefs.onlySouls = it
        }),
        Ui.row(this, "Hint card", null, Ui.segmented(
            this,
            listOf("Top", "Bottom"),
            if (prefs.hintBottom) 1 else 0
        ) {
            prefs.hintBottom = it == 1
        }),
    ))
    val row = Ui.horizontal(this).apply { setPadding(0, dp(SETTINGS_ROW_TOP_PADDING_DP), 0, 0) }
    row.addView(Ui.button(this, "Open app", "sec", small = true) {
        closeLayer()
        openApp(null)
    }, Ui.lp(0, wrap, 1f).apply { marginEnd = dp(SETTINGS_BUTTON_GAP_DP) })
    row.addView(Ui.button(this, "Stop bubble", "danger", small = true) {
        closeLayer()
        prefs.bubbleOn = false
    }, Ui.lp(0, wrap, 1f))
    box.addView(row)
    return box
}
