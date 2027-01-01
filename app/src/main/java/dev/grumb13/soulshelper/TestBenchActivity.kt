package dev.grumb13.soulshelper

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService

private const val WRAP_CONTENT_SIZE = -2
private const val FULL_WEIGHT = 1f
private const val BAR_PAD_H_DP = 12
private const val BAR_PAD_V_DP = 10
private const val BAR_ELEVATION_DP = 8f
private const val INFO_MIN_HEIGHT_DP = 50f
private const val MAX_FONT_SCALE = 1.3f
private const val HEADER_LETTER_SPACING = 0.08f
private const val STATUS_TEXT_SIZE_SP = 12.5f
private const val INFO_MARGIN_START_DP = 10
private const val INFO_MARGIN_END_DP = 8
private const val CLOSE_RIPPLE_INSET_DP = 7
private const val CLOSE_ICON_DP = 18
private const val CLOSE_TOUCH_DP = 48
private const val BUTTON_MARGIN_END_DP = 6
private const val ACTIONS_TOP_PAD_DP = 8
private const val EXTRA_BOTTOM_MARGIN_DP = 8
private const val EXTRA_MARGIN_END_DP = 8
private const val BAR_MARGIN_H_DP = 12
private const val BAR_MARGIN_BOTTOM_DP = 14
private const val FALLBACK_BAR_SHORT_DP = 88
private const val FALLBACK_BAR_TALL_DP = 132
private const val PANEL_TOP_GAP_DP = 8
private const val PANEL_BOTTOM_GAP_DP = 6
private const val PANEL_MIN_HEIGHT_DP = 72
private const val PANEL_OPEN_GAP_DP = 4
private const val PANEL_INSET_H_DP = 12
private const val PANEL_INSET_TOP_DP = 8

/** Statuslinjen og den primære knap, så begge følger med, når brættet melder nyt. */
private class BenchStatus(val status: TextView) {
    var primary: TextView? = null
    var labelFor: (() -> String)? = null

    fun report(s: String) {
        status.text = s
        primary?.let { b -> labelFor?.let { b.text = it() } }
    }
}

/** Kontrolpanelet, og om det kun har én linje (så er det lavere, før det er målt). */
private class BuiltBar(val view: View, val compact: Boolean)

/**
 * Indbygget testbænk til alle værktøjer – tegnet 100 % i kode uden skærmbilleder fra spillet.
 * Boblen ser testbænken som spillet, så alle scannere, løsere og overlays kan afprøves direkte.
 */
class TestBenchActivity : Activity() {
    private var activeView: BenchView? = null
    private lateinit var panel: PracticePanel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupTool(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        activeView?.onStopBench()
        setupTool(intent)
    }

