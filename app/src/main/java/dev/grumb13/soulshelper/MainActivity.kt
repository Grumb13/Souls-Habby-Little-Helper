package dev.grumb13.soulshelper

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService
import dev.grumb13.soulshelper.game.Shape

/**
 * Appen: Events (guides), Tools (samme værktøjer og indstillinger som i boblen) og Settings
 * (start/stop boblen, tilladelser, test). Bygget i kode uden AndroidX, så den kan bygges offline.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var title: TextView
    private lateinit var back: View
    private lateinit var chip: TextView
    private lateinit var nav: LinearLayout

    private var tab = TAB_EVENTS
    private var openEvent: Event? = null
    private var eventTab = 0
    private var backCb: OnBackInvokedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.decorView.setBackgroundColor(Ui.BG)

        val root = FrameLayout(this)
        // Svag farveglød i hjørnerne som i mockuppen.
        root.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF1A1440.toInt(), Ui.BG, Ui.BG, 0xFF0B1A26.toInt()),
        )
        val column = Ui.vertical(this)
        root.addView(column, FrameLayout.LayoutParams(-1, -1))

        val head = Ui.horizontal(this).apply { setPadding(dp(6), 0, dp(12), 0); minimumHeight = dp(56) }
        back = Ui.icon(this, R.drawable.ic_back, Ui.ON, 24).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { goBack() }
        }
        head.addView(back)
        val logo = Ui.icon(this, R.drawable.logo, 0, 26).apply { imageTintList = null }
        head.addView(logo, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(8) })
        title = Ui.text(this, "Souls Helper", 19f, Ui.ON, Ui.HEAVY)
        head.addView(title, Ui.lp(0, -2, 1f).apply { marginStart = dp(10) })
        chip = Ui.text(this, "", 12f, Ui.ON, Ui.BOLD).apply {
            gravity = Gravity.CENTER_VERTICAL; minHeight = dp(32)
            setPadding(dp(12), 0, dp(12), 0)
            background = Ui.rounded(this@MainActivity, 0x0FFFFFFF, 16f)
            compoundDrawablePadding = dp(7)
            setOnClickListener { tab = TAB_SETTINGS; openEvent = null; render() }
        }
        head.addView(chip)
        column.addView(head)

        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        body = Ui.vertical(this).apply { setPadding(dp(14), dp(4), dp(14), dp(110)) }
        scroll.addView(body)
        column.addView(scroll, Ui.lp(-1, 0, 1f))

        nav = Ui.horizontal(this).apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = Ui.rounded(this@MainActivity, 0xE6161630.toInt(), 26f, Ui.LINE)
            elevation = dp(8f)
        }
        root.addView(nav, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        // Kant-til-kant: læg statuslinje og navigationslinje som luft.
        root.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            column.setPadding(bars.left, bars.top, bars.right, 0)
            (nav.layoutParams as FrameLayout.LayoutParams).bottomMargin = bars.bottom + dp(14)
            nav.requestLayout()
            ins
        }
        setContentView(root)
        if (savedInstanceState == null) handleIntent(intent)
        else { tab = savedInstanceState.getInt("tab"); eventTab = savedInstanceState.getInt("eventTab"); openEvent = Content.event(savedInstanceState.getString(EXTRA_EVENT)) }
    }                                         // onResume tegner

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab); out.putInt("eventTab", eventTab); out.putString(EXTRA_EVENT, openEvent?.id)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Boblen kan åbne appen direkte på et event. */
    private fun handleIntent(i: Intent?) {
        Content.event(i?.getStringExtra(EXTRA_EVENT))?.let { tab = TAB_EVENTS; openEvent = it; eventTab = 0 }
    }

    override fun onResume() {
        super.onResume()
        // Behold rulningen, når man kommer tilbage, fx fra testbænken nederst i Settings.
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
        // Lige efter appens start er tjenesten slået til, men ikke forbundet endnu.
        if (serviceEnabled() && !HelperService.connected) body.postDelayed({
            if (!isFinishing) { val at = scroll.scrollY; render(); scroll.post { scroll.scrollTo(0, at) } }
        }, 1500)
    }

    private fun goBack() {
        if (openEvent != null) { openEvent = null; render() } else finish()
    }

    // ------------------------------------------------------------------ rendering

    private fun render() {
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

    /** Android 11–12 (før OnBackInvokedCallback): tilbage inde i en guide går til listen. */
    @Deprecated("Kun til API < 33; nyere bruger updateBack()")
    override fun onBackPressed() {
        if (openEvent != null) goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val d = onBackInvokedDispatcher
        backCb?.let { d.unregisterOnBackInvokedCallback(it) }
        backCb = null
        if (openEvent != null) {
            backCb = OnBackInvokedCallback { goBack() }.also { d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        }
    }

    private fun renderChip() {
        val running = serviceEnabled() && HelperService.connected && prefs.bubbleOn
        chip.text = if (running) "Bubble on" else "Bubble off"
        val dot = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(if (running) Ui.GREEN else Ui.DIM); setSize(dp(8), dp(8))
        }
        chip.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
    }

    private fun renderNav() {
        nav.removeAllViews()
        listOf(Triple(TAB_EVENTS, R.drawable.ic_cal, "Events"), Triple(TAB_TOOLS, R.drawable.ic_grid, "Tools"), Triple(TAB_SETTINGS, R.drawable.ic_gear, "Settings"))
            .forEach { (id, ic, label) ->
                val sel = tab == id && openEvent == null
                val item = Ui.horizontal(this).apply {
                    setPadding(dp(14), 0, dp(14), 0)
                    background = if (sel) Ui.gradient(this@MainActivity, 20f) else null
                    addView(Ui.icon(this@MainActivity, ic, if (sel) Color.WHITE else Ui.MUTED, 19))
                    if (sel) addView(Ui.text(this@MainActivity, label, 12.5f, Color.WHITE, Ui.HEAVY), Ui.lp(-2).apply { marginStart = dp(7) })
                    setOnClickListener { tab = id; openEvent = null; render() }
                }
                nav.addView(item, LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = if (nav.childCount > 0) dp(4) else 0 })
            }
    }

    private fun h2(t: String, sub: String) {
        body.addView(Ui.text(this, t, 26f, Ui.ON, Ui.HEAVY).apply { letterSpacing = -0.03f; setPadding(dp(4), dp(6), 0, dp(4)) })
        body.addView(Ui.text(this, sub, 13f, Ui.MUTED).apply { setPadding(dp(4), 0, 0, dp(12)) })
    }

    // ------------------------------------------------------------------ Events

    private fun eventsScreen() {
        h2("Events", "Guides and tips for each event. Some also have a tool for the bubble.")
        for (ev in Content.events) {
            val ban = ev.banner
            val row = Ui.horizontal(this).apply {
                minimumHeight = dp(if (ban != null) 76 else 64)
                setPadding(dp(if (ban != null) 0 else 12), dp(10), dp(10), dp(10))
                background = when {
                    ban != null -> Ui.bannerCard(this@MainActivity, ban, 0xFF18182E.toInt(), 18f, Ui.withAlpha(ev.color, 0x55), fadeStart = 0.25f, fadeEnd = 0.70f)
                    else -> Ui.rounded(this@MainActivity, Ui.CARD, 18f, 0x0AFFFFFF)
                }
                setOnClickListener { openEvent = ev; eventTab = 0; render() }
            }
            if (ban == null) row.addView(Ui.iconTile(this, ev.icon, ev.color, 40, 13f))
            val col = Ui.vertical(this)
            col.addView(Ui.text(this, ev.name, 14.5f, Ui.ON, Ui.BOLD))
            col.addView(Ui.text(this, ev.subtitle, 11.5f, Ui.MUTED).apply { setPadding(0, dp(3), 0, 0) })
            row.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(if (ban != null) 104 else 12) })
            val kind = if (ev.tool != null) "GUIDE + TOOL" else "GUIDE"
            row.addView(Ui.text(this, kind, 9.5f, if (ev.tool != null) Ui.CYAN else Ui.MUTED, Ui.HEAVY).apply {
                letterSpacing = 0.06f; setPadding(dp(8), dp(4), dp(8), dp(4))
                background = Ui.rounded(this@MainActivity, if (ev.tool != null) 0x2233D3EE else 0x12FFFFFF, 8f)
            })
            row.addView(Ui.icon(this, R.drawable.ic_chev_right, Ui.DIM, 18).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4) })
            body.addView(row, Ui.lp().apply { bottomMargin = dp(8) })
        }
    }

    private fun eventScreen(ev: Event) {
        val ban = ev.banner
        val head = Ui.horizontal(this).apply {
            if (ban != null) {
                minimumHeight = dp(84)
                setPadding(0, dp(12), dp(14), dp(12))
                background = Ui.bannerCard(this@MainActivity, ban, 0xFF141428.toInt(), 20f, Ui.withAlpha(ev.color, 0x45))
            } else {
                setPadding(0, dp(2), 0, dp(12))
            }
        }
        if (ban == null) head.addView(Ui.iconTile(this, ev.icon, ev.color, 44, 14f))
        val col = Ui.vertical(this)
        col.addView(Ui.text(this, ev.name, 20f, Ui.ON, Ui.HEAVY))
        col.addView(Ui.text(this, ev.subtitle + if (ev.tool != null) " · tool available" else "", 12f, Ui.MUTED).apply { setPadding(0, dp(3), 0, 0) })
        head.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(if (ban != null) 114 else 10) })
        body.addView(head, Ui.lp().apply { if (ban != null) bottomMargin = dp(12) })

        if (ev.tabs.size > 1) {
            val tabs = Ui.horizontal(this)
            ev.tabs.forEachIndexed { i, t ->
                val sel = i == eventTab
                tabs.addView(Ui.text(this, t.name, 12.5f, if (sel) Color.WHITE else Ui.MUTED, Ui.HEAVY).apply {
                    gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0)
                    background = if (sel) Ui.rounded(this@MainActivity, 0x387B5CFF, 17f, 0x8C8B5CFF.toInt()) else Ui.rounded(this@MainActivity, 0x0DFFFFFF, 17f)
                    setOnClickListener { eventTab = i; render() }
                }, LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(6) })
            }
            body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }, Ui.lp().apply { bottomMargin = dp(10) })
        }

        val t = ev.tabs[eventTab.coerceIn(0, ev.tabs.size - 1)]
        t.preview?.let { body.addView(HelperPreview(this, it), Ui.lp(-1, dp(240)).apply { bottomMargin = dp(8) }) }
        if (t.preview == ToolId.BINGO) body.addView(Ui.group(this, Ui.bingoGoalRow(this, prefs)), Ui.lp().apply { bottomMargin = dp(8) })
        t.sections.forEach { body.addView(Ui.section(this, it)) }
        if (t.showShapes) shapes()

        ev.tool?.let { tool ->
            body.addView(Ui.button(this, "Start helper in bubble") { startTool(tool) }, Ui.lp().apply { topMargin = dp(8) })
        }
    }

    private fun shapes() {
        val grid = Ui.vertical(this)
        val all = Shape.entries
        for (i in all.indices step 2) {
            val r = Ui.horizontal(this)
            for (k in i until minOf(i + 2, all.size)) {
                val (name, how) = Ui.shapeName(all[k])
                val card = Ui.vertical(this).apply {
                    background = Ui.rounded(this@MainActivity, Ui.CARD, 16f, 0x0AFFFFFF)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    addView(Ui.ShapeView(this@MainActivity, all[k]))
                    addView(Ui.text(this@MainActivity, name, 13f, Ui.ON, Ui.BOLD).apply { setPadding(0, dp(8), 0, 0) })
                    addView(Ui.text(this@MainActivity, how, 11f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
                }
                r.addView(card, Ui.lp(0, -2, 1f).apply { marginEnd = if (k % 2 == 0) dp(8) else 0 })
            }
            if (r.childCount == 1) r.addView(Ui.text(this, "The bright tile is the one you tap. All shapes cost the same.", 11.5f, Ui.MUTED).apply { setPadding(dp(8), 0, 0, 0) }, Ui.lp(0, -2, 1f))
            grid.addView(r, Ui.lp().apply { bottomMargin = dp(8) })
        }
        body.addView(grid)
    }

    // ------------------------------------------------------------------ Tools

    private fun toolsScreen() {
        h2("Tools", "The same tools and settings as in the bubble.")
        body.addView(Ui.caption(this, "Tools"))
        val ev = Content.luckyPuzzle
        val card = Ui.vertical(this).apply {
            background = Ui.rounded(this@MainActivity, 0x127B5CFF, 16f, 0x808B5CFF.toInt())
            setPadding(dp(12), dp(4), dp(12), dp(12))
        }
        // Hovedet folder indstillingerne ud/ind; "Start" står altid synligt under dem.
        val ban = ev.banner
        val th = Ui.horizontal(this).apply {
            minimumHeight = dp(if (ban != null) 66 else 56)
            setPadding(0, dp(6), dp(8), dp(6))
            if (ban != null) background = Ui.bannerCard(this@MainActivity, ban, 0xFF1A1838.toInt(), 12f, Ui.withAlpha(ev.color, 0x40))
        }
        if (ban == null) th.addView(Ui.iconTile(this, ev.icon, ev.color, 32, 10f))
        val col = Ui.vertical(this)
        col.addView(Ui.text(this, ev.name, 14f, Ui.ON, Ui.BOLD))
        val summary = Ui.text(this, "", 11.5f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) }
        fun summarize() {
            summary.text = "Goal " + (if (prefs.luckyFull) "full board" else "80 %") +
                " · " + (if (prefs.inBubble(ev.id)) "in bubble" else "not in bubble")
        }
        summarize()
        col.addView(summary)
        th.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(if (ban != null) 92 else 12) })
        card.addView(th, Ui.lp().apply { if (ban != null) topMargin = dp(8) })
        val settings = Ui.vertical(this)
        settings.addView(Ui.row(this, "Goal per round", "80 % opens the round chest", Ui.segmented(this, listOf("80 %", "Full"), if (prefs.luckyFull) 1 else 0) { prefs.luckyFull = it == 1; summarize() }))
        settings.addView(Ui.row(this, "Show in bubble", null, Ui.Switch(this, prefs.inBubble(ev.id)) { prefs.setInBubble(ev.id, it); summarize() }))
        settings.addView(Ui.calibrationRow(this, prefs, ToolId.LUCKY))
        card.addView(settings, Ui.lp())
        Ui.collapsible(this, th, settings, prefs.toolOpen(ev.id), { prefs.setToolOpen(ev.id, it) }) { scroll.post { reveal(card) } }
        card.addView(Ui.button(this, "Start in bubble") { startTool(ToolId.LUCKY) }, Ui.lp().apply { topMargin = dp(8) })
        body.addView(card)

        fun simpleTool(e: Event, sub: String, id: ToolId, vararg extra: View) = body.addView(Ui.group(this,
            Ui.row(this, e.name, sub, Ui.button(this, "Start", small = true) { startTool(id) }),
            *extra,
            Ui.row(this, "Show in bubble", null, Ui.Switch(this, prefs.inBubble(e.id)) { prefs.setInBubble(e.id, it) }),
            Ui.calibrationRow(this, prefs, id)), Ui.lp().apply { topMargin = dp(8) })
        simpleTool(Content.petMemory, "Remembers the cards. Start it before the round", ToolId.PETS)
        simpleTool(Content.magicBingo, "Marks the best slot to open each turn", ToolId.BINGO, Ui.bingoGoalRow(this, prefs))
        simpleTool(Content.mimicCapture, "Marks the best tile to bomb next", ToolId.MIMIC)
        simpleTool(Content.sweetGift, "Marks which rewards to swap before you draw", ToolId.SWEET, Ui.sweetGoalRow(this, prefs))
        simpleTool(Content.findAHero, "Follows the hero card. Needs screen recording while it runs", ToolId.HERO)

        // Værktøjerne har deres egen kontakt ovenfor.
        body.addView(Ui.caption(this, "Show in the bubble"))
        val rows = Content.events.filter { it.tool == null }.map { e ->
            Ui.row(this, e.name, "Opens a small guide card over the game", Ui.Switch(this, prefs.inBubble(e.id)) { prefs.setInBubble(e.id, it) })
        }
        body.addView(Ui.group(this, *rows.toTypedArray()))
    }

    /** Rul, så hele [v] ses over den svævende navigationslinje (efter et kort er foldet ud). */
    private fun reveal(v: View) {
        var top = 0; var p: View = v
        while (p !== body) { top += p.top; p = p.parent as? View ?: return }
        val navCover = nav.height + (nav.layoutParams as FrameLayout.LayoutParams).bottomMargin + dp(8)
        val visibleBottom = scroll.scrollY + scroll.height - navCover
        val overflow = top + v.height - visibleBottom
        if (overflow > 0) scroll.smoothScrollTo(0, minOf(scroll.scrollY + overflow, top - dp(8)))
    }

    // ------------------------------------------------------------------ Settings

    private fun settingsScreen() {
        h2("Settings", "Bubble, setup and behaviour.")
        val enabled = serviceEnabled()
        val dead = enabled && !HelperService.connected   // slået til, men Android kører den ikke
        val on = enabled && !dead && prefs.bubbleOn
        val card = Ui.horizontal(this).apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = Ui.rounded(this@MainActivity, Ui.CARD, 22f, if (on) 0x8033D3EE.toInt() else 0x0DFFFFFF)
        }
        card.addView(FrameLayout(this).apply {
            background = Ui.rounded(this@MainActivity, 0xFF1A1936.toInt(), 24f)
            addView(Ui.icon(this@MainActivity, R.drawable.logo, 0, 28).apply { imageTintList = null }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val col = Ui.vertical(this)
        col.addView(Ui.text(this, if (on) "Bubble is on" else "Bubble is off", 15f, Ui.ON, Ui.BOLD))
        col.addView(Ui.text(this, when {
            !enabled -> "Turn on the accessibility service first"
            dead -> "The service has stopped. Turn it off and on again"
            on && prefs.onlySouls -> "Shows over Souls"
            on -> "Shows over all apps"
            else -> "Start it to get hints in the game"
        }, 12f, Ui.MUTED).apply { setPadding(0, dp(3), 0, 0) })
        card.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(12) })
        card.addView(Ui.button(this, if (on) "Stop" else "Start", if (on) "danger" else "pri", small = true) {
            if (!enabled || dead) openAccessibility() else { prefs.bubbleOn = !on; render() }
        })
        body.addView(card)

        // Setup-tjekliste
        body.addView(Ui.caption(this, "Setup"))
        val checks = listOfNotNull(
            Check("Accessibility service", when { dead -> "Stopped by Android. Turn it off and on again"; enabled -> "On. Reads the screen and draws hints"; else -> "Off. Needed for the bubble" }, enabled && !dead, if (dead) "Open" else "Turn on") { openAccessibility() },
            if (Build.VERSION.SDK_INT < 33) null else Check("Restricted settings", if (enabled) "Allowed (the service could be turned on)" else "If the switch is grey, App info → ⋮ → Allow restricted settings", enabled, "App info") { openAppInfo() },
            Check("Souls installed", if (soulsInstalled()) "${Prefs.SOULS_PACKAGE} found" else "Not found. Install Souls to use the tools", soulsInstalled(), null, null),
            Check("Battery: unrestricted", if (batteryOk()) "Android won't stop the bubble" else "App info → Battery → Unrestricted", batteryOk(), "App info") { openAppInfo() },
        )
        val ok = checks.count { it.ok }
        val meter = Ui.horizontal(this).apply { setPadding(dp(6), 0, dp(6), dp(8)) }
        meter.addView(object : View(this) {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: android.graphics.Canvas) {
                val h = height.toFloat(); p.shader = null; p.color = 0x12FFFFFF
                c.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, p)
                val w = width * ok / checks.size.toFloat()
                p.color = Color.BLACK   // fuld alfa til gradienten
                p.shader = android.graphics.LinearGradient(0f, 0f, w.coerceAtLeast(1f), 0f, Ui.GRAD, null, android.graphics.Shader.TileMode.CLAMP)
                c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
            }
        }, Ui.lp(0, dp(6), 1f))
        meter.addView(Ui.text(this, "$ok of ${checks.size}", 12f, Ui.MUTED).apply { setPadding(dp(8), 0, 0, 0) })
        body.addView(meter)
        body.addView(Ui.group(this, *checks.map { checkRow(it) }.toTypedArray()))

        // Boblens indstillinger
        body.addView(Ui.caption(this, "Bubble"))
        body.addView(Ui.group(this,
            Ui.row(this, "Size", null, Ui.segmented(this, listOf("S", "M", "L"), prefs.bubbleSize) { prefs.bubbleSize = it }),
            Ui.opacityRow(this, prefs),
            Ui.row(this, "Only over Souls", "Hidden in other apps", Ui.Switch(this, prefs.onlySouls) { prefs.onlySouls = it }),
            Ui.row(this, "Hint card", null, Ui.segmented(this, listOf("Top", "Bottom"), if (prefs.hintBottom) 1 else 0) { prefs.hintBottom = it == 1 }),
        ))

        // Indbygget testbænk: én Test-knap for hvert værktøj i appens eget kort- og ikondesign.
        body.addView(Ui.caption(this, "Test tools"))
        val testRows = Content.events.filter { it.tool != null }.map { ev ->
            Ui.horizontal(this).apply {
                minimumHeight = dp(56); setPadding(0, dp(8), 0, dp(8))
                addView(Ui.iconTile(this@MainActivity, ev.icon, ev.color, 32, 10f))
                val col = Ui.vertical(this@MainActivity).apply {
                    addView(Ui.text(this@MainActivity, ev.name, 13f, Ui.ON, Ui.BOLD))
                    addView(Ui.text(this@MainActivity, ev.subtitle, 11f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
                }
                addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
                addView(Ui.button(this@MainActivity, "Test", "sec", small = true) { openTest(ev.tool!!) })
            }
        }
        body.addView(Ui.group(this, *testRows.toTypedArray()))

        body.addView(Ui.caption(this, "About"))
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        body.addView(Ui.group(this,
            Ui.row(this, "Version", null, Ui.text(this, version ?: "?", 13f, Ui.MUTED)),
            Ui.row(this, "Never taps for you", "Only reads the screen and shows hints", Ui.icon(this, R.drawable.ic_shield, Ui.GREEN, 22)),
        ))
    }

    private class Check(val name: String, val sub: String, val ok: Boolean, val fixLabel: String?, val fix: (() -> Unit)?)

    private fun checkRow(c: Check): View {
        val st = FrameLayout(this).apply {
            background = Ui.rounded(this@MainActivity, Ui.withAlpha(if (c.ok) Ui.GREEN else Ui.AMBER, 0x24), 14f)
            addView(Ui.icon(this@MainActivity, if (c.ok) R.drawable.ic_check else R.drawable.ic_warn, if (c.ok) Ui.GREEN else Ui.AMBER, 16),
                FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        }
        val row = Ui.horizontal(this).apply { minimumHeight = dp(56); setPadding(0, dp(8), 0, dp(8)) }
        row.addView(st, LinearLayout.LayoutParams(dp(28), dp(28)))
        val col = Ui.vertical(this)
        col.addView(Ui.text(this, c.name, 13f))
        col.addView(Ui.text(this, c.sub, 11f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
        row.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
        if (!c.ok && c.fix != null) row.addView(Ui.button(this, c.fixLabel ?: "Fix", "sec", small = true) { c.fix.invoke() })
        return row
    }

    // ------------------------------------------------------------------ handlinger

    private fun startTool(tool: ToolId) {
        if (!serviceEnabled() || !HelperService.connected) {
            Toast.makeText(this, if (serviceEnabled()) "The Souls Helper service has stopped. Turn it off and on again" else "Turn on the Souls Helper accessibility service first", Toast.LENGTH_LONG).show()
            openAccessibility(); return
        }
        val launch = packageManager.getLaunchIntentForPackage(Prefs.SOULS_PACKAGE)
        if (launch == null) {
            Toast.makeText(this, "Souls not found. Install the game first", Toast.LENGTH_LONG).show()
            return
        }
        prefs.bubbleOn = true
        HelperService.requestStart(tool)
        // Åbn spillet; boblen starter værktøjet, når spillet er fremme.
        startActivity(launch)
    }

    private fun openTest(tool: ToolId) {
        if (!serviceEnabled() || !HelperService.connected) {
            Toast.makeText(this, if (serviceEnabled()) "The Souls Helper service has stopped. Turn it off and on again" else "Turn on the Souls Helper accessibility service first", Toast.LENGTH_LONG).show()
            openAccessibility(); return
        }
        prefs.bubbleOn = true
        HelperService.requestStart(tool)
        startActivity(Intent(this, TestBenchActivity::class.java).putExtra(TestBenchActivity.EXTRA_TOOL, tool.name))
    }

    private fun openAccessibility() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun openAppInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    /** Nogle telefoner mangler siden; det må ikke vælte appen. */
    private fun open(i: Intent) { runCatching { startActivity(i) }.onFailure { Toast.makeText(this, "Couldn't open this page. Find it in Android Settings", Toast.LENGTH_LONG).show() } }

    private fun serviceEnabled(): Boolean {
        val me = ComponentName(this, HelperService::class.java)
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun soulsInstalled() = runCatching { packageManager.getPackageInfo(Prefs.SOULS_PACKAGE, 0) }.isSuccess

    private fun batteryOk() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    companion object {
        const val EXTRA_EVENT = "event"
        private const val TAB_EVENTS = 0
        private const val TAB_TOOLS = 1
        private const val TAB_SETTINGS = 2
    }
}
