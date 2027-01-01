package dev.grumb13.soulshelper.bubble

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import dev.grumb13.soulshelper.Prefs
import dev.grumb13.soulshelper.Speed
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Bingo
import dev.grumb13.soulshelper.game.BingoScanner
import dev.grumb13.soulshelper.game.BingoTracker
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.Calibration
import dev.grumb13.soulshelper.game.HeroTable
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicScanner
import dev.grumb13.soulshelper.game.MimicTracker
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.PetScanner
import dev.grumb13.soulshelper.game.PictureRoom
import dev.grumb13.soulshelper.game.SavedGrid
import dev.grumb13.soulshelper.game.ScanDecider
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftScanner
import dev.grumb13.soulshelper.game.SweetGiftTracker
import java.util.concurrent.Executor
import java.util.concurrent.Executors

internal val SCAN = Any()
internal val HERO_GUARD = Any()
internal val START = Any()
internal val SHOT_HINT = Any()
/** Så længe vises Continue, efter at værktøjet er stoppet på boblen. */
internal const val UNDO_MS = 10_000L
/** Mindste tid mellem to skærmbilleder: 1 s på Android 11, derefter 333 ms. */
private const val SHOT_GAP_R_MS = 1005L
private const val SHOT_GAP_S_MS = 335L
internal val SHOT_GAP_MS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SHOT_GAP_S_MS else SHOT_GAP_R_MS
internal const val RETRY_MS = 350L
/** Android tillader ét billede pr. 333 ms. */
internal const val PET_MS = 360L
/** Når intet haster: skærmbilleder mislykkes, eller runden er færdig (næste nedtælling varer ca. 3 s). */
internal const val PET_SLOW_MS = 800L
/** Ældre Android, når intet sker, og så længe efter et tryk, der stadig holdes øje. */
internal const val PET_QUIET_MS = 1500L
internal const val PET_AWAKE_MS = 2500L
/** Svarer Android ikke på et skærmbillede inden da, regnes det som en fejl. */
internal const val SHOT_TIMEOUT_MS = 6000L
/** Fra Android 14 kan spillets vindue tages alene, uden vores egne overlays. */
internal val ownWindowShots = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
/** Så længe ventes der på, at en runde starter. */
internal const val PET_WAIT_MS = 180_000L
/** Så længe ledes der efter bingopladen. */
internal const val BINGO_WAIT_MS = 30_000L
internal const val CALIBRATION_MS = 1_100L
/** Vinduet skiftede eller kunne ikke læses lige før skærmbilledet. */
internal const val ERROR_WINDOW_CHANGED = -5
internal const val SHEET_WIDTH_DP = 460
internal const val MAX_CAPTURE_FAILURES = 3
internal const val NEXT_SHOT_MIN_DELAY_MS = 20L
internal const val AREA_TOP_FRACTION = 0.2f
internal const val AREA_BOTTOM_FRACTION = 0.85f
internal const val SEARCH_EVERY_COVERED = 3
internal const val AREA_PADDING_SCALE = 1.2f
internal const val NANOS_PER_MILLI = 1_000_000
internal const val PERCENT = 100
/** Så længe ventes der på, at spillet er fremme igen efter ja til skærmoptagelse. */
private const val HERO_BACK_MS = 4_000L
private const val FRONT_CHECK_DELAY_MS = 300L
private const val HERO_REFUSED_HINT_MS = 700L
private const val HERO_BACK_POLL_MS = 600L
private const val REQUEST_START_DELAY_MS = 600L

/** Svaret i Find a Hero, da optagelsen sluttede: det kan vises igen uden en ny optagelse. */
internal class HeroAnswer(val state: HeroTracker.State, val table: HeroTable)

/**
 * Tilgængelighedstjenesten. Viser boblen, viften, arket og guidekortet som accessibility-overlays,
 * tager skærmbilleder af spillet og tegner forslag ovenpå.
 *
 * Den TRYKKER ALDRIG i spillet: config har ingen canPerformGestures, og koden kalder aldrig dispatchGesture.
 */
