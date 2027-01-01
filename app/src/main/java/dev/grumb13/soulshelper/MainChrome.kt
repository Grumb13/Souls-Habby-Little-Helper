package dev.grumb13.soulshelper

import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService

/** Fælles skærmdele for [MainActivity]: navigation, topbar-chip og fælles overskrift. */

internal fun MainActivity.h2(t: String, sub: String) {
    body.addView(Ui.text(this, t, H2_TITLE_TEXT_SIZE, Ui.ON, Ui.HEAVY).apply {
        letterSpacing = H2_LETTER_SPACING
        setPadding(dp(H2_SIDE_PAD_DP), dp(H2_TOP_PAD_DP), 0, dp(H2_SIDE_PAD_DP))
    })
    body.addView(Ui.text(this, sub, BODY_TEXT_SIZE, Ui.MUTED).apply { setPadding(dp(H2_SIDE_PAD_DP), 0, 0,
            dp(H2_SUB_BOTTOM_PAD_DP)) })
}

internal fun MainActivity.goBack() {
    if (openEvent != null) { openEvent = null; render() } else finish()
}

internal fun MainActivity.refreshSettings() {
    if (tab != TAB_SETTINGS || openEvent != null) return
    val y = scroll.scrollY
    render()
    scroll.post { if (tab == TAB_SETTINGS && openEvent == null) scroll.scrollTo(0, y) }
}

internal fun MainActivity.render() {
    body.removeAllViews()
    val ev = openEvent
    when {
        ev != null -> eventScreen(ev)
        tab == TAB_EVENTS -> eventsScreen()
        tab == TAB_TOOLS -> toolsScreen()
        else -> settingsScreen()
    }
    back.visibility = if (ev != null) View.VISIBLE else View.GONE
    title.text = if (ev != null) "" else "Souls Helper"
    renderChip()
    renderNav()
    scroll.scrollTo(0, 0)
    updateBack()
}

internal fun MainActivity.updateBack() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val d = onBackInvokedDispatcher
    backCb?.let { d.unregisterOnBackInvokedCallback(it) }
    backCb = null
    if (openEvent != null) {
        backCb = OnBackInvokedCallback {
            goBack()
        }.also { d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
    }
}

internal fun MainActivity.renderChip() {
    val running = serviceEnabled() && HelperService.connected && prefs.bubbleOn
    chip.text = if (running) "Bubble on" else "Bubble off"
    val dot = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setColor(if (running) Ui.GREEN else Ui.DIM); setSize(dp(STATUS_DOT_SIZE_DP), dp(STATUS_DOT_SIZE_DP))
    }
    chip.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
}

internal fun MainActivity.renderNav() {
    val selection = tab.takeIf { openEvent == null }
    if (nav.childCount > 0 && navSelection == selection) return
    navSelection = selection
    nav.removeAllViews()
    listOf(
        Triple(TAB_EVENTS, R.drawable.ic_cal, "Events"),
        Triple(TAB_TOOLS, R.drawable.ic_grid, "Tools"),
        Triple(TAB_SETTINGS, R.drawable.ic_gear, "Settings")
    )
        .forEach { (id, ic, label) ->
            val sel = tab == id && openEvent == null
            val item = Ui.horizontal(this).apply {
                setPadding(dp(NAV_ITEM_PAD_H_DP), 0, dp(NAV_ITEM_PAD_H_DP), 0)
                background = if (sel) Ui.gradient(context, NAV_SELECTED_RADIUS) else null
                addView(Ui.icon(context, ic, if (sel) Color.WHITE else Ui.MUTED, NAV_ICON_SIZE))
                if (sel) addView(Ui.text(context, label, TAB_TEXT_SIZE, Color.WHITE, Ui.HEAVY),
                        Ui.lp(WRAP_CONTENT).apply {
                    marginStart = dp(NAV_LABEL_MARGIN_START_DP)
                })
                contentDescription = label
                isSelected = sel
                setOnClickListener {
                    if (sel) scroll.smoothScrollTo(0, 0)
                    else { tab = id; openEvent = null; render() }
                }
            }
            nav.addView(item, LinearLayout.LayoutParams(WRAP_CONTENT, dp(NAV_ITEM_HEIGHT_DP)).apply {
                marginStart = if (nav.childCount > 0) dp(NAV_ITEM_GAP_DP) else 0
            })
        }
}
