package dev.grumb13.soulshelper

import android.graphics.Color
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Shape

/** Events-fanen og den enkelte begivenhedsskærm, bygget ind i [MainActivity]s body. */

internal fun MainActivity.eventsScreen() {
    h2("Events", "Guides and tips for each event. Some also have a tool for the bubble.")
    for (ev in Content.events) body.addView(eventListRow(ev), Ui.lp().apply { bottomMargin = dp(SECTION_GAP_DP) })
}

/** Én række i eventlisten: banner eller ikonflise, navn, undertekst, GUIDE-mærke og chevron. */
private fun MainActivity.eventListRow(ev: Event): LinearLayout {
    val ban = ev.banner
    val row = Ui.horizontal(this).apply {
        minimumHeight = dp(if (ban != null) EVENT_ROW_BANNER_MIN_HEIGHT else EVENT_ROW_MIN_HEIGHT)
        setPadding(dp(if (ban != null) 0 else EVENT_ROW_SIDE_PAD_DP), dp(EVENT_ROW_PAD_DP),
                dp(EVENT_ROW_PAD_DP), dp(EVENT_ROW_PAD_DP))
        background = when {
            ban != null -> Ui.bannerCard(
                context,
                ban,
                0xFF18182E.toInt(),
                EVENT_CARD_CORNER_RADIUS,
                Ui.withAlpha(ev.color, EVENT_BANNER_ALPHA),
                fadeStart = BANNER_FADE_START,
                fadeEnd = BANNER_FADE_END
            )
            else -> Ui.rounded(context, Ui.CARD, EVENT_CARD_CORNER_RADIUS, CARD_STROKE_COLOR)
        }
        setOnClickListener { openEvent = ev; eventTab = 0; render() }
    }
    if (ban == null) row.addView(Ui.iconTile(this, ev.icon, ev.color, EVENT_ICON_TILE_SIZE,
            EVENT_ICON_TILE_RADIUS))
    val col = Ui.vertical(this)
    col.addView(Ui.text(this, ev.name, EVENT_TITLE_TEXT_SIZE, Ui.ON, Ui.BOLD))
    col.addView(Ui.text(this, ev.subtitle, SUBTITLE_TEXT_SIZE, Ui.MUTED).apply { setPadding(0,
            dp(TEXT_TOP_PAD_DP), 0, 0) })
    row.addView(col, Ui.lp(0, WRAP_CONTENT,
             1f).apply {
                 marginStart = dp(if (ban != null) EVENT_TEXT_MARGIN_BANNER_DP else EVENT_TEXT_MARGIN_DP)
             })
    // Stor skrift: mærket får sin egen linje, så navnet ikke bliver klemt.
    val big = resources.configuration.fontScale > LARGE_FONT_SCALE
    val tag = eventTag(ev)
    if (big) col.addView(tag, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
        topMargin = dp(TAG_BELOW_MARGIN_DP)
    }) else row.addView(tag)
    row.addView(Ui.icon(this, R.drawable.ic_chev_right, Ui.DIM, CHEVRON_ICON_SIZE).apply {
        (layoutParams as LinearLayout.LayoutParams).marginStart = dp(CHEVRON_MARGIN_START_DP)
    })
    return row
}

/** Mærket til højre i rækken: guide alene eller guide med værktøj. */
private fun MainActivity.eventTag(ev: Event): TextView {
    val kind = if (ev.tool != null) "GUIDE + TOOL" else "GUIDE"
    return Ui.text(this, kind, EVENT_TAG_TEXT_SIZE, if (ev.tool != null) Ui.CYAN else Ui.MUTED,
            Ui.HEAVY).apply {
        letterSpacing = TAG_LETTER_SPACING; setPadding(dp(TAG_SIDE_PAD_DP), dp(TAG_VERT_PAD_DP),
                dp(TAG_SIDE_PAD_DP), dp(TAG_VERT_PAD_DP))
        background = Ui.rounded(context, if (ev.tool != null) TOOL_TAG_BG else GHOST_BG,
                TAG_CORNER_RADIUS)
    }
}

internal fun MainActivity.eventScreen(ev: Event) {
    eventHeader(ev)
    eventTabs(ev)

    val t = ev.tabs[eventTab.coerceIn(0, ev.tabs.size - 1)]
    t.preview?.let { body.addView(HelperPreview(this, it), Ui.lp(-1,
            dp(PREVIEW_HEIGHT_DP)).apply { bottomMargin = dp(SECTION_GAP_DP) }) }
    if (t.preview == ToolId.BINGO) body.addView(Ui.group(this, Ui.bingoGoalRow(this, prefs)), Ui.lp().apply {
        bottomMargin = dp(SECTION_GAP_DP)
    })
    t.sections.forEach { body.addView(Ui.section(this, it)) }
    if (t.showShapes) shapes()

    ev.tool?.let { tool ->
        body.addView(Ui.button(this, "Start helper in bubble") {
            startTool(tool)
        }, Ui.lp().apply { topMargin = dp(SECTION_GAP_DP) })
    }
}

