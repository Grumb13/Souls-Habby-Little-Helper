package dev.grumb13.soulshelper.bubble

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.collage.CollageLayout
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.Slot

// ------------------------------------------------------------------ billedsiden

internal fun CollageTool.picturesHelp(): String {
    val m = moving; val team = selTeam; val selected = sel
    return when {
        m != null -> "Tap the new place for ${state.name(m)}."
        team != null -> if (state.gear) "Team ${team + 1}: team and gear move together."
        else "Team ${team + 1} selected"
        selected != null -> "${state.name(selected)} selected"
        else -> "$taken of ${state.slots.size} taken. Tap to change, drag to swap."
    }
}

internal fun CollageTool.pictures(body: LinearLayout): View {
    val teams = state.teams; val pages = state.pages; val rows = CollageLayout.rows(teams, state.gear)
    // Felterne gøres så store, at det hele kan ses uden at rulle, når der er plads til det.
    val shape = state.slots.firstNotNullOfOrNull { s ->
        thumb(s)?.let { it.height / it.width.toFloat() }
    } ?: (svc.screenH / svc.screenW.toFloat())
    val gap = dp(GRID_GAP_DP); val lab = dp(GRID_LABEL_HEIGHT_DP)
    val apart = dp(GRID_TEAM_GAP_DP); val across = rows.max()   // apart: luft mellem to hold
    val free = roomH() - dp(GRID_RESERVED_HEIGHT_DP)
    val w = minOf(
        (sheetW - (across - 1) * apart) / (across * pages.size) - gap,
        ((free / rows.size - lab - 2 * gap) / shape).toInt(),
        dp(SLOT_MAX_WIDTH_DP)
    )
    val cw = maxOf(w, dp(SLOT_MIN_WIDTH_DP)); val ch = (cw * shape).toInt()
    val h = host ?: error("no sheet host")
    val drag = CollageDrag(h, { dragging = it }) { from, to ->
        if (from is Slot && to is Slot) state.swap(from, to) else if (from is Int && to is Int)
            state.moveTeam(from, to)
        edited()
    }
    // Samme opstilling som den færdige collage: holdnavnet over holdets billeder.
    val grid = PictureGrid(this, drag, GridMetrics(gap, lab, apart, cw, ch)).build(rows)
    body.addView(grid, Ui.lp(COLLAGE_WRAP, COLLAGE_WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
    // Linjen har altid sin plads, så felterne ikke flytter sig under fingeren, når den dukker op.
    body.addView(note(state.undoLabel ?: "", "Undo") {
        state.undo()
        edited()
    }.apply { if (state.undoLabel == null) visibility = View.INVISIBLE })
    return picturesActions(teams)
}

private fun CollageTool.picturesActions(teams: Int): View {
    val t = selTeam; val s = sel
    return when {
        moving != null -> buttons(button("Cancel") { moving = null; render() })
        t != null -> buttons(
            button("Earlier", on = t > 0) { state.moveTeam(t, t - 1); edited(t - 1) },
            button("Later", on = t < teams - 1) { state.moveTeam(t, t + 1); edited(t + 1) },
            button("Retake") { retake(state.team(t)) },
            button("Delete", "danger", teams > 1) { state.deleteTeam(t); edited() })
        s != null -> buttons(
            button("View") { page = CollageTool.Page.PICTURE; render() },
            button("Retake") { retake(listOf(s)) },
            button("Swap", on = state.slots.size > 1) { moving = s; sel = null; render() },
            button("Delete", "danger") { state.delete(s); edited() })
        else -> buttons(listOfNotNull(
            if (teams < CollageState.MAX_TEAMS) button("Add team") { state.addTeam(); edited() } else null,
            button(if (taken < state.slots.size) "Keep going" else "Back to game") { svc.closeLayer() },
            button("Done", "pri", taken > 0) { open(CollageTool.Page.COLLAGE) }))
    }
}

internal fun CollageTool.tap(s: Slot, has: Boolean) {
    val m = moving
    when {
        m == s -> { moving = null; render() }
        m != null -> { state.swap(m, s); edited() }
        has -> { selTeam = null; sel = if (sel == s) null else s; render() }
        else -> { state.aim(s); svc.closeLayer() }
    }
}

internal fun CollageTool.retake(list: List<Slot>) { state.retake(list, true); problem = null; svc.closeLayer() }

internal fun CollageTool.edited(team: Int? = null) {
    forget(); selTeam = team; changed(); page = CollageTool.Page.PICTURES; render()
}

internal fun CollageTool.picture(body: LinearLayout): View {
    val s = sel ?: error("no selected slot")
    val b = thumb(s); val h = roomH() - dp(PICTURE_RESERVED_HEIGHT_DP)
    val iv = ImageView(svc).apply {
        setImageBitmap(b)
        adjustViewBounds = true
        maxHeight = h
        contentDescription = state.name(s)
    }
    pictureView = iv; pictureSlot = s
    body.addView(iv, Ui.lp(COLLAGE_WRAP, COLLAGE_WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
    return buttons(button("Retake") { retake(listOf(s)) }, button("Delete", "danger") { state.delete(s); edited() })
}

/** Målene for gitteret på billedsiden. */
private class GridMetrics(val gap: Int, val lab: Int, val apart: Int, val cw: Int, val ch: Int)

/** Holdnavne og felter i gitteret på billedsiden. */
private class PictureGrid(
    private val tool: CollageTool,
    private val drag: CollageDrag,
    private val metrics: GridMetrics
) {
    fun build(rows: List<Int>): View {
        val gap = metrics.gap; val lab = metrics.lab; val apart = metrics.apart
        val cw = metrics.cw; val ch = metrics.ch
        val grid = Ui.vertical(tool.svc); var n = 0
        for (count in rows) grid.addView(Ui.horizontal(tool.svc).apply {
            repeat(count) { i ->
                val team = n++
                addView(Ui.vertical(tool.svc).apply {
                    addView(label(team), Ui.lp(-1, lab).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) })
                    addView(Ui.horizontal(tool.svc).apply {
                        for (s in tool.state.team(team)) addView(
                            slot(s),
                            LinearLayout.LayoutParams(cw, ch).apply {
                                setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
                            }
                        )
                    })
                }, LinearLayout.LayoutParams(COLLAGE_WRAP, COLLAGE_WRAP).apply { if (i > 0) marginStart = apart })
            }
        }, Ui.lp(COLLAGE_WRAP, COLLAGE_WRAP))
        return grid
    }

    private fun label(t: Int) = Ui.text(
        tool.svc, "Team ${t + 1}", GRID_TEAM_TEXT_SP,
        if (tool.selTeam == t) Ui.AMBER else Ui.MUTED, Ui.BOLD
    ).apply {
        gravity = Gravity.CENTER; maxLines = 1
        background = Ui.rounded(
            tool.svc, TEAM_BG, TEAM_RADIUS_DP, if (tool.selTeam == t) Ui.AMBER else 0,
            TEAM_STROKE_SELECTED_DP
        )
        contentDescription = "Team ${t + 1}, move, retake or delete"
        setOnClickListener {
            if (tool.moving == null) {
                tool.sel = null; tool.selTeam = if (tool.selTeam == t) null else t; tool.render()
            }
        }
        drag.add(this, t, t, tool.moving == null) { null }
    }

    private fun edge(s: Slot, next: Boolean) = when {
        tool.sel == s || tool.moving == s -> Ui.AMBER
        next -> Ui.CYAN
        else -> SLOT_EDGE_DEFAULT
    }

    private fun content(s: Slot, b: Bitmap?, has: Boolean, next: Boolean): View {
        if (has) return ImageView(tool.svc).apply {
            setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP
            tool.slotImages[s] = this
        }
        return Ui.vertical(tool.svc).apply {
            gravity = Gravity.CENTER
            val c = if (next) Ui.CYAN else Ui.DIM
            addView(Ui.icon(tool.svc, R.drawable.ic_plus, c, PLUS_ICON_DP))
            addView(Ui.text(tool.svc, CollageState.PAGES[s.page], SLOT_PAGE_TEXT_SP, c, Ui.BOLD).apply {
                gravity = Gravity.CENTER
            })
        }
    }

    private fun slot(s: Slot): View {
        val has = tool.state.shot(s) != null; val b = tool.thumb(s); val next = !has && s == tool.state.current
        return FrameLayout(tool.svc).apply {
            val edge = edge(s, next)
            background = Ui.rounded(tool.svc, SLOT_BG, SLOT_RADIUS_DP); clipToOutline = true
            foreground = Ui.rounded(
                tool.svc, 0, SLOT_RADIUS_DP, edge,
                if (edge == SLOT_EDGE_DEFAULT) SLOT_STROKE_IDLE_DP else SLOT_STROKE_ACTIVE_DP
            )
            contentDescription = tool.state.name(s) + if (has) "" else ", empty"
            addView(content(s, b, has, next), FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { tool.tap(s, has) }
            drag.add(this, s, s.team, has && tool.moving == null) { b }
        }
    }
}