class HelperService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    internal lateinit var wm: WindowManager
    internal val hasWindows get() = ::wm.isInitialized
    internal val hasPrefs get() = ::prefs.isInitialized
    internal lateinit var prefs: Prefs
    internal val main = Handler(Looper.getMainLooper())
    internal val worker = Executors.newSingleThreadExecutor()
    /** Tunge beregninger (Magic Bingo, Mimic Capture) kører her, så skærmbilleder på [worker] ikke blokeres. */
    internal val solver = Executors.newSingleThreadExecutor()
    /** Debug-billedet (PNG, et par hundrede ms) skrives her, så det ikke forsinker næste scanning på [worker]. */
    internal val saver = Executors.newSingleThreadExecutor()

    internal var bubble: BubbleView? = null
    internal lateinit var bubbleLp: WindowManager.LayoutParams
    internal var marks: MarkView? = null
    internal var hint: HintCard? = null
    internal lateinit var hintLp: WindowManager.LayoutParams
    internal val gameCollage = CollageTool(this)
    internal val practiceCollage = CollageTool(this, practice = true)
    internal var collage = gameCollage
    internal var layer: BackHost? = null   // vifte, ark eller guidekort (ét ad gangen)
    internal var snapAnim: ValueAnimator? = null
    internal var screenSize = 0 to 0       // målene, overlays er lagt efter

    internal var asleep = false            // skærmen er slukket eller låst
    /** Det, et værktøj har husket i runden, og som ikke kan aflæses igen. */
    internal var kept: Any? = null
    // [kept] er kun til kortets Continue-knap; en start fra viften er en frisk start
    internal var stoppedByHand = false
    internal var heroLast: HeroTracker.State? = null
    internal var heroTable: HeroTable? = null
    internal var heroOld = false           // et gemt svar vises, uden at værktøjet kører
    internal var heroAsk = false           // der er spurgt om skærmoptagelse til Find a Hero, og svaret gælder stadig
    internal var heroAskId = 0             // generationsnøgle: et sent svar fra en gammel dialog må ikke gælde
    internal val sessions by lazy { SessionController(Prefs.SOULS_PACKAGE, packageName) }
    internal var toolSurface = SessionController.Surface.UNKNOWN   // fladen værktøjet kører på
    internal var practice = false          // værktøjet kører i øvelsen: må ikke læse/skrive spillets kalibrering

    @Volatile internal var tool: ToolId? = null      // kørende værktøj
    internal var grid: BoardGrid? = null
    internal var pets: PetMemory? = null   // Pet Memory: det, der er husket i denne kørsel (kun main)
    internal var petAt: PetScanner.Found? = null
    internal var petCovered = 0            // aflæsninger i træk, hvor kortene ikke kunne ses
    internal var petTouchAt = 0L           // seneste tryk i spillet
    internal var petSeenAt = 0L            // hvornår kortene sidst blev set; overlever en pause
    internal var petGiveUpAt = 0L
    internal var petShown: Any? = null     // det, der vises nu, så intet tegnes om uden grund
    internal var bingo: BingoTracker? = null   // Magic Bingo: pladen i denne kørsel (kun main)
    internal val calibration = Calibration()   // fælles: der kører kun ét værktøj ad gangen
    internal var saved: SavedGrid? = null      // værktøjets gemte kalibrering, læst ved start
    internal var bingoAt: BingoScanner.Found? = null
    internal var bingoCovered = 0
    internal var bingoTouchAt = 0L
    internal var bingoGiveUpAt = 0L
    internal var bingoShown: Any? = null
    @Volatile internal var bingoRun = 0              // stiger for hver beregning, så den forrige stopper
    @Volatile internal var bingoAsked = -1           // pladen, der sidst er regnet på
    internal var bingoAdvice: Bingo.Advice? = null
    internal var bingoFailed = false       // for lidt hukommelse til netop denne plade: prøves ikke igen
    internal var mimic: MimicTracker? = null   // Mimic Capture: pladen i denne kørsel (kun main)
    internal var mimicAt: MimicScanner.Found? = null
    internal var mimicCovered = 0
    internal var mimicTouchAt = 0L
    internal var mimicGiveUpAt = 0L
    internal var mimicShown: Any? = null
    @Volatile internal var mimicAsked: MimicTracker.State? = null   // stillingen, der sidst er regnet på
    internal var mimicAdvice: Mimic.Advice? = null
    internal var mimicFailed = false
    internal var sweet: SweetGiftTracker? = null   // Sweet Gift: runden i denne kørsel (kun main)
    internal var sweetAt: SweetGiftScanner.Found? = null
    internal var sweetLast: SweetGift.Board? = null    // seneste billede; et nyt bræt skal ses to gange i træk
    internal var sweetLastAt: List<Int>? = null        // hvor præmierne lå i seneste billede
    internal var sweetRuns = 0
    internal var sweetSettling = false
    internal var sweetBase: SweetGift.Board? = null    // brættet, planen gælder for (uden ugemte bytter)
    internal var sweetLeft = 0
    internal var sweetPlan: SweetGift.Plan? = null
    internal var sweetMissed = 0
    internal var sweetTouchAt = 0L
    internal var sweetGiveUpAt = 0L
    internal var sweetShown: Any? = null
    /** Et skærmbillede er på vej (kun main). Frigives kun af den optagelse, der satte det ([capToken]). */
    internal var busy = false
    @Volatile internal var capToken = 0
    internal var shotAt = 0L               // hvornår seneste skærmbillede blev bestilt
    /** Beslutningslogikken bag [onReading] (ren Kotlin, testbar på JVM'en). Kun main-tråden. */
    internal var decider: ScanDecider? = null
    internal var touchAt = 0L              // tidspunkt for seneste tryk (til måling af svartid; nulstilles ved visning)
    internal var failures = 0              // mislykkede skærmbilleder i træk
    internal var touchEpoch = 0            // stiger ved hvert tryk i spillet (kun main)
    /** Sidst gemte debug-aflæsning (kun worker-tråden). */
    internal var savedKey: String? = null
    @Volatile internal var session = 0     // stiger ved hver start/stop, så gamle svar ignoreres

    override fun onServiceConnected() {
        wm = getSystemService(WindowManager::class.java)
        prefs = Prefs(this)
        Speed.on = packageName.endsWith(".rust")
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        instance = this
        asleep = isAsleep()
        addOverlays()
        if (!screenRegistered) {
            val f = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, f)
            screenRegistered = true
        }
        refreshVisibility()
        // Tjenesten kan starte, mens spillet allerede er åbent (slået til, genstartet af Android,
        // app opdateret). Så kommer der ingen vinduesskift-hændelse: læs tilstanden selv.
        main.postDelayed(frontCheck, FRONT_CHECK_DELAY_MS)
        Log.i(TAG, "service connected")
    }

    internal var screenRegistered = false
    internal val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == Intent.ACTION_SCREEN_OFF) onSleep()
            // frontCheck ser selv, om der stadig er låst
            else { main.removeCallbacks(frontCheck); main.postDelayed(frontCheck, FRONT_CHECK_DELAY_MS) }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean { tearDown(); return super.onUnbind(intent) }

    override fun onDestroy() {
        tearDown()
        worker.shutdownNow(); solver.shutdownNow(); saver.shutdown()
        gameCollage.destroy(); practiceCollage.destroy()
        super.onDestroy()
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
            showHint(
                "err",
                "Find a Hero",
                "The screen changed size",
                "Screen recording has to start again",
                action = "Start again"
            ) {
                startTool(t)
            }
        } else {
            snapToEdge(false)
            if (t != null) { val mem = memory(); stopTool(); kept = mem; startTool(t) }
        }
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (!::prefs.isInitialized || !prefs.bubbleOn) return   // slået fra: læs ikke vindueslisten
        val type = e?.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            return
        // Saml hurtige vinduesskift og læs så den faktiske tilstand.
        main.removeCallbacks(frontCheck)
        if (tool != null || busy || HeroCapture.running) refreshFrontState() else main.post(frontCheck)
    }

    internal val frontCheck = Runnable { refreshFrontState() }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            "bubble_on", "only_souls" -> showingChanged()
            "bubble_size" -> { bubble?.discPx = dp(prefs.bubbleDp.toFloat()); snapToEdge(false) }
            "idle_alpha" -> applyAlpha()
            "hint_bottom" -> placeHint()
            // Mål skiftet (80 %/fuld) mens værktøjet kører: regn om med det samme.
            "lucky_full" -> if (tool != null && grid != null) scheduleScan(0, reset = true)
            "bingo_four" -> bingoGoalChanged()
            "sweet_gold" -> sweetGoalChanged()
        }
    }

    private fun showingChanged() {
        if (!shouldShow()) { stopTool(); closeLayer() }
        refreshVisibility()
        main.removeCallbacks(frontCheck)
        main.post(frontCheck)
    }

    /** Android mangler hukommelse: slip det, der hurtigt kan hentes igen. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (tool != ToolId.LUCKY) tableCache = null
        if (tool == null) runOnWorker { room.clear() }
        gameCollage.trim(); practiceCollage.trim()
    }

    internal var waitFrom = 0L             // første tryk, der ikke er fulgt af en brugt aflæsning; 0: intet venter

    internal var heroBubbleY = -1          // boblens plads, før den blev flyttet væk fra kortene
    internal var heroSeenAt = 0L           // seneste nyt fra optagelsen

    internal var tableFailed = -1          // kørslen, hvor tabellen ikke kunne indlæses (kun worker-tråden)
    @Volatile internal var tableCache: dev.grumb13.soulshelper.game.LuckyTable? = null

    internal val room = PictureRoom()      // kun worker-tråden

    internal var copyFrom = 0L             // hvornår kopieringen begyndte (kun worker-tråden, til Speed)

    /** Efter et stop tager [worker] ikke imod mere; det må ikke vælte processen. */
    internal val onWorker = Executor { job -> runCatching { worker.execute(job) } }

    /** Seneste scanning gemmes til fejlsøgning: Android/data/dev.grumb13.soulshelper/files/scans/. Aldrig i release. */
    internal val debuggableBuild by lazy { (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }

    internal var lastSave = 0L

    companion object {
        const val TAG = "SoulsHelper"

        @Volatile internal var instance: HelperService? = null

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
            // annulleret eller et andet værktøj er valgt imens
            val s = instance?.takeIf { it.heroAsk && it.heroAskId == ask } ?: return HeroCapture.stop()
            val now = SystemClock.uptimeMillis()
            s.main.removeCallbacksAndMessages(HERO_GUARD)
            s.main.postAtTime({ s.heroWait(ask, now + HERO_BACK_MS) }, HERO_GUARD, now + HERO_BACK_POLL_MS)
        }

        /** Spilleren sagde nej, eller Android ville ikke starte optagelsen. Vises, når spillet er fremme igen. */
        fun heroRefused(ask: Int, title: String, sub: String?) {
            val s = instance ?: return
            if (!s.heroAsk || s.heroAskId != ask) return
            s.heroAsk = false
            s.main.post(s.frontCheck)
            // Bevar [ask] som nøgle: en ny anmodning eller et nyt værktøj skifter den og skjuler den gamle besked.
            s.main.postDelayed({
                val current = s.heroAskId == ask && !s.heroAsk
                if (current && s.tool == null && s.shouldShow()) s.heroTrouble(title, sub)
            }, HERO_REFUSED_HINT_MS)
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
                if (ready) s.startLater(t, REQUEST_START_DELAY_MS, target) else PendingStart.set(t, target)
            } else PendingStart.set(t, target)
        }
    }
}
