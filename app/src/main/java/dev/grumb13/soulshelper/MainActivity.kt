package dev.grumb13.soulshelper

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService

internal const val HEADER_PAD_START_DP = 6
internal const val HEADER_PAD_END_DP = 12
internal const val HEADER_MIN_HEIGHT_DP = 56
internal const val BACK_ICON_SIZE = 24
internal const val BACK_ICON_PAD_DP = 12
internal const val BACK_TOUCH_DP = 48
internal const val LOGO_ICON_SIZE = 26
internal const val LOGO_SIZE_DP = 26
internal const val LOGO_MARGIN_START_DP = 8
internal const val APP_TITLE_TEXT_SIZE = 19f
internal const val WRAP_CONTENT = -2
internal const val TITLE_MARGIN_START_DP = 10
internal const val SMALL_TEXT_SIZE = 12f
internal const val CHIP_MIN_HEIGHT_DP = 48
internal const val HEADER_CHIP_BG = 0x0FFFFFFF
internal const val CHIP_CORNER_RADIUS = 16f
internal const val CHIP_VERTICAL_INSET_DP = 8
internal const val CHIP_PAD_H_DP = 12
internal const val CHIP_DRAWABLE_GAP_DP = 7
internal const val BODY_SIDE_PAD_DP = 14
internal const val BODY_TOP_PAD_DP = 4
internal const val BODY_BOTTOM_PAD_DP = 110
internal const val NAV_PAD_DP = 6
internal const val NAV_BG = 0xE6161630.toInt()
internal const val NAV_CORNER_RADIUS = 26f
internal const val NAV_ELEVATION_DP = 8f
internal const val NAV_BOTTOM_MARGIN_DP = 14
internal const val RECONNECT_DELAY_MS = 1500L
internal const val STATUS_DOT_SIZE_DP = 8
internal const val NAV_ITEM_PAD_H_DP = 14
internal const val NAV_SELECTED_RADIUS = 20f
internal const val NAV_ICON_SIZE = 19
internal const val TAB_TEXT_SIZE = 12.5f
internal const val NAV_LABEL_MARGIN_START_DP = 7
internal const val NAV_ITEM_HEIGHT_DP = 44
internal const val NAV_ITEM_GAP_DP = 4
internal const val H2_TITLE_TEXT_SIZE = 26f
internal const val H2_LETTER_SPACING = -0.03f
internal const val H2_SIDE_PAD_DP = 4
internal const val H2_TOP_PAD_DP = 6
internal const val BODY_TEXT_SIZE = 13f
internal const val H2_SUB_BOTTOM_PAD_DP = 12
internal const val EVENT_ROW_BANNER_MIN_HEIGHT = 76
internal const val EVENT_ROW_MIN_HEIGHT = 64
internal const val EVENT_ROW_SIDE_PAD_DP = 12
internal const val EVENT_ROW_PAD_DP = 10
internal const val EVENT_CARD_CORNER_RADIUS = 18f
internal const val EVENT_BANNER_ALPHA = 0x55
internal const val BANNER_FADE_START = 0.25f
internal const val BANNER_FADE_END = 0.70f
internal const val CARD_STROKE_COLOR = 0x0AFFFFFF
internal const val EVENT_ICON_TILE_SIZE = 40
internal const val EVENT_ICON_TILE_RADIUS = 13f
internal const val EVENT_TITLE_TEXT_SIZE = 14.5f
internal const val SUBTITLE_TEXT_SIZE = 11.5f
internal const val TEXT_TOP_PAD_DP = 3
internal const val EVENT_TEXT_MARGIN_BANNER_DP = 104
internal const val EVENT_TEXT_MARGIN_DP = 12
internal const val LARGE_FONT_SCALE = 1.3f
internal const val EVENT_TAG_TEXT_SIZE = 9.5f
internal const val TAG_LETTER_SPACING = 0.06f
internal const val TAG_SIDE_PAD_DP = 8
internal const val TAG_VERT_PAD_DP = 4
internal const val TOOL_TAG_BG = 0x2233D3EE
internal const val GHOST_BG = 0x12FFFFFF
internal const val TAG_CORNER_RADIUS = 8f
internal const val TAG_BELOW_MARGIN_DP = 4
internal const val CHEVRON_ICON_SIZE = 18
internal const val CHEVRON_MARGIN_START_DP = 4
internal const val SECTION_GAP_DP = 8
internal const val EVENT_HEAD_MIN_HEIGHT_DP = 84
internal const val EVENT_HEAD_PAD_V_DP = 12
internal const val EVENT_HEAD_PAD_END_DP = 14
internal const val EVENT_HEAD_CORNER_RADIUS = 20f
internal const val EVENT_HEAD_ALPHA = 0x45
internal const val EVENT_HEAD_TOP_PAD_DP = 2
internal const val EVENT_HEAD_ICON_TILE_SIZE = 44
internal const val EVENT_HEAD_ICON_TILE_RADIUS = 14f
internal const val EVENT_HEAD_TITLE_TEXT_SIZE = 20f
internal const val EVENT_HEAD_TEXT_MARGIN_BANNER_DP = 114
internal const val EVENT_HEAD_TEXT_MARGIN_DP = 10
internal const val EVENT_HEAD_BOTTOM_MARGIN_DP = 12
internal const val TAB_MIN_HEIGHT_DP = 48
internal const val TAB_SELECTED_BG = 0x387B5CFF
internal const val TAB_RADIUS = 17f
internal const val TAB_SELECTED_STROKE = 0x8C8B5CFF.toInt()
internal const val TAB_BG = 0x0DFFFFFF
internal const val TAB_VERTICAL_INSET_DP = 7
internal const val TAB_PAD_H_DP = 14
internal const val TAB_GAP_DP = 6
internal const val TAB_BOTTOM_MARGIN_DP = 3
internal const val PREVIEW_HEIGHT_DP = 240
internal const val SHAPE_CARD_RADIUS = 16f
internal const val SHAPE_CARD_PAD_DP = 12
internal const val SHAPE_NAME_TOP_PAD_DP = 8
internal const val CAPTION_TEXT_SIZE = 11f
internal const val SMALL_TOP_PAD_DP = 2
internal const val SHAPE_CARD_GAP_DP = 8
internal const val SHAPE_NOTE_START_PAD_DP = 8
internal const val REVEAL_MARGIN_DP = 8
internal const val CARD_PAD_DP = 14
internal const val SETTINGS_CARD_RADIUS = 22f
internal const val CARD_ACTIVE_STROKE = 0x8033D3EE.toInt()
internal const val LOGO_CARD_BG = 0xFF1A1936.toInt()
internal const val LOGO_CARD_RADIUS = 24f
internal const val LOGO_CARD_ICON_SIZE = 28
internal const val LOGO_CARD_ICON_DP = 28
internal const val LOGO_CARD_TOUCH_DP = 48
internal const val SETTINGS_TITLE_TEXT_SIZE = 15f
internal const val SETTINGS_TEXT_MARGIN_START_DP = 12
internal const val METER_PAD_H_DP = 6
internal const val METER_PAD_BOTTOM_DP = 8
internal const val METER_BAR_HEIGHT_DP = 6
internal const val METER_LABEL_START_PAD_DP = 8
internal const val INFO_ICON_SIZE = 22
internal const val COPY_BUTTON_GAP_DP = 8
internal const val CHECK_STATUS_ALPHA = 0x24
internal const val CHECK_CARD_RADIUS = 14f
internal const val CHECK_ICON_SIZE = 16
internal const val CHECK_ICON_TILE_DP = 16
internal const val CHECK_ROW_MIN_HEIGHT_DP = 56
internal const val CHECK_ROW_PAD_V_DP = 8
internal const val CHECK_STATUS_SIZE_DP = 28
internal const val CHECK_TEXT_MARGIN_START_DP = 12
internal const val CHECK_TEXT_MARGIN_END_DP = 8

