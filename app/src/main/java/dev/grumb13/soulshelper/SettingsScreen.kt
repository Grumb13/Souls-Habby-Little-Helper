package dev.grumb13.soulshelper

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.bubble.HelperService
import dev.grumb13.soulshelper.game.Compare
import dev.grumb13.soulshelper.game.Native

/** Indstillingsskærmen: boble-kortet, setup-tjeklisten, boblens indstillinger og testversionens målinger. */

internal fun MainActivity.settingsScreen() {
    h2("Settings", "Bubble, setup and behaviour.")
    val enabled = serviceEnabled()
    val dead = enabled && !HelperService.connected   // slået til, men Android kører den ikke
    val on = enabled && !dead && prefs.bubbleOn
    bubbleCard(enabled, dead, on)

    // Setup-tjekliste
    body.addView(Ui.caption(this, "Setup"))
    setupMeter(setupChecks(enabled, dead))

    // Boblens indstillinger
    bubblePrefs()

    // Indbygget testbænk: én Test-knap for hvert værktøj i appens eget kort- og ikondesign.
    practiceRows()

    if (Speed.on) speedRows()

    aboutRows()
}

/** Boble-kortet øverst: logo, tilstand og Start/Stop-knappen. */
private fun MainActivity.bubbleCard(enabled: Boolean, dead: Boolean, on: Boolean) {
    val card = Ui.horizontal(this).apply {
        setPadding(dp(CARD_PAD_DP), dp(CARD_PAD_DP), dp(CARD_PAD_DP), dp(CARD_PAD_DP))
        background = Ui.rounded(context, Ui.CARD, SETTINGS_CARD_RADIUS,
                if (on) CARD_ACTIVE_STROKE else TAB_BG)
    }
    card.addView(FrameLayout(this).apply {
        background = Ui.rounded(context, LOGO_CARD_BG, LOGO_CARD_RADIUS)
        addView(Ui.icon(context, R.drawable.logo, 0, LOGO_CARD_ICON_SIZE).apply {
            imageTintList = null
        }, FrameLayout.LayoutParams(dp(LOGO_CARD_ICON_DP), dp(LOGO_CARD_ICON_DP), Gravity.CENTER))
    }, LinearLayout.LayoutParams(dp(LOGO_CARD_TOUCH_DP), dp(LOGO_CARD_TOUCH_DP)))
    val col = Ui.vertical(this)
    col.addView(Ui.text(this, if (on) "Bubble is on" else "Bubble is off", SETTINGS_TITLE_TEXT_SIZE, Ui.ON,
            Ui.BOLD))
    col.addView(Ui.text(this, bubbleStatus(enabled, dead, on), SMALL_TEXT_SIZE, Ui.MUTED).apply {
        setPadding(0, dp(TEXT_TOP_PAD_DP), 0, 0)
    })
    card.addView(col, Ui.lp(0, WRAP_CONTENT, 1f).apply { marginStart = dp(SETTINGS_TEXT_MARGIN_START_DP) })
    card.addView(Ui.button(this, if (on) "Stop" else "Start", if (on) "danger" else "pri", small = true) {
        if (!enabled || dead) openAccessibility() else { prefs.bubbleOn = !on; refreshSettings() }
    })
    body.addView(card)
}

/** Linjen under "Bubble is on/off": hvad der mangler, eller hvor boblen vises. */
private fun MainActivity.bubbleStatus(enabled: Boolean, dead: Boolean, on: Boolean) = when {
    !enabled -> "Turn on the accessibility service first"
    dead -> "The service has stopped. Turn it off and on again"
    on && prefs.onlySouls -> "Shows over Souls"
    on -> "Shows over all apps"
    else -> "Start it to get hints in the game"
}

/** Setup-listen: tilladelserne og tilstandene appen har brug for. */
private fun MainActivity.setupChecks(enabled: Boolean, dead: Boolean): List<Check> {
    val souls = soulsInstalled(); val battery = batteryOk()   // ét opslag til både tekst og flueben
    return setupChecks(enabled, dead, souls, battery)
}

private fun MainActivity.setupChecks(
    enabled: Boolean,
    dead: Boolean,
    souls: Boolean,
    battery: Boolean
): List<Check> = listOfNotNull(
    Check("Accessibility service", when {
        dead -> "Stopped by Android. Turn it off and on again"
        enabled -> "On. Reads the screen and draws hints"
        else -> "Off. Needed for the bubble"
    }, enabled && !dead, if (dead) "Open" else "Turn on") { openAccessibility() },
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else Check(
        "Restricted settings",
        if (enabled) "Allowed (the service could be turned on)"
        else "If the switch is grey, App info → ⋮ → Allow restricted settings",
        enabled,
        "App info"
    ) {
        openAppInfo()
    },
    Check(
        "Souls installed",
        if (souls) "${Prefs.SOULS_PACKAGE} found" else "Not found. Install Souls to use the tools",
        souls,
        null,
        null
    ),
    Check(
        "Battery: unrestricted",
        if (battery) "Battery restrictions are off" else "App info → Battery → Unrestricted",
        battery,
        "App info"
    ) {
        openAppInfo()
    },
)

