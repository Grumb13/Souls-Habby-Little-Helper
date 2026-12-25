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
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Calibrator
import dev.grumb13.soulshelper.game.Detector
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.Solver
import dev.grumb13.soulshelper.game.Transition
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
    /** Et skærmbillede er på vej (kun main). Frigives kun af den optagelse, der satte det ([capToken]). */
    private var busy = false
    private var capToken = 0
    /** Aflæsningen, der står på skærmen nu, og en ny, der venter på at blive bekræftet (kun main). */
    private var shownKey: String? = null
    private var shownRes: Detector.Result? = null   // aflæsningen bag det viste forslag (til genveje)
    private var pendingKey: String? = null
    private var blockRuns = 0             // aflæsninger i træk med tomme blok-bokse (uden forhåndsvisning)
    private var hidden = false            // brættet kunne ikke ses: forslaget er skjult, men huskes ([shownKey])
    private var coveredSince = 0L         // hvornår brættet forsvandt (langsommere scanning efter et stykke tid)
    private var touchAt = 0L              // tidspunkt for seneste tryk (til måling af svartid; nulstilles ved visning)
    private var lastTouch = 0L            // tidspunkt for seneste tryk (hurtig scanning et stykke tid efter)
    private var changes = 0               // ubekræftede ændringer i træk
    private var failures = 0              // mislykkede skærmbilleder i træk
    private var coveredRuns = 0           // "dækket" i træk (efter nogle stykker: kalibrér igen)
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
                MotionEvent.ACTION_OUTSIDE -> if (tool != null && grid != null) onGameTouch()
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

    private sealed interface FanItem {
        data class Tool(val ev: Event) : FanItem
        data class Guide(val ev: Event) : FanItem
        data object Home : FanItem
        data object Gear : FanItem
    }

    /**
     * Viften: Home altid lige ved siden af boblen, værktøjer og guides over og under, tandhjulet nederst.
     * Piller i en let buet kolonne: FAN_STEP lodret mellem dem, RHO ud fra boblen ved Home.
     */
    private fun openFan() {
        val evs = Content.events.filter { prefs.inBubble(it.id) }
        val items = evs.map { if (it.tool != null) FanItem.Tool(it) else FanItem.Guide(it) }
        val above = items.take((items.size + 1) / 2)
        val below = items.drop(above.size)
        val list = above + FanItem.Home + below + FanItem.Gear
        val homeIdx = above.size

        val root = FrameLayout(this)
        root.setOnClickListener { closeFan(root) }
        val side = if (onRight) -1f else 1f
        val rho = dp(RHO); val step = dp(FAN_STEP); val half = dp(FAN_BUB) / 2f
        // Piller stables lodret med fast afstand (de er for brede til halvcirklen uden at overlappe);
        // Home står ud for boblen, og kolonnen buer ind mod boblen længere væk.
        val pos = list.indices.map { i ->
            val y = (i - homeIdx) * step
            val k = (y / (2f * step)).coerceIn(-1f, 1f)
            Pair(side * rho * (1f - k * k), y)
        }
        // Hold viften på skærmen: skub den lodret, hvis den ville gå ud over kanten.
        val top = insets.top + dp(8) + half; val bottom = screenH - insets.bottom - dp(8) - half
        val minY = pos.minOf { bubbleCy + it.second }; val maxY = pos.maxOf { bubbleCy + it.second }
        val shift = when { minY < top -> top - minY; maxY > bottom -> bottom - maxY; else -> 0f }

        val views = list.mapIndexed { i, item ->
            Triple(fanButton(item, root), pos[i], dp(FAN_PILL_W) to dp(FAN_PILL_H))
        }
        val center = BubbleView(this).apply { discPx = bubble!!.discPx; mode = BubbleView.Mode.OPEN; setOnClickListener { closeFan(root) } }
        views.forEach { (v, _, sz) -> root.addView(v, FrameLayout.LayoutParams(sz.first, sz.second)) }
        root.addView(center, FrameLayout.LayoutParams(-2, -2))
        showLayer(root)
        setMode(BubbleView.Mode.OPEN)
        root.post {
            val loc = IntArray(2); root.getLocationOnScreen(loc)
            center.x = bubbleLp.x - loc[0].toFloat(); center.y = bubbleLp.y - loc[1].toFloat()
            val edgePad = dp(8f)
            views.forEachIndexed { i, (v, p, sz) ->
                val w = sz.first.toFloat(); val h = sz.second.toFloat()
                val startX = bubbleCx - w / 2f - loc[0]
                val startY = bubbleCy - h / 2f - loc[1]
                // En bred pille skal pege ind mod skærmens midte (og holdes inden for kanterne).
                val targetX = if (w > dp(FAN_BUB)) {
                    val raw = if (onRight) bubbleCx + p.first + half - w else bubbleCx + p.first - half
                    raw.coerceIn(edgePad, screenW - edgePad - w) - loc[0]
                } else {
                    startX + p.first
                }
                val targetY = startY + p.second + shift
                v.x = startX; v.y = startY
                v.scaleX = 0.3f; v.scaleY = 0.3f; v.alpha = 0f
                v.animate().x(targetX).y(targetY).scaleX(1f).scaleY(1f).alpha(1f)
                    .setStartDelay(18L * abs(i - homeIdx)).setDuration(420).setInterpolator(OvershootInterpolator(1.4f)).start()
            }
        }
    }

    private fun closeFan(root: FrameLayout, then: (() -> Unit)? = null) {
        if (root.tag == "closing") return
        root.tag = "closing"
        val loc = IntArray(2); root.getLocationOnScreen(loc)
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v is BubbleView) continue
            v.animate().x(bubbleCx - v.width / 2f - loc[0]).y(bubbleCy - v.height / 2f - loc[1]).scaleX(0.3f).scaleY(0.3f).alpha(0f)
                .setStartDelay(0).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        }
        main.postDelayed({ if (layer === root) closeLayer(); then?.invoke() }, 200)
    }

    /**
     * Alle menupunkter er samme pille: ingen ramme og ingen elevation-skygge (den ville tegne omridset),
     * og hele baggrunden fader ud mod højre, så pillen ikke har nogen højre kant. Et event med banner viser
     * billedet i fuld højde, der fader langsomt ud bag navnet; de andre har deres ikon på billedets plads.
     */
    private fun fanButton(item: FanItem, root: FrameLayout): View {
        val banner = (item as? FanItem.Tool)?.ev?.banner
        val (icon, color) = when (item) {
            is FanItem.Tool -> item.ev.icon to item.ev.color
            is FanItem.Guide -> R.drawable.ic_guide to item.ev.color
            FanItem.Home -> R.drawable.ic_home to Color.WHITE
            FanItem.Gear -> R.drawable.ic_gear to Ui.ON
        }
        val label = when (item) {
            is FanItem.Tool -> item.ev.name; is FanItem.Guide -> item.ev.name
            FanItem.Home -> "Open App"; FanItem.Gear -> "Settings"
        }
        val bg = if (item == FanItem.Home) 0xF22A2458.toInt() else 0xF2181832.toInt()
        return FrameLayout(this).apply {
            background = Ui.bannerCard(this@HelperService, banner, bg, FAN_PILL_H / 2f,
                fadeStart = 0.18f, fadeEnd = 1f, bgFadeFrom = 0.42f)
            if (banner == null) {
                addView(Ui.icon(this@HelperService, icon, color, 20),
                    FrameLayout.LayoutParams(dp(20), dp(20), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(10) })
            }
            addView(Ui.text(this@HelperService, label, 12f, Color.WHITE, Ui.HEAVY).apply {
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                setPadding(dp(if (banner != null) 50 else 38), 0, dp(6), 0)
                setShadowLayer(dp(3f), 0f, 0f, 0xCC000000.toInt())
            }, FrameLayout.LayoutParams(-1, -1))
            contentDescription = when (item) {
                is FanItem.Tool -> item.ev.name; is FanItem.Guide -> item.ev.name + " guide"; FanItem.Home -> "Open App"; FanItem.Gear -> "Settings"
            }
            setOnClickListener {
                closeFan(root) {
                    when (item) {
                        is FanItem.Tool -> item.ev.tool?.let { startTool(it) }
                        is FanItem.Guide -> openGuide(item.ev)
                        FanItem.Home -> openApp(null)
                        FanItem.Gear -> openSheet(false)
                    }
                }
            }
        }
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
        tool = t; grid = null; resetScanState(); failures = 0; coveredRuns = 0
        marks?.clear()
        setMode(BubbleView.Mode.BUSY)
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
        tool = null; grid = null
        setMode(BubbleView.Mode.IDLE)
        marks?.clear()
        showHint("err", "Can't start", "Screenshot failed", "Android said no (error $code)", action = "Try again") { startTool(t) }
    }

    private fun stopTool() {
        session++
        capToken++                        // en optagelse på vej må ikke frigive busy for den næste
        tool = null; grid = null; busy = false
        main.removeCallbacksAndMessages(SCAN)
        marks?.clear(); hideHint()
        if (layer == null) setMode(BubbleView.Mode.IDLE)
    }

    private fun resetScanState() { shownKey = null; shownRes = null; pendingKey = null; changes = 0; blockRuns = 0; hidden = false }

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
        touchAt = SystemClock.uptimeMillis(); lastTouch = touchAt
        changes = 0; pendingKey = null
        scheduleScan(AFTER_TOUCH_MS, reset = false)
    }

    private fun runOnWorker(job: () -> Unit) { if (!worker.isShutdown) runCatching { worker.execute(job) } }

    private fun scan() {
        val g = grid ?: return
        if (busy) { scheduleScan(RETRY_MS, reset = false); return }
        val s = session
        val target = prefs.luckyTarget          // læses én gang: samme mål til løsning, nøgle og tekst
        // Hver RECAL_AFTER. "dækket"-aflæsning i træk (ikke hver gang: find() er dyr).
        val recalibrate = coveredRuns > 0 && coveredRuns % RECAL_AFTER == 0
        val epoch = touchEpoch
        // Slås til med: adb shell setprop log.tag.SoulsHelper DEBUG
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "scan tick (covered=$coveredRuns changes=$changes)")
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
        // Brættet kan ikke ses (reward-vindue, "Round Cleared", Notice, flip-animation, eller spilleren
        // har forladt eventet): efter et øjeblik ryddes skærmen, og vi kigger roligt efter brættet.
        if (res == null) {
            if (coveredRuns++ == 0) coveredSince = SystemClock.uptimeMillis()
            if (coveredRuns == HIDE_AFTER && !hidden) {
                hidden = true; marks?.clear(); hideHint()
                Log.i(TAG, "scan: board not visible, hint hidden")
            }
            pendingKey = null; changes = 0
            val away = SystemClock.uptimeMillis() - coveredSince
            scheduleScan(when { coveredRuns < WAIT_RUNS -> CONFIRM_MS; away < AWAY_AFTER_MS -> IDLE_MS; else -> AWAY_MS }, reset = false)
            return
        }
        coveredRuns = 0
        // Blok-boksene er tomme: forhåndsvisning (Cancel/Choose) eller en ny blok på vej ind. Brættet
        // kan være malet eller midt i en animation, så det viste forslag bliver stående. Forhåndsvisningen
        // pulserer og genkendes ikke altid; kun mange tomme aflæsninger i træk uden forhåndsvisning
        // regnes som "ingen blok".
        // (Uden denne regel sagde appen "Chest reached" midt i en forhåndsvisning, set i en rigtig optagelse.)
        if (res.current == null) {
            if (res.isPreview) blockRuns = 0
            if (res.isPreview || blockRuns++ < WAIT_RUNS) { scheduleScan(if (res.isPreview) PREVIEW_MS else CONFIRM_MS, reset = false); return }
        } else blockRuns = 0
        val key = "$target ${res.key}"
        // Brættet er tilbage uændret (vinduet lukket, eller spilleren er tilbage i eventet): vis igen straks.
        // [hidden] nulstilles først, når noget vises igen ([showReading]): et uroligt første billede efter
        // popuppen må ikke efterlade forslaget skjult, når det næste billede er det uændrede bræt.
        if (hidden && key == shownKey) {
            Log.i(TAG, "scan: board back unchanged")
            pendingKey = null; changes = 0
            showReading(g, ox, oy, target, res, sug)
            scheduleScan(if (sug == Suggestion.Done) DONE_MS else IDLE_MS, reset = false); return
        }
        // Et forventet skridt fra det viste (byt med Hold, Hold fyldt, en lovlig placering) vises
        // med det samme; der skal ikke en ekstra aflæsning til.
        val old = shownRes
        val step = if (sug != null && old != null && key != shownKey) Transition.classify(old, res) else Transition.Kind.OTHER
        when {
            key == shownKey -> {
                pendingKey = null; changes = 0
                // Lige efter et tryk har spillet måske ikke reageret endnu: bliv ved med at kigge hurtigt.
                if (SystemClock.uptimeMillis() - lastTouch < TOUCH_WINDOW_MS) { scheduleScan(CONFIRM_MS, reset = false); return }
            }
            step != Transition.Kind.OTHER -> {
                Log.i(TAG, "scan: $step, shown at once")
                pendingKey = null; changes = 0; shownKey = key; shownRes = res
                showReading(g, ox, oy, target, res, sug)
                // Kig én gang til snart: står det stille, falder vi til ro; ellers bekræftes som før.
                scheduleScan(CONFIRM_MS, reset = false); return
            }
            key != pendingKey -> {
                pendingKey = key
                if (changes++ < MAX_RUNS) { scheduleScan(CONFIRM_MS, reset = false); return }
                // Ingen ro at få: fjern det gamle forslag hellere end at lade det stå og passe forkert.
                Log.i(TAG, "scan: reading keeps changing, waiting")
                pendingKey = null; changes = 0; shownKey = null; shownRes = null; hidden = false
                marks?.clear()
                showHint("spin", "Lucky Puzzle", "Waiting for the board to settle", null)
                scheduleScan(IDLE_MS, reset = false); return
            }
            else -> {
                pendingKey = null; changes = 0; shownKey = key; shownRes = res
                showReading(g, ox, oy, target, res, sug)
            }
        }
        scheduleScan(if (sug == Suggestion.Done) DONE_MS else IDLE_MS, reset = false)
    }

    private fun showReading(g: BoardGrid, ox: Int, oy: Int, target: Int, res: Detector.Result, sug: Suggestion?) {
        if (sug == null) return
        hidden = false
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
        scheduleScan(IDLE_MS, reset = false)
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
        val label = "Lucky Puzzle · $flipped/$goal"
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
            Suggestion.Done -> showHint("ok", label, if (goal == 25) "Board complete" else "Chest reached", "Open the chest, then tap Next")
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
     */
    private fun capture(s: Int, onFail: (Int) -> Unit, attempt: Int = 0, done: (Pixels, Int, Int) -> Unit) {
        val tok = ++capToken
        busy = true
        fun release() { if (tok == capToken) busy = false }
        val win = if (Build.VERSION.SDK_INT >= 34) gameWindow() else null
        val cb = object : TakeScreenshotCallback {
            override fun onSuccess(shot: ScreenshotResult) {
                val hw = shot.hardwareBuffer
                val bmp = runCatching { Bitmap.wrapHardwareBuffer(hw, shot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                runCatching { hw.close() }
                val r = Rect().also { rr -> if (win != null) runCatching { win.getBoundsInScreen(rr) } }
                if (bmp == null) { release(); Log.w(TAG, "screenshot: no bitmap"); if (s == session) onFail(-1); return }
                if (worker.isShutdown) { bmp.recycle(); release(); return }
                // Kaster execute (afvist), skal busy alligevel frigives, ellers spinner scan() lydløst.
                try { worker.execute {
                    try {
                        val arr = IntArray(bmp.width * bmp.height)
                        bmp.getPixels(arr, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                        val px = Pixels(bmp.width, bmp.height, arr)
                        bmp.recycle()
                        if (s == session) done(px, r.left, r.top)
                    } catch (e: Throwable) {
                        Log.w(TAG, "scan failed", e)
                        main.post { if (s == session) onFail(-2) }
                    } finally { main.post { release() } }
                } } catch (e: Exception) { Log.w(TAG, "worker rejected", e); bmp.recycle(); release(); if (s == session) onFail(-2) }
            }

            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "screenshot failed: $errorCode")
                // For tæt på forrige billede (Android tillader ca. 3 i sekundet): prøv igen, stadig
                // busy, men kun nogle gange; ellers som en almindelig fejl.
                if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && s == session && attempt < MAX_SHOT_RETRIES) {
                    main.postDelayed({ if (tok == capToken) { if (s == session) capture(s, onFail, attempt + 1, done) else busy = false } }, RETRY_MS)
                } else {
                    release()
                    if (s == session) onFail(errorCode)
                }
            }
        }
        if (win != null && Build.VERSION.SDK_INT >= 34) {
            // Kun spillets vindue: vores egne overlays kommer ikke med, så intet flimmer.
            try { takeScreenshotOfWindow(win.id, mainExecutor, cb) }
            catch (e: Exception) { Log.w(TAG, "screenshot threw", e); release(); if (s == session) onFail(-3) }
        } else {
            // Ældre Android: skjul egne overlays et øjeblik og tag hele skærmen. Bagefter vises kun
            // det, vi selv skjulte og som stadig er skjult (er det lukket/gemt imens, forbliver det).
            val views = listOfNotNull(marks, bubble, hint, layer).filter { it.visibility == View.VISIBLE }
            views.forEach { it.visibility = View.INVISIBLE }
            val restore = { views.forEach { if (it.visibility == View.INVISIBLE && (it !== hint || s == session)) it.visibility = View.VISIBLE } }
            main.postDelayed({
                // Stoppet i de 80 ms: tag intet billede, og vis kun det, der stadig hører til.
                if (tok != capToken || s != session) { restore(); release(); return@postDelayed }
                try {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(shot: ScreenshotResult) { restore(); cb.onSuccess(shot) }
                        override fun onFailure(errorCode: Int) { restore(); cb.onFailure(errorCode) }
                    })
                } catch (e: Exception) { Log.w(TAG, "screenshot threw", e); restore(); release(); if (s == session) onFail(-3) }
            }, 80)
        }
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
        private const val RHO = 60f
        private const val FAN_BUB = 40
        private const val FAN_PILL_W = 150
        private const val FAN_PILL_H = 36
        private const val FAN_STEP = 42f   // lodret afstand mellem pillernes midter (6 dp luft)
        /** Efter et tryk: spillet skal nå at reagere (tryk-ned meldes, før fingeren slipper). */
        private const val AFTER_TOUCH_MS = 150L
        /** Næste scanning, mens noget ændrer sig (lige over Androids grænse på ca. 3 billeder/s). */
        private const val CONFIRM_MS = 350L
        /** Så mange hurtige aflæsninger (ca. 3 s) med tomme blok-bokse eller dækket bræt, før vi skruer ned. */
        private const val WAIT_RUNS = 8
        /** Brættet væk så mange aflæsninger i træk (ca. 1 s): skjul forslaget. */
        private const val HIDE_AFTER = 3
        /** Brættet væk så længe: kig kun hvert [AWAY_MS] (spilleren er nok et andet sted i spillet). */
        private const val AWAY_AFTER_MS = 60_000L
        private const val AWAY_MS = 5000L
        /** Så mange skærmbilleder (med [START_RETRY_MS] imellem) prøves, før start giver op. */
        private const val START_TRIES = 6
        private const val START_RETRY_MS = 350L   // over Androids grænse (ca. 3 billeder/s)
        /** Mens forhåndsvisningen står (tryk på Choose melder sig selv og scanner straks). */
        private const val PREVIEW_MS = 1000L
        /** Så længe efter et tryk scannes der hurtigt, selv om intet har ændret sig endnu. */
        private const val TOUCH_WINDOW_MS = 2000L
        private const val RETRY_MS = 350L
        /** Højst så mange ubekræftede ændringer i træk, før vi venter et sikkerhedsnet-interval. */
        private const val MAX_RUNS = 4
        /** Efter så mange "dækket"-aflæsninger i træk prøver vi at finde brættet igen. */
        private const val RECAL_AFTER = 3
        /** Genforsøg ved "for hurtigt" pr. skærmbillede, før det regnes som en fejl. */
        private const val MAX_SHOT_RETRIES = 4
        /** Sikkerhedsnet ved nået mål: spillet kan selv gå videre til næste runde. */
        private const val DONE_MS = 4000L
        /** Sikkerhedsnet-scanning, når brættet står stille. */
        private const val IDLE_MS = 2000L

        @Volatile private var instance: HelperService? = null
        @Volatile private var pendingTool: ToolId? = null

        /** Appen beder om at starte et værktøj; det sker, når spillet er i front. */
        fun requestStart(t: ToolId) {
            val s = instance
            if (s != null && s.gameInFront) s.main.postDelayed({ if (s.gameInFront) s.startTool(t) else pendingTool = t }, 600) else pendingTool = t
        }
    }
}