    private fun setupTool(intent: Intent) {
        val tool = intent.getStringExtra(EXTRA_TOOL)?.let { name ->
            ToolId.entries.firstOrNull { it.name == name }
        } ?: ToolId.LUCKY
        val ev = Content.tools.first { it.tool == tool }

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        val st = BenchStatus(Ui.text(this, "", sp = 11.5f, color = Ui.MUTED))
        val bench = createBench(tool, st)
        activeView = bench
        luckyGoal = bench.luckyGoalValue
        st.labelFor = { bench.primaryLabel }
        root.addView(bench, FrameLayout.LayoutParams(-1, -1))

        panel = PracticePanel(this, tool, ev.color)
        if (visible) PracticePanel.active = panel
        val panelLp = FrameLayout.LayoutParams(-1, WRAP_CONTENT_SIZE, Gravity.TOP)
        root.addView(panel, panelLp)

        val built = buildBar(bench, ev, st)
        val barLp = FrameLayout.LayoutParams(-1, WRAP_CONTENT_SIZE, Gravity.BOTTOM).apply {
            setMargins(dp(BAR_MARGIN_H_DP), 0, dp(BAR_MARGIN_H_DP), dp(BAR_MARGIN_BOTTOM_DP))
        }
        root.addView(built.view, barLp)
        val layout = BenchLayout(this, root, bench, panel, built.view, built.compact)
        layout.panelLp = panelLp
        layout.barLp = barLp
        layout.install()
        // Som MainActivity: uden dette lægger Android 11-14 selv luft til bundlinjen, oven i vores egen.
        @Suppress("DEPRECATION") window.setDecorFitsSystemWindows(false)
        setContentView(root)
        root.post { layout.syncLayout() }
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun createBench(tool: ToolId, st: BenchStatus): BenchView = when (tool) {
        ToolId.LUCKY -> luckyBench(this) { st.report(it) }
        ToolId.PETS -> petBench(this) { st.report(it) }
        ToolId.BINGO -> bingoBench(this) { st.report(it) }
        ToolId.MIMIC -> mimicBench(this) { st.report(it) }
        ToolId.SWEET -> sweetBench(this) { st.report(it) }
        ToolId.HERO -> heroBench(this) { st.report(it) }
        ToolId.COLLAGE -> teamBench(this) { st.report(it) }
    }

    private fun buildBar(bench: BenchView, ev: Event, st: BenchStatus): BuiltBar {
        // Diskret kontrolpanel nederst i appens eget kortdesign (Ui.PANEL, iconTile, afrundet luk-knap).
        val bar = Ui.vertical(this).apply {
            setPadding(dp(BAR_PAD_H_DP), dp(BAR_PAD_V_DP), dp(BAR_PAD_H_DP), dp(BAR_PAD_V_DP))
            background = Ui.rounded(this@TestBenchActivity, Ui.PANEL, radiusDp = 20f, strokeColor = Ui.LINE)
            elevation = dp(BAR_ELEVATION_DP)
        }
        val topRow = Ui.horizontal(this)
        addBarHeader(topRow, ev, st)
        val closeBtn = buildCloseButton()
        val compact = addBarControls(bar, topRow, closeBtn, bench, st)
        return BuiltBar(bar, compact)
    }

    private fun addBarHeader(topRow: LinearLayout, ev: Event, st: BenchStatus) {
        topRow.addView(Ui.iconTile(this, ev.icon, ev.color, sizeDp = 34, radiusDp = 11f))
        val info = Ui.vertical(this).apply {
            // Plads til to linjer status fra start, så brættet ikke flytter sig, når teksten bliver længere.
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(INFO_MIN_HEIGHT_DP * resources.configuration.fontScale.coerceIn(1f,
                    MAX_FONT_SCALE)).toInt()
            addView(Ui.text(
                this@TestBenchActivity,
                "PRACTICE · ${ev.name}".uppercase(),
                sp = 9.5f,
                color = Ui.MUTED,
                face = Ui.HEAVY
            ).apply {
                letterSpacing = HEADER_LETTER_SPACING
            })
            addView(st.status.apply { setTextColor(Ui.ON); textSize = STATUS_TEXT_SIZE_SP
                    setPadding(0, dp(2), 0, 0) })
        }
        topRow.addView(info, Ui.lp(0, WRAP_CONTENT_SIZE,
                FULL_WEIGHT).apply { marginStart = dp(INFO_MARGIN_START_DP); marginEnd = dp(INFO_MARGIN_END_DP) })
    }

    private fun addBarControls(
        bar: LinearLayout,
        topRow: LinearLayout,
        closeBtn: FrameLayout,
        bench: BenchView,
        st: BenchStatus
    ): Boolean {
        val extra = bench.extraControl(this)
        val big = resources.configuration.fontScale > MAX_FONT_SCALE   // stor skrift: hver knap får sin egen linje
        val compact = extra == null && !big
        if (compact) {
            val pri = Ui.button(this, bench.primaryLabel, "pri", small = true) { panel.reset(); bench.onPrimary() }
            st.primary = pri
            topRow.addView(pri, LinearLayout.LayoutParams(WRAP_CONTENT_SIZE,
                    WRAP_CONTENT_SIZE).apply { marginEnd = dp(BUTTON_MARGIN_END_DP) })
            topRow.addView(closeBtn)
            bar.addView(topRow)
        } else {
            topRow.addView(closeBtn)
            bar.addView(topRow)
            val actions = (if (big) Ui.vertical(this) else Ui.horizontal(this)).apply { setPadding(0,
                    dp(ACTIONS_TOP_PAD_DP), 0, 0) }
            if (extra != null) {
                if (big) actions.addView(android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(extra)
                }, Ui.lp().apply { bottomMargin = dp(EXTRA_BOTTOM_MARGIN_DP) })
                else actions.addView(extra, Ui.lp(0, WRAP_CONTENT_SIZE,
                        FULL_WEIGHT).apply { marginEnd = dp(EXTRA_MARGIN_END_DP) })
            }
            val pri = Ui.button(this, bench.primaryLabel, "pri", small = true) { panel.reset(); bench.onPrimary() }
            st.primary = pri
            actions.addView(pri)
            bar.addView(actions)
        }
        return compact
    }

