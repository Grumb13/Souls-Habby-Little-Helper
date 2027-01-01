package dev.grumb13.soulshelper.bubble

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.collage.CollageState

internal fun CollageTool.start(body: LinearLayout): View? {
    val n = taken
    fun go() { svc.closeLayer(); svc.startCollage() }
    body.addView(choice(R.drawable.ic_camera, "Take screenshot", "Saved to your Gallery right away") { single() })
    if (n == 0) {
        body.addView(choice(R.drawable.ic_collage, "Team collage", "1 to 5 teams in one picture") {
            open(CollageTool.Page.SETUP)
        })
        return null
    }
    body.addView(choice(R.drawable.ic_collage, "Continue collage", "$n of ${state.slots.size} pictures taken") {
        go()
    })
    return buttons(button("Change or start over") { open(CollageTool.Page.SETUP) })
}

internal fun CollageTool.setup(body: LinearLayout): View {
    val n = taken; val all = state.slots.size; val stored = state.stored; val hidden = state.hidden
    setupChoices(body)
    setupSketch(body)
    return setupFooter(body, n, all, stored, hidden)
}

private fun CollageTool.setupChoices(body: LinearLayout) {
    fun set(teams: Int, gear: Boolean) { confirmStartOver = false; state.setup(teams, gear); changed(); render() }
    body.addView(Ui.group(svc,
        Ui.row(svc, "Teams", null, Ui.segmented(svc, (1..CollageState.MAX_TEAMS).map { "$it" }, state.teams - 1) {
            set(it + 1, state.gear)
        }.apply {
            for (i in 0 until childCount) (getChildAt(i) as TextView).minWidth = dp(SEGMENT_MIN_WIDTH_DP)
        }),
        Ui.row(svc, "Per team", null, Ui.segmented(svc, listOf("Team", "Team + gear"), if (state.gear) 1 else 0) {
            set(state.teams, it == 1)
        }),
    ))
}

private fun CollageTool.setupSketch(body: LinearLayout) {
    body.addView(LayoutSketch(
        svc,
        state.teams,
        state.gear,
        svc.screenH / svc.screenW.toFloat()
    ), Ui.lp(-1, dp(SKETCH_HEIGHT_DP)).apply {
        topMargin = dp(SKETCH_TOP_GAP_DP)
    })
    body.addView(Ui.text(
        svc,
        if (state.gear) "Green is the team, blue is its gear" else "This is how your picture will look",
        SKETCH_CAPTION_TEXT_SP,
        Ui.MUTED
    ).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(SKETCH_CAPTION_TOP_PADDING_DP), 0, 0)
    })
}

private fun CollageTool.setupFooter(body: LinearLayout, n: Int, all: Int, stored: Int, hidden: Int): View {
    fun go() { svc.closeLayer(); svc.startCollage() }
    fun startOver() { confirmStartOver = false; state.clear(); changed(); go() }
    return when {
        stored == 0 -> buttons(button("Start · $all picture${if (all > 1) "s" else ""}", "pri") { go() })
        confirmStartOver -> {
            val pics = if (stored > 1) "pictures" else "picture"
            val extra = if (hidden > 0) ", including the $hidden hidden" else ""
            body.addView(note("Delete all $stored $pics$extra? This can't be undone."))
            buttons(
                button("Cancel") { confirmStartOver = false; render() },
                button(if (hidden > 0) "Delete all & start" else "Delete & start over", "danger") { startOver() })
        }
        else -> {
            val msg = if (n == 0) "You have $hidden hidden picture${if (hidden > 1) "s" else ""} from last time."
            else "You have $n of $all pictures from last time" + (if (hidden > 0) ", plus $hidden hidden." else ".")
            body.addView(note(msg))
            buttons(button("Start over", "danger") {
                confirmStartOver = true
                render()
            }, button("Continue", "pri") { go() })
        }
    }
}
