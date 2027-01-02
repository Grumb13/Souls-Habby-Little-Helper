package dev.grumb13.soulshelper.bubble

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui

// ------------------------------------------------------------------ arkene

internal fun CollageTool.forget() {
    sel = null; selTeam = null; moving = null; dragging = false; confirmStartOver = false
}

internal fun CollageTool.open(p: CollageTool.Page) {
    page = p; if (p != CollageTool.Page.PICTURE) forget()
    val h = host
    if (h != null && svc.collageOpen(h)) { render(); return }
    val card = Ui.vertical(svc).apply {
        background = Ui.rounded(svc, Ui.SHEET, COLLAGE_SHEET_RADIUS_DP, Ui.LINE)
        setPadding(
            dp(COLLAGE_SHEET_PADDING_H_DP), dp(COLLAGE_SHEET_PADDING_TOP_DP),
            dp(COLLAGE_SHEET_PADDING_H_DP), dp(COLLAGE_SHEET_PADDING_H_DP)
        )
    }
    // Det forrige lag lukkes her, og [closed] rydder dets ark: gem først det nye, når det er kommet på skærmen.
    val shown = svc.showSheet(card) { back() }
    if (!svc.collageOpen(shown)) return
    sheet = card; host = shown
    render()
}

internal fun CollageTool.back() = when (page) {
    CollageTool.Page.COLLAGE, CollageTool.Page.PICTURE -> if (saving) Unit else open(CollageTool.Page.PICTURES)
    CollageTool.Page.SETUP -> open(CollageTool.Page.START)
    else -> svc.closeLayer()
}

internal fun CollageTool.render() {
    val card = sheet ?: return
    if (dragging) return
    slotImages.clear(); pictureView = null; pictureSlot = null; preview = null
    val y = (card.getChildAt(2) as? ScrollView)?.scrollY ?: 0
    card.removeAllViews()
    val body = Ui.vertical(svc)
    val (title, sub) = pageTitle()
    val acts = pageActions(body)
    addGrabber(card)
    addHeader(card, title, sub)
    val scroll = addScroll(card, body)
    acts?.let { card.addView(it, Ui.lp().apply { topMargin = dp(ACTIONS_TOP_GAP_DP) }) }
    if (y > 0) scroll.post { scroll.scrollTo(0, y) }
}

private fun CollageTool.pageTitle(): Pair<String, String?> = when (page) {
    CollageTool.Page.START -> Content.collage.name to "What do you want to take?"
    CollageTool.Page.SETUP -> "Team collage" to "Your teams and gear in one picture"
    CollageTool.Page.PICTURES -> "Pictures" to picturesHelp()
    CollageTool.Page.PICTURE -> (sel?.let { state.name(it) } ?: "") to null
    CollageTool.Page.COLLAGE -> "Your collage" to collageHelp()
}

private fun CollageTool.pageActions(body: LinearLayout): View? = when (page) {
    CollageTool.Page.START -> start(body)
    CollageTool.Page.SETUP -> setup(body)
    CollageTool.Page.PICTURES -> pictures(body)
    CollageTool.Page.PICTURE -> picture(body)
    CollageTool.Page.COLLAGE -> collage(body)
}

private fun CollageTool.addGrabber(card: LinearLayout) {
    card.addView(View(svc).apply {
        background = Ui.rounded(svc, COLLAGE_GRABBER_COLOR, COLLAGE_GRABBER_RADIUS_DP)
    }, LinearLayout.LayoutParams(dp(COLLAGE_GRABBER_WIDTH_DP), dp(COLLAGE_GRABBER_HEIGHT_DP)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        bottomMargin = dp(COLLAGE_GRABBER_BOTTOM_GAP_DP)
    })
}

private fun CollageTool.addHeader(card: LinearLayout, title: String, sub: String?) {
    card.addView(Ui.horizontal(svc).apply {
        setPadding(0, 0, 0, dp(HEADER_BOTTOM_PADDING_DP))
        if (page != CollageTool.Page.START && page != CollageTool.Page.PICTURES) {
            addView(round(R.drawable.ic_back, "Back") { back() })
        } else addView(
            Ui.iconTile(
                svc, R.drawable.ic_collage, Content.collage.color,
                HEADER_ICON_TILE_DP, HEADER_ICON_TILE_RADIUS
            )
        )
        addView(Ui.vertical(svc).apply {
            addView(Ui.text(svc, title, HEADER_TITLE_TEXT_SP, Ui.ON, Ui.HEAVY))
            sub?.let {
                addView(Ui.text(svc, it, HEADER_SUB_TEXT_SP, Ui.MUTED).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }, Ui.lp(0, COLLAGE_WRAP, 1f).apply { marginStart = dp(HEADER_ICON_GAP_DP) })
        addView(round(R.drawable.ic_close, "Close") { svc.closeLayer() })
    })
}

private fun CollageTool.addScroll(card: LinearLayout, body: LinearLayout): ScrollView {
    val max = maxOf(dp(SCROLL_MIN_HEIGHT_DP), roomH() - dp(SHEET_RESERVED_HEIGHT_DP))
    val scroll = object : ScrollView(svc) {
        override fun onMeasure(w: Int, h: Int) =
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST))
    }.apply { isVerticalScrollBarEnabled = false; addView(body) }
    card.addView(scroll)
    return scroll
}

internal fun CollageTool.roomH() = svc.screenH - svc.insets.top - svc.insets.bottom - dp(ROOM_MARGIN_DP)

internal val CollageTool.sheetW get() = minOf(svc.screenW - dp(ROOM_MARGIN_DP), dp(SHEET_MAX_WIDTH_DP)) -
    dp(SHEET_INNER_PADDING_DP)