    private fun buildCloseButton(): FrameLayout = FrameLayout(this).apply {
        // Trykfladen er 48 dp, selv om cirklen kun ses som 34.
        background = android.graphics.drawable.InsetDrawable(
            Ui.rounded(this@TestBenchActivity, color = 0x12FFFFFF, radiusDp = 17f),
            dp(CLOSE_RIPPLE_INSET_DP)
        )
        setPadding(0, 0, 0, 0)
        contentDescription = "Close"
        addView(
            Ui.icon(this@TestBenchActivity, R.drawable.ic_close, Ui.ON, sizeDp = 18),
            FrameLayout.LayoutParams(dp(CLOSE_ICON_DP), dp(CLOSE_ICON_DP), Gravity.CENTER)
        )
        layoutParams = LinearLayout.LayoutParams(dp(CLOSE_TOUCH_DP), dp(CLOSE_TOUCH_DP))
        setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        PracticePanel.active = panel
        luckyGoal = activeView?.luckyGoalValue
        visible = true
        HelperService.refreshFront()
    }

    override fun onPause() {
        if (PracticePanel.active === panel) PracticePanel.active = null
        visible = false
        HelperService.refreshFront()
        activeView?.onStopBench()
        super.onPause()
    }

    companion object {
        const val EXTRA_TOOL = "tool"
        /** Læses af boble-tjenesten (samme proces): testbænken tæller som Souls. */
        @Volatile var visible = false
        internal var luckyGoal: Int? = null
    }
}

/** Placerer panel og kontrolpanel uden om systemets kanter og giver brættet den plads, der er tilbage. */
private class BenchLayout(
    private val activity: TestBenchActivity,
    private val root: FrameLayout,
    private val bench: BenchView,
    private val panel: PracticePanel,
    private val bar: View,
    private val compact: Boolean
) {
    lateinit var panelLp: FrameLayout.LayoutParams
    lateinit var barLp: FrameLayout.LayoutParams
    private var navLeft = 0
    private var navTop = 0
    private var navRight = 0
    private var navBottom = 0

    fun install() {
        root.setOnApplyWindowInsetsListener { _, ins ->
            val nav = ins.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
            navLeft = nav.left; navTop = nav.top; navRight = nav.right; navBottom = nav.bottom
            panelLp.setMargins(navLeft + activity.dp(PANEL_INSET_H_DP), navTop + activity.dp(PANEL_INSET_TOP_DP),
                    navRight + activity.dp(PANEL_INSET_H_DP), 0)
            panel.requestLayout()
            barLp.leftMargin = navLeft + activity.dp(PANEL_INSET_H_DP)
            barLp.rightMargin = navRight + activity.dp(PANEL_INSET_H_DP)
            barLp.bottomMargin = navBottom + activity.dp(BAR_MARGIN_BOTTOM_DP)
            bar.requestLayout()
            root.post { syncLayout() }
            ins
        }
        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncLayout() }
        root.addOnLayoutChangeListener(relayout)
        panel.addOnLayoutChangeListener(relayout)
        bar.addOnLayoutChangeListener(relayout)
    }

    fun syncLayout() {
        val w = root.width; val h = root.height
        if (w <= 0 || h <= 0) return
        val fallbackBar = h - activity.dp(if (compact) FALLBACK_BAR_SHORT_DP else FALLBACK_BAR_TALL_DP)
        val barTop = if (bar.height > 0 && bar.top > 0) bar.top else fallbackBar
        val panelTop = navTop + activity.dp(PANEL_TOP_GAP_DP)
        val heightLimit = (barTop - panelTop - activity.dp(PANEL_BOTTOM_GAP_DP))
            .coerceAtLeast(activity.dp(PANEL_MIN_HEIGHT_DP))
        if (panel.heightLimit != heightLimit) panel.heightLimit = heightLimit
        val top = maxOf(panelTop,
                if (panel.openHeight > 0) panel.top + panel.openHeight + activity.dp(PANEL_OPEN_GAP_DP) else panelTop)
        val bottom = minOf(h, barTop - activity.dp(PANEL_OPEN_GAP_DP)).coerceAtLeast(top)
        val newTop = top.coerceAtLeast(0)
        val newBottomInset = (h - bottom).coerceAtLeast(0)
        val verticalChanged = bench.topInset != newTop || bench.bottomInset != newBottomInset
        val sideChanged = bench.leftInset != navLeft || bench.rightInset != navRight
        if (verticalChanged || sideChanged) {
            bench.topInset = newTop
            bench.bottomInset = newBottomInset
            bench.leftInset = navLeft
            bench.rightInset = navRight
            bench.onInsetsChanged()
            bench.invalidate()
        }
    }
}