/** Måler for setup-tjeklisten og selve tjek-rækkerne. */
private fun MainActivity.setupMeter(checks: List<Check>) {
    val ok = checks.count { it.ok }
    val meter = Ui.horizontal(this).apply { setPadding(dp(METER_PAD_H_DP), 0, dp(METER_PAD_H_DP),
            dp(METER_PAD_BOTTOM_DP)) }
    meter.addView(object : View(this) {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        var grad: android.graphics.LinearGradient? = null
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            grad = android.graphics.LinearGradient(
                0f,
                0f,
                (w * ok / checks.size.toFloat()).coerceAtLeast(1f),
                0f,
                Ui.GRAD,
                null,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        override fun onDraw(c: android.graphics.Canvas) {
            val h = height.toFloat(); p.shader = null; p.color = GHOST_BG
            c.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, p)
            val w = width * ok / checks.size.toFloat()
            p.color = Color.BLACK   // fuld alfa til gradienten
            p.shader = grad
            c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        }
    }, Ui.lp(0, dp(METER_BAR_HEIGHT_DP), 1f))
    meter.addView(Ui.text(this, "$ok of ${checks.size}", SMALL_TEXT_SIZE,
            Ui.MUTED).apply { setPadding(dp(METER_LABEL_START_PAD_DP), 0, 0, 0) })
    body.addView(meter)
    body.addView(Ui.groupList(this, checks.map { checkRow(it) }))
}

/** Boblens egne indstillinger: størrelse, synlighed og hvor kortet med hjælp vises. */
private fun MainActivity.bubblePrefs() {
    body.addView(Ui.caption(this, "Bubble"))
    body.addView(Ui.group(this,
        Ui.row(this, "Size", null, Ui.segmented(this, listOf("S", "M", "L"), prefs.bubbleSize) {
            prefs.bubbleSize = it
        }),
        Ui.opacityRow(this, prefs),
        Ui.row(this, "Only over Souls", "Hidden in other apps", Ui.Switch(this, prefs.onlySouls) {
            prefs.onlySouls = it
        }),
        Ui.row(this, "Hint card", null, Ui.segmented(
            this,
            listOf("Top", "Bottom"),
            if (prefs.hintBottom) 1 else 0
        ) {
            prefs.hintBottom = it == 1
        }),
    ))
}

/** Testbænk-listen: én Practice-knap for hvert værktøj. */
private fun MainActivity.practiceRows() {
    body.addView(Ui.caption(this, "Practice Mode"))
    val testRows = Content.tools.map { ev ->
        Ui.eventRow(this, ev, ev.subtitle, Ui.button(this, "Practice", "sec", small = true) { openTest(ev.tool!!) })
    }
    body.addView(Ui.groupList(this, testRows))
}

/** Om-kortet: version og hvad appen gør og ikke gør. */
private fun MainActivity.aboutRows() {
    body.addView(Ui.caption(this, "About"))
    val version = packageManager.getPackageInfo(packageName, 0).versionName
    body.addView(Ui.group(this,
        Ui.row(this, "Version", null, Ui.text(this, version ?: "?", BODY_TEXT_SIZE, Ui.MUTED)),
        Ui.row(
            this,
            "Never taps for you",
            "Reads the screen and shows hints. Screenshot saves a picture only when you ask for it",
            Ui.icon(this, R.drawable.ic_shield, Ui.GREEN, INFO_ICON_SIZE)
        ),
        Ui.row(this, "Support Souls Helper", "ko-fi.com/grumb13", Ui.button(this, "Ko-fi", "sec", small = true) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://ko-fi.com/grumb13")), "Couldn't open ko-fi.com/grumb13")
        }),
    ))
}

/** Kun testversionen: målte tider for hvert værktøj, siden appen startede eller blev nulstillet. */
private fun MainActivity.speedRows() {
    body.addView(Ui.caption(this, "Speed (test version only)"))
    val rows = Content.tools.mapNotNull { ev ->
        Speed.lines(ev.tool!!).takeIf { it.isNotEmpty() }?.let { Ui.row(this, ev.name, it.joinToString("\n")) }
    }
    val buttons = Ui.horizontal(this)
    buttons.addView(Ui.button(this, "Copy", "pri", small = true) {
        getSystemService(
            ClipboardManager::class.java
        ).setPrimaryClip(ClipData.newPlainText("Souls Helper speed", speedReport()))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    })
    buttons.addView(Ui.button(this, "Clear", "sec", small = true) {
        Speed.clear()
        compared = null
        refreshSettings()
    }, Ui.lp(WRAP_CONTENT).apply { marginStart = dp(COPY_BUTTON_GAP_DP) })
    val rust = Ui.horizontal(this)
    if (Native.loaded) rust.addView(Ui.button(this, "Compare", "pri", small = true) { compareSpeed() })
    if (Native.loaded) rust.addView(Ui.button(
        this,
        if (Native.on) "Use Kotlin" else "Use Rust",
        "sec",
        small = true
    ) {
        Native.on = !Native.on
        Speed.clear()
        refreshSettings()
    }, Ui.lp(WRAP_CONTENT).apply { marginStart = dp(COPY_BUTTON_GAP_DP) })
    val state = if (!Native.loaded) "Kotlin active · Rust unavailable in this build or on this device"
        else if (Native.on) "Rust active" else "Kotlin active"
    val engine = Ui.vertical(this)
    engine.addView(Ui.row(this, "Kotlin or Rust", state))
    if (Native.loaded) engine.addView(rust)
    compared?.let { engine.addView(Ui.text(this, it, SMALL_TEXT_SIZE,
            Ui.MUTED).apply { setTextIsSelectable(true) }) }
    body.addView(Ui.group(this, engine))
    val head = Ui.row(
        this,
        "Measured times",
        if (rows.isEmpty()) "Use a tool or a test above, then come back" else "* is the helper's own code",
        buttons
    )
    body.addView(Ui.groupList(this, listOf(head) + rows))
}