/**
 * Appen: Events (guides), Tools (samme værktøjer og indstillinger som i boblen) og Settings
 * (start/stop boblen, tilladelser, test). Bygget i kode uden AndroidX, så den kan bygges offline.
 */
class MainActivity : Activity() {
    internal lateinit var prefs: Prefs
    internal lateinit var body: LinearLayout
    internal lateinit var scroll: ScrollView
    internal lateinit var title: TextView
    internal lateinit var back: View
    internal lateinit var chip: TextView
    internal lateinit var nav: LinearLayout

    internal var tab = TAB_EVENTS
    internal var openEvent: Event? = null
    internal var eventTab = 0
    internal var navSelection: Int? = null
    internal var backCb: OnBackInvokedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Speed.on = packageName.endsWith(".rust")
        window.decorView.setBackgroundColor(Ui.BG)

        val root = FrameLayout(this)
        // Svag farveglød i hjørnerne som i mockuppen.
        root.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF1A1440.toInt(), Ui.BG, Ui.BG, 0xFF0B1A26.toInt()),
        )
        val column = Ui.vertical(this)
        root.addView(column, FrameLayout.LayoutParams(-1, -1))

        column.addView(header())

        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        body = Ui.vertical(this).apply { setPadding(dp(BODY_SIDE_PAD_DP), dp(BODY_TOP_PAD_DP),
                dp(BODY_SIDE_PAD_DP), dp(BODY_BOTTOM_PAD_DP)) }
        scroll.addView(body)
        column.addView(scroll, Ui.lp(-1, 0, 1f))

        nav = Ui.horizontal(this).apply {
            setPadding(dp(NAV_PAD_DP), dp(NAV_PAD_DP), dp(NAV_PAD_DP), dp(NAV_PAD_DP))
            background = Ui.rounded(this@MainActivity, NAV_BG, NAV_CORNER_RADIUS, Ui.LINE)
            elevation = dp(NAV_ELEVATION_DP)
        }
        root.addView(nav, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        // Kant-til-kant på alle Android 11–17-enheder: læg statuslinje og 3-knaps/gestus-navigationslinje som luft.
        @Suppress("DEPRECATION") window.setDecorFitsSystemWindows(false)
        root.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(
                android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
            )
            column.setPadding(bars.left, bars.top, bars.right, 0)
            body.setPadding(dp(BODY_SIDE_PAD_DP), dp(BODY_TOP_PAD_DP), dp(BODY_SIDE_PAD_DP),
                    bars.bottom + dp(BODY_BOTTOM_PAD_DP))
            (nav.layoutParams as FrameLayout.LayoutParams).bottomMargin = bars.bottom + dp(NAV_BOTTOM_MARGIN_DP)
            nav.requestLayout()
            ins
        }
        setContentView(root)
        if (savedInstanceState == null) handleIntent(intent)
        else {
            tab = savedInstanceState.getInt("tab")
            eventTab = savedInstanceState.getInt("eventTab")
            openEvent = Content.event(savedInstanceState.getString(EXTRA_EVENT))
        }
    }                                         // onResume tegner

    /** Toplinjen: tilbage, logo, navn og mærket, der viser, om boblen er tændt. */
    private fun header(): LinearLayout {
        val head = Ui.horizontal(this).apply { setPadding(dp(HEADER_PAD_START_DP), 0, dp(HEADER_PAD_END_DP), 0);
                minimumHeight = dp(HEADER_MIN_HEIGHT_DP) }
        back = Ui.icon(this, R.drawable.ic_back, Ui.ON, BACK_ICON_SIZE).apply {
            setPadding(dp(BACK_ICON_PAD_DP), dp(BACK_ICON_PAD_DP), dp(BACK_ICON_PAD_DP), dp(BACK_ICON_PAD_DP));
                    contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(BACK_TOUCH_DP), dp(BACK_TOUCH_DP))
            setOnClickListener { goBack() }
        }
        head.addView(back)
        val logo = Ui.icon(this, R.drawable.logo, 0, LOGO_ICON_SIZE).apply { imageTintList = null }
        head.addView(logo, LinearLayout.LayoutParams(dp(LOGO_SIZE_DP),
                dp(LOGO_SIZE_DP)).apply { marginStart = dp(LOGO_MARGIN_START_DP) })
        title = Ui.text(this, "Souls Helper", APP_TITLE_TEXT_SIZE, Ui.ON, Ui.HEAVY)
        head.addView(title, Ui.lp(0, WRAP_CONTENT, 1f).apply { marginStart = dp(TITLE_MARGIN_START_DP) })
        chip = Ui.text(this, "", SMALL_TEXT_SIZE, Ui.ON, Ui.BOLD).apply {
            gravity = Gravity.CENTER_VERTICAL; minHeight = dp(CHIP_MIN_HEIGHT_DP)
            background = tall(Ui.rounded(this@MainActivity, HEADER_CHIP_BG, CHIP_CORNER_RADIUS), CHIP_VERTICAL_INSET_DP)
            setPadding(dp(CHIP_PAD_H_DP), 0, dp(CHIP_PAD_H_DP), 0)
            compoundDrawablePadding = dp(CHIP_DRAWABLE_GAP_DP)
            setOnClickListener { tab = TAB_SETTINGS; openEvent = null; render() }
        }
        head.addView(chip)
        return head
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab); out.putInt("eventTab", eventTab); out.putString(EXTRA_EVENT, openEvent?.id)
    }

    /** Trykfladen er højere end det, man ser: [d] tegnes med [inset] dp luft over og under. */
    internal fun tall(
        d: android.graphics.drawable.Drawable,
        inset: Int
    ) = android.graphics.drawable.InsetDrawable(d, 0, dp(inset), 0, dp(inset))

    internal var intentNavigated = false
    internal val reconnectCheck = Runnable {
        val alive = !isFinishing && !isDestroyed
        if (alive && serviceEnabled() && HelperService.connected) {
            if (tab == TAB_SETTINGS) refreshSettings() else renderChip()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Boblen kan åbne appen direkte på et event. */
    internal fun handleIntent(i: Intent?) {
        Content.event(i?.getStringExtra(EXTRA_EVENT))?.let {
            tab = TAB_EVENTS
            openEvent = it
            eventTab = 0
            intentNavigated = true
        }
    }

    override fun onResume() {
        super.onResume()
        val restoreScroll = !intentNavigated
        intentNavigated = false
        val y = scroll.scrollY
        render()
        if (restoreScroll) scroll.post { scroll.scrollTo(0, y) }
        body.removeCallbacks(reconnectCheck)
        // Lige efter appens start er tjenesten slået til, men ikke forbundet endnu.
        if (serviceEnabled() && !HelperService.connected) body.postDelayed(reconnectCheck, RECONNECT_DELAY_MS)
    }

    override fun onPause() {
        body.removeCallbacks(reconnectCheck)
        super.onPause()
    }

    /** Android 11–12 (før OnBackInvokedCallback): tilbage inde i en guide går til listen. */
    @android.annotation.SuppressLint("GestureBackNavigation") // API 33+ er dækket af updateBack()
    @Deprecated("Kun til API < 33; nyere bruger updateBack()")
    override fun onBackPressed() {
        if (openEvent != null) goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    internal var compared: String? = null
    internal var comparing = false

    companion object {
        const val EXTRA_EVENT = "event"
    }
}

/** Fanerne i bundmenuen: Events, Tools og Settings. */
internal const val TAB_EVENTS = 0
internal const val TAB_TOOLS = 1
internal const val TAB_SETTINGS = 2
