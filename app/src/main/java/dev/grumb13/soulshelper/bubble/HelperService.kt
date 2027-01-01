package dev.grumb13.soulshelper.bubble

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.TestBenchActivity
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.BingoScanner
import dev.grumb13.soulshelper.game.BingoTracker
import dev.grumb13.soulshelper.game.HeroTable
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.MimicScanner
import dev.grumb13.soulshelper.game.MimicTracker
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import dev.grumb13.soulshelper.game.SweetGiftScanner
import dev.grumb13.soulshelper.game.SweetGiftTracker
import dev.grumb13.soulshelper.game.SweetHeroes
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Calibration
import dev.grumb13.soulshelper.game.Calibrator
import dev.grumb13.soulshelper.game.Detector
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.PetScanner
import dev.grumb13.soulshelper.game.Native
import dev.grumb13.soulshelper.game.PictureRoom
import dev.grumb13.soulshelper.game.Pixels
import dev.grumb13.soulshelper.game.SavedGrid
import dev.grumb13.soulshelper.game.ScanDecider
import dev.grumb13.soulshelper.game.Solver
import dev.grumb13.soulshelper.game.Suggestion
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Tilgængelighedstjenesten. Viser boblen, viften, arket og guidekortet som accessibility-overlays,
 * tager skærmbilleder af spillet og tegner forslag ovenpå.
 *
 * Den TRYKKER ALDRIG i spillet: config har ingen canPerformGestures, og koden kalder aldrig dispatchGesture.
 */
