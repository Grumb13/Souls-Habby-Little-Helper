package dev.grumb13.soulshelper.bubble

import android.content.res.ColorStateList
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.collage.CollageState

// ------------------------------------------------------------------ den færdige collage

/** Et hold helt uden billeder er slet ikke med; mangler kun det ene, står dets plads tom. */
internal fun CollageTool.collageHelp(): String {
    val holes = (0 until state.teams).map { t -> state.team(t).count { state.shot(it) == null } }
    val gaps = holes.filter { it < state.pages.size }.sum()
    return when {
        gaps > 0 -> "$gaps missing picture${if (gaps > 1) "s are" else " is"} left empty."
        holes.any { it > 0 } -> "Teams without pictures are left out."
        else -> "Tap or pinch to zoom."
    }
}

internal fun CollageTool.collage(body: LinearLayout): View {
    val view = collagePreview(body)
    collageRows(body, view)
    problem?.let { (a, b) -> body.addView(note("$a. $b")) }
    return if (saving) buttons(button("Saving…", on = false) {})
    else buttons(button("Edit") {
        problem = null
        open(CollageTool.Page.PICTURES)
    }, button("Save & share") { export(true) }, button("Save to Gallery", "pri") { export(false) })
}

private fun CollageTool.collagePreview(body: LinearLayout): CollagePreview {
    val view = CollagePreview(
        svc, state, { prefs.collageStyle() },
        minOf(dp(PREVIEW_MAX_HEIGHT_DP), roomH() * 2 / PREVIEW_HEIGHT_DIVISOR)
    ) { thumb(it) }
    preview = view
    body.addView(view, Ui.lp().apply { bottomMargin = dp(PREVIEW_BOTTOM_GAP_DP) })
    return view
}

private fun CollageTool.collageRows(body: LinearLayout, view: CollagePreview) {
    val rows = arrayListOf(cropRow())
    if (prefs.collageCrop) rows += cropControls(view)
    rows += Ui.row(svc, "Team numbers", null, Ui.Switch(svc, prefs.collageNames) {
        prefs.collageNames = it
        view.update()
    }.apply {
        contentDescription = "Team numbers"
    })
    if (state.filled.size > 1) rows += Ui.row(svc, "Share as", if (split) "Easier to read" else null,
        Ui.segmented(svc, listOf("One picture", "One per team"), if (split) 1 else 0) {
            prefs.collageSplit = it == 1
            render()
        })
    body.addView(Ui.groupList(svc, rows))
}

private fun CollageTool.cropRow(): View =
    Ui.row(svc, "Crop", if (prefs.collageCrop) "Remembered for next time"
        else "Off: the full screen is used",
        Ui.Switch(svc, prefs.collageCrop) { prefs.collageCrop = it; cropPage = 0; render() }.apply {
            contentDescription = "Crop"
        })

private fun CollageTool.cropControls(view: CollagePreview): View = Ui.vertical(svc).apply {
    setPadding(0, dp(CROP_TOP_PADDING_DP), 0, dp(CROP_BOTTOM_PADDING_DP))
    val p = if (state.gear) cropPage else 0
    if (state.gear) addView(Ui.row(svc, "Crop all pictures of", null, Ui.segmented(svc, CollageState.PAGES, p) {
        cropPage = it
        render()
    }))
    listOf("Top", "Bottom").forEachIndexed { i, l ->
        addView(Ui.horizontal(svc).apply {
            addView(
                Ui.text(svc, l, CROP_LABEL_TEXT_SP, Ui.MUTED),
                LinearLayout.LayoutParams(dp(CROP_LABEL_WIDTH_DP), COLLAGE_WRAP)
            )
            addView(SeekBar(svc).apply {
                max = CROP_MAX_PERCENT
                progress = prefs.collageCut(p * 2 + i); contentDescription = "Crop ${l.lowercase()}"
                progressTintList = ColorStateList.valueOf(Ui.VIOLET)
                thumbTintList = ColorStateList.valueOf(Ui.ON)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar?, v: Int, user: Boolean) {
                        if (user) { prefs.setCollageCut(p * 2 + i, v); view.update() }
                    }
                    override fun onStartTrackingTouch(b: SeekBar?) {
                        this@apply.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    override fun onStopTrackingTouch(b: SeekBar?) = Unit
                })
            }, Ui.lp(0, dp(SEEK_ROW_HEIGHT_DP), 1f))
        })
    }
}

/** Ét billede pr. hold er lettere at læse, når der er mange hold. Spillerens eget valg går forud. */
internal val CollageTool.split get() = state.filled.size > 1 && (prefs.collageSplit ?: (state.filled.size > 2))
