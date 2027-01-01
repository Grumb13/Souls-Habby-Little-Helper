package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.collage.Slot

internal fun CollageTool.fillBar(b: LinearLayout) {
    b.removeAllViews(); picturesButton = null
    val s = state.current; val n = taken
    val (title, sub) = barMessage(s)
    val top = Ui.horizontal(svc).apply {
        addView(barHeading(title, sub, n), Ui.lp(0, COLLAGE_WRAP, 1f).apply { marginStart = dp(SMALL_GAP_DP) })
    }
    top.addView(round(
        R.drawable.ic_chev,
        if (prefs.collageBarBottom) "Move bar up" else "Move bar down",
        if (prefs.collageBarBottom) ROTATE_HALF_TURN_DEG else 0f
    ) {
        prefs.collageBarBottom = !prefs.collageBarBottom; refresh()
    })
    top.addView(cameraButton(s))
    b.addView(top)
    if (PracticePanel.forTool(ToolId.COLLAGE) != null) barStrip(b, s)
    if (saving) return
    b.addView(barButtons(n, s))
}

private fun CollageTool.barMessage(s: Slot?): Pair<String, String> = problem ?: when {
    saving -> "Saving your collage" to "This takes a few seconds."
    s == null -> "All pictures taken" to "Check them, or tap Done."
    state.retaking -> "Retake ${state.name(s)}" to "The old one stays until you take a new one."
    else -> state.name(s) to "Open it in the game, then tap the camera."
}

private fun CollageTool.barHeading(title: String, sub: String, n: Int) = Ui.vertical(svc).apply {
    addView(
        Ui.text(
            svc, "Team collage · $n of ${state.slots.size}".uppercase(),
            BAR_LABEL_TEXT_SP, Ui.DIM, Ui.BOLD
        ).apply { letterSpacing = BAR_LABEL_SPACING }
    )
    addView(Ui.text(svc, title, BAR_TITLE_TEXT_SP, Ui.ON, Ui.HEAVY).apply { setPadding(0, dp(2), 0, 0) })
    addView(Ui.text(svc, sub, BAR_SUB_TEXT_SP, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
}

private fun CollageTool.cameraButton(s: Slot?): View {
    // Bliver stående uden virkning, når alt er taget: ellers rammer et dobbelttryk den knap, der rykker ind på
    // pladsen.
    val ready = s != null && !saving
    return FrameLayout(svc).apply {
        isEnabled = ready; if (!ready) alpha = DISABLED_ALPHA
        background = Ui.gradient(svc, CAMERA_BUTTON_RADIUS_DP); contentDescription = "Take picture"
        foreground = Ui.rounded(svc, 0, CAMERA_BUTTON_RADIUS_DP, CAMERA_OUTLINE, CAMERA_OUTLINE_DP)
        addView(
            Ui.icon(svc, R.drawable.ic_camera, Ui.ON, CAMERA_ICON_DP),
            FrameLayout.LayoutParams(dp(CAMERA_ICON_DP), dp(CAMERA_ICON_DP), Gravity.CENTER)
        )
        setOnClickListener { snap() }
        layoutParams = LinearLayout.LayoutParams(dp(CAMERA_BUTTON_DP), dp(CAMERA_BUTTON_DP)).apply {
            marginStart = dp(SMALL_GAP_DP)
        }
    }
}

private fun CollageTool.barStrip(b: LinearLayout, s: Slot?) {
    // En kolonne pr. hold. Ingen private skærmbilleder i miniatureoversigten.
    val strip = Ui.horizontal(svc).apply { gravity = Gravity.CENTER }
    for (team in 0 until state.teams) {
        val column = Ui.vertical(svc)
        for (slot in state.team(team)) {
            column.addView(stripCell(slot, s), Ui.lp(dp(STRIP_CELL_WIDTH_DP), dp(STRIP_CELL_HEIGHT_DP)).apply {
                topMargin = dp(2)
            })
        }
        strip.addView(column, Ui.lp(COLLAGE_WRAP).apply { marginEnd = dp(SMALL_GAP_DP) })
    }
    strip.addView(
        Ui.text(svc, if (state.gear) "Team · Gear below" else "One slot per team", STRIP_TEXT_SP, Ui.MUTED)
    )
    b.addView(strip, Ui.lp().apply { topMargin = dp(SMALL_GAP_DP) })
}

private fun CollageTool.stripCell(slot: Slot, s: Slot?): View {
    val filled = state.shot(slot) != null
    val tone = if (!filled) Ui.LINE else if (slot.page == 0) Ui.GREEN else Ui.CYAN
    return View(svc).apply {
        background = Ui.rounded(svc, tone, 2f, if (slot == s) Ui.ON else 0)
        contentDescription = state.name(slot) + if (filled) ", taken" else ", empty"
    }
}

private fun CollageTool.barButtons(n: Int, s: Slot?): View = buttons(
    button("Pictures $n") {
        if (!svc.busy) { state.cancelRetake(); open(CollageTool.Page.PICTURES) }
    }.also { picturesButton = it },
    if (state.retaking) button("Cancel retake") {
        if (!svc.busy) { if (state.cancelRetake()) open(CollageTool.Page.PICTURES) else refresh() }
    }
    else button("Retake last", on = state.last != null) {
        if (!svc.busy) state.last?.let { problem = null; state.retake(listOf(it), false); refresh() }
    },
    button("Done", if (s == null) "pri" else "sec", n > 0) {
        if (!svc.busy) { state.cancelRetake(); open(CollageTool.Page.COLLAGE) }
    },
).apply { setPadding(0, dp(BUTTONS_TOP_PADDING_DP), 0, 0) }

/** Billedet flyver ned i "Pictures", så man ser, at det blev taget. */
internal fun CollageTool.fly(b: Bitmap) {
    val to = picturesButton
    if (to == null || !ValueAnimator.areAnimatorsEnabled()) return
    val v = ImageView(svc).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER }
    val box = FrameLayout(svc).apply { addView(v, FrameLayout.LayoutParams(-1, -1)) }
    val lp = svc.overlayLp(
        -1,
        -1,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    )
    if (runCatching { svc.wm.addView(box, lp) }.isSuccess) {
        fly = box
        box.post {
            val at = IntArray(2).also { to.getLocationOnScreen(it) }
            v.animate().scaleX(FLY_END_SCALE).scaleY(FLY_END_SCALE).alpha(FLY_END_ALPHA)
                .translationX(at[0] + to.width / 2f - box.width / 2f).translationY(
                    at[1] + to.height / 2f - box.height / 2f
                )
                .setDuration(FLY_DURATION_MS).withEndAction { if (fly === box) land() }.start()
        }
    }
}

internal fun CollageTool.land() { fly?.let { runCatching { svc.wm.removeView(it) } }; fly = null }
