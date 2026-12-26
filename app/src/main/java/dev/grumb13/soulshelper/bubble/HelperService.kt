package dev.grumb13.soulshelper.bubble

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.MainActivity
import dev.grumb13.soulshelper.Prefs
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.BingoScanner
import dev.grumb13.soulshelper.game.BingoTracker
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Calibrator
import dev.grumb13.soulshelper.game.Detector
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.PetScanner
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.ScanDecider
import dev.grumb13.soulshelper.game.Solver
import dev.grumb13.soulshelper.game.Suggestion
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Tilgængelighedstjenesten. Viser boblen, viften, arket og guidekortet som accessibility-overlays,
 * tager skærmbilleder af spillet og tegner forslag ovenpå.
 *
 * Den TRYKKER ALDRIG i spillet: config har ingen canPerformGestures, og koden kalder aldrig dispatchGesture.
 */
class HelperService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    /** Debug-billedet (PNG, et par hundrede ms) skrives her, så det ikke forsinker næste scanning på [worker]. */
    private val saver = Executors.newSingleThreadExecutor()

    private var bubble: BubbleView? = null
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private var marks: MarkView? = null
    private var hint: HintCard? = null
    private lateinit var hintLp: WindowManager.LayoutParams
    private var layer: View? = null       // vifte, ark eller guidekort (ét ad gangen)

    private var gameInFront = false
    private var tool: ToolId? = null      // kørende værktøj
    private var grid: BoardGrid? = null
    private var pets: PetMemory? = null   // Pet Memory: det, der er husket i denne kørsel (kun main)
    private var petAt: PetScanner.Found? = null
    private var petCovered = 0            // aflæsninger i træk, hvor kortene ikke kunne ses
    private var petTouchAt = 0L           // seneste tryk i spillet
    private var petGiveUpAt = 0L
    private var petShown: Any? = null     // det, der vises nu, så intet tegnes om uden grund
    private var bingo: BingoTracker? = null   // Magic Bingo: pladen i denne kørsel (kun main)
    private var bingoAt: BingoScanner.Found? = null
    private var bingoCovered = 0
    private var bingoTouchAt = 0L
    private var bingoGiveUpAt = 0L
    private var bingoShown: Any? = null
    private var bingoAsked = -1           // pladen, der sidst er regnet på
    private var bingoAdvice: Bingo.Advice? = null
    /** Et skærmbillede er på vej (kun main). Frigives kun af den optagelse, der satte det ([capToken]). */
    private var busy = false
    @Volatile private var capToken = 0
    private var shotAt = 0L               // hvornår seneste skærmbillede blev bestilt
    /** Beslutningslogikken bag [onReading] (ren Kotlin, testbar på JVM'en). Kun main-tråden. */
    private var decider: ScanDecider? = null
    private var touchAt = 0L              // tidspunkt for seneste tryk (til måling af svartid; nulstilles ved visning)
    private var failures = 0              // mislykkede skærmbilleder i træk
    private var touchEpoch = 0            // stiger ved hvert tryk i spillet (kun main)
    /** Sidst gemte debug-aflæsning (kun worker-tråden). */
    private var savedKey: String? = null
    @Volatile private var session = 0     // stiger ved hver start/stop, så gamle svar ignoreres

    // ------------------------------------------------------------------ livscyklus

    override fun onServiceConnected() {
        wm = getSystemService(WindowManager::class.java)
        prefs = Prefs(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        instance = this
        addOverlays()
        refreshVisibility()
        // Tjenesten kan starte, mens spillet allerede er åbent (slået til, genstartet af Android,
        // app opdateret). Så kommer der ingen vinduesskift-hændelse: læs tilstanden selv.
        main.postDelayed(frontCheck, 300)
        Log.i(TAG, "service connected")
    }

    override fun onDestroy() {
        instance = null
        // Som stopTool: en optagelse/beregning på vej må ikke starte løkken igen bagefter.
        session++; capToken++
        tool = null; grid = null; busy = false
        main.removeCallbacksAndMessages(null)
        // Kan dræbes før onServiceConnected: så findes prefs/wm ikke endnu.
        if (::prefs.isInitialized) prefs.sp.unregisterOnSharedPreferenceChangeListener(this)
        if (!::wm.isInitialized) { worker.shutdownNow(); saver.shutdown(); super.onDestroy(); return }
        closeLayer()
        listOfNotNull(bubble, marks, hint).forEach { runCatching { wm.removeView(it) } }
        worker.shutdownNow(); saver.shutdown()   // et debug-billede på vej må gøres færdigt
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        when (e?.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                // Saml hurtige hændelser og læs så den faktiske tilstand.
                main.removeCallbacks(frontCheck)
                main.postDelayed(frontCheck, 150)
            }
        }
    }

    private val frontCheck = Runnable { setFront(detectFront()) }

    /**
     * Er spillet det aktive app-vindue lige nu? Læses fra vindueslisten,
     * ikke gættet ud fra hændelser. Vores egne overlays er ikke app-vinduer og tæller ikke med.
     */
    private fun detectFront(): Boolean {
        val w = gameWindow() ?: return false
        val pkg = runCatching { w.root?.packageName?.toString() }.getOrNull() ?: return gameInFront
        return pkg == Prefs.SOULS_PACKAGE
    }

    private fun setFront(front: Boolean) {
        if (front == gameInFront) return
        gameInFront = front
        Log.i(TAG, "game in front: $front")
        if (!front && tool != null) stopTool()
        refreshVisibility()
        // Tjek igen, når forsinkelsen er gået: har man forladt spillet imens, startes intet.
        pendingTool?.let { t -> if (front) { pendingTool = null; main.postDelayed({ if (gameInFront) startTool(t) }, 1200) } }
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            "bubble_on", "only_souls" -> { if (!prefs.bubbleOn) { stopTool(); closeLayer() }; refreshVisibility() }
            "bubble_size" -> { bubble?.discPx = dp(prefs.bubbleDp.toFloat()); snapToEdge(false) }
            "idle_alpha" -> applyAlpha()
            "hint_bottom" -> placeHint()
            // Mål skiftet (80 %/fuld) mens værktøjet kører: regn om med det samme.
            "lucky_full" -> if (tool != null && grid != null) scheduleScan(0, reset = true)
        }
    }

    private fun shouldShow() = prefs.bubbleOn && (gameInFront || !prefs.onlySouls)

    private fun refreshVisibility() {
        val show = shouldShow()
        bubble?.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) { closeLayer(); hideHint(); marks?.clear() }
    }

    // ------------------------------------------------------------------ vinduer

    private fun overlayLp(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    private val screenW get() = wm.currentWindowMetrics.bounds.width()
    private val screenH get() = wm.currentWindowMetrics.bounds.height()
    private val insets get() = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())

    @SuppressLint("ClickableViewAccessibility")
    private fun addOverlays() {
        val mv = MarkView(this)
        wm.addView(mv, overlayLp(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        marks = mv

        val hc = HintCard(this).apply { visibility = View.GONE }
        hintLp = overlayLp(-1, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        hint = hc
        placeHint()
        wm.addView(hc, hintLp)

        val bv = BubbleView(this).apply { discPx = dp(prefs.bubbleDp.toFloat()) }
        bubbleLp = overlayLp(-2, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        val size = (bv.discPx + 2 * bv.pad).toInt()
        bubbleLp.x = if (prefs.bubbleX >= 0) prefs.bubbleX else edgeX(false, size)
        bubbleLp.y = if (prefs.bubbleY >= 0) prefs.bubbleY else screenH / 3
        bv.setOnTouchListener(BubbleTouch())
        wm.addView(bv, bubbleLp)
        bubble = bv
        applyAlpha()
    }

    private fun applyAlpha() {
        val b = bubble ?: return
        b.alpha = if (b.mode == BubbleView.Mode.IDLE) prefs.idleAlpha / 100f else 1f
    }

    private fun setMode(m: BubbleView.Mode) { bubble?.mode = m; applyAlpha() }

    private fun edgeX(right: Boolean, size: Int): Int {
        val pad = (bubble?.pad ?: dp(8f)).toInt()
        val margin = dp(6)
        return if (right) screenW - size + pad - margin else -pad + margin
    }

    private val bubbleSize get() = bubble?.let { (it.discPx + 2 * it.pad).toInt() } ?: 0
    private val onRight get() = bubbleLp.x + bubbleSize / 2 > screenW / 2
    private val bubbleCx get() = bubbleLp.x + bubbleSize / 2f
    private val bubbleCy get() = bubbleLp.y + bubbleSize / 2f

    private fun snapToEdge(animate: Boolean) {
        val bv = bubble ?: return
        val size = bubbleSize
        val target = edgeX(onRight, size)
        val ty = bubbleLp.y.coerceIn(insets.top, screenH - insets.bottom - size)
        if (!animate) {
            bubbleLp.x = target; bubbleLp.y = ty; runCatching { wm.updateViewLayout(bv, bubbleLp) }; savePos(); return
        }
        val sx = bubbleLp.x; val sy = bubbleLp.y
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340; interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                val f = it.animatedValue as Float
                bubbleLp.x = (sx + (target - sx) * f).toInt(); bubbleLp.y = (sy + (ty - sy) * f).toInt()
                runCatching { wm.updateViewLayout(bv, bubbleLp) }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = savePos()
            })
            start()
        }
    }

    private fun savePos() { prefs.bubbleX = bubbleLp.x; prefs.bubbleY = bubbleLp.y }

    /** Tryk = vifte (eller stop værktøjet), træk = flyt, tryk et andet sted = ny scanning. */
    private inner class BubbleTouch : View.OnTouchListener {
        private var sx = 0f; private var sy = 0f; private var ox = 0; private var oy = 0; private var moved = false
        private val slop = ViewConfiguration.get(this@HelperService).scaledTouchSlop

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> when (tool) {
                    ToolId.PETS -> onPetTouch()
                    ToolId.BINGO -> onBingoTouch()
                    ToolId.LUCKY -> if (grid != null) onGameTouch()
                    null -> Unit
                }
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = bubbleLp.x; oy = bubbleLp.y; moved = false; v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start() }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - sx) + abs(e.rawY - sy) > slop) moved = true
                    if (moved) { bubbleLp.x = ox + (e.rawX - sx).toInt(); bubbleLp.y = oy + (e.rawY - sy).toInt(); wm.updateViewLayout(v, bubbleLp) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (moved) snapToEdge(true)
                    else if (e.actionMasked == MotionEvent.ACTION_UP) onBubbleTap()
                }
            }
            return true
        }
    }

    private fun onBubbleTap() {
        when {
            tool != null || bubble?.mode == BubbleView.Mode.BUSY -> stopTool()
            hint?.visibility == View.VISIBLE -> { hideHint(); openFan() }
            else -> openFan()
        }
    }

    // ------------------------------------------------------------------ lag (vifte, ark, guidekort)

    private fun showLayer(v: View) {
        closeLayer()
        wm.addView(v, overlayLp(-1, -1, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        layer = v
        bubble?.visibility = View.GONE
    }

    private fun closeLayer() {
        layer?.let { runCatching { wm.removeView(it) } }
        layer = null
        if (shouldShow()) bubble?.visibility = View.VISIBLE
        if (tool == null && bubble?.mode == BubbleView.Mode.OPEN) setMode(BubbleView.Mode.IDLE)
    }

    /**
     * Åbner Floating Air Arc (1C): roterende bue til 1–20+ events med svævende fokus-kapsel og
     * App/Settings-satellitter ved navet. Husker sidst valgte event, så det er 1 tryk væk.
     */
    private fun openFan() {
        val bv = bubble ?: return
        val evs = Content.events.filter { prefs.inBubble(it.id) }
        val initIdx = prefs.lastWheelEvent?.let { id -> evs.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: 0
        var wheel: OrbitWheelView? = null
        wheel = OrbitWheelView(
            ctx = this,
            events = evs,
            initialIndex = initIdx,
            onRight = onRight,
            bubbleCx = bubbleCx,
            bubbleCy = bubbleCy,
            bubbleDiscPx = bv.discPx,
            insetTop = insets.top,
            insetBottom = insets.bottom,
            onLaunch = { ev ->
                prefs.lastWheelEvent = ev.id
                if (ev.tool != null) startTool(ev.tool) else openGuide(ev)
            },
            onHome = { openApp(null) },
            onSettings = { openSheet(false) },
            onDismiss = { if (layer === wheel) closeLayer() },
        )
        showLayer(wheel)
        setMode(BubbleView.Mode.OPEN)
    }

    private fun openApp(eventId: String?) {
        stopTool()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply { eventId?.let { putExtra(MainActivity.EXTRA_EVENT, it) } })
    }

    /** Fælles ramme for ark og guidekort: mørk baggrund, tryk udenfor lukker. */
    private fun scrim(card: View, gravity: Int, widthDp: Int): FrameLayout = FrameLayout(this).apply {
        setBackgroundColor(0x8C05050F.toInt())
        setOnClickListener { closeLayer() }
        card.isClickable = true
        val w = minOf(screenW - dp(24), dp(widthDp))
        addView(card, FrameLayout.LayoutParams(w, -2, gravity).apply {
            if (gravity and Gravity.BOTTOM == Gravity.BOTTOM) bottomMargin = insets.bottom + dp(12)
        })
        alpha = 0f; animate().alpha(1f).setDuration(160).start()
        card.translationY = dp(24f); card.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    private fun cardHead(icon: Int, color: Int, title: String, sub: String?, right: View?): LinearLayout = Ui.horizontal(this).apply {
        setPadding(0, 0, 0, dp(10))
        addView(Ui.iconTile(this@HelperService, icon, color, 34, 11f))
        val col = Ui.vertical(this@HelperService)
        col.addView(Ui.text(this@HelperService, title, 15f, Ui.ON, Ui.HEAVY))
        sub?.let { col.addView(Ui.text(this@HelperService, it, 11.5f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) }) }
        addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(10) })
        right?.let { addView(it) }
    }

    private fun iconButton(res: Int, desc: String, onClick: () -> Unit) = FrameLayout(this).apply {
        background = Ui.rounded(this@HelperService, 0x12FFFFFF, 17f)
        contentDescription = desc
        addView(Ui.icon(this@HelperService, res, Ui.ON, 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        setOnClickListener { onClick() }
    }

    /** Guidekortet: et event uden værktøj åbner sin guide her, ovenpå spillet. */
    private fun openGuide(ev: Event) {
        val card = Ui.vertical(this).apply {
            background = Ui.rounded(this@HelperService, Ui.SHEET, 24f, Ui.LINE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            elevation = dp(12f)
        }
        card.addView(cardHead(ev.icon, ev.color, ev.name, "Guide", iconButton(R.drawable.ic_close, "Close") { closeLayer() }))
        val body = Ui.vertical(this)
        val tabs = ev.tabs.filter { it.sections.isNotEmpty() }
        fun fill(i: Int) {
            body.removeAllViews()
            tabs[i].sections.forEach { body.addView(Ui.section(this, it)) }
        }
        if (tabs.size > 1) {
            val row = Ui.horizontal(this)
            fun paint(sel: Int) {
                for (k in 0 until row.childCount) (row.getChildAt(k) as android.widget.TextView).apply {
                    background = if (k == sel) Ui.rounded(this@HelperService, 0x387B5CFF, 15f, 0x8C8B5CFF.toInt()) else Ui.rounded(this@HelperService, 0x0DFFFFFF, 15f)
                    setTextColor(if (k == sel) Color.WHITE else Ui.MUTED)
                }
            }
            tabs.forEachIndexed { i, t ->
                row.addView(Ui.text(this, t.name, 12f, Ui.MUTED, Ui.HEAVY).apply {
                    gravity = Gravity.CENTER; setPadding(dp(12), 0, dp(12), 0)
                    setOnClickListener { paint(i); fill(i) }
                }, LinearLayout.LayoutParams(-2, dp(30)).apply { marginEnd = dp(6) })
            }
            paint(0)
            card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, Ui.lp().apply { bottomMargin = dp(10) })
        }
        fill(0)
        val sv = object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) =
                super.onMeasure(w, android.view.View.MeasureSpec.makeMeasureSpec((screenH * 0.55f).toInt(), android.view.View.MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; addView(body) }
        card.addView(sv)
        card.addView(Ui.button(this, "Open in app", "sec", small = true) { closeLayer(); openApp(ev.id) }, Ui.lp().apply { topMargin = dp(4) })
        showLayer(scrim(card, Gravity.CENTER, 400))
    }

    /** Arket fra tandhjulet: Tools-fanen, og tandhjulet i arket skifter til Settings. */
    private fun openSheet(settings: Boolean) {
        val card = Ui.vertical(this).apply {
            background = Ui.rounded(this@HelperService, Ui.SHEET, 26f, Ui.LINE)
            setPadding(dp(14), dp(10), dp(14), dp(14))
            elevation = dp(12f)
        }
        card.addView(View(this).apply { background = Ui.rounded(this@HelperService, 0x33FFFFFF, 2f) },
            LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10) })
        val right = Ui.horizontal(this).apply {
            addView(iconButton(if (settings) R.drawable.ic_grid else R.drawable.ic_gear, if (settings) "Tools" else "Settings") { openSheet(!settings) })
            addView(iconButton(R.drawable.ic_close, "Close") { closeLayer() }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) })
        }
        card.addView(cardHead(if (settings) R.drawable.ic_gear else R.drawable.ic_grid, Ui.VIOLET, if (settings) "Settings" else "Tools", null, right))
        if (!settings) {
            val ev = Content.luckyPuzzle
            val tile = Ui.vertical(this).apply {
                background = Ui.rounded(this@HelperService, 0x127B5CFF, 16f, 0x808B5CFF.toInt())
                setPadding(dp(12), dp(4), dp(12), dp(12))
            }
            // Samme foldbare værktøjskort som i appen; "Start" virker også, når det er foldet ind.
            val ban = ev.banner
            val th = Ui.horizontal(this).apply {
                minimumHeight = dp(if (ban != null) 62 else 52)
                setPadding(0, dp(4), dp(4), dp(4))
                if (ban != null) background = Ui.bannerCard(this@HelperService, ban, 0xFF1A1838.toInt(), 12f, 0x403FE0C5)
            }
            if (ban == null) th.addView(Ui.iconTile(this, ev.icon, ev.color, 30, 9f))
            val col = Ui.vertical(this)
            col.addView(Ui.text(this, ev.name, 14f, Ui.ON, Ui.BOLD))
            val summary = Ui.text(this, "", 11f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) }
            fun summarize() { summary.text = "Goal " + if (prefs.luckyFull) "full board" else "80 %" }
            summarize()
            col.addView(summary)
            th.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(if (ban != null) 84 else 10) })
            th.addView(Ui.button(this, "Start", small = true) { closeLayer(); startTool(ToolId.LUCKY) })
            tile.addView(th, Ui.lp().apply { if (ban != null) topMargin = dp(6) })
            val settingsBox = Ui.vertical(this)
            settingsBox.addView(Ui.row(this, "Goal per round", "80 % opens the round chest", Ui.segmented(this, listOf("80 %", "Full"), if (prefs.luckyFull) 1 else 0) { prefs.luckyFull = it == 1; summarize() }))
            tile.addView(settingsBox, Ui.lp())
            Ui.collapsible(this, th, settingsBox, prefs.toolOpen(ev.id), { prefs.setToolOpen(ev.id, it) })
            card.addView(tile)
            card.addView(Ui.group(this, Ui.row(this, Content.petMemory.name, "Start it before the round begins",
                Ui.button(this, "Start", small = true) { closeLayer(); startTool(ToolId.PETS) }),
                Ui.row(this, Content.magicBingo.name, "Open the bingo board first",
                    Ui.button(this, "Start", small = true) { closeLayer(); startTool(ToolId.BINGO) })), Ui.lp().apply { topMargin = dp(8) })
            card.addView(Ui.text(this, "Guides open from the bubble. Turn them on or off in the app under Tools.", 11.5f, Ui.MUTED).apply { setPadding(dp(4), dp(10), dp(4), 0) })
        } else {
            card.addView(Ui.group(this,
                Ui.row(this, "Size", null, Ui.segmented(this, listOf("S", "M", "L"), prefs.bubbleSize) { prefs.bubbleSize = it }),
                Ui.row(this, "Only over Souls", "Hidden in other apps", Ui.Switch(this, prefs.onlySouls) { prefs.onlySouls = it }),
                Ui.row(this, "Hint card", null, Ui.segmented(this, listOf("Top", "Bottom"), if (prefs.hintBottom) 1 else 0) { prefs.hintBottom = it == 1 }),
            ))
            val row = Ui.horizontal(this).apply { setPadding(0, dp(10), 0, 0) }
            row.addView(Ui.button(this, "Open app", "sec", small = true) { closeLayer(); openApp(null) }, Ui.lp(0, -2, 1f).apply { marginEnd = dp(8) })
            row.addView(Ui.button(this, "Stop bubble", "danger", small = true) { closeLayer(); prefs.bubbleOn = false }, Ui.lp(0, -2, 1f))
            card.addView(row)
        }
        showLayer(scrim(card, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 460))
    }

    // ------------------------------------------------------------------ forslagskort

    private fun placeHint() {
        val h = hint ?: return
        hintLp.gravity = (if (prefs.hintBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.START
        hintLp.width = minOf(screenW - dp(20), dp(440))
        hintLp.x = (screenW - hintLp.width) / 2
        hintLp.y = if (prefs.hintBottom) insets.bottom + dp(16) else insets.top + dp(10)
        if (h.isAttachedToWindow) runCatching { wm.updateViewLayout(h, hintLp) }
    }

    private fun showHint(kind: String, label: String, title: String, sub: String?, shape: dev.grumb13.soulshelper.game.Shape? = null,
                         gain: Int? = null, action: String? = null, onAction: (() -> Unit)? = null) {
        val h = hint ?: return
        h.show(kind, label, title, sub, shape, gain, action, onAction)
        // Uden knap må kortet ikke sluge tryk: de skal gå til spillet (og melde ACTION_OUTSIDE).
        val flags = if (action == null) hintLp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else hintLp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (flags != hintLp.flags) { hintLp.flags = flags; if (h.isAttachedToWindow) runCatching { wm.updateViewLayout(h, hintLp) } }
        if (h.visibility != View.VISIBLE) {
            h.visibility = View.VISIBLE
            h.alpha = 0f; h.translationY = dp(if (prefs.hintBottom) 12f else -12f)
            h.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
    }

    private fun hideHint() { hint?.visibility = View.GONE }

    // ------------------------------------------------------------------ værktøj: tjek → kalibrér → kør

    private fun startTool(t: ToolId) {
        if (!prefs.bubbleOn) return
        session++; capToken++; busy = false   // som stopTool: en gammel optagelse ejer intet længere
        main.removeCallbacksAndMessages(SCAN)
        tool = t; grid = null; resetScanState(); failures = 0
        marks?.clear()
        bubble?.setBadge(Content.events.first { it.tool == t })
        setMode(BubbleView.Mode.BUSY)
        if (t == ToolId.PETS) { startPets(); return }
        if (t == ToolId.BINGO) { startBingo(); return }
        showHint("spin", "Lucky Puzzle · 1/3", "Checking the screen", "Looking for the 5×5 board")
        findBoard(t, session, 1)
    }

    /**
     * Søger brættet fra bunden. Det mislykkes tit på et enkelt billede (glimmer, animation, blinkende
     * forhåndsvisning; set i en rigtig optagelse), så vi prøver nogle billeder, før vi giver op.
     */
    private fun findBoard(t: ToolId, s: Int, attempt: Int) {
        capture(s, onFail = { code -> if (s == session) failStart(t, code) }) { px, ox, oy ->
            val g = Calibrator.find(px)
            main.post {
                if (s != session) return@post
                if (g == null) {
                    if (attempt < START_TRIES) main.postDelayed({ if (s == session) findBoard(t, s, attempt + 1) }, START_RETRY_MS)
                    else refuse(t)
                    return@post
                }
                if (attempt > 1) Log.i(TAG, "board found on attempt $attempt")
                grid = g
                Log.i(TAG, "calibrated ${px.width}x${px.height}: x0=${g.x0} y0=${g.y0} pitch=${g.pitch}")
                setMode(BubbleView.Mode.ACTIVE)
                marks?.showCalibration(g, ox.toFloat(), oy.toFloat())
                showHint("ok", "Lucky Puzzle · 2/3", "Board found", "25 tiles · ${"%.1f".format(g.pitch)} px apart")
                val target = prefs.luckyTarget
                runOnWorker { table(target) }  // forudindlæs, mens kalibreringen vises
                main.postDelayed({ if (s == session) scheduleScan(0, reset = true) }, 1100)
            }
        }
    }

    private fun refuse(t: ToolId) {
        tool = null; grid = null
        setMode(BubbleView.Mode.IDLE)
        marks?.clear()
        showHint("err", "Can't start", "This isn't the Lucky Puzzle board", "Close any popup and open the board, then try again",
            action = "Try again") { startTool(t) }
    }

    /** Første skærmbillede mislykkedes (ikke bare "for hurtigt"): stop pænt med en Prøv igen-knap. */
    private fun failStart(t: ToolId, code: Int) {
        session++                         // et svar, der lander for sent, må ikke starte værktøjet
        tool = null; grid = null
        setMode(BubbleView.Mode.IDLE)
        marks?.clear()
        showHint("err", "Can't start", "Screenshot failed", "Android said no (error $code)", action = "Try again") { startTool(t) }
    }

    private fun stopTool() {
        session++
        capToken++                        // en optagelse på vej må ikke frigive busy for den næste
        tool = null; grid = null; busy = false; pets = null; petAt = null; bingo = null; bingoAt = null
        main.removeCallbacksAndMessages(SCAN)
        marks?.clear(); hideHint()
        if (layer == null) setMode(BubbleView.Mode.IDLE)
    }

    private fun resetScanState() { decider = ScanDecider(prefs.luckyTarget); touchAt = 0L }

    private fun scheduleScan(delay: Long, reset: Boolean) {
        if (reset) resetScanState()
        main.removeCallbacksAndMessages(SCAN)
        main.postAtTime({ scan() }, SCAN, SystemClock.uptimeMillis() + delay)
    }

    /**
     * Spilleren rørte skærmen. Forslaget bliver stående: mange tryk ændrer intet på brættet (vælge
     * et felt, Confirm før blokken lander, reward-vinduet). Aflæs hurtigt og hold øje med, hvad der
     * faktisk ændrede sig ([onReading]).
     */
    private fun onGameTouch() {
        touchEpoch++                      // et skærmbillede taget før trykket er forældet
        touchAt = SystemClock.uptimeMillis()
        decider?.onTouch(touchAt)
        scheduleScan(ScanDecider.AFTER_TOUCH_MS, reset = false)
    }

    private fun runOnWorker(job: () -> Unit) { if (!worker.isShutdown) runCatching { worker.execute(job) } }

    private fun scan() {
        val g = grid ?: return
        if (busy) { scheduleScan(RETRY_MS, reset = false); return }
        val s = session
        val target = prefs.luckyTarget          // læses én gang: samme mål til løsning, nøgle og tekst
        // Hver RECAL_AFTER. "dækket"-aflæsning i træk (ikke hver gang: find() er dyr).
        val dec = decider
        val recalibrate = dec != null && dec.coveredRuns > 0 && dec.coveredRuns % RECAL_AFTER == 0
        val epoch = touchEpoch
        // Slås til med: adb shell setprop log.tag.SoulsHelper DEBUG
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "scan tick (covered=${dec?.coveredRuns} changes=${dec?.changes})")
        capture(s, onFail = { code -> scanFailed(s, code) }) { px, ox, oy ->
            var gg = g
            var free = Calibrator.verify(px, gg)
            // Har brættet set dækket ud et stykke tid, kan det også være flyttet (andet layout):
            // prøv at finde det igen i stedet for at vente for evigt. Kun et frit bræt godtages.
            if (!free && recalibrate) Calibrator.find(px)?.takeIf { Calibrator.verify(px, it) }?.let { gg = it; free = true }
            val res = if (free) Detector.read(px, gg) else null
            // Under forhåndsvisningen er felterne malet og blokkene skjult: ingen løsning (den kunne
            // ellers fejlagtigt sige "færdig").
            val sug = res?.takeUnless { it.isPreview }?.let { Solver.suggest(it.mask, it.current, it.hold, target, table(target), it.holdUnknown) }
            main.post {
                if (s != session || grid == null) return@post
                // Taget før spilleren rørte skærmen: onGameTouch har allerede bestilt en ny scanning.
                if (epoch != touchEpoch) return@post
                // Målet er skiftet imens: svaret gælder det gamle mål, og en ny scanning er bestilt.
                if (decider !== dec) return@post
                failures = 0
                if (gg !== g) { grid = gg; Log.i(TAG, "recalibrated: x0=${gg.x0} y0=${gg.y0} pitch=${gg.pitch}") }
                onReading(gg, ox, oy, target, res, sug)
            }
            // Debug-billedet (langsomt: PNG) gemmes først, når forslaget er sendt til skærmen.
            if (res != null && res.key != savedKey) { savedKey = res.key; saveDebug(px, res.key + "\nsuggestion=$sug") }
        }
    }

    /**
     * En ny aflæsning vises først, når den er set to gange i træk. Så vises der ikke et halvt
     * færdigt billede midt i en flip-animation eller mellem to blokke. Ændrer aflæsningen sig
     * hele tiden ([MAX_RUNS] gange i træk), venter vi i stedet for at blinke.
     * Når forslaget står stille: langsom scanning som sikkerhedsnet (et tryk, Android ikke meldte).
     * Ved målet endnu langsommere ([DONE_MS]), men aldrig helt stop: spillet kan selv gå videre til
     * næste runde, og et tryk på vores kort eller boble melder ikke ACTION_OUTSIDE.
     */
    private fun onReading(g: BoardGrid, ox: Int, oy: Int, target: Int, res: Detector.Result?, sug: Suggestion?) {
        val d = decider ?: return
        val step = d.onReading(res, sug, SystemClock.uptimeMillis())
        when (step) {
            is ScanDecider.Step.Show -> showReading(g, ox, oy, target, step.res, step.sug)
            is ScanDecider.Step.Hide -> {
                if (step.reason == ScanDecider.Reason.COVERED) Log.i(TAG, "scan: board not visible, hint hidden")
                else Log.i(TAG, "scan: board changed, old hint hidden")
                marks?.clear(); hideHint()
            }
            is ScanDecider.Step.Settle -> {
                Log.i(TAG, "scan: reading keeps changing, waiting")
                marks?.clear()
                showHint("spin", "Lucky Puzzle", "Waiting for the board to settle", null)
            }
            is ScanDecider.Step.Preview -> showPreviewHint(step.sug)
            is ScanDecider.Step.Keep -> Unit
        }
        scheduleScan(step.delayMs, reset = false)
    }

    /** Spillets forhåndsvisning er åben. "Choose" er kun rigtigt, når den aktuelle blok er den foreslåede. */
    private fun showPreviewHint(sug: Suggestion) {
        val sub = when {
            sug is Suggestion.PutInHold -> "Tap Cancel, then store the block in Hold first"
            sug is Suggestion.Place && sug.useHold -> "Tap Cancel and swap with ⇌ first"
            sug is Suggestion.Place -> "Matches the dot? Tap Choose. Otherwise Cancel"
            sug is Suggestion.FlipAll -> "Tap Cancel. Flip All is cheaper here"
            else -> null
        }
        showHint("shape", "Lucky Puzzle", "Preview open", sub, null)
    }

    private fun showReading(g: BoardGrid, ox: Int, oy: Int, target: Int, res: Detector.Result, sug: Suggestion?) {
        if (sug == null) return
        if (!Board.isPossible(res.mask)) Log.w(TAG, "impossible board ${res.key}: misread tile, valuing with core ${Integer.toBinaryString(Board.core(res.mask))}")
        val since = if (touchAt > 0) " ${SystemClock.uptimeMillis() - touchAt} ms after touch" else ""
        Log.i(TAG, "scan ${res.key} suggestion=$sug$since")
        touchAt = 0
        show(g, ox, oy, res, sug, target)
    }

    /** Skærmbillede mislykkedes under kørsel: prøv igen lidt senere; sig det først efter nogle gange. */
    private fun scanFailed(s: Int, code: Int) {
        if (s != session || grid == null) return
        if (++failures >= 3) {
            marks?.clear(); resetScanState()
            showHint("err", "Lucky Puzzle", "Screenshot failed", "Android said no (error $code). Retrying")
        }
        scheduleScan(ScanDecider.IDLE_MS, reset = false)
    }

    // ------------------------------------------------------------------ Pet Memory

    /**
     * Venter på kortene i stedet for at give op: værktøjet skal være i gang, FØR runden starter,
     * for kortene ligger kun åbne i de 3 sekunders nedtælling.
     */
    private fun startPets() {
        pets = PetMemory(); petAt = null; petCovered = 0; petShown = null; petTouchAt = 0L
        petGiveUpAt = SystemClock.uptimeMillis() + PET_WAIT_MS
        showHint("spin", "Pet Memory", "Waiting for the cards", "Start the round now. The cards are read during the countdown")
        petScan(session)
    }

    /**
     * Næste billede [every] ms efter, at det forrige blev bestilt (ikke efter, at det var regnet færdigt):
     * så ses også et kort, der kun ligger åbent et øjeblik.
     */
    private fun petNext(s: Int, every: Long) {
        main.removeCallbacksAndMessages(SCAN)
        main.postAtTime({ petScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + 20, shotAt + every))
    }

    /** På ældre Android er der ro på mellem trykkene ([petEvery]): kom straks op i fart igen. */
    private fun onPetTouch() {
        petTouchAt = SystemClock.uptimeMillis()
        if (petAt != null && !busy) petNext(session, PET_MS)
    }

    /**
     * Ældre Android skal skjule mærkerne ved hvert billede, så de blinker. Når alt er husket, og spilleren
     * ikke har trykket for nylig, ændrer kortene sig ikke: tag færre billeder.
     */
    private fun petEvery(st: PetMemory.State): Long = when {
        st.phase == PetMemory.Phase.DONE -> PET_SLOW_MS
        ownWindowShots || st.phase == PetMemory.Phase.COVERED || st.phase == PetMemory.Phase.WAITING -> PET_MS
        st.phase == PetMemory.Phase.LOOK && st.known < 6 -> PET_MS
        SystemClock.uptimeMillis() - petTouchAt < PET_AWAKE_MS -> PET_MS
        else -> PET_QUIET_MS
    }

    /** Det område, der aflæses: kun overlays, der ligger over det, behøver skjules på ældre Android. */
    private fun petArea(at: PetScanner.Found?): Rect {
        if (at == null) return Rect(0, (screenH * 0.2f).toInt(), screenW, (screenH * 0.85f).toInt())
        val g = at.grid; val last = dev.grumb13.soulshelper.game.PetGrid.CARDS - 1
        return Rect((g.x(0) - g.cardW / 2).toInt(), (g.y(0) - g.cardH / 2).toInt(), (g.x(last) + g.cardW / 2).toInt(), (g.y(last) + g.cardH / 2).toInt())
    }

    private fun petScan(s: Int) {
        val mem = pets ?: return
        if (s != session) return
        if (busy) { petNext(s, PET_MS); return }   // slippes af optagelsen selv eller af SHOT_TIMEOUT_MS
        val at = petAt
        // Kortene kan ligge et andet sted end før, også når baggrunden er den samme. find() er dyr: ikke hver gang.
        val search = at == null || petCovered % 3 == 2
        capture(s, over = petArea(if (search) null else at), onFail = { code ->
            if (s == session && pets === mem) {
                if (++failures >= 3) { petShown = null; marks?.clear(); showHint("err", "Pet Memory", "Screenshot failed", "Android said no (error $code). Retrying") }
                if (at == null && SystemClock.uptimeMillis() >= petGiveUpAt) petGiveUp()
                else petNext(s, if (failures >= 3) PET_SLOW_MS else PET_MS)
            }
        }) { px, ox, oy ->
            var found = at
            var r = at?.let { PetScanner.read(px, it) }
            if (search) PetScanner.find(px)?.let { found = it.first; r = it.second }
            main.post {
                if (s != session || pets !== mem) return@post
                failures = 0
                val now = SystemClock.uptimeMillis()
                if (found == null) {
                    if (now < petGiveUpAt) petNext(s, PET_MS) else petGiveUp()
                    return@post
                }
                if (at == null) { Log.i(TAG, "pets: cards found ${px.width}x${px.height} ${found!!.grid} fit=${found!!.fit}"); setMode(BubbleView.Mode.ACTIVE) }
                petAt = found
                val st = mem.onReading(r?.cards)
                petCovered = if (st.phase == PetMemory.Phase.COVERED) petCovered + 1 else 0
                showPets(st, found!!, ox, oy)
                petNext(s, petEvery(st))
            }
        }
    }

    private fun petGiveUp() {
        stopTool()
        showHint("err", "Can't start", "No pet cards found", "Open Pet Memory, then try again", action = "Try again") { startTool(ToolId.PETS) }
    }

    private fun showPets(st: PetMemory.State, at: PetScanner.Found, ox: Int, oy: Int) {
        val now = Triple(st, at.grid, ox to oy)
        if (now == petShown) return
        petShown = now
        Log.i(TAG, "pets: ${st.phase} known=${st.known} done=${st.done.size / 2} open=${st.open} next=${st.next} partner=${st.partner} pair=${st.pair}")
        if (st.phase == PetMemory.Phase.COVERED) { marks?.clear(); hideHint(); return }
        if (st.phase == PetMemory.Phase.DONE) marks?.clear() else marks?.showPets(at.grid, ox.toFloat(), oy.toFloat(), st)
        val label = "Pet Memory · ${st.done.size / 2}/6"
        when {
            st.phase == PetMemory.Phase.DONE -> showHint("ok", label, "All pairs found", "Start the next round when you're ready")
            st.phase == PetMemory.Phase.LOOK && st.known < 6 -> showHint("ok", label, "${st.known} of 6 pairs remembered", "The rest are learned as you turn them")
            st.phase == PetMemory.Phase.LOOK -> showHint("ok", label, "All 6 pairs remembered", "The marks stay when the cards turn over")
            st.phase == PetMemory.Phase.WAITING -> showHint("spin", label, "Waiting for the cards", null)
            st.partner >= 0 -> showHint("ok", label, "Tap the other ${st.next + 1}", "It matches the card you turned")
            st.next >= 0 -> showHint("ok", label, "Tap both cards marked ${st.next + 1}", "Cards with the same number are a pair")
            else -> showHint("spin", label, "Turn a new card", "Every card you turn is remembered")
        }
    }

    // ------------------------------------------------------------------ Magic Bingo

    private fun startBingo() {
        bingo = BingoTracker(); bingoAt = null; bingoCovered = 0; bingoShown = null; bingoTouchAt = 0L
        bingoAsked = -1; bingoAdvice = null
        bingoGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
        showHint("spin", "Magic Bingo", "Looking for the board", "Open the bingo board, and close any popup")
        bingoScan(session)
    }

    private fun bingoNext(s: Int, every: Long) {
        main.removeCallbacksAndMessages(SCAN)
        main.postAtTime({ bingoScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + 20, shotAt + every))
    }

    private fun onBingoTouch() {
        bingoTouchAt = SystemClock.uptimeMillis()
        if (bingoAt != null && !busy) bingoNext(session, PET_MS)
    }

    /** Pladen ændrer sig kun, når spilleren trykker: hurtigt lige efter et tryk, ellers roligt. */
    private fun bingoEvery(t: BingoTracker): Long = when {
        t.settling || t.state.phase == BingoTracker.Phase.TURNING || t.state.phase == BingoTracker.Phase.COVERED -> PET_MS
        SystemClock.uptimeMillis() - bingoTouchAt < PET_AWAKE_MS -> PET_MS
        else -> if (ownWindowShots) PET_SLOW_MS else PET_QUIET_MS
    }

    private fun bingoArea(at: BingoScanner.Found?): Rect {
        if (at == null) return Rect(0, (screenH * 0.2f).toInt(), screenW, (screenH * 0.85f).toInt())
        val g = at.grid; val last = Bingo.CELLS - 1; val e = g.half * 1.2f
        return Rect((g.x(0) - e).toInt(), (g.y(0) - e).toInt(), (g.x(last) + e).toInt(), (g.y(last) + e).toInt())
    }

    private fun bingoScan(s: Int) {
        val tr = bingo ?: return
        if (s != session) return
        if (busy) { bingoNext(s, PET_MS); return }
        val at = bingoAt
        val search = at == null || bingoCovered % 3 == 2   // pladen kan være flyttet; find() er dyr
        capture(s, over = bingoArea(if (search) null else at), onFail = { code ->
            if (s == session && bingo === tr) {
                if (++failures >= 3) { bingoShown = null; marks?.clear(); showHint("err", "Magic Bingo", "Screenshot failed", "Android said no (error $code). Retrying") }
                if (at == null && SystemClock.uptimeMillis() >= bingoGiveUpAt) bingoGiveUp()
                else bingoNext(s, if (failures >= 3) PET_SLOW_MS else PET_MS)
            }
        }) { px, ox, oy ->
            var found = at
            var open = at?.let { BingoScanner.read(px, it) }
            if (open == null && search) BingoScanner.find(px)?.let { found = it.first; open = it.second }
            main.post {
                if (s != session || bingo !== tr) return@post
                failures = 0
                val f = found
                if (f == null) {
                    if (SystemClock.uptimeMillis() < bingoGiveUpAt) bingoNext(s, PET_MS) else bingoGiveUp()
                    return@post
                }
                if (at == null) { Log.i(TAG, "bingo: board found ${px.width}x${px.height} ${f.grid} fit=${f.fit}"); setMode(BubbleView.Mode.ACTIVE) }
                bingoAt = f
                val st = tr.onReading(open)
                bingoCovered = if (st.phase == BingoTracker.Phase.COVERED) bingoCovered + 1 else 0
                if (st.phase == BingoTracker.Phase.PLAY && st.open != bingoAsked) bingoAdvise(s, tr, st.open, ox, oy)
                showBingo(st, f.grid, ox, oy)
                bingoNext(s, bingoEvery(tr))
            }
        }
    }

    /** Regner på [worker]: med to åbne felter tager det mærkbar tid på en telefon. */
    private fun bingoAdvise(s: Int, tr: BingoTracker, open: Int, ox: Int, oy: Int) {
        bingoAsked = open; bingoAdvice = null
        runOnWorker {
            val t0 = SystemClock.uptimeMillis()
            val a = try { Bingo.advise(open) } catch (e: OutOfMemoryError) { Log.w(TAG, "bingo: out of memory", e); null }
            Log.i(TAG, "bingo: open=${Integer.toBinaryString(open)} advice=$a in ${SystemClock.uptimeMillis() - t0} ms")
            main.post {
                if (s != session || bingo !== tr || bingoAsked != open) return@post
                if (a == null) { bingoAsked = -1; return@post }   // prøv igen ved næste billede
                bingoAdvice = a
                bingoAt?.let { showBingo(tr.state, it.grid, ox, oy) }
            }
        }
    }

    private fun bingoGiveUp() {
        stopTool()
        showHint("err", "Can't start", "No bingo board found", "Open Magic Bingo, then try again", action = "Try again") { startTool(ToolId.BINGO) }
    }

    private fun showBingo(st: BingoTracker.State, g: BingoGrid, ox: Int, oy: Int) {
        val a = bingoAdvice?.takeIf { st.phase == BingoTracker.Phase.PLAY && bingoAsked == st.open }
        val now = listOf(st, a, g, ox, oy)
        if (now == bingoShown) return
        bingoShown = now
        if (a != null) marks?.showBingo(g, ox.toFloat(), oy.toFloat(), a.cell) else marks?.clear()
        val turn = Integer.bitCount(st.open) / 2
        val n = Bingo.bingos(st.open)
        val have = "$n bingo${if (n == 1) "" else "s"}"
        val label = "Magic Bingo · turn ${minOf(turn + 1, Bingo.TURNS)}/${Bingo.TURNS}"
        when (st.phase) {
            BingoTracker.Phase.COVERED -> hideHint()
            BingoTracker.Phase.WAITING -> showHint("spin", "Magic Bingo", "Reading the board", null)
            BingoTracker.Phase.TURNING -> showHint("spin", label, "Waiting for the random slot", null)
            BingoTracker.Phase.DONE -> showHint("ok", "Magic Bingo", "Board finished with $have", "The helper is ready for the next board")
            BingoTracker.Phase.PLAY ->
                if (a == null) showHint("spin", label, "Working out the best slot", null)
                else showHint("ok", label, "Open the marked slot", "$have now · ≈${"%.1f".format(a.expected)} at the end on average")
        }
    }

    @Volatile private var tableCache: dev.grumb13.soulshelper.game.LuckyTable? = null

    /** Den eksakte værditabel for [target] fra assets (indlæses første gang, ~1 s). Null ved fejl: så bruges grådig reserve. */
    private fun table(target: Int): dev.grumb13.soulshelper.game.LuckyTable? {
        tableCache?.takeIf { it.target == target }?.let { return it }
        return try {
            val t0 = SystemClock.uptimeMillis()
            val t = assets.open(dev.grumb13.soulshelper.game.LuckyTable.asset(target)).use { dev.grumb13.soulshelper.game.LuckyTable.read(it) }
            Log.i(TAG, "table $target: ${t.states} states in ${SystemClock.uptimeMillis() - t0} ms")
            tableCache = t; t
        } catch (e: Exception) {
            Log.w(TAG, "table $target failed", e); null
        }
    }

    private fun show(g: BoardGrid, ox: Int, oy: Int, res: Detector.Result, sug: Suggestion, goal: Int) {
        val flipped = Integer.bitCount(res.mask)
        // Over målet (fx 21 af 20) vises målet, ikke et tal over 100 %.
        val label = "Lucky Puzzle · ${minOf(flipped, goal)}/$goal"
        marks?.showSuggestion(g, ox.toFloat(), oy.toFloat(), sug)
        when (sug) {
            is Suggestion.Place -> {
                val name = dev.grumb13.soulshelper.Ui.shapeName(sug.shape).first
                // Ukendt Hold: tallet bygger på et gæt om Hold-blokken, så det vises ikke.
                val left = (if (res.holdUnknown) " · Hold unreadable, using current block"
                    else sug.movesLeft?.let { " · ≈${"%.1f".format(it)} moves left" } ?: "") +
                    if (!Board.isPossible(res.mask)) " · a tile may be misread" else ""
                if (sug.useHold) showHint("shape", label, "Tap ⇌, then place $name", "Swap to the held block first, then tap the dot$left", sug.shape, sug.gain)
                else showHint("shape", label, "Place $name on the dot", "Flips ${sug.gain} new tile${if (sug.gain == 1) "" else "s"}$left", sug.shape, sug.gain)
            }
            is Suggestion.PutInHold -> showHint("shape", label, "Tap Hold to store the ${dev.grumb13.soulshelper.Ui.shapeName(sug.shape).first}", "An empty Hold gives you a free extra block", sug.shape)
            is Suggestion.FlipAll -> showHint("ok", label, "Claim the Round Reward, then Flip All",
                "About ${sug.tickets} tickets for the rest. Cheaper than placing more blocks")
            Suggestion.Done -> showHint("ok", label, if (goal == 25) "Board complete" else "Goal reached",
                "Claim the round reward, then Next Round if there is one")
            Suggestion.NoBlock -> showHint("spin", label, "Waiting for the next block", null)
        }
    }

    // ------------------------------------------------------------------ skærmbilleder

    /** Finder spillets vindue (øverste app-vindue, ikke vores egne). */
    private fun gameWindow(): AccessibilityWindowInfo? =
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
            ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

    /**
     * Tager et skærmbillede og kalder [done] på worker-tråden. Alle fejl ender i [onFail] (main),
     * så ingen kalder står og venter for evigt. [busy] gælder hele vejen, også under et genforsøg,
     * og frigives kun af denne optagelse (token), ikke af en gammel, der lander efter et stop.
     * [over]: på ældre Android skjules kun de af vores overlays, der ligger over dette område (null: alle).
     */
    private fun capture(s: Int, onFail: (Int) -> Unit, attempt: Int = 0, over: Rect? = null, done: (Pixels, Int, Int) -> Unit) {
        val tok = ++capToken
        busy = true
        fun release() { if (tok == capToken) busy = false }
        fun fail(code: Int) { if (tok == capToken) { busy = false; if (s == session) onFail(code) } }
        var restore = {}
        main.postDelayed({
            restore()                         // også når værktøjet er stoppet imens; gør intet, hvis det er gjort
            if (tok == capToken && busy) {
                Log.w(TAG, "screenshot: no answer in $SHOT_TIMEOUT_MS ms")
                capToken++; busy = false      // kommer svaret alligevel, er det forældet
                if (s == session) onFail(-4)
            }
        }, SHOT_TIMEOUT_MS)
        val win = if (ownWindowShots) gameWindow() else null
        val cb = object : TakeScreenshotCallback {
            override fun onSuccess(shot: ScreenshotResult) {
                val hw = shot.hardwareBuffer
                if (tok != capToken) { runCatching { hw.close() }; return }
                val bmp = runCatching { Bitmap.wrapHardwareBuffer(hw, shot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                runCatching { hw.close() }
                val r = Rect().also { rr -> if (win != null) runCatching { win.getBoundsInScreen(rr) } }
                if (bmp == null) { Log.w(TAG, "screenshot: no bitmap"); fail(-1); return }
                if (worker.isShutdown) { bmp.recycle(); release(); return }
                // Kaster execute (afvist), skal busy alligevel frigives, ellers spinner scan() lydløst.
                try { worker.execute {
                    try {
                        val arr = IntArray(bmp.width * bmp.height)
                        bmp.getPixels(arr, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                        val px = Pixels(bmp.width, bmp.height, arr)
                        bmp.recycle()
                        if (s == session && tok == capToken) done(px, r.left, r.top)
                    } catch (e: Throwable) {
                        Log.w(TAG, "scan failed", e)
                        main.post { fail(-2) }
                    } finally { main.post { release() } }
                } } catch (e: Exception) { Log.w(TAG, "worker rejected", e); bmp.recycle(); fail(-2) }
            }

            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "screenshot failed: $errorCode")
                // For tæt på forrige billede (Android tillader ca. 3 i sekundet): prøv igen, stadig
                // busy, men kun nogle gange; ellers som en almindelig fejl.
                if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && s == session && attempt < MAX_SHOT_RETRIES) {
                    main.postDelayed({ if (tok == capToken) { if (s == session) capture(s, onFail, attempt + 1, over, done) else busy = false } }, RETRY_MS)
                } else {
                    fail(errorCode)
                }
            }
        }
        if (win != null && Build.VERSION.SDK_INT >= 34) {
            // Kun spillets vindue: vores egne overlays kommer ikke med, så intet flimmer.
            shotAt = SystemClock.uptimeMillis()
            try { takeScreenshotOfWindow(win.id, mainExecutor, cb) }
            catch (e: Exception) { Log.w(TAG, "screenshot threw", e); fail(-3) }
        } else {
            // Ældre Android: skjul egne overlays et øjeblik og tag hele skærmen. Bagefter vises kun
            // det, vi selv skjulte og som stadig er skjult (er det lukket/gemt imens, forbliver det).
            val views = listOfNotNull(marks, bubble, hint, layer).filter { it.visibility == View.VISIBLE && (over == null || onScreen(it, over)) }
            views.forEach { it.visibility = View.INVISIBLE }
            restore = { restore = {}; views.forEach { if (it.visibility == View.INVISIBLE && (it !== hint || s == session)) it.visibility = View.VISIBLE } }
            main.postDelayed({
                // Stoppet i de 80 ms: tag intet billede, og vis kun det, der stadig hører til.
                if (tok != capToken || s != session) { restore(); release(); return@postDelayed }
                shotAt = SystemClock.uptimeMillis()
                try {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(shot: ScreenshotResult) { restore(); cb.onSuccess(shot) }
                        override fun onFailure(errorCode: Int) { restore(); cb.onFailure(errorCode) }
                    })
                } catch (e: Exception) { Log.w(TAG, "screenshot threw", e); restore(); fail(-3) }
            }, if (views.isEmpty()) 0 else 80)
        }
    }

    private fun onScreen(v: View, area: Rect): Boolean {
        val p = IntArray(2).also { v.getLocationOnScreen(it) }
        return Rect.intersects(area, Rect(p[0], p[1], p[0] + v.width, p[1] + v.height))
    }

    /** Seneste scanning gemmes til fejlsøgning: Android/data/dev.grumb13.soulshelper/files/scans/. */
    private fun saveDebug(px: Pixels, text: String) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSave < 1500) return
        lastSave = now
        // Bitmap'en kopierer pixels her (hurtigt); kun komprimering og skrivning sker på [saver].
        val bmp = runCatching { Bitmap.createBitmap(px.argb, px.width, px.height, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return
        if (saver.isShutdown || runCatching { saver.execute {
                runCatching {
                    val dir = File(getExternalFilesDir(null), "scans").apply { mkdirs() }
                    File(dir, "last.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    File(dir, "last.txt").writeText(text + "\n")
                }
                bmp.recycle()
            } }.isFailure) bmp.recycle()
    }
    private var lastSave = 0L

    companion object {
        const val TAG = "SoulsHelper"
        private val SCAN = Any()
        /** Så mange skærmbilleder (med [START_RETRY_MS] imellem) prøves, før start giver op. */
        private const val START_TRIES = 6
        private const val START_RETRY_MS = 350L   // over Androids grænse (ca. 3 billeder/s)
        private const val RETRY_MS = 350L
        /** Android tillader ét billede pr. 333 ms. */
        private const val PET_MS = 360L
        /** Når intet haster: skærmbilleder mislykkes, eller runden er færdig (næste nedtælling varer ca. 3 s). */
        private const val PET_SLOW_MS = 800L
        /** Ældre Android, når intet sker, og så længe efter et tryk, der stadig holdes øje. */
        private const val PET_QUIET_MS = 1500L
        private const val PET_AWAKE_MS = 2500L
        /** Svarer Android ikke på et skærmbillede inden da, regnes det som en fejl. */
        private const val SHOT_TIMEOUT_MS = 6000L
        /** Fra Android 14 kan spillets vindue tages alene, uden vores egne overlays. */
        private val ownWindowShots = Build.VERSION.SDK_INT >= 34
        /** Så længe ventes der på, at en runde starter. */
        private const val PET_WAIT_MS = 180_000L
        /** Så længe ledes der efter bingopladen. */
        private const val BINGO_WAIT_MS = 30_000L
        /** Efter så mange "dækket"-aflæsninger i træk prøver vi at finde brættet igen. */
        private const val RECAL_AFTER = 3
        /** Genforsøg ved "for hurtigt" pr. skærmbillede, før det regnes som en fejl. */
        private const val MAX_SHOT_RETRIES = 4

        @Volatile private var instance: HelperService? = null
        @Volatile private var pendingTool: ToolId? = null

        /** Appen beder om at starte et værktøj; det sker, når spillet er i front. */
        fun requestStart(t: ToolId) {
            val s = instance
            if (s != null && s.gameInFront) s.main.postDelayed({ if (s.gameInFront) s.startTool(t) else pendingTool = t }, 600) else pendingTool = t
        }
    }
}