class HelperService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    internal lateinit var wm: WindowManager; private set
    private lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    /** Tunge beregninger (Magic Bingo, Mimic Capture) kører her, så skærmbilleder på [worker] ikke blokeres. */
    private val solver = Executors.newSingleThreadExecutor()
    /** Debug-billedet (PNG, et par hundrede ms) skrives her, så det ikke forsinker næste scanning på [worker]. */
    private val saver = Executors.newSingleThreadExecutor()

    private var bubble: BubbleView? = null
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private var marks: MarkView? = null
    private var hint: HintCard? = null
    private lateinit var hintLp: WindowManager.LayoutParams
    private val gameCollage = CollageTool(this)
    private val practiceCollage = CollageTool(this, practice = true)
    private var collage = gameCollage
    private var layer: BackHost? = null   // vifte, ark eller guidekort (ét ad gangen)
    private var snapAnim: ValueAnimator? = null
    private var screenSize = 0 to 0       // målene, overlays er lagt efter

    private var asleep = false            // skærmen er slukket eller låst
    /** Det, et værktøj har husket i runden, og som ikke kan aflæses igen. */
    private var kept: Any? = null
    private var stoppedByHand = false     // [kept] er kun til kortets Continue-knap; en start fra viften er en frisk start
    /** Svaret i Find a Hero, da optagelsen sluttede: det kan vises igen uden en ny optagelse. */
    private class HeroAnswer(val state: HeroTracker.State, val table: HeroTable)
    private var heroLast: HeroTracker.State? = null
    private var heroTable: HeroTable? = null
    private var heroOld = false           // et gemt svar vises, uden at værktøjet kører
    private var heroAsk = false           // der er spurgt om skærmoptagelse til Find a Hero, og svaret gælder stadig
    private var heroAskId = 0             // generationsnøgle: et sent svar fra en gammel dialog må ikke gælde
    internal val sessions by lazy { SessionController(Prefs.SOULS_PACKAGE, packageName) }
    private var toolSurface = SessionController.Surface.UNKNOWN   // fladen værktøjet kører på
    private var practice = false          // værktøjet kører i øvelsen: må ikke læse/skrive spillets kalibrering

    @Volatile private var tool: ToolId? = null      // kørende værktøj
    private var grid: BoardGrid? = null
    private var pets: PetMemory? = null   // Pet Memory: det, der er husket i denne kørsel (kun main)
    private var petAt: PetScanner.Found? = null
    private var petCovered = 0            // aflæsninger i træk, hvor kortene ikke kunne ses
    private var petTouchAt = 0L           // seneste tryk i spillet
    private var petSeenAt = 0L            // hvornår kortene sidst blev set; overlever en pause
    private var petGiveUpAt = 0L
    private var petShown: Any? = null     // det, der vises nu, så intet tegnes om uden grund
    private var bingo: BingoTracker? = null   // Magic Bingo: pladen i denne kørsel (kun main)
    private val calibration = Calibration()   // fælles: der kører kun ét værktøj ad gangen
    private var saved: SavedGrid? = null      // værktøjets gemte kalibrering, læst ved start
    private var bingoAt: BingoScanner.Found? = null
    private var bingoCovered = 0
    private var bingoTouchAt = 0L
    private var bingoGiveUpAt = 0L
    private var bingoShown: Any? = null
    @Volatile private var bingoRun = 0              // stiger for hver beregning, så den forrige stopper
    @Volatile private var bingoAsked = -1           // pladen, der sidst er regnet på
    private var bingoAdvice: Bingo.Advice? = null
    private var bingoFailed = false       // for lidt hukommelse til netop denne plade: prøves ikke igen
    private var mimic: MimicTracker? = null   // Mimic Capture: pladen i denne kørsel (kun main)
    private var mimicAt: MimicScanner.Found? = null
    private var mimicCovered = 0
    private var mimicTouchAt = 0L
    private var mimicGiveUpAt = 0L
    private var mimicShown: Any? = null
    @Volatile private var mimicAsked: MimicTracker.State? = null   // stillingen, der sidst er regnet på
    private var mimicAdvice: Mimic.Advice? = null
    private var mimicFailed = false
    private var sweet: SweetGiftTracker? = null   // Sweet Gift: runden i denne kørsel (kun main)
    private var sweetAt: SweetGiftScanner.Found? = null
    private var sweetLast: SweetGift.Board? = null    // seneste billede; et nyt bræt skal ses to gange i træk
    private var sweetLastAt: List<Int>? = null        // hvor præmierne lå i seneste billede
    private var sweetRuns = 0
    private var sweetSettling = false
    private var sweetBase: SweetGift.Board? = null    // brættet, planen gælder for (uden ugemte bytter)
    private var sweetLeft = 0
    private var sweetPlan: SweetGift.Plan? = null
    private var sweetMissed = 0
    private var sweetTouchAt = 0L
    private var sweetGiveUpAt = 0L
    private var sweetShown: Any? = null
    /** Et skærmbillede er på vej (kun main). Frigives kun af den optagelse, der satte det ([capToken]). */
    internal var busy = false; private set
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
        Speed.on = packageName.endsWith(".rust")
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        instance = this
        asleep = isAsleep()
        addOverlays()
        if (!screenRegistered) {
            val f = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, f)
            screenRegistered = true
        }
        refreshVisibility()
        // Tjenesten kan starte, mens spillet allerede er åbent (slået til, genstartet af Android,
        // app opdateret). Så kommer der ingen vinduesskift-hændelse: læs tilstanden selv.
        main.postDelayed(frontCheck, 300)
        Log.i(TAG, "service connected")
    }

    private var screenRegistered = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == Intent.ACTION_SCREEN_OFF) onSleep()
            else { main.removeCallbacks(frontCheck); main.postDelayed(frontCheck, 300) }   // frontCheck ser selv, om der stadig er låst
        }
    }

    private fun isAsleep() = !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Slukket skærm: ingen skærmbilleder, optagelse eller animationer. Værktøjet sættes på pause. */
    private fun onSleep() {
        asleep = true
        val asking = heroAsk && tool == null
        cancelHeroAsk()
        if (asking) stopTool()
        pause()
        sessions.observe(-1, null, false) // samme vindue efter oplåsning skal stadig genoptage pausen
        HeroCapture.stop()
        refreshVisibility()
    }

    /**
     * Skærmen er slukket, eller fladen er forladt: stop, men husk værktøjet og runden i fladens egen
     * pause-plads. Øvelsen og det rigtige spil deler aldrig pause, så en pause fra spillet ikke kan
     * genoptages i testbænken (og omvendt).
     */
    private fun pause(slot: SessionController.Surface = sessions.surface) {
        val t = tool ?: (if (heroOld) ToolId.HERO else null) ?: return
        val mem = if (heroOld) kept else memory()
        val table = tableCache
        val at = SystemClock.uptimeMillis()
        stopTool()
        tableCache = table                // Lucky Puzzle: et sekunds indlæsning; onTrimMemory slipper den
        sessions.pause(slot, SessionController.Paused(t.name, at, mem))
        Log.i(TAG, "paused $t on $slot")
    }

    /** Brættet blev ikke fundet: stop, men lad Try again fortsætte med det, der var husket. */
    private fun stopKeeping() { val mem = memory(); stopTool(); kept = mem }

    /** Det, et værktøj har husket i runden, og som ikke kan aflæses igen. */
    private fun memory(): Any? = tool?.takeIf { it == ToolId.COLLAGE || it == ToolId.LUCKY } ?: pets ?: sweet ?: mimic ?: heroAnswer()

    private fun heroAnswer(): HeroAnswer? {
        val st = heroLast?.takeIf { it.phase == HeroTracker.Phase.PICK || it.phase == HeroTracker.Phase.COVERED } ?: return null
        return heroTable?.let { HeroAnswer(st, it) }
    }

    override fun onUnbind(intent: Intent?): Boolean { tearDown(); return super.onUnbind(intent) }

    override fun onDestroy() {
        tearDown()
        worker.shutdownNow(); solver.shutdownNow(); saver.shutdown()
        gameCollage.destroy(); practiceCollage.destroy()
        super.onDestroy()
    }

    /** Kaldes både ved onUnbind og onDestroy, og kan være før onServiceConnected: så findes prefs/wm ikke endnu. */
    private fun tearDown() {
        if (instance === this) instance = null
        HeroCapture.stop()
        // Som stopTool: en optagelse/beregning på vej må ikke starte løkken igen bagefter.
        session++; capToken++
        tool = null; grid = null; busy = false; tableCache = null
        toolSurface = SessionController.Surface.UNKNOWN; practice = false
        // Glem også fronten: forbindes den samme tjeneste igen, skal spillet tælle som nyt (ventende start).
        cancelHeroAsk(); sessions.clearAllPaused(); sessions.observe(-1, null, false); sessions.clearCapture()
        kept = null; heroBubbleY = -1
        pets = null; petAt = null; bingo = null; bingoAt = null; bingoAsked = -1; bingoAdvice = null; bingoFailed = false
        mimic = null; mimicAt = null; mimicAsked = null; mimicAdvice = null
        sweet = null; sweetAt = null; sweetBase = null; sweetPlan = null
        snapAnim?.cancel(); snapAnim = null
        main.removeCallbacksAndMessages(null)
        runOnWorker { room.clear() }   // 10-25 MB; Android kan beholde tjenesten i hukommelsen
        if (screenRegistered) { runCatching { unregisterReceiver(screenReceiver) }; screenRegistered = false }
        if (::prefs.isInitialized) prefs.sp.unregisterOnSharedPreferenceChangeListener(this)
        if (::wm.isInitialized) removeOverlays()
    }

    private fun removeOverlays() {
        listOfNotNull(layer, bubble, marks, hint).forEach { v -> runCatching { wm.removeView(v) } }
        gameCollage.detach(); practiceCollage.detach()
        layer = null; bubble = null; marks = null; hint = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::wm.isInitialized || bubble == null) return
        val size = screenW to screenH
        // Uændrede mål (fx tastatur/skriftstørrelse): rør ikke et åbent lag.
        if (size == screenSize) { placeHint(); snapToEdge(false); return }
        closeLayer()
        placeHint()
        screenSize = size
        // Foldet ud eller drejet: stop Hero før snapToEdge, så midlertidig hero-position ikke overskriver brugerens Y.
        forgetOldHero()                   // markeringen passer ikke til de nye mål
        val t = tool
        if (t == ToolId.HERO) {
            stopTool()
            snapToEdge(false)
            showHint("err", "Find a Hero", "The screen changed size", "Screen recording has to start again", action = "Start again") { startTool(t) }
        } else {
            snapToEdge(false)
            if (t != null) { val mem = memory(); stopTool(); kept = mem; startTool(t) }
        }
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (!::prefs.isInitialized || !prefs.bubbleOn) return   // slået fra: læs ikke vindueslisten
        val type = e?.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return
        // Saml hurtige vinduesskift og læs så den faktiske tilstand.
        main.removeCallbacks(frontCheck)
        if (tool != null || busy || HeroCapture.running) refreshFrontState() else main.post(frontCheck)
    }

    private val frontCheck = Runnable { refreshFrontState() }

    private fun refreshFrontState() {
        if (!::prefs.isInitialized) return
        val sleep = isAsleep()
        // Vinduesskiftet kan komme før ACTION_SCREEN_OFF; værktøjet skal også her pauses og ikke bare stoppes.
        if (sleep) { if (!asleep) onSleep() else HeroCapture.stop(); return }
        asleep = false
        // Samtykkevinduet dækker midlertidigt spillet. Ingen billeder behandles før målet er bekræftet igen.
        if (heroAsk && tool == null) return
        applyFront(detectFront())
    }

    /**
     * Læser den faktiske front fra vindueslisten: øvelsen, Souls eller en anden app. En pakke, der ikke
     * kan læses, er UNKNOWN og aldrig tilladt — vi gætter ikke på, at det stadig er spillet.
     */
    private fun detectFront(): SessionController.Observation {
        val w = gameWindow() ?: return sessions.observe(-1, null, TestBenchActivity.visible)
        return sessions.observe(w.id, packageOf(w), TestBenchActivity.visible)
    }

    private fun applyFront(obs: SessionController.Observation) {
        if (obs.targetChanged) {
            // Flade- eller vindueskifte: Find a Hero-optagelsen må ikke læse videre på den nye flade.
            HeroCapture.stop()
            cancelHeroAsk()
            // Pause gemmes på den flade, vi forlod — aldrig på den nye.
            if (tool != null || heroOld) pause(obs.previous)
            kept = null; stoppedByHand = false; heroOld = false
            closeLayer(); hideHint(); marks?.clear()
            collage = if (obs.surface == SessionController.Surface.PRACTICE) practiceCollage else gameCollage
        }
        refreshVisibility()
        if (!obs.targetChanged && tool != null) sessions.restoreCapture(toolSurface, prefs.onlySouls)
        if (!obs.targetChanged || !sessions.allowed(prefs.onlySouls)) return
        // Kun denne flades egen pause må genoptages; spillets pause ligger urørt, mens øvelsen kører.
        val p = sessions.takePaused(obs.surface, SystemClock.uptimeMillis(), PAUSE_KEEP_MS)
            ?.let { saved -> runCatching { ToolId.valueOf(saved.tool) }.getOrNull()?.let { it to saved.memory } }
        val t = takePending(obs.surface)
        when {
            t != null -> startLater(t, 1200, obs.surface)
            // Optagelsen kræver et nyt ja; det spørger vi først om, når spilleren selv vil.
            p?.first == ToolId.HERO -> {
                kept = p.second
                val s = session
                main.removeCallbacksAndMessages(START)
                main.postAtTime({ if (s == session && sessions.surface == obs.surface && shouldShow() && layer == null && tool == null && !heroAsk) resumeHero() }, START, SystemClock.uptimeMillis() + 400)
            }
            p != null -> { kept = p.second; startLater(p.first, 400, obs.surface) }
            else -> kept = null
        }
    }

    /** Vælger spilleren selv et værktøj imens, falder den ventede start væk (se [startTool]). */
    private fun startLater(t: ToolId, delay: Long, target: SessionController.Surface = SessionController.Surface.UNKNOWN) {
        main.removeCallbacksAndMessages(START)
        main.postAtTime({
            val current = sessions.surface
            // En start fra appen er bundet til den flade, spilleren bad om (Souls eller øvelse).
            if (target != SessionController.Surface.UNKNOWN && current != target) { setPending(t, target); return@postAtTime }
            // Et åbent lag (vifte, ark, guidekort) må ikke dækkes af et værktøj, der starter under det.
            if (layer != null) { startLater(t, 400, target); return@postAtTime }
            if (sessions.allowed(prefs.onlySouls)) startTool(t) else setPending(t, target)
        }, START, SystemClock.uptimeMillis() + delay)
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            "bubble_on", "only_souls" -> { if (!shouldShow()) { stopTool(); closeLayer() }; refreshVisibility(); main.removeCallbacks(frontCheck); main.post(frontCheck) }
            "bubble_size" -> { bubble?.discPx = dp(prefs.bubbleDp.toFloat()); snapToEdge(false) }
            "idle_alpha" -> applyAlpha()
            "hint_bottom" -> placeHint()
            // Mål skiftet (80 %/fuld) mens værktøjet kører: regn om med det samme.
            "lucky_full" -> if (tool != null && grid != null) scheduleScan(0, reset = true)
            "bingo_four" -> if (bingo != null) { bingoAsked = -1; bingoAdvice = null; bingoShown = null; if (bingoAt != null && !busy) bingoNext(session, PET_MS) }
            "sweet_gold" -> if (sweet != null) sweetBase?.let { sweetSolve(it); sweetShown = null; sweetLast = null; if (sweetAt != null && !busy) sweetNext(session, PET_MS) }
        }
    }

    /** Android mangler hukommelse: slip det, der hurtigt kan hentes igen. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (tool != ToolId.LUCKY) tableCache = null
        if (tool == null) runOnWorker { room.clear() }
        gameCollage.trim(); practiceCollage.trim()
    }

    private fun shouldShow() = prefs.bubbleOn && !asleep && sessions.allowed(prefs.onlySouls)

    private fun refreshVisibility() {
        val show = shouldShow()
        bubble?.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) { closeLayer(); hideHint(); marks?.clear() }
        collage.refresh()
    }

    // ------------------------------------------------------------------ vinduer

    internal fun overlayLp(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    internal val screenW get() = wm.currentWindowMetrics.bounds.width()
    internal val screenH get() = wm.currentWindowMetrics.bounds.height()
    internal val insets get() = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())

    /** Android kan sige nej til et vindue, mens tjenesten er ved at blive lukket; det må ikke vælte appen. */
    internal fun put(v: View, lp: WindowManager.LayoutParams) = runCatching { wm.addView(v, lp) }.onFailure { Log.w(TAG, "overlay", it) }.isSuccess

    @SuppressLint("ClickableViewAccessibility")
    private fun addOverlays() {
        removeOverlays()                  // Android kan forbinde tjenesten igen uden at have lukket den
        screenSize = screenW to screenH
        val mv = MarkView(this)
        if (!put(mv, overlayLp(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))) return
        marks = mv

        val hc = HintCard(this).apply { visibility = View.GONE }
        hintLp = overlayLp(-1, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        hint = hc
        placeHint()
        if (!put(hc, hintLp)) hint = null
        gameCollage.attach(); practiceCollage.attach() // under boblen, som altid skal kunne rammes

        val bv = BubbleView(this).apply { discPx = dp(prefs.bubbleDp.toFloat()) }
        bubbleLp = overlayLp(-2, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        val size = (bv.discPx + 2 * bv.pad).toInt()
        // Kun siden og højden er gemt: skærmen kan have andre mål end sidst (foldet, drejet).
        bubbleLp.x = edgeX(savedRight(), size, bv.pad)
        bubbleLp.y = clampY(if (prefs.bubbleY >= 0) prefs.bubbleY else screenH / 3, size)
        bv.setOnTouchListener(BubbleTouch())
        if (put(bv, bubbleLp)) bubble = bv
        applyAlpha()
    }

    private fun applyAlpha() {
        val b = bubble ?: return
        b.alpha = if (b.mode == BubbleView.Mode.IDLE) prefs.idleAlpha / 100f else 1f
    }

    private fun setMode(m: BubbleView.Mode) { bubble?.mode = m; applyAlpha() }

    private fun edgeX(right: Boolean, size: Int, pad: Float = bubble?.pad ?: dp(8f)): Int {
        val margin = dp(6)
        return if (right) screenW - insets.right - size + pad.toInt() - margin else insets.left - pad.toInt() + margin
    }

    /** Lodret plads mellem systemlinjerne; er der mindre plads end boblen fylder, ligger den øverst. */
    private fun clampY(y: Int, size: Int) = y.coerceIn(insets.top, maxOf(insets.top, screenH - insets.bottom - size))

    /** Ældre udgaver gemte kun x. */
    private fun savedRight() = prefs.bubbleRight ?: (prefs.bubbleX > screenW / 2)

    private val bubbleSize get() = bubble?.let { (it.discPx + 2 * it.pad).toInt() } ?: 0
    private val onRight get() = bubbleLp.x + bubbleSize / 2 > screenW / 2
    private val bubbleCx get() = bubbleLp.x + bubbleSize / 2f
    private val bubbleCy get() = bubbleLp.y + bubbleSize / 2f

    private fun snapToEdge(animate: Boolean) {
        val bv = bubble ?: return
        snapAnim?.cancel(); snapAnim = null
        // Uden et træk er det den gemte side, der gælder: på en foldet telefon ligger "højre" et andet sted.
        val right = if (animate) onRight else savedRight()
        val target = edgeX(right, bubbleSize)
        val ty = clampY(bubbleLp.y, bubbleSize)
        if (!animate) {
            bubbleLp.x = target; bubbleLp.y = ty; runCatching { wm.updateViewLayout(bv, bubbleLp) }; savePos(right, ty); return
        }
        savePos(right, ty)
        val sx = bubbleLp.x; val sy = bubbleLp.y
        snapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340; interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                val f = it.animatedValue as Float
                bubbleLp.x = (sx + (target - sx) * f).toInt(); bubbleLp.y = (sy + (ty - sy) * f).toInt()
                runCatching { wm.updateViewLayout(bv, bubbleLp) }
            }
            start()
        }
    }

    private fun savePos(right: Boolean, y: Int) { heroBubbleY = -1; prefs.bubbleRight = right; prefs.bubbleY = y }

    /** Tryk = vifte (eller stop værktøjet), træk = flyt, tryk et andet sted = ny scanning. */
    private inner class BubbleTouch : View.OnTouchListener {
        private var sx = 0f; private var sy = 0f; private var ox = 0; private var oy = 0; private var moved = false
        private val slop = ViewConfiguration.get(this@HelperService).scaledTouchSlop

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> { stayAwake(); when (tool) {
                    ToolId.PETS -> onPetTouch()
                    ToolId.BINGO -> onBingoTouch()
                    ToolId.MIMIC -> onMimicTouch()
                    ToolId.SWEET -> onSweetTouch()
                    ToolId.LUCKY -> if (grid != null) onGameTouch()
                    ToolId.HERO, ToolId.COLLAGE -> Unit
                    null -> if (heroOld) onOldHeroTouch()
                } }
                MotionEvent.ACTION_DOWN -> { snapAnim?.cancel(); sx = e.rawX; sy = e.rawY; ox = bubbleLp.x; oy = bubbleLp.y; moved = false; v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start() }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - sx) + abs(e.rawY - sy) > slop) moved = true
                    if (moved) { bubbleLp.x = ox + (e.rawX - sx).toInt(); bubbleLp.y = oy + (e.rawY - sy).toInt(); runCatching { wm.updateViewLayout(v, bubbleLp) } }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    // Et tryk kan have standset boblen på vej ind til kanten: gør turen færdig.
                    if (moved || bubbleLp.x != edgeX(onRight, bubbleSize)) snapToEdge(true)
                    if (moved) Unit
                    else if (e.actionMasked == MotionEvent.ACTION_UP) onBubbleTap()
                }
            }
            return true
        }
    }

    private fun onBubbleTap() {
        when {
            tool != null || bubble?.mode == BubbleView.Mode.BUSY -> stopByHand()
            hint?.visibility == View.VISIBLE -> { forgetOldHero(); hideHint(); openFan() }
            else -> openFan()
        }
    }

    /** Boblen er let at ramme ved en fejl, og kortene i Pet Memory kan ikke læses igen: tilbyd at fortsætte. */
    private fun stopByHand() {
        if (tool == ToolId.COLLAGE) {
            val n = collage.taken
            stopTool()
            if (n > 0) showHint("ok", "Team collage", "Stopped", "$n picture${if (n > 1) "s are" else " is"} kept for later", action = "Continue") { startCollage() }
            return
        }
        val mem = pets?.takeIf { petAt != null }
        stopTool()
        if (mem == null) return
        kept = mem; stoppedByHand = true
        showHint("ok", "Pet Memory", "Helper stopped", "The cards are still remembered", action = "Continue") { startTool(ToolId.PETS) }
        val s = session
        main.postDelayed({ if (s == session && stoppedByHand) hideHint() }, UNDO_MS)
    }

    /** Skærmen må ikke slukke midt i en runde. Uden tryk i [AWAKE_MS] gælder telefonens egen tid igen. */
    private fun stayAwake(always: Boolean = false) {
        if (tool == null && !always) return
        marks?.keepScreenOn = true
        main.removeCallbacksAndMessages(AWAKE)
        main.postAtTime({ marks?.keepScreenOn = false }, AWAKE, SystemClock.uptimeMillis() + AWAKE_MS)
    }

    private fun letSleep() { main.removeCallbacksAndMessages(AWAKE); marks?.keepScreenOn = false }

    // ------------------------------------------------------------------ lag (vifte, ark, guidekort)

    /**
     * Laget tager fokus, så Tilbage lukker det i stedet for at ramme spillet. Spillets vindue er så ikke
     * "aktivt", men [gameWindow] falder tilbage til det øverste app-vindue, så værktøj og lag bliver stående.
     */
    private fun showLayer(v: View, onBack: () -> Unit = { closeLayer() }) {
        closeLayer()
        val host = BackHost(this, v, marks?.rootWindowInsets?.isVisible(WindowInsets.Type.statusBars()) == false, onBack)
        if (runCatching { wm.addView(host, overlayLp(-1, -1, WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)) }.onFailure { Log.w(TAG, "layer", it) }.isFailure) return
        layer = host
        bubble?.visibility = View.GONE
        collage.refresh()
    }

    internal fun closeLayer() {
        layer?.let { runCatching { wm.removeView(it) } }
        layer = null
        if (shouldShow()) bubble?.visibility = View.VISIBLE
        if (tool == null && bubble?.mode == BubbleView.Mode.OPEN) setMode(BubbleView.Mode.IDLE)
        collage.refresh()
    }

    // ------------------------------------------------------------------ Screenshot og holdcollage (resten ligger i CollageTool)

    internal fun showSheet(card: View, onBack: () -> Unit): FrameLayout =
        scrim(card, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 460).also { showLayer(it, onBack) }

    internal fun collageOpen(sheet: View?) = sheet != null && layer?.content === sheet
    internal fun collageBar() = tool == ToolId.COLLAGE && layer == null && shouldShow()

    /** Opsætningen er overstået, eller et stoppet forløb fortsættes. */
    internal fun startCollage() { kept = ToolId.COLLAGE; startTool(ToolId.COLLAGE) }

    /** Collagen ligger i Galleri. Spilleren kan være gået ud af spillet imens, så dens pause skal også glemmes. */
    internal fun collageSaved(from: CollageTool, inPractice: Boolean) {
        sessions.forgetPaused(ToolId.COLLAGE.name, inPractice)
        if (collage !== from) return          // spilleren er på den anden flade nu (øvelse/spil)
        if (tool == null && kept == ToolId.COLLAGE) { kept = null; main.removeCallbacksAndMessages(START) }   // var ved at fortsætte
        if (tool == ToolId.COLLAGE) { closeLayer(); stopTool() }
        if (tool == null && shouldShow()) showHint("ok", "Team collage", "Saved to Gallery", "The single pictures are deleted again", action = "Make another") { collage.openSetup() }
    }

    /** Ét skærmbillede ligger i Galleri. Kortet går væk af sig selv, så det ikke dækker spillet. */
    internal fun screenshotSaved(share: () -> Unit) = screenshotHint("ok", "Saved to Gallery", "Pictures/Souls Helper", "Share") { hideHint(); share() }
    internal fun screenshotFailed(title: String, sub: String) = screenshotHint("err", title, sub, "Try again") { startTool(ToolId.COLLAGE) }

    private fun screenshotHint(kind: String, title: String, sub: String, action: String, onAction: () -> Unit) {
        if (tool != null || !shouldShow()) return
        showHint(kind, Content.collage.name, title, sub, action = action, onAction = onAction)
        main.removeCallbacksAndMessages(SHOT_HINT)
        main.postAtTime({ if (tool == null) hideHint() }, SHOT_HINT, SystemClock.uptimeMillis() + UNDO_MS)
    }

    /** Ét billede af spillet. [done] kører på worker-tråden og ejer billedet; dens [Boolean] svarer på main, om værktøjet stadig kører. */
    internal fun takePicture(onFail: () -> Unit, done: (Bitmap, () -> Boolean) -> Unit) {
        if (!shouldShow() || !sessions.beginCapture(prefs.onlySouls)) { onFail(); return }
        stayAwake(always = true)          // ét skærmbillede må ikke nå at blive afbrudt af skærmlås, selv uden værktøj
        val s = session
        val generation = sessions.generation
        picture(s, { if (tool == null) letSleep(); onFail() }) { b, _, _ ->
            main.post { if (s == session && tool == null) letSleep() }
            done(b) { s == session && generation == sessions.generation }
        }
    }

    /**
     * Åbner Floating Air Arc (1C): roterende bue til 1–20+ events med svævende fokus-kapsel og
     * App/Settings-satellitter ved navet. Husker sidst valgte event, så det er 1 tryk væk.
     */
    private fun openFan() {
        val bv = bubble ?: return
        val evs = Content.wheel.filter { prefs.inBubble(it.id) }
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
            insetSide = if (onRight) insets.right else insets.left,
            onLaunch = { ev ->
                prefs.lastWheelEvent = ev.id
                if (stoppedByHand) kept = null
                if (ev.tool != null) startTool(ev.tool) else openGuide(ev)
            },
            onHome = { openApp(null) },
            onSettings = { openSheet(false) },
            onDismiss = { if (layer?.content === wheel) closeLayer() },
        )
        showLayer(wheel)
        setMode(BubbleView.Mode.OPEN)
    }

    private fun openApp(eventId: String?) {
        stopTool()
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { eventId?.let { putExtra(MainActivity.EXTRA_EVENT, it) } }
        runCatching { startActivity(i) }.onFailure { Log.w(TAG, "open app", it) }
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
        card.addView(Ui.eventRow(this, ev, "Guide", iconButton(R.drawable.ic_close, "Close") { closeLayer() }))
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
                    gravity = Gravity.CENTER; setPadding(dp(12), 0, dp(12), 0); minHeight = dp(30)
                    setOnClickListener { paint(i); fill(i) }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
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
            val body = Ui.vertical(this)
            body.addView(Ui.toolList(this, prefs, inApp = false) { closeLayer(); startTool(it) })
            body.addView(Ui.text(this, "Guides open from the bubble. Turn them on or off in the app under Tools.", 11.5f, Ui.MUTED).apply { setPadding(dp(4), dp(10), dp(4), 0) })
            val sv = object : ScrollView(this) {
                override fun onMeasure(w: Int, h: Int) =
                    super.onMeasure(w, android.view.View.MeasureSpec.makeMeasureSpec((screenH * 0.60f).toInt(), android.view.View.MeasureSpec.AT_MOST))
            }.apply { isVerticalScrollBarEnabled = false; addView(body) }
            card.addView(sv)
        } else {
            val box = Ui.vertical(this)
            box.addView(Ui.group(this,
                Ui.row(this, "Size", null, Ui.segmented(this, listOf("S", "M", "L"), prefs.bubbleSize) { prefs.bubbleSize = it }),
                Ui.opacityRow(this, prefs),
                Ui.row(this, "Only over Souls", "Hidden in other apps", Ui.Switch(this, prefs.onlySouls) { prefs.onlySouls = it }),
                Ui.row(this, "Hint card", null, Ui.segmented(this, listOf("Top", "Bottom"), if (prefs.hintBottom) 1 else 0) { prefs.hintBottom = it == 1 }),
            ))
            val row = Ui.horizontal(this).apply { setPadding(0, dp(10), 0, 0) }
            row.addView(Ui.button(this, "Open app", "sec", small = true) { closeLayer(); openApp(null) }, Ui.lp(0, -2, 1f).apply { marginEnd = dp(8) })
            row.addView(Ui.button(this, "Stop bubble", "danger", small = true) { closeLayer(); prefs.bubbleOn = false }, Ui.lp(0, -2, 1f))
            box.addView(row)
            card.addView(object : ScrollView(this) {
                override fun onMeasure(w: Int, h: Int) =
                    super.onMeasure(w, android.view.View.MeasureSpec.makeMeasureSpec((screenH * 0.60f).toInt(), android.view.View.MeasureSpec.AT_MOST))
            }.apply { isVerticalScrollBarEnabled = false; addView(box) })
        }
        showLayer(scrim(card, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 460))
    }

    // ------------------------------------------------------------------ forslagskort

    private fun placeHint() {
        val h = hint ?: return
        // Kortet kommer med på optagelsen, og nederst ville det dække bordet i Find a Hero.
        val bottom = prefs.hintBottom && tool != ToolId.HERO
        hintLp.gravity = (if (bottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.START
        val room = screenW - insets.left - insets.right
        hintLp.width = minOf(room - dp(20), dp(440))
        hintLp.x = insets.left + (room - hintLp.width) / 2
        hintLp.y = if (bottom) insets.bottom + dp(16) else insets.top + dp(10)
        if (h.isAttachedToWindow) runCatching { wm.updateViewLayout(h, hintLp) }
    }

    private fun showHint(kind: String, label: String, title: String, sub: String?, shape: dev.grumb13.soulshelper.game.Shape? = null,
                         gain: Int? = null, action: String? = null, picture: Bitmap? = null, choose: HintCard.Picks? = null, onAction: (() -> Unit)? = null) {
        val h = hint ?: return
        if (asleep) return
        main.removeCallbacksAndMessages(SHOT_HINT)   // et nyt kort må ikke lukkes af det gamles ur
        // Ét kort i øvelsen. Knapper (fx ny tilladelse) bliver altid i den rigtige dialog.
        val practice = PracticePanel.forTool(tool)
        if (practice != null && action == null && choose == null && tool != ToolId.COLLAGE) {
            h.visibility = View.GONE
            practice.hint(title, sub)
            return
        }
        h.show(kind, label, title, sub, shape, gain, action, onAction, picture, choose) { hideHint() }
        // Uden knap må kortet ikke sluge tryk: de skal gå til spillet (og melde ACTION_OUTSIDE).
        val flags = if (action == null && choose == null) hintLp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else hintLp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (flags != hintLp.flags) { hintLp.flags = flags; if (h.isAttachedToWindow) runCatching { wm.updateViewLayout(h, hintLp) } }
        if (h.visibility != View.VISIBLE) {
            h.visibility = View.VISIBLE
            h.alpha = 0f; h.translationY = dp(if (prefs.hintBottom) 12f else -12f)
            h.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
    }

    private fun hideHint() { hint?.visibility = View.GONE; PracticePanel.active?.reset() }

    // ------------------------------------------------------------------ værktøj: tjek → kalibrér → kør

    private fun startTool(t: ToolId) {
        if (!prefs.bubbleOn || asleep) return
        // En anden app er kun et gyldigt mål, når spilleren selv har slået "kun over Souls" fra.
        if (!sessions.allowed(prefs.onlySouls) || !sessions.beginCapture(prefs.onlySouls)) return
        if (t == ToolId.COLLAGE && kept != ToolId.COLLAGE) { stopTool(); collage.openStart(); return }
        val mem = kept
        kept = null
        cancelHeroAsk(); stoppedByHand = false; heroOld = false; heroLast = null; heroTable = null
        sessions.clearPaused(sessions.surface)
        main.removeCallbacksAndMessages(START)
        if (t != ToolId.HERO) endHero()
        if (t != ToolId.LUCKY) tableCache = null   // ca. 10 MB
        session++; capToken++; busy = false   // som stopTool: en gammel optagelse ejer intet længere
        main.removeCallbacksAndMessages(SCAN)
        main.removeCallbacksAndMessages(HERO_GUARD)
        tool = t; toolSurface = sessions.surface; practice = toolSurface == SessionController.Surface.PRACTICE
        grid = null; decider = null; touchAt = 0L; failures = 0
        // Øvelsen må hverken læse eller skrive spillets kalibrering; den måler altid selv forfra.
        saved = if (practice) null else prefs.savedGrid(t)
        pets = null; petAt = null; bingo = null; bingoAt = null; bingoAsked = -1; bingoAdvice = null; bingoFailed = false
        mimic = null; mimicAt = null; mimicAsked = null; mimicAdvice = null; mimicFailed = false; calibration.miss()
        sweet = null; sweetAt = null; sweetLast = null; sweetBase = null; sweetPlan = null
        marks?.clear()
        bubble?.setBadge(Content.tools.first { it.tool == t })
        setMode(BubbleView.Mode.BUSY)
        stayAwake()
        if (t == ToolId.PETS) { startPets(mem); return }
        if (t == ToolId.BINGO) { startBingo(); return }
        if (t == ToolId.MIMIC) { startMimic(mem); return }
        if (t == ToolId.SWEET) { startSweet(mem); return }
        if (t == ToolId.HERO) { startHero(); return }
        if (t == ToolId.COLLAGE) { hideHint(); setMode(BubbleView.Mode.ACTIVE); collage.started(); return }
        resetScanState()
        showHint("spin", "Lucky Puzzle · 1/3", "Checking the screen", "Looking for the 5×5 board")
        findBoard(t, session, 1, if (mem == ToolId.LUCKY) RESUME_TRIES else START_TRIES)
    }

    /**
     * Søger brættet fra bunden. Det mislykkes tit på et enkelt billede (glimmer, animation, blinkende
     * forhåndsvisning; set i en rigtig optagelse), så vi prøver nogle billeder, før vi giver op.
     */
    private fun findBoard(t: ToolId, s: Int, attempt: Int, tries: Int) {
        val known = saved
        capture(s, onFail = { code ->
            if (s == session) {
                // Vinduet skiftede lige nu. Er spillet forladt, når [refreshFrontState] at holde pause (ny session) før næste forsøg.
                if (code == ERROR_WINDOW_CHANGED && attempt < tries) main.postDelayed({ if (s == session) findBoard(t, s, attempt + 1, tries) }, START_RETRY_MS)
                else failStart(t, code)
            }
        }) { px, ox, oy ->
            val pw = px.width; val ph = px.height   // ikke px i main.post: den holder 10-18 MB i live
            // Den gemte kalibrering bruges kun, når brættet faktisk ses dér. Ellers måles der forfra.
            val old = known?.takeIf { it.fits(px) }?.let { BoardGrid(it.a, it.b, it.c) }?.takeIf { Calibrator.sits(px, it) }
            val g = old ?: Speed.time(ToolId.LUCKY, Speed.Part.FIND) { Calibrator.find(px) }
            val keep = old == null && g != null && Calibrator.sits(px, g)
            main.post {
                if (s != session) return@post
                if (g == null) {
                    if (attempt < tries) main.postDelayed({ if (s == session) findBoard(t, s, attempt + 1, tries) }, START_RETRY_MS)
                    else refuse(t)
                    return@post
                }
                if (attempt > 1) Log.i(TAG, "board found on attempt $attempt")
                grid = g
                Log.i(TAG, "${if (old != null) "saved calibration" else "calibrated"} ${pw}x$ph: x0=${g.x0} y0=${g.y0} pitch=${g.pitch}")
                if (keep) save(t, pw, ph, g.x0, g.y0, g.pitch)
                setMode(BubbleView.Mode.ACTIVE)
                val target = luckyGoal()
                if (old != null) {
                    showHint("spin", "Lucky Puzzle", "Reading the board", null)
                    runOnWorker { table(target) }
                    scheduleScan(0, reset = true)
                    return@post
                }
                marks?.showCalibration(g, ox.toFloat(), oy.toFloat())
                showHint("ok", "Lucky Puzzle · 2/3", "Board found", "25 tiles · ${"%.1f".format(g.pitch)} px apart")
                runOnWorker { table(target) }  // forudindlæs, mens kalibreringen vises
                scheduleScan(1100, reset = true)
            }
        }
    }

    private fun save(t: ToolId, w: Int, h: Int, a: Float, b: Float, c: Float) {
        // Øvelsen har sin egen kalibrering og må aldrig overskrive spillets.
        if (practice || toolSurface == SessionController.Surface.PRACTICE) return
        prefs.setSavedGrid(t, SavedGrid(w, h, a, b, c))
    }

    private fun refuse(t: ToolId) {
        tool = null; grid = null
        letSleep()
        setMode(BubbleView.Mode.IDLE)
        marks?.clear()
        showHint("err", "Can't start", "This isn't the Lucky Puzzle board", "Close any popup and open the board, then try again",
            action = "Try again") { startTool(t) }
    }

    /** Første skærmbillede mislykkedes (ikke bare "for hurtigt"): stop pænt med en Prøv igen-knap. */
    private fun failStart(t: ToolId, code: Int) {
        session++                         // et svar, der lander for sent, må ikke starte værktøjet
        tool = null; grid = null
        letSleep()
        setMode(BubbleView.Mode.IDLE)
        marks?.clear()
        showHint("err", "Can't start", "Screenshot failed", "Android refused the picture", action = "Try again") { startTool(t) }
        Log.w(TAG, "start failed: $code")
    }

    private fun stopTool() {
        endHero()
        letSleep()
        val slot = toolSurface
        cancelHeroAsk()
        sessions.clearPaused(slot)
        sessions.clearCapture()
        kept = null; tableCache = null
        stoppedByHand = false; heroOld = false; heroLast = null; heroTable = null
        toolSurface = SessionController.Surface.UNKNOWN; practice = false
        main.removeCallbacksAndMessages(START)
        session++
        capToken++                        // en optagelse på vej må ikke frigive busy for den næste
        tool = null; grid = null; decider = null; busy = false
        pets = null; petAt = null; bingo = null; bingoAt = null; bingoAsked = -1; bingoAdvice = null; bingoFailed = false
        mimic = null; mimicAt = null; mimicAsked = null; mimicAdvice = null; mimicFailed = false; calibration.miss()
        sweet = null; sweetAt = null; sweetLast = null; sweetBase = null; sweetPlan = null
        main.removeCallbacksAndMessages(SCAN)
        main.removeCallbacksAndMessages(HERO_GUARD)
        marks?.clear(); hideHint(); placeHint()
        if (layer == null) setMode(BubbleView.Mode.IDLE)
        collage.stopped()
        runOnWorker { room.clear() }
    }

    private fun luckyGoal() = if (practice) TestBenchActivity.luckyGoal ?: prefs.luckyTarget else prefs.luckyTarget
    private fun resetScanState() { decider = ScanDecider(luckyGoal(), SHOT_GAP_MS); touchAt = 0L; waitFrom = 0L }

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
        if (waitFrom == 0L) waitFrom = touchAt
        decider?.onTouch(touchAt)
        scheduleScan(if (starved()) 0 else ScanDecider.AFTER_TOUCH_MS, reset = false)
    }

    private var waitFrom = 0L             // første tryk, der ikke er fulgt af en brugt aflæsning; 0: intet venter
    private fun starved() = waitFrom != 0L && SystemClock.uptimeMillis() - waitFrom > STARVED_MS

    private fun runOnWorker(job: () -> Unit) { runCatching { worker.execute(job) } }

    private fun runOnSolver(job: () -> Unit) { if (!solver.isShutdown) runCatching { solver.execute(job) } }

    private fun scan() {
        val g = grid ?: return
        if (busy) { scheduleScan(RETRY_MS, reset = false); return }
        val s = session
        val target = luckyGoal()               // samme mål til løsning, nøgle og tekst
        // Hver RECAL_AFTER. "dækket"-aflæsning i træk (ikke hver gang: find() er dyr).
        val dec = decider
        val recalibrate = dec != null && dec.coveredRuns > 0 && dec.coveredRuns % RECAL_AFTER == 0
        val epoch = touchEpoch
        // Slås til med: adb shell setprop log.tag.SoulsHelper DEBUG
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "scan tick (covered=${dec?.coveredRuns} changes=${dec?.changes})")
        capture(s, onFail = { scanFailed(s) }) { px, ox, oy ->
            val pw = px.width; val ph = px.height   // ikke px i main.post: den holder 10-18 MB i live
            var gg = g
            var seen: Detector.Result? = null
            var free = Speed.time(ToolId.LUCKY, Speed.Part.READ) { Calibrator.verify(px, gg).also { if (it) seen = Detector.read(px, gg) } }
            // Har brættet set dækket ud et stykke tid, kan det også være flyttet (andet layout):
            // prøv at finde det igen i stedet for at vente for evigt. Kun et frit bræt godtages.
            if (!free && recalibrate) Speed.time(ToolId.LUCKY, Speed.Part.FIND) { Calibrator.find(px) }?.takeIf { Calibrator.verify(px, it) }?.let { gg = it; free = true; seen = Detector.read(px, it) }
            val res = seen
            // Under forhåndsvisningen er felterne malet og blokkene skjult: ingen løsning (den kunne
            // ellers fejlagtigt sige "færdig").
            val keep = gg !== g && Calibrator.sits(px, gg)
            val sug = res?.takeUnless { it.isPreview }?.let {
                val values = table(target)   // indlæses første gang; tælles ikke med i beregningen
                Speed.time(ToolId.LUCKY, Speed.Part.SOLVE) { Solver.suggest(it.mask, it.current, it.hold, target, values, it.holdUnknown) }
            }
            main.post {
                if (s != session || grid == null) return@post
                // Taget før spilleren rørte skærmen: onGameTouch har allerede bestilt en ny scanning.
                // Ved hurtige tryk ville ingen aflæsning nogensinde nå frem, så en gang imellem bruges den alligevel.
                if (epoch != touchEpoch && !starved()) return@post
                // Målet er skiftet imens: svaret gælder det gamle mål, og en ny scanning er bestilt.
                if (decider !== dec) return@post
                failures = 0; waitFrom = 0L
                if (gg !== g) { grid = gg; if (keep) save(ToolId.LUCKY, pw, ph, gg.x0, gg.y0, gg.pitch); Log.i(TAG, "recalibrated: x0=${gg.x0} y0=${gg.y0} pitch=${gg.pitch}") }
                onReading(gg, ox, oy, target, res, sug)
            }
            // Debug-billedet (langsomt: PNG) gemmes kun i en debug-build med DEBUG-log slået til, og først efter svaret er sendt.
            if (res != null && res.key != savedKey && debugImagesOn()) { savedKey = res.key; saveDebug(px, res.key + "\nsuggestion=$sug") }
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
            is ScanDecider.Step.Preview -> {
                step.again?.let { marks?.showSuggestion(g, ox.toFloat(), oy.toFloat(), it) }
                showPreviewHint(step.sug)
            }
            is ScanDecider.Step.Keep -> Unit
        }
        scheduleScan(step.delayMs, reset = false)
    }

    /** Spillets forhåndsvisning er åben. "Choose" er kun rigtigt, når den aktuelle blok er den foreslåede. */
    private fun showPreviewHint(sug: Suggestion?) {
        val sub = when {
            sug == null -> "Tap Cancel to see the best move"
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
    private fun scanFailed(s: Int) {
        if (s != session || grid == null) return
        if (++failures >= 3) {
            marks?.clear(); resetScanState()
            showHint("err", "Lucky Puzzle", "Screenshot failed", "Android refused the picture. Retrying")
        }
        scheduleScan(ScanDecider.IDLE_MS, reset = false)
    }

    // ------------------------------------------------------------------ Pet Memory

    /**
     * Venter på kortene i stedet for at give op: værktøjet skal være i gang, FØR runden starter,
     * for kortene ligger kun åbne i de 3 sekunders nedtælling.
     */
    private fun startPets(mem: Any?) {
        if (mem !is PetMemory) petSeenAt = 0L
        pets = mem as? PetMemory ?: PetMemory(); petAt = null; petCovered = 0; petShown = null; petTouchAt = 0L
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
        SystemClock.uptimeMillis() - petTouchAt < PET_AWAKE_MS -> PET_MS
        // Nedtællingen varer 3 s, så der skal stadig ses efter mindst hvert sekund.
        st.phase == PetMemory.Phase.COVERED -> minOf(coveredEvery(petCovered), 1000L)
        ownWindowShots || st.phase == PetMemory.Phase.WAITING -> PET_MS
        st.phase == PetMemory.Phase.LOOK -> if (st.known < 6) PET_MS else PET_SLOW_MS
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
        // Blev kortene fundet, mens de var på vej ind, ligger stedet lidt skævt, og så ligner dyrene hinanden: led videre.
        val rough = at == null || !at.clear
        val search = rough || petCovered % 3 == 2
        val known = if (rough) saved else null
        capture(s, over = petArea(if (search) null else at), onFail = { code ->
            if (s == session && pets === mem) {
                if (++failures >= 3) { petShown = null; marks?.clear(); showHint("err", "Pet Memory", "Screenshot failed", "Android refused the picture. Retrying") }
                if (at == null && SystemClock.uptimeMillis() >= petGiveUpAt) petGiveUp()
                else petNext(s, if (failures >= 3) PET_SLOW_MS else PET_MS)
            }
        }) { px, ox, oy ->
            val pw = px.width; val ph = px.height   // ikke px i main.post: den holder 10-18 MB i live
            var found = at
            var r = at?.let { Speed.time(ToolId.PETS, Speed.Part.READ) { PetScanner.read(px, it) } }
            var fresh = false
            val old = known?.takeIf { it.fits(px) }?.let { PetScanner.findAt(px, dev.grumb13.soulshelper.game.PetGrid(it.a, it.b, it.c)) }
            if (old != null) { found = old.first; r = old.second }
            else if (search && (r == null || rough)) Speed.time(ToolId.PETS, Speed.Part.FIND) { PetScanner.find(px) }
                ?.takeIf { r == null || it.first.fit > at!!.fit }?.let { found = it.first; r = it.second; fresh = it.first.clear }
            main.post {
                if (s != session || pets !== mem) return@post
                failures = 0
                val now = SystemClock.uptimeMillis()
                if (found == null) {
                    if (now < petGiveUpAt) petNext(s, PET_MS) else petGiveUp()
                    return@post
                }
                if (fresh) found!!.grid.let { save(ToolId.PETS, pw, ph, it.cx, it.cy, it.scale) }
                if (at == null) { Log.i(TAG, "pets: ${if (old != null) "saved calibration" else "cards found"} ${pw}x$ph ${found!!.grid} fit=${found!!.fit}"); setMode(BubbleView.Mode.ACTIVE) }
                petAt = found
                if (r != null) {
                    // Kortene har været ude af syne længe nok til, at en ny runde kan være begyndt.
                    if (petSeenAt > 0 && now - petSeenAt > PET_AWAY_MS) { mem.resumed(); Log.i(TAG, "pets: away ${now - petSeenAt} ms, checking the round") }
                    petSeenAt = now
                }
                val st = mem.onReading(r?.cards)
                petCovered = if (st.phase == PetMemory.Phase.COVERED) petCovered + 1 else 0
                showPets(st, found!!, ox, oy)
                petNext(s, petEvery(st))
            }
        }
    }

    private fun petGiveUp() {
        stopKeeping()
        showHint("err", "Can't start", "No pet cards found", "Open Pet Memory, then try again", action = "Try again") { startTool(ToolId.PETS) }
    }

    private fun showPets(st: PetMemory.State, at: PetScanner.Found, ox: Int, oy: Int) {
        if (st.phase == PetMemory.Phase.COVERED && petCovered < 2) return   // et enkelt genskin: lad mærkerne stå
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
            st.checking -> showHint("spin", "Pet Memory", "Turn two cards", "The marks return when they fit this round")
            // Mærkerne siger resten, og mange spiller hurtigere, end en besked kan læses.
            st.next >= 0 -> showHint("ok", "Pet Memory", "${st.done.size / 2} of 6 pairs found", null)
            else -> showHint("spin", label, "Turn a new card", "Every card you turn is remembered")
        }
        PracticePanel.forTool(ToolId.PETS)?.pets(st)
    }

    // ------------------------------------------------------------------ Magic Bingo

    /** Findes pladen ikke med det samme, er den nok ikke åben: sig det, længe før vi giver op. */
    private fun stillLooking(label: String, sub: String, missing: () -> Boolean) {
        val s = session
        main.postDelayed({ if (s == session && failures < 3 && missing()) showHint("spin", label, "Still looking. Is the board open?", sub) }, STILL_LOOKING_MS)
    }

    private fun startBingo() {
        bingo = BingoTracker(); bingoAt = null; calibration.miss(); bingoCovered = 0; bingoShown = null; bingoTouchAt = 0L
        bingoAsked = -1; bingoAdvice = null
        bingoGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
        stillLooking("Magic Bingo", "Open the bingo board, and close any popup") { bingoAt == null }
        showHint("spin", "Magic Bingo", if (saved == null) "Calibrating · looking for the board" else "Looking for the board", "Open the bingo board, and close any popup")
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

    /** Pladen er dækket (popup, en anden skærm): led sjældnere og sjældnere. Et tryk sætter farten op igen. */
    private fun coveredEvery(runs: Int): Long = when { runs < 8 -> PET_MS; runs < 20 -> PET_QUIET_MS; else -> 4000L }

    /** Pladen ændrer sig kun, når spilleren trykker: hurtigt lige efter et tryk, ellers roligt. */
    private fun bingoEvery(t: BingoTracker): Long = when {
        t.settling || t.state.phase == BingoTracker.Phase.TURNING || SystemClock.uptimeMillis() - bingoTouchAt < PET_AWAKE_MS -> PET_MS
        t.state.phase == BingoTracker.Phase.COVERED -> coveredEvery(bingoCovered)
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
        val search = at == null || calibration.pending || bingoCovered % 3 == 2   // pladen kan være flyttet; find() er dyr
        val known = if (at == null) saved else null
        capture(s, over = bingoArea(if (search) null else at), onFail = { code ->
            if (s == session && bingo === tr) {
                if (++failures >= 3) { bingoShown = null; marks?.clear(); showHint("err", "Magic Bingo", "Screenshot failed", "Android refused the picture. Retrying") }
                if (at == null && SystemClock.uptimeMillis() >= bingoGiveUpAt) bingoGiveUp()
                else bingoNext(s, if (failures >= 3) PET_SLOW_MS else PET_MS)
            }
        }) { px, ox, oy ->
            val pw = px.width; val ph = px.height   // ikke px i main.post: den holder 10-18 MB i live
            var found = at; var fresh = false
            var open = at?.let { Speed.time(ToolId.BINGO, Speed.Part.READ) { BingoScanner.read(px, it) } }
            // Den gemte kalibrering bruges kun, når pladen kan læses dér. Ellers måles der forfra.
            val old = known?.takeIf { it.fits(px) }?.let { BingoScanner.Found(BingoGrid(it.a, it.b, it.c), 0f) }
            if (old != null) open = Speed.time(ToolId.BINGO, Speed.Part.READ) { BingoScanner.read(px, old) }?.also { found = old }
            val cached = old != null && found === old
            if (open == null && search) Speed.time(ToolId.BINGO, Speed.Part.FIND) { BingoScanner.find(px) }?.let { found = it.first; open = it.second; fresh = true }
            main.post {
                if (s != session || bingo !== tr) return@post
                failures = 0
                // Et nyt gitter gælder først, når to billeder er enige om det.
                val sure = !fresh || found!!.grid.let { calibration.confirm(it.cx, it.cy, it.scale) }
                if (search && !fresh) calibration.miss()
                val f = if (sure) found else at
                if (f == null) {
                    if (SystemClock.uptimeMillis() < bingoGiveUpAt) bingoNext(s, PET_MS) else bingoGiveUp()
                    return@post
                }
                bingoAt = f
                if (fresh && sure) f.grid.let { save(ToolId.BINGO, pw, ph, it.cx, it.cy, it.scale) }
                if (cached) {
                    Log.i(TAG, "bingo: saved calibration ${pw}x$ph ${f.grid}")
                    setMode(BubbleView.Mode.ACTIVE)
                } else if (at == null) {
                    // Vis kort, hvad der blev målt, så spilleren kan se, at det ligger rigtigt.
                    Log.i(TAG, "bingo: calibrated ${pw}x$ph ${f.grid} fit=${f.fit}")
                    setMode(BubbleView.Mode.ACTIVE)
                    marks?.showCalibration(f.grid, ox.toFloat(), oy.toFloat())
                    showHint("ok", "Magic Bingo", "Calibrated", "The outlines should match the tiles")
                    bingoNext(s, CALIBRATION_MS)
                    return@post
                }
                val st = tr.onReading(open.takeIf { sure })
                bingoCovered = if (st.phase == BingoTracker.Phase.COVERED) bingoCovered + 1 else 0
                if (st.phase == BingoTracker.Phase.PLAY && st.open != bingoAsked) bingoAdvise(s, tr, st.open, ox, oy)
                showBingo(st, f.grid, ox, oy)
                bingoNext(s, bingoEvery(tr))
            }
        }
    }

    /** Regner på [solver]: med to åbne felter tager det mærkbar tid på en telefon og må ikke blokere skærmbilleder. */
    private fun bingoAdvise(s: Int, tr: BingoTracker, open: Int, ox: Int, oy: Int) {
        bingoAsked = open; bingoAdvice = null; bingoFailed = false
        val four = prefs.bingoFour; val run = ++bingoRun
        runOnSolver {
            val t0 = SystemClock.uptimeMillis()
            val a = try { Bingo.advise(open, if (four) Bingo.Goal.CHEST_4 else Bingo.Goal.MOST_BINGOS) { s != session || bingoAsked != open || run != bingoRun } } catch (e: OutOfMemoryError) { Log.w(TAG, "bingo: out of memory", e); null }
            if (a != null) Speed.add(ToolId.BINGO, Speed.Part.SOLVE, (SystemClock.uptimeMillis() - t0) * 1_000_000)
            Log.i(TAG, "bingo: open=${Integer.toBinaryString(open)} four=$four advice=$a in ${SystemClock.uptimeMillis() - t0} ms")
            main.post {
                if (s != session || bingo !== tr || bingoAsked != open || four != prefs.bingoFour) return@post
                // Samme plade ville løbe tør igen: vent på, at den ændrer sig.
                bingoAdvice = a; bingoFailed = a == null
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
        val now = listOf(st, a, bingoFailed, g, ox, oy)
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
                if (a == null && bingoFailed) showHint("err", label, "Not enough memory for this turn", "Open any slot. The helper continues after it")
                else if (a == null) showHint("spin", label, "Working out the best slot", null)
                else if (PracticePanel.forTool(ToolId.BINGO) != null) {
                    val estimate = if (prefs.bingoFour) "${Math.round(a.expected * 100).coerceAtMost(100)}% chance of four" else "≈${"%.1f".format(a.expected)} bingos on average"
                    showHint("ok", label, "Open the dot · $estimate", "The + marks your move. The estimate includes the game's random picks.")
                    PracticePanel.forTool(ToolId.BINGO)?.tiles(st.open, 1 shl a.cell, "Suggested row ${a.cell / 5 + 1}, column ${a.cell % 5 + 1}")
                } else showHint("ok", label, "Open the marked slot", "$have now · " + if (prefs.bingoFour) "${Math.round(a.expected * 100).coerceAtMost(100)} % chance of four" else "≈${"%.1f".format(a.expected)} at the end on average")
        }
    }

    // ------------------------------------------------------------------ Sweet Gift

    private fun startSweet(mem: Any?) {
        sweet = mem as? SweetGiftTracker ?: SweetGiftTracker(); calibration.miss(); sweetSettling = false; sweetLeft = 0; sweetMissed = 0; sweetTouchAt = 0L; sweetShown = null
        sweet?.planned?.let { (b, left) -> sweetBase = b; sweetLeft = left; sweetSolve(b) }
        sweetGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
        stillLooking("Sweet Gift", "Open the Sweet Gift board, and close any popup") { sweetAt == null }
        showHint("spin", "Sweet Gift", if (saved == null) "Calibrating · looking for the board" else "Looking for the board", "Open the Sweet Gift board, and close any popup")
        sweetScan(session)
    }

    private fun sweetNext(s: Int, every: Long) {
        main.removeCallbacksAndMessages(SCAN)
        main.postAtTime({ sweetScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + 20, shotAt + every))
    }

    private fun onSweetTouch() {
        sweetTouchAt = SystemClock.uptimeMillis()
        if (sweetAt != null && !busy) sweetNext(session, PET_MS)
    }

    private fun sweetEvery(): Long = when {
        sweetSettling || SystemClock.uptimeMillis() - sweetTouchAt < PET_AWAKE_MS -> PET_MS
        sweetMissed > 0 -> coveredEvery(sweetMissed)
        else -> if (ownWindowShots) PET_SLOW_MS else PET_QUIET_MS
    }

    /** Brættet med bolsjer og kager samt bjælken under det. */
    private fun sweetArea(at: SweetGiftScanner.Found?): Rect {
        if (at == null) return Rect(0, (screenH * 0.2f).toInt(), screenW, (screenH * 0.85f).toInt())
        val g = at.grid; val e = g.half * 1.2f
        return Rect((g.cookieX - e).toInt(), (g.candyY - e).toInt(), (g.x(SweetGift.CELLS - 1) + e).toInt(), (g.cy + 4.7f * g.pitch).toInt())
    }

    /** Kun resultatet må krydse over til hovedtråden, aldrig skærmbilledets pixelbuffer. */
    private class SweetFrame(
        val found: SweetGiftScanner.Found?, val board: SweetGift.Board?, val heroes: SweetHeroes?,
        val fresh: Boolean = false, val cached: Boolean = false, val editing: Boolean = false,
    )

    private fun readSweetFrame(px: Pixels, at: SweetGiftScanner.Found?, known: SavedGrid?, search: Boolean): SweetFrame {
        fun read(grid: SweetGiftScanner.Found) = Speed.time(ToolId.SWEET, Speed.Part.READ) { SweetGiftScanner.read(px, grid) }
        fun frame(grid: SweetGiftScanner.Found, board: SweetGift.Board, fresh: Boolean = false, cached: Boolean = false): SweetFrame {
            val heroes = if (board.isGolden) SweetGiftScanner.heroes(px, grid.grid, board) else null
            return SweetFrame(grid, board, heroes, fresh, cached)
        }
        if (at != null) {
            read(at)?.let { return frame(at, it) }
            // Valgte felter kan mørklægge brættet, selv om redigeringen stadig er åben.
            if (SweetGiftScanner.editing(px, at)) return SweetFrame(at, null, null, editing = true)
        } else if (known != null && known.fits(px)) {
            val old = SweetGiftScanner.Found(SweetGiftGrid(known.a, known.b, known.c), 0f)
            read(old)?.let { return frame(old, it, cached = true) }
        }
        if (search) {
            val result = Speed.time(ToolId.SWEET, Speed.Part.FIND) { SweetGiftScanner.find(px) }
            if (result != null) return frame(result.first, result.second, fresh = true)
        }
        return SweetFrame(at, null, null)
    }

    private fun sweetScan(s: Int) {
        val tr = sweet ?: return
        if (s != session) return
        if (busy) { sweetNext(s, PET_MS); return }
        val at = sweetAt
        val search = needsSweetSearch(at)
        val known = saved
        capture(s, over = sweetArea(if (search) null else at), onFail = {
            if (s == session && sweet === tr) sweetCaptureFailed(s, at == null)
        }) { px, ox, oy ->
            val pw = px.width; val ph = px.height   // ikke px i main.post: den holder 10-18 MB i live
            val frame = readSweetFrame(px, at, known, search)
            main.post {
                if (s != session || sweet !== tr) return@post
                failures = 0
                val sure = confirmSweetGrid(frame, search, pw, ph)
                val f = if (sure) frame.found else at
                if (f == null) {
                    retrySweetSearch(s)
                    return@post
                }
                sweetAt = f
                if (frame.cached) {
                    Log.i(TAG, "sweet: saved calibration ${pw}x$ph ${f.grid}")
                    setMode(BubbleView.Mode.ACTIVE)
                } else if (at == null) {
                    // Vis kort, hvad der blev målt, så spilleren kan se, at det ligger rigtigt.
                    Log.i(TAG, "sweet: calibrated ${pw}x$ph ${f.grid} fit=${f.fit}")
                    setMode(BubbleView.Mode.ACTIVE)
                    marks?.showCalibration(f.grid, ox.toFloat(), oy.toFloat())
                    showHint("ok", "Sweet Gift", "Calibrated", "The outlines should match the tiles")
                    sweetNext(s, CALIBRATION_MS)
                    return@post
                }
                sweetRead(tr, frame.board.takeIf { sure }, frame.heroes, frame.editing, f.grid, ox, oy)
                sweetNext(s, sweetEvery())
            }
        }
    }

    // En fuld søgning er dyr. Efter kalibrering prøver vi kun igen ved hvert tredje manglende bræt.
    private fun needsSweetSearch(at: SweetGiftScanner.Found?) =
        at == null || calibration.pending || sweetMissed % 3 == 2

    private fun sweetCaptureFailed(s: Int, searching: Boolean) {
        val repeated = ++failures >= 3
        if (repeated) {
            sweetShown = null
            marks?.clear()
            showHint("err", "Sweet Gift", "Screenshot failed", "Android refused the picture. Retrying")
        }
        val delay = if (repeated) PET_SLOW_MS else PET_MS
        if (searching) retrySweetSearch(s, delay) else sweetNext(s, delay)
    }

    private fun retrySweetSearch(s: Int, delay: Long = PET_MS) {
        if (SystemClock.uptimeMillis() >= sweetGiveUpAt) sweetGiveUp() else sweetNext(s, delay)
    }

    /** Genbrug en kendt placering direkte. Gem kun et nyt gitter efter to ens målinger. */
    private fun confirmSweetGrid(frame: SweetFrame, search: Boolean, width: Int, height: Int): Boolean {
        if (!frame.fresh) {
            if (search) calibration.miss()
            return true
        }
        val grid = frame.found?.grid
        return if (grid != null && calibration.confirm(grid.cx, grid.cy, grid.scale)) {
            save(ToolId.SWEET, width, height, grid.cx, grid.cy, grid.scale)
            true
        } else false
    }

    private fun sweetRead(tr: SweetGiftTracker, seen: SweetGift.Board?, heroes: SweetHeroes?, editing: Boolean, g: SweetGiftGrid, ox: Int, oy: Int) {
        val base = sweetBase
        if (seen == null) {
            sweetLast = null; sweetSettling = false
            if (editing && base != null) { sweetMissed = 0; showSweet(base, tr.heroes?.cells, true, g, ox, oy) }
            else if (++sweetMissed >= 2) { sweetShown = null; marks?.clear(); hideHint() }   // popup, trækning eller andet foran
            return
        }
        sweetMissed = 0
        val board = seen.copy(swapsLeft = null)   // tallet kan være ulæseligt i et enkelt billede; brættet er det samme
        // To guldpræmier kan bytte plads, uden at brættet ser anderledes ud. Derfor følges billederne også.
        val known = tr.heroes?.takeIf { heroes != null && base != null && seen.sameAxes(base) }
        val at = heroes?.let { known?.locate(it) }
        if (!stableSweetBoard(board, at, tr.need(board))) return
        // Under redigering er et bytte først brugt efter Complete.
        val editingBoard = seen.bar == SweetGift.BarState.EDITING
        if (!editingBoard || base == null || !seen.sameAxes(base)) {
            commitSweetBoard(tr, seen, board, heroes, at)
        }
        showSweet(board, at, editingBoard, g, ox, oy)
    }

    private fun stableSweetBoard(board: SweetGift.Board, at: List<Int>?, required: Int): Boolean {
        if (board == sweetLast && at == sweetLastAt) sweetRuns++ else {
            sweetLast = board
            sweetLastAt = at
            sweetRuns = 1
        }
        sweetSettling = sweetRuns < required
        return !sweetSettling
    }

    private fun commitSweetBoard(
        tr: SweetGiftTracker, seen: SweetGift.Board, board: SweetGift.Board,
        heroes: SweetHeroes?, at: List<Int>?,
    ) {
        val known = tr.heroes
        val shifted = at != null && at != known?.cells
        val left = tr.update(seen, shifted = shifted)
        val changed = shifted || (heroes != null && at == null)
        if (at != null) known?.moveTo(at) else tr.heroes = heroes
        if (board == sweetBase && left == sweetLeft && !changed) return
        sweetBase = board
        sweetLeft = left
        tr.planned = board to left
        sweetSolve(board)
    }

    private fun sweetSolve(b: SweetGift.Board) {
        val t0 = SystemClock.uptimeMillis()
        val pick = sweet?.heroes?.pickCell?.takeIf { it >= 0 && b.golds and SweetGift.bit(it) != 0L } ?: -1
        val pl = Speed.time(ToolId.SWEET, Speed.Part.SOLVE) { SweetGift.solve(b, sweetLeft, if (prefs.sweetGold) SweetGift.Goal.GOLD_ITEMS else SweetGift.Goal.GOLDEN_GATE, favorite = pick) }
        sweetPlan = pl
        Log.i(TAG, "sweet: $b left=$sweetLeft pick=$pick swaps=${pl.swaps} gate=${pl.gateBefore}>${pl.gateAfter} gold=${pl.goldBefore}>${pl.goldAfter} in ${SystemClock.uptimeMillis() - t0} ms")
    }

    /** Spilleren valgte en præmie (-1 = Any) eller vil vælge om (null). */
    private fun sweetPick(h: SweetHeroes, i: Int?, again: () -> Unit) {
        if (sweet?.heroes !== h) return       // kortet hørte til et tidligere bræt
        if (i == null) h.askAgain() else h.choose(i)
        sweetBase?.let { sweetSolve(it) }
        sweetShown = null
        again()
    }

    private fun sweetPicture(h: SweetHeroes, i: Int) = Bitmap.createBitmap(h.pics[i], h.size, h.size, Bitmap.Config.ARGB_8888)

    private fun sweetGiveUp() {
        stopKeeping()
        showHint("err", "Can't start", "No Sweet Gift board found", "Open Sweet Gift, then try again", action = "Try again") { startTool(ToolId.SWEET) }
    }

    /** [now] er brættet på skærmen; under redigering kan det have et bytte, der ikke er gemt endnu. [at] er præmiernes pladser i samme billede, null når de ikke kunne følges. */
    private fun showSweet(now: SweetGift.Board, at: List<Int>?, editing: Boolean, g: SweetGiftGrid, ox: Int, oy: Int) {
        val base = sweetBase ?: return
        val pl = sweetPlan ?: return
        val swap = pl.nextSwap
        val heroes = sweet?.heroes?.takeIf { base.isGolden }
        val key = listOf(now, at, editing, sweetLeft, sweet?.counted, pl, heroes, heroes?.pick, heroes?.asked, g, ox, oy)
        if (key == sweetShown) return
        sweetShown = key

        val preview = if (editing) base.preview(now, swap, heroes?.cells, at) else SweetGift.Preview.UNCHANGED
        val label = sweetLabel(base.isGolden)
        if (preview != SweetGift.Preview.UNCHANGED) {
            marks?.clear()
            if (preview == SweetGift.Preview.MATCH) showHint("ok", label, "Tap Complete", "The rewards are in the right place")
            else showHint("err", label, "Not the marked swap", "Tap Cancel to undo it, or Complete to keep it")
            return
        }
        if (swap != null) marks?.showSweet(g, ox.toFloat(), oy.toFloat(), swap) else marks?.clear()
        if (base.bar == SweetGift.BarState.LOCKED) {
            showHint("ok", label, "No swaps left", "Open the boxes in the game")
            return
        }
        sweetAdvice(label, pl, heroes, editing) { showSweet(now, at, false, g, ox, oy) }
    }

    private fun sweetLabel(golden: Boolean): String {
        val name = if (golden) "Golden Board" else "Sweet Gift"
        if (sweetLeft <= 0 || sweet?.counted != true) return name
        return "$name · $sweetLeft swap${if (sweetLeft == 1) "" else "s"} left"
    }

    /** Vis samme valg i øvelsen og i spillet. Markeringerne gælder også uden svar. */
    private fun sweetAdvice(label: String, pl: SweetGift.Plan, heroes: SweetHeroes?, editing: Boolean, again: () -> Unit) {
        val swap = pl.nextSwap
        val selectable = heroes?.takeIf { !editing && sweetLeft > 0 }
        if (selectable != null && !selectable.asked) {
            val pictures = selectable.pics.indices.map { sweetPicture(selectable, it) }
            val choices = HintCard.Picks(pictures, selectable.pick) { sweetPick(selectable, it, again) }
            showHint("ok", label, "Which one do you want most?", "Tap it, or Any for the most gold tiles", choose = choices)
            return
        }
        val change = if (selectable != null) "Change" else null
        val picture = heroes?.takeIf { it.pick >= 0 }?.let { sweetPicture(it, it.pick) }
        fun say(title: String, sub: String) = showHint("ok", label, title, sub, action = change, picture = picture) {
            heroes?.let { sweetPick(it, null, again) }
        }
        when {
            swap != null && editing -> say("Swap the two marked tiles", "Pick both, then tap Complete")
            swap != null -> say("Swap the two marked tiles", "Tap the change limit bar first · ${sweetChance(pl, true)}")
            editing -> say("No better swap", "Tap Cancel, then open the boxes")
            else -> say("Ready to draw", "No better swap · ${sweetChance(pl, false)}")
        }
        if (swap != null) sweetPractice(pl, swap, editing)
    }

    private fun sweetPractice(pl: SweetGift.Plan, swap: SweetGift.Swap, editing: Boolean) {
        val panel = PracticePanel.forTool(ToolId.SWEET) ?: return
        val count = pl.swaps.size
        val unit = if (count == 1) "swap" else "swaps"
        val step = if (editing) "Pick both, then tap Complete." else "Tap the change limit bar first."
        panel.hint("Swap the two marked tiles", "${sweetChance(pl, true)} after $count $unit. $step")
        panel.swap(swap.from, swap.to)
    }

    /** Det tal, planen forbedrer: chancen for favoritten, for en Golden Gate eller det ventede antal guldfelter. */
    private fun sweetChance(pl: SweetGift.Plan, change: Boolean): String {
        val p0 = pl.pickBefore; val p1 = pl.pickAfter
        // Når kun de andre guldfelter bliver bedre, er det dét tal, byttet handler om.
        if (p0 != null && p1 != null && (!change || p1 > p0)) return "your pick " + (if (change) "%.1f → ".format(p0 * 100) else "") + "%.1f %%".format(p1 * 100)
        val gate = pl.effectiveGoal == SweetGift.Goal.GOLDEN_GATE && (!change || pl.gateAfter > pl.gateBefore)
        fun f(v: Double) = if (gate) "${Math.round(v * 100)} %" else "%.1f".format(v)
        val a = if (gate) pl.gateBefore else pl.goldBefore
        val b = if (gate) pl.gateAfter else pl.goldAfter
        return (if (gate) "gate " else "gold tiles ≈") + (if (change) "${f(a)} → " else "") + f(b)
    }

    // ------------------------------------------------------------------ Find a Hero

    private var heroBubbleY = -1          // boblens plads, før den blev flyttet væk fra kortene
    private var heroSeenAt = 0L           // seneste nyt fra optagelsen

    /**
     * Blandingen er for hurtig til skærmbilleder (Android tillader ca. 3 i sekundet), så dette værktøj
     * bruger Androids skærmoptagelse. Den kræver spillerens ja hver gang og stopper med værktøjet.
     */
    private fun startHero() {
        if (!HeroCapture.running) {
            // Ja-vinduet lægger sig over spillet; værktøjet startes igen fra [heroAllowed].
            val s0 = session
            val ask = ++heroAskId
            tool = null; letSleep(); setMode(BubbleView.Mode.IDLE); hideHint(); heroAsk = true
            sessions.clearCapture()
            main.removeCallbacksAndMessages(HERO_GUARD)
            val ok = runCatching { startActivity(Intent(this, HeroConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_ASK, ask)) }
                .onFailure { Log.w(TAG, "hero: consent", it); heroAsk = false; heroTrouble("Couldn't ask for screen recording", null) }
                .isSuccess
            // Xiaomi/MIUI og ColorOS kan blokere startActivity lydløst fra baggrunden: giv klar besked efter 4 s,
            // hvis HeroConsentActivity.onCreate() aldrig nåede at åbne (annulleres straks i heroConsentOpened()).
            if (ok) main.postAtTime({
                if (s0 == session && heroAsk && heroAskId == ask && !HeroCapture.running && tool == null) {
                    heroAsk = false
                    heroTrouble("Permission popup was blocked", "Allow 'Display pop-up windows in background' in phone settings")
                }
            }, HERO_GUARD, SystemClock.uptimeMillis() + 4_000L)
            return
        }
        val s = session
        val b = bubble
        // Overlays kommer med på optagelsen, så boblen må ikke ligge på bordet.
        if (b != null && bubbleCy > screenH * 0.48f && bubbleCy < screenH * 0.86f) {
            heroBubbleY = bubbleLp.y; bubbleLp.y = (screenH * 0.34f).toInt(); runCatching { wm.updateViewLayout(b, bubbleLp) }
        }
        heroSeenAt = SystemClock.uptimeMillis()
        placeHint()
        setMode(BubbleView.Mode.ACTIVE)
        showHint("spin", "Find a Hero", "Waiting for the round", "Start the round in the game")
        HeroCapture.listen { st, table, rate, gap, pair -> main.post {
            if (s != session || tool != ToolId.HERO) return@post
            showHero(st, table, rate, gap)
            if (table != null && st.phase != HeroTracker.Phase.COVERED) {
                PracticePanel.forTool(ToolId.HERO)?.hero(st, table.size, if (st.swaps > 0) pair else null)
            }
        } }
        main.postAtTime({ heroIdle(s) }, SCAN, SystemClock.uptimeMillis() + PET_WAIT_MS)
    }

    private fun showHero(st: HeroTracker.State, t: HeroTable?, rate: Int, gap: Long) {
        Log.i(TAG, "hero: $st rate=$rate gap=$gap")
        heroSeenAt = SystemClock.uptimeMillis()
        heroLast = st; heroTable = t
        stayAwake()
        when (st.phase) {
            HeroTracker.Phase.SEEK -> { marks?.clear(); showHint("spin", "Find a Hero", "Waiting for the round", "Start the round in the game") }
            HeroTracker.Phase.LOOK, HeroTracker.Phase.FLIP -> { marks?.clear(); showHint("ok", "Find a Hero", "Hero card found", "Following it when the cards move") }
            HeroTracker.Phase.SHUFFLE -> { marks?.clear(); showHint("spin", "Find a Hero", "Following the hero card", "Wait until the cards stop") }
            HeroTracker.Phase.PICK -> {
                t ?: return
                markHero(st, t)
                if (st.sure) showHint("ok", "Find a Hero", "Pick the marked card", "Followed it through ${st.swaps} swaps") else showHint("err", "Find a Hero", "Not sure · this is a guess", "Some moves were too fast to see. Use the slowest speed")
            }
            HeroTracker.Phase.COVERED -> { marks?.clear(); showHint("spin", "Find a Hero", "Something covers the cards", "The answer is remembered") }
        }
    }

    private fun markHero(st: HeroTracker.State, t: HeroTable) {
        val k = wm.maximumWindowMetrics.bounds.width() / HeroCapture.WIDTH.toFloat()   // optagelsen er hele skærmen
        val x = t.xs[st.slot] * k; val y = t.ys[st.slot] * k; val w = t.cardW * k / 2; val h = t.cardH * k / 2
        marks?.showHero(android.graphics.RectF(x - w, y - h, x + w, y + h), st.sure)
    }

    /** Optagelsen kører. Nogle telefoner er længe om at lukke Androids dialog, så vi venter på spillet til [until]. */
    private fun heroWait(ask: Int, until: Long) {
        if (!heroAsk || heroAskId != ask || tool != null) return
        val w = gameWindow()
        val target = sessions.window
        val ready = w != null && target != null && w.id == target.id && packageOf(w) == target.packageName &&
            sessions.classify(w.id, target.packageName, TestBenchActivity.visible) == toolSurface
        if (ready && HeroCapture.running && shouldShow() && !isAsleep() && layer == null) { startTool(ToolId.HERO); return }
        val now = SystemClock.uptimeMillis()
        if (now < until) { main.postAtTime({ heroWait(ask, until) }, HERO_GUARD, now + 200); return }
        clearPending(ToolId.HERO)
        cancelHeroAsk(); HeroCapture.stop(); refreshFrontState()
        if (tool == null && layer == null && shouldShow()) heroTrouble("Couldn't get back to the game", "Open the event, then start again")
    }

    private fun cancelHeroAsk() {
        heroAsk = false
        heroAskId++                       // ugyldiggør sene svar fra en tidligere dialog
    }

    /** Tilbage i spillet uden optagelse: var svaret fundet, vises det igen. Ellers er blandingen ikke set til ende. */
    private fun resumeHero() {
        val a = kept as? HeroAnswer
        if (a == null) { heroTrouble("Paused", "Screen recording stops when you leave the game"); return }
        heroOld = true
        markHero(a.state, a.table)
        showHint(if (a.state.sure) "ok" else "err", "Find a Hero", if (a.state.sure) "Pick the marked card" else "Not sure · this is a guess",
            "Found before screen recording stopped", action = "Start again") { startTool(ToolId.HERO) }
    }

    /** Android stopper også optagelsen, når telefonen låses. Er svaret fundet, må det ikke forsvinde af den grund. */
    private fun onHeroStopped() {
        if (isAsleep()) { onSleep(); return }
        val a = heroAnswer()
        stopTool()
        if (a != null) { kept = a; resumeHero() }
        else heroTrouble("Screen recording stopped", "The helper can't follow the cards without it")
    }

    private fun forgetOldHero() { if (heroOld) { heroOld = false; kept = null; marks?.clear(); hideHint() } }

    /** Uden optagelse ses det ikke, når runden er slut, så det gamle svar må ikke blive stående efter valget. */
    private fun onOldHeroTouch() {
        val s = session
        // Lidt senere, så et tryk på kortets egen knap når frem.
        main.postDelayed({ if (s == session) forgetOldHero() }, 700)
    }

    /** Glemt tændt: optagelsen skal ikke køre videre, når der ikke spilles. Er helten set, stoppes der ikke. */
    private fun heroIdle(s: Int) {
        if (s != session || tool != ToolId.HERO) return
        val phase = heroLast?.phase
        val waiting = phase == null || phase == HeroTracker.Phase.SEEK || phase == HeroTracker.Phase.COVERED || phase == HeroTracker.Phase.PICK
        val left = if (waiting) heroSeenAt + PET_WAIT_MS - SystemClock.uptimeMillis() else PET_WAIT_MS
        if (left > 0) { main.postAtTime({ heroIdle(s) }, SCAN, SystemClock.uptimeMillis() + left); return }
        val a = heroAnswer()
        stopTool()
        if (a != null) { kept = a; resumeHero() }   // svaret bliver stående, selv om optagelsen slukkes
        else heroTrouble("Stopped after 3 quiet minutes", "Screen recording is off again")
    }

    private fun heroTrouble(title: String, sub: String?) =
        showHint("err", "Find a Hero", title, sub, action = "Start again") { startTool(ToolId.HERO) }

    private fun endHero() {
        HeroCapture.stop()
        if (heroBubbleY < 0) return
        bubbleLp.y = heroBubbleY; heroBubbleY = -1
        bubble?.let { runCatching { wm.updateViewLayout(it, bubbleLp) } }
    }

    // ------------------------------------------------------------------ Mimic Capture

    private fun startMimic(mem: Any?) {
        mimic = mem as? MimicTracker ?: MimicTracker(); mimicAt = null; calibration.miss(); mimicCovered = 0; mimicShown = null; mimicTouchAt = 0L
        mimicAsked = null; mimicAdvice = null
        mimicGiveUpAt = SystemClock.uptimeMillis() + BINGO_WAIT_MS
        stillLooking("Mimic Capture", "Press Capture Start, and close any popup") { mimicAt == null }
        showHint("spin", "Mimic Capture", if (saved == null) "Calibrating · looking for the board" else "Looking for the board", "Press Capture Start, and close any popup")
        mimicScan(session)
    }

    private fun mimicNext(s: Int, every: Long) {
        main.removeCallbacksAndMessages(SCAN)
        main.postAtTime({ mimicScan(s) }, SCAN, maxOf(SystemClock.uptimeMillis() + 20, shotAt + every))
    }

    private fun onMimicTouch() {
        mimicTouchAt = SystemClock.uptimeMillis()
        if (mimicAt != null && !busy) mimicNext(session, PET_MS)
    }

    private fun mimicEvery(t: MimicTracker): Long = when {
        t.settling || t.state.phase == MimicTracker.Phase.MOVING || SystemClock.uptimeMillis() - mimicTouchAt < PET_AWAKE_MS -> PET_MS
        t.state.phase == MimicTracker.Phase.COVERED -> coveredEvery(mimicCovered)
        else -> if (ownWindowShots) PET_SLOW_MS else PET_QUIET_MS
    }

    private fun mimicArea(at: MimicScanner.Found?): Rect {
        if (at == null) return Rect(0, (screenH * 0.2f).toInt(), screenW, (screenH * 0.85f).toInt())
        val g = at.grid; val last = Mimic.CELLS - 1; val e = MimicGrid.HALF_W * 1.6f * g.scale
        // Spillets bombetæller over pladen skal kun være fri, når en ny stilling læses. Ellers ville kortet blinke hele tiden.
        val up = if (mimic?.let { it.settling || it.state.phase == MimicTracker.Phase.WAITING } == true) 210 * g.scale else e
        return Rect((g.x(0) - e).toInt(), maxOf(0, (g.y(0) - up).toInt()), (g.x(last) + e).toInt(), (g.y(last) + e * 1.4f).toInt())
    }

    private fun mimicScan(s: Int) {
        val tr = mimic ?: return
        if (s != session) return
        if (busy) { mimicNext(s, PET_MS); return }
        val at = mimicAt
        val search = at == null || calibration.pending || mimicCovered % 3 == 2   // pladen kan være flyttet; find() er dyr
        val known = if (at == null) saved else null
        capture(s, over = mimicArea(if (search) null else at), onFail = { code ->
            if (s == session && mimic === tr) {
                if (++failures >= 3) { mimicShown = null; marks?.clear(); showHint("err", "Mimic Capture", "Screenshot failed", "Android refused the picture. Retrying") }
                if (at == null && SystemClock.uptimeMillis() >= mimicGiveUpAt) mimicGiveUp()
                else mimicNext(s, if (failures >= 3) PET_SLOW_MS else PET_MS)
            }
        }) { px, ox, oy ->
            val pw = px.width; val ph = px.height   // ikke px i main.post: den holder 10-18 MB i live
            var found = at; var fresh = false
            var read = at?.let { Speed.time(ToolId.MIMIC, Speed.Part.READ) { MimicScanner.read(px, it) } }
            // Den gemte kalibrering bruges kun, når pladen kan læses dér. Ellers måles der forfra.
            val old = known?.takeIf { it.fits(px) }?.let { MimicScanner.Found(MimicGrid(it.a, it.b, it.c)) }
            if (old != null) read = Speed.time(ToolId.MIMIC, Speed.Part.READ) { MimicScanner.read(px, old) }?.also { found = old }
            val cached = old != null && found === old
            if (read == null && search) Speed.time(ToolId.MIMIC, Speed.Part.FIND) { MimicScanner.find(px) }?.let { found = it.first; read = it.second; fresh = true }
            main.post {
                if (s != session || mimic !== tr) return@post
                failures = 0
                // Et nyt gitter gælder først, når to billeder er enige om det.
                val sure = !fresh || found!!.grid.let { calibration.confirm(it.cx, it.cy, it.scale) }
                if (search && !fresh) calibration.miss()
                val f = if (sure) found else at
                if (f == null) {
                    if (SystemClock.uptimeMillis() < mimicGiveUpAt) mimicNext(s, PET_MS) else mimicGiveUp()
                    return@post
                }
                mimicAt = f
                if (fresh && sure) f.grid.let { save(ToolId.MIMIC, pw, ph, it.cx, it.cy, it.scale) }
                if (cached) {
                    Log.i(TAG, "mimic: saved calibration ${pw}x$ph ${f.grid}")
                    setMode(BubbleView.Mode.ACTIVE)
                } else if (at == null) {
                    // Vis kort, hvad der blev målt, så spilleren kan se, at det ligger rigtigt.
                    Log.i(TAG, "mimic: calibrated ${pw}x$ph ${f.grid}")
                    setMode(BubbleView.Mode.ACTIVE)
                    marks?.showCalibration(f.grid, ox.toFloat(), oy.toFloat())
                    showHint("ok", "Mimic Capture", "Calibrated", "The outlines should match the tiles")
                    mimicNext(s, CALIBRATION_MS)
                    return@post
                }
                val st = tr.onReading(read.takeIf { sure })
                mimicCovered = if (st.phase == MimicTracker.Phase.COVERED) mimicCovered + 1 else 0
                if (st.phase == MimicTracker.Phase.PLAY && st != mimicAsked) mimicAdvise(s, tr, st, ox, oy)
                showMimic(st, f.grid, ox, oy)
                mimicNext(s, mimicEvery(tr))
            }
        }
    }

    private fun mimicAdvise(s: Int, tr: MimicTracker, st: MimicTracker.State, ox: Int, oy: Int) {
        mimicAsked = st; mimicAdvice = null; mimicFailed = false
        val trust = tr.trust
        runOnSolver {
            val t0 = SystemClock.uptimeMillis()
            var failed = false
            val a = try { Mimic.advise(st.open, st.at, st.bombs, trust) { s != session || mimicAsked != st } } catch (e: OutOfMemoryError) { Log.w(TAG, "mimic: out of memory", e); failed = true; null }
            if (a != null) Speed.add(ToolId.MIMIC, Speed.Part.SOLVE, (SystemClock.uptimeMillis() - t0) * 1_000_000)
            Log.i(TAG, "mimic: at=${st.at} bombs=${st.bombs} jumps=${tr.asUsual}/${tr.unusual} advice=$a in ${SystemClock.uptimeMillis() - t0} ms")
            main.post {
                if (s != session || mimic !== tr || mimicAsked != st) return@post
                // Samme stilling ville løbe tør igen: vent på, at den ændrer sig.
                mimicFailed = failed
                mimicAdvice = if (failed) null else a ?: Mimic.Advice(-1, 0, 0f, 0, 0L)
                mimicAt?.let { showMimic(tr.state, it.grid, ox, oy) }
            }
        }
    }

    private fun mimicGiveUp() {
        stopKeeping()
        showHint("err", "Can't start", "No Mimic board found", "Press Capture Start in the game, then try again", action = "Try again") { startTool(ToolId.MIMIC) }
    }

    private fun showMimic(st: MimicTracker.State, g: MimicGrid, ox: Int, oy: Int) {
        val a = mimicAdvice?.takeIf { st.phase == MimicTracker.Phase.PLAY && mimicAsked == st }
        val now = listOf(st, a, mimicFailed, g, ox, oy)
        if (now == mimicShown) return
        mimicShown = now
        if (a != null && a.cell >= 0) marks?.showMimic(g, ox.toFloat(), oy.toFloat(), a.cell) else marks?.clear()
        val left = maxOf(0, st.bombs)
        val label = "Mimic Capture · $left bomb${if (left == 1) "" else "s"} left"
        when (st.phase) {
            MimicTracker.Phase.COVERED -> hideHint()
            MimicTracker.Phase.WAITING -> showHint("spin", "Mimic Capture", "Reading the board", null)
            MimicTracker.Phase.MOVING -> showHint("spin", label, "Waiting for the Mimic to move", null)
            MimicTracker.Phase.CAUGHT -> showHint("ok", "Mimic Capture", "The Mimic is trapped", "${java.lang.Long.bitCount(Mimic.reach(st.open, st.at))} tiles inside. Ready for the next board")
            MimicTracker.Phase.ESCAPED -> showHint("err", "Mimic Capture", "The Mimic reached the edge", "The helper is ready for the next board")
            MimicTracker.Phase.NO_BOMBS -> showHint("err", "Mimic Capture", "No bombs left", "The helper is ready for the next board")
            MimicTracker.Phase.PLAY -> when {
                a == null && mimicFailed -> showHint("err", label, "Not enough memory for this turn", "Bomb a tile near the edge. The helper continues after it")
                a == null -> showHint("spin", label, "Working out the best tile", null)
                a.cell < 0 -> showHint("err", label, "No way to trap it from here", "You can still try, but every plan the helper knows fails")
                a.chance == 1f && a.usual -> showHint("ok", label, "Bomb the marked tile", "Traps it if it jumps as it usually does · ${a.area} tiles inside")
                a.chance == 1f -> showHint("ok", label, "Bomb the marked tile", "Safe plan · at least ${a.area} tiles inside")
                mimic?.trust == true -> showHint("err", label, "Bomb the marked tile", "No sure plan from here. This only works if it takes another way than usual")
                else -> showHint("ok", label, "Bomb the marked tile", "≈${(a.chance * 100).toInt().coerceIn(1, 99)} % chance · depends on where it jumps")
            }
        }
        if (a != null && st.phase == MimicTracker.Phase.PLAY) PracticePanel.forTool(ToolId.MIMIC)?.mimic(st, a)
    }

    private var tableFailed = -1          // kørslen, hvor tabellen ikke kunne indlæses (kun worker-tråden)
    @Volatile private var tableCache: dev.grumb13.soulshelper.game.LuckyTable? = null

    /** Den eksakte værditabel for [target] fra assets (indlæses første gang, ~1 s). Null ved fejl: så bruges grådig reserve. */
    private fun table(target: Int): dev.grumb13.soulshelper.game.LuckyTable? {
        tableCache?.takeIf { it.target == target }?.let { return it }
        if (tableFailed == session) return null   // prøves igen, næste gang værktøjet startes
        return try {
            tableCache = null                 // to tabeller på én gang er 10 MB for meget på en lille telefon
            val t0 = SystemClock.uptimeMillis()
            val t = Speed.time(ToolId.LUCKY, Speed.Part.LOAD) { assets.open(dev.grumb13.soulshelper.game.LuckyTable.asset(target)).use { dev.grumb13.soulshelper.game.LuckyTable.read(it) } }
            Log.i(TAG, "table $target: ${t.states} states in ${SystemClock.uptimeMillis() - t0} ms")
            tableCache = t; t
        } catch (e: Throwable) {
            tableFailed = session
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
                val misread = if (!Board.isPossible(res.mask)) " · a tile may be misread" else ""
                val left = (if (res.holdUnknown) " · Hold unreadable, using current block"
                    else sug.movesLeft?.let { " · ≈${"%.1f".format(it)} moves left" } ?: "") + misread
                if (PracticePanel.forTool(ToolId.LUCKY) != null) {
                    val why = when {
                        res.holdUnknown -> "Hold unreadable · current only"
                        sug.movesLeft == null -> "Based on the visible board"
                        else -> "Lowest estimated moves to goal: ≈${"%.1f".format(sug.movesLeft)}"
                    }
                    showHint("shape", label, if (sug.useHold) "Swap first · held $name" else "Place $name on the dot", "+${sug.gain} new tiles · $why$misread")
                    PracticePanel.forTool(ToolId.LUCKY)?.tiles(res.mask, sug.newCells, "$name adds ${sug.gain} new tiles")
                } else if (sug.useHold) showHint("shape", label, "Tap ⇌ to swap first", "The held $name fits better. Its tiles are shown after the swap$misread", sug.shape)
                else showHint("shape", label, "Place $name on the dot", "Flips ${sug.gain} new tile${if (sug.gain == 1) "" else "s"}$left", sug.shape, sug.gain)
            }
            is Suggestion.PutInHold -> showHint("shape", label, "Tap Hold to store the ${dev.grumb13.soulshelper.Ui.shapeName(sug.shape).first}", "An empty Hold gives you a free extra block", sug.shape)
            is Suggestion.FlipAll -> showHint("ok", label, "Claim the Round Reward, then Flip All",
                "About ${sug.tickets} tickets for the rest. Cheaper than placing more blocks")
            Suggestion.Done -> showHint("ok", label, if (goal == 25) "Board complete" else "Goal reached",
                if (goal == 25) "Claim the rewards" else "Claim the round reward. More tiles can still finish a line")
            Suggestion.NoBlock -> showHint("spin", label, "Waiting for the next block", null)
        }
    }

    // ------------------------------------------------------------------ skærmbilleder

    /** En ulæselig rod giver aldrig tilladelse til at læse skærmen. */
    private fun packageOf(w: AccessibilityWindowInfo): String? = runCatching {
        val root = w.root ?: return@runCatching null
        try { root.packageName?.toString() } finally {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) root.recycle()
        }
    }.getOrNull()

    private fun gameWindow(): AccessibilityWindowInfo? = runCatching {
        val all = windows
        val apps = all.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }
        apps.firstOrNull { it.isActive } ?: apps.singleOrNull { it.isFocused } ?: run {
            // Vores eget lag har fokus, eller det er lige lukket, og Android har ikke givet spillet fokus tilbage endnu.
            val foreign = all.any {
                (it.isActive || it.isFocused) && it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
            }
            apps.firstOrNull()?.takeIf { sessions.stillInFront(it.id, foreign) }
        }
    }.getOrNull()

    /**
     * Tager et skærmbillede og kalder [done] på worker-tråden. Alle fejl ender i [onFail] (main),
     * så ingen kalder står og venter for evigt. [busy] gælder hele vejen, også under et genforsøg,
     * og frigives kun af denne optagelse (token), ikke af en gammel, der lander efter et stop.
     * [over]: på ældre Android skjules kun de af vores overlays, der ligger over dette område (null: alle).
     */
    private fun capture(s: Int, onFail: (Int) -> Unit, over: Rect? = null, done: (Pixels, Int, Int) -> Unit) = picture(s, onFail, 0, over, { shot, r -> direct(s, shot, r, done) }) { bmp, x, y ->
        val t = tool
        val px = try {
            val arr = room.argb(bmp.width * bmp.height)
            bmp.getPixels(arr, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            Pixels(bmp.width, bmp.height, arr, room)
        } finally { bmp.recycle() }
        Speed.add(t, Speed.Part.COPY, System.nanoTime() - copyFrom)
        if (s == session) done(px, x, y)
    }

    private val room = PictureRoom()      // kun worker-tråden

    /**
     * Læser billedet uden om Bitmap (Rust). False: brug den almindelige vej, fordi farverne skal regnes om, spillet er
     * skaleret, eller telefonen ikke lader os læse billedet direkte.
     */
    private fun direct(s: Int, shot: ScreenshotResult, r: Rect, done: (Pixels, Int, Int) -> Unit): Boolean {
        val hw = shot.hardwareBuffer; val w = hw.width; val h = hw.height
        if (!Native.on || !shot.colorSpace.isSrgb || (r.width() > 0 && r.height() > 0 && (w != r.width() || h != r.height()))) return false
        val arr = room.argb(w * h)
        if (!Native.picture(hw, w, h, arr)) return false
        Speed.add(tool, Speed.Part.COPY, System.nanoTime() - copyFrom)
        if (Log.isLoggable(TAG, Log.DEBUG)) checkDirect(shot, arr)
        hw.close()                        // 10-18 MB, som aflæsningen ikke bruger
        if (s == session) done(Pixels(w, h, arr, room), r.left, r.top)
        return true
    }

    /** Fejlsøgning: giver den direkte vej præcis de samme farver som Bitmap? */
    private fun checkDirect(shot: ScreenshotResult, arr: IntArray) {
        val hard = Bitmap.wrapHardwareBuffer(shot.hardwareBuffer, shot.colorSpace) ?: return
        val b = try { hard.copy(Bitmap.Config.ARGB_8888, false) } finally { hard.recycle() } ?: return
        val a = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        b.recycle()
        Log.d(TAG, "direct picture: ${a.indices.count { (a[it] xor arr[it]) and 0xffffff != 0 }} of ${a.size} pixels differ")
    }

    private var copyFrom = 0L             // hvornår kopieringen begyndte (kun worker-tråden, til Speed)

    /** Som [capture], men [done] får selve billedet og skal slippe det igen. */
    private fun picture(s: Int, onFail: (Int) -> Unit, attempt: Int = 0, over: Rect? = null, direct: ((ScreenshotResult, Rect) -> Boolean)? = null, done: (Bitmap, Int, Int) -> Unit) {
        val tok = ++capToken
        busy = true
        // For tidligt efter forrige billede siger Android nej, og på ældre Android har overlays så blinket forgæves.
        val wait = shotAt + SHOT_GAP_MS - SystemClock.uptimeMillis()
        if (wait > 0) main.postAtTime({ if (tok == capToken) shoot(s, tok, onFail, attempt, over, direct, done) }, SystemClock.uptimeMillis() + wait)
        else shoot(s, tok, onFail, attempt, over, direct, done)
    }

    private fun shoot(s: Int, tok: Int, onFail: (Int) -> Unit, attempt: Int, over: Rect?, direct: ((ScreenshotResult, Rect) -> Boolean)?, done: (Bitmap, Int, Int) -> Unit) {
        val watch = Any()
        fun release() { main.removeCallbacksAndMessages(watch); if (tok == capToken) busy = false }
        fun fail(code: Int) { main.removeCallbacksAndMessages(watch); if (tok == capToken) { busy = false; if (s == session) onFail(code) } }
        var restore = {}
        main.postAtTime({
            restore()                         // også når værktøjet er stoppet imens; gør intet, hvis det er gjort
            if (tok == capToken && busy) {
                Log.w(TAG, "screenshot: no answer in $SHOT_TIMEOUT_MS ms")
                capToken++; busy = false      // kommer svaret alligevel, er det forældet
                if (s == session) onFail(-4)
            }
        }, watch, SystemClock.uptimeMillis() + SHOT_TIMEOUT_MS)
        /** Læser vinduet live og kontrollerer, at det stadig er præcis det, værktøjet startede på. */
        fun currentWindow(): AccessibilityWindowInfo? {
            val w = gameWindow() ?: return null
            return if (sessions.verifyCapture(w.id, packageOf(w), TestBenchActivity.visible, prefs.onlySouls)) w else null
        }
        val current = currentWindow()
        if (current == null) {
            Log.w(TAG, "screenshot: window changed or unreadable")
            fail(ERROR_WINDOW_CHANGED)
            main.post { refreshFrontState() }
            return
        }
        val win = if (ownWindowShots) current else null
        val t = tool
        var asked = 0L                        // til Speed

        /** Kopien fra grafikkortet er 10-25 MB og sker derfor på [worker], aldrig på UI-tråden. */
        fun read(shot: ScreenshotResult, gen: Int) {
            copyFrom = System.nanoTime()
            val hw = shot.hardwareBuffer
            try {
                if (tok != capToken || s != session || sessions.generation != gen) return
                val r = Rect().also { rr -> if (win != null) runCatching { win.getBoundsInScreen(rr) } }
                if (direct != null && direct(shot, r)) return
                val hard = Bitmap.wrapHardwareBuffer(hw, shot.colorSpace)
                val raw = try { hard?.copy(Bitmap.Config.ARGB_8888, false) } finally { hard?.recycle() }
                hw.close()                // 10-18 MB, som aflæsningen ikke bruger
                if (raw == null) { Log.w(TAG, "screenshot: no bitmap"); main.post { fail(-1) }; return }
                // Hvis spillet renderes i skaleret opløsning (fx Samsung Game Booster / compat-mode), skalér til skærmkoordinater.
                val bmp = if (win != null && r.width() > 0 && r.height() > 0 && (raw.width != r.width() || raw.height != r.height())) {
                    try { Bitmap.createScaledBitmap(raw, r.width(), r.height(), false) } finally { raw.recycle() }
                } else raw
                if (s == session && tok == capToken && sessions.generation == gen) done(bmp, r.left, r.top) else bmp.recycle()
            } catch (e: Throwable) {
                Log.w(TAG, "scan failed", e)
                main.post { fail(-2) }
            } finally { runCatching { hw.close() }; main.post { release() } }
        }
        fun failed(code: Int) {
            Log.w(TAG, "screenshot failed: $code")
            // For tæt på forrige billede: prøv igen, stadig busy, men kun nogle gange; ellers som en almindelig fejl.
            if (code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && s == session && attempt < MAX_SHOT_RETRIES) {
                main.removeCallbacksAndMessages(watch)
                main.postDelayed({ if (tok == capToken) { if (s == session) picture(s, onFail, attempt + 1, over, direct, done) else busy = false } }, RETRY_MS)
            } else fail(code)
        }
        if (win != null && Build.VERSION.SDK_INT >= 34) {
            // Kun spillets vindue: vores egne overlays kommer ikke med, så intet flimmer.
            val gen = sessions.generation
            shotAt = SystemClock.uptimeMillis()
            try {
                asked = System.nanoTime()
                takeScreenshotOfWindow(win.id, onWorker, object : TakeScreenshotCallback {
                    override fun onSuccess(shot: ScreenshotResult) { Speed.add(t, Speed.Part.SHOT, System.nanoTime() - asked); read(shot, gen) }   // lukker altid billedet
                    override fun onFailure(errorCode: Int) { main.post { failed(errorCode) } }
                })
            } catch (e: Exception) { Log.w(TAG, "screenshot threw", e); fail(-3) }
        } else {
            // Ældre Android: skjul egne overlays et øjeblik og tag hele skærmen. Bagefter vises kun
            // det, vi selv skjulte og som stadig er skjult (er det lukket/gemt imens, forbliver det).
            val views = listOfNotNull(marks, bubble, hint, layer, collage.overlay).filter { it.visibility == View.VISIBLE && (over == null || onScreen(it, over)) }
            views.forEach { it.visibility = View.INVISIBLE }
            restore = { restore = {}; views.forEach { if (it.visibility == View.INVISIBLE && (it !== hint || s == session)) it.visibility = View.VISIBLE } }
            main.postDelayed({
                // Stoppet i de 80 ms: tag intet billede, og vis kun det, der stadig hører til.
                if (tok != capToken || s != session) { restore(); release(); return@postDelayed }
                // Vinduet kan nå at skifte, mens vores overlays var skjult: kontrollér lige før udløseren.
                if (currentWindow() == null) { restore(); fail(ERROR_WINDOW_CHANGED); main.post { refreshFrontState() }; return@postDelayed }
                val gen = sessions.generation
                shotAt = SystemClock.uptimeMillis()
                try {
                    // Svaret kommer på main, så overlays vises igen med det samme, også når [worker] er optaget.
                    asked = System.nanoTime()
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(shot: ScreenshotResult) {
                            Speed.add(t, Speed.Part.SHOT, System.nanoTime() - asked)
                            restore()
                            if (s != session || tok != capToken || gen != sessions.generation || currentWindow() == null) {
                                shot.hardwareBuffer.close(); fail(ERROR_WINDOW_CHANGED); main.post(frontCheck); return
                            }
                            if (runCatching { worker.execute { read(shot, gen) } }.isFailure) { runCatching { shot.hardwareBuffer.close() }; release() }
                        }
                        override fun onFailure(errorCode: Int) { restore(); failed(errorCode) }
                    })
                } catch (e: Exception) { Log.w(TAG, "screenshot threw", e); restore(); fail(-3) }
            }, if (views.isEmpty()) 0 else 80)
        }
    }

    /** Efter et stop tager [worker] ikke imod mere; det må ikke vælte processen. */
    private val onWorker = Executor { job -> runCatching { worker.execute(job) } }

    private fun onScreen(v: View, area: Rect): Boolean {
        val p = IntArray(2).also { v.getLocationOnScreen(it) }
        return Rect.intersects(area, Rect(p[0], p[1], p[0] + v.width, p[1] + v.height))
    }

    /** Seneste scanning gemmes til fejlsøgning: Android/data/dev.grumb13.soulshelper/files/scans/. Aldrig i release. */
    private val debuggableBuild by lazy { (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }
    private fun debugImagesOn() = debugImageAllowed(debuggableBuild, Log.isLoggable(TAG, Log.DEBUG))

    private fun saveDebug(px: Pixels, text: String) {
        if (!debugImagesOn()) return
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
        private val HERO_GUARD = Any()
        private val START = Any()
        private val AWAKE = Any()
        private val SHOT_HINT = Any()
        /** Så længe efter seneste tryk holdes skærmen tændt, mens et værktøj kører. */
        private const val AWAKE_MS = 600_000L
        /** Så længe vises Continue, efter at værktøjet er stoppet på boblen. */
        private const val UNDO_MS = 10_000L
        /** Så længe efter en pause starter værktøjet selv igen, når spillet er fremme. */
        private const val PAUSE_KEEP_MS = 1_800_000L
        /** Så længe ledes der efter pladen, før spilleren bliver spurgt, om den er åben. */
        private const val STILL_LOOKING_MS = 8_000L
        /** Så længe venter en start fra appen på, at spillet er åbnet. */
        private const val PENDING_MS = 120_000L
        /** Mindste tid mellem to skærmbilleder: 1 s på Android 11, derefter 333 ms. */
        private val SHOT_GAP_MS = if (Build.VERSION.SDK_INT >= 31) 335L else 1005L
        /** Så mange skærmbilleder (med [START_RETRY_MS] imellem) prøves, før start giver op. */
        private const val START_TRIES = 6
        private const val START_RETRY_MS = 350L   // over Androids grænse (ca. 3 billeder/s)
        private const val RETRY_MS = 350L
        /** Så længe ventes der på, at spillet er fremme igen efter ja til skærmoptagelse. */
        private const val HERO_BACK_MS = 4_000L
        /** Trykker spilleren hele tiden, bruges en aflæsning alligevel så længe efter det første. */
        private const val STARVED_MS = 1200L
        /** Efter en pause ventes der på, at brættet er fremme igen. */
        private const val RESUME_TRIES = 40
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
        /** Fra en rundes slutning til næste nedtælling går der mindst 8 s i spillet. */
        private const val PET_AWAY_MS = 4000L
        /** Så længe ledes der efter bingopladen. */
        private const val BINGO_WAIT_MS = 30_000L
        private const val CALIBRATION_MS = 1_100L
        /** Efter så mange "dækket"-aflæsninger i træk prøver vi at finde brættet igen. */
        private const val RECAL_AFTER = 3
        /** Genforsøg ved "for hurtigt" pr. skærmbillede, før det regnes som en fejl. */
        private const val MAX_SHOT_RETRIES = 4
        /** Vinduet skiftede eller kunne ikke læses lige før skærmbilledet. */
        private const val ERROR_WINDOW_CHANGED = -5

        @Volatile private var instance: HelperService? = null
        private data class Pending(val tool: ToolId, val at: Long, val surface: SessionController.Surface)
        private var pending: Pending? = null

        private fun setPending(t: ToolId, surface: SessionController.Surface = SessionController.Surface.UNKNOWN) {
            pending = Pending(t, SystemClock.uptimeMillis(), surface)
        }

        private fun clearPending(t: ToolId? = null) {
            if (t == null || pending?.tool == t) pending = null
        }

        private fun takePending(surface: SessionController.Surface): ToolId? {
            val p = pending ?: return null
            if (SystemClock.uptimeMillis() - p.at >= PENDING_MS) { pending = null; return null }
            // En start, der hører til den anden flade, ligger urørt til den flade kommer frem.
            if (p.surface != SessionController.Surface.UNKNOWN && p.surface != surface) return null
            pending = null
            return p.tool
        }

        /** Hele skærmens mål. En almindelig tjeneste som HeroCapture har ingen skærm at måle på. */
        fun screen(): Rect? = instance?.let { runCatching { it.wm.maximumWindowMetrics.bounds }.getOrNull() }

        /** Kører tjenesten faktisk? Android kan vise den som slået til, selv om den er død. */
        val connected get() = instance != null

        /** HeroConsentActivity åbnede faktisk (ikke blokeret af MIUI/ColorOS): annullér 4 s timeout. */
        fun heroConsentOpened(ask: Int) {
            instance?.takeIf { it.heroAsk && it.heroAskId == ask }?.main?.removeCallbacksAndMessages(HERO_GUARD)
        }

        /** Den aktuelle samtykke-anmodning, eller -1 hvis ingen er i gang. */
        fun heroAskIdCurrent(): Int = instance?.takeIf { it.heroAsk }?.heroAskId ?: -1

        /** Optagelsen kører. Er spillet ikke fremme igen inden længe, stoppes den. */
        fun heroAllowed(ask: Int) {
            val s = instance?.takeIf { it.heroAsk && it.heroAskId == ask } ?: return HeroCapture.stop()   // annulleret eller et andet værktøj er valgt imens
            val now = SystemClock.uptimeMillis()
            s.main.removeCallbacksAndMessages(HERO_GUARD)
            s.main.postAtTime({ s.heroWait(ask, now + HERO_BACK_MS) }, HERO_GUARD, now + 600)
        }

        /** Spilleren sagde nej, eller Android ville ikke starte optagelsen. Vises, når spillet er fremme igen. */
        fun heroRefused(ask: Int, title: String, sub: String?) {
            val s = instance ?: return
            if (!s.heroAsk || s.heroAskId != ask) return
            s.heroAsk = false
            s.main.post(s.frontCheck)
            // Bevar [ask] som nøgle: en ny anmodning eller et nyt værktøj skifter den og skjuler den gamle besked.
            s.main.postDelayed({ if (s.heroAskId == ask && !s.heroAsk && s.tool == null && s.shouldShow()) s.heroTrouble(title, sub) }, 700)
        }

        /** Android eller spilleren stoppede optagelsen. */
        fun heroStopped(ask: Int) { instance?.let { s -> s.main.post {
            if (!HeroCapture.running) {
                if (s.heroAsk && s.heroAskId == ask) { s.cancelHeroAsk(); s.refreshFrontState() }
                else if (s.tool == ToolId.HERO) s.onHeroStopped()
            }
        } } }

        /** Opdaterer straks om spillet/testbænken er i front. */
        fun refreshFront() { instance?.let { s -> s.main.post { s.refreshFrontState() } } }

        fun practiceGoalChanged() { instance?.let { s ->
            if (s.practice && s.tool == ToolId.LUCKY && s.grid != null) s.scheduleScan(0, reset = true)
        } }

        /** Appen beder om at starte et værktøj; det sker, når spillet er i front. */
        fun requestStart(t: ToolId, target: SessionController.Surface) {
            val s = instance
            if (s != null) {
                val here = s.sessions.surface
                val ready = if (target == SessionController.Surface.UNKNOWN) s.sessions.allowed(s.prefs.onlySouls)
                    else here == target && s.sessions.allowed(s.prefs.onlySouls)
                if (ready) s.startLater(t, 600, target) else setPending(t, target)
            } else setPending(t, target)
        }
    }
}