/** Overskriften på en begivenhedsskærm: banner eller ikonflise, navn og undertekst med værktøjsnote. */
private fun MainActivity.eventHeader(ev: Event) {
    val ban = ev.banner
    val head = Ui.horizontal(this).apply {
        if (ban != null) {
            minimumHeight = dp(EVENT_HEAD_MIN_HEIGHT_DP)
            setPadding(0, dp(EVENT_HEAD_PAD_V_DP), dp(EVENT_HEAD_PAD_END_DP), dp(EVENT_HEAD_PAD_V_DP))
            background = Ui.bannerCard(
                context,
                ban,
                0xFF141428.toInt(),
                EVENT_HEAD_CORNER_RADIUS,
                Ui.withAlpha(ev.color, EVENT_HEAD_ALPHA)
            )
        } else {
            setPadding(0, dp(EVENT_HEAD_TOP_PAD_DP), 0, dp(EVENT_HEAD_PAD_V_DP))
        }
    }
    if (ban == null) head.addView(Ui.iconTile(this, ev.icon, ev.color, EVENT_HEAD_ICON_TILE_SIZE,
            EVENT_HEAD_ICON_TILE_RADIUS))
    val col = Ui.vertical(this)
    col.addView(Ui.text(this, ev.name, EVENT_HEAD_TITLE_TEXT_SIZE, Ui.ON, Ui.HEAVY))
    col.addView(Ui.text(this, ev.subtitle + if (ev.tool != null) " · tool available" else "", SMALL_TEXT_SIZE,
            Ui.MUTED).apply {
        setPadding(0, dp(TEXT_TOP_PAD_DP), 0, 0)
    })
    head.addView(col, Ui.lp(0, WRAP_CONTENT,
             1f).apply {
                 marginStart = dp(if (ban != null) EVENT_HEAD_TEXT_MARGIN_BANNER_DP else EVENT_HEAD_TEXT_MARGIN_DP)
             })
    body.addView(head, Ui.lp().apply { if (ban != null) bottomMargin = dp(EVENT_HEAD_BOTTOM_MARGIN_DP) })
}

/** Fanevælgeren, når et event har mere end én guide. */
private fun MainActivity.eventTabs(ev: Event) {
    if (ev.tabs.size > 1) {
        val tabs = Ui.horizontal(this)
        ev.tabs.forEachIndexed { i, t ->
            val sel = i == eventTab
            tabs.addView(Ui.text(this, t.name, TAB_TEXT_SIZE, if (sel) Color.WHITE else Ui.MUTED, Ui.HEAVY).apply {
                gravity = Gravity.CENTER; minHeight = dp(TAB_MIN_HEIGHT_DP)
                background = tall(
                    if (sel) Ui.rounded(context, TAB_SELECTED_BG, TAB_RADIUS, TAB_SELECTED_STROKE)
                    else Ui.rounded(context, TAB_BG, TAB_RADIUS),
                    TAB_VERTICAL_INSET_DP
                )
                setPadding(dp(TAB_PAD_H_DP), 0, dp(TAB_PAD_H_DP), 0)
                isSelected = sel
                setOnClickListener { if (!sel) { eventTab = i; render() } }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(TAB_GAP_DP) })
        }
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        }, Ui.lp().apply { bottomMargin = dp(TAB_BOTTOM_MARGIN_DP) })
    }
}

private fun MainActivity.shapes() {
    val grid = Ui.vertical(this)
    val all = Shape.entries
    for (i in all.indices step 2) {
        val r = Ui.horizontal(this)
        for (k in i until minOf(i + 2, all.size)) {
            val (name, how) = Ui.shapeName(all[k])
            val card = Ui.vertical(this).apply {
                background = Ui.rounded(context, Ui.CARD, SHAPE_CARD_RADIUS, CARD_STROKE_COLOR)
                setPadding(dp(SHAPE_CARD_PAD_DP), dp(SHAPE_CARD_PAD_DP), dp(SHAPE_CARD_PAD_DP),
                        dp(SHAPE_CARD_PAD_DP))
                addView(Ui.ShapeView(context, all[k]))
                addView(Ui.text(context, name, BODY_TEXT_SIZE, Ui.ON, Ui.BOLD).apply { setPadding(0,
                        dp(SHAPE_NAME_TOP_PAD_DP), 0, 0) })
                addView(Ui.text(context, how, CAPTION_TEXT_SIZE, Ui.MUTED).apply { setPadding(0,
                        dp(SMALL_TOP_PAD_DP), 0, 0) })
            }
            r.addView(card, Ui.lp(0, WRAP_CONTENT,
                    1f).apply { marginEnd = if (k % 2 == 0) dp(SHAPE_CARD_GAP_DP) else 0 })
        }
        if (r.childCount == 1) r.addView(Ui.text(
            this,
            "The bright tile is the one you tap. All shapes cost the same.",
            SUBTITLE_TEXT_SIZE,
            Ui.MUTED
        ).apply {
            setPadding(dp(SHAPE_NOTE_START_PAD_DP), 0, 0, 0)
        }, Ui.lp(0, WRAP_CONTENT, 1f))
        grid.addView(r, Ui.lp().apply { bottomMargin = dp(SECTION_GAP_DP) })
    }
    body.addView(grid)
}
