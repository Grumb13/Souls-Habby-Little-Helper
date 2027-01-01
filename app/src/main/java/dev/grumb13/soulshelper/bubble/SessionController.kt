package dev.grumb13.soulshelper.bubble

/**
 * Holder styr på hvilken flade der faktisk er i front, og hvilket vindue et værktøj må læse fra.
 * Ren Kotlin uden Android-afhængigheder, så reglerne kan testes på JVM'en.
 *
 * Övelse (testbænken), Souls og andre apps er tre forskellige tilstande — ikke en boolsk "i spillet".
 * Pause-pladserne er også adskilt, så en pause fra det rigtige spil ikke kan genoptages i øvelsen.
 */
class SessionController(private val soulsPackage: String, private val ownPackage: String) {
    enum class Surface { PRACTICE, SOULS, OTHER, UNKNOWN }

    data class Window(val id: Int, val packageName: String)

    data class Paused(val tool: String, val at: Long, val memory: Any?)

    data class Observation(
        val previous: Surface,
        val surface: Surface,
        val window: Window?,
        val changed: Boolean,
        val targetChanged: Boolean,
    )

    var surface: Surface = Surface.UNKNOWN
        private set
    var window: Window? = null
        private set
    var captureTarget: Window? = null
        private set
    var captureSurface: Surface = Surface.UNKNOWN
        private set

    /** Stiger ved enhver ændring af flade/vindue eller når mål-validiteten ophæves. */
    @Volatile var generation: Int = 0
        private set

    private var realPaused: Paused? = null
    private var practicePaused: Paused? = null

    fun observe(windowId: Int, packageName: String?, practiceVisible: Boolean): Observation {
        val previous = surface
        val previousWindow = window
        val nextSurface = classify(windowId, packageName, practiceVisible)
        val nextWindow = if (nextSurface == Surface.UNKNOWN) null else Window(windowId, packageName!!)
        val targetChanged = nextSurface != previous || nextWindow != previousWindow
        surface = nextSurface
        window = nextWindow
        if (targetChanged) {
            clearCapture()
        }
        return Observation(previous, nextSurface, nextWindow, nextSurface != previous, targetChanged)
    }

    fun classify(windowId: Int, packageName: String?, practiceVisible: Boolean): Surface = when {
        windowId < 0 || packageName.isNullOrBlank() -> Surface.UNKNOWN
        practiceVisible && packageName == ownPackage -> Surface.PRACTICE
        packageName == soulsPackage -> Surface.SOULS
        else -> Surface.OTHER
    }

    /**
     * Ingen app har fokus lige nu. Kun det vindue, vi allerede kender, og som stadig ligger øverst, må bruges —
     * aldrig en anden app, og aldrig når et fremmed vindue (notifikationer, låseskærm, tastatur) har fokus.
     */
    fun stillInFront(topAppWindowId: Int, foreignFocus: Boolean): Boolean = !foreignFocus && window?.id == topAppWindowId

    /** Må boblen og et værktøj bruges på denne flade? Øvelsen er altid tilladt; andre apps kun når man selv har valgt det. */
    fun allowed(onlySouls: Boolean, surface: Surface = this.surface): Boolean = when (surface) {
        Surface.PRACTICE, Surface.SOULS -> true
        Surface.OTHER -> !onlySouls
        Surface.UNKNOWN -> false
    }

    // ------------------------------------------------------------------ pause (adskilt pr. flade)

    fun pause(slot: Surface, paused: Paused) {
        when (slot) {
            Surface.PRACTICE -> practicePaused = paused
            Surface.SOULS -> realPaused = paused
            Surface.OTHER, Surface.UNKNOWN -> Unit
        }
    }

    fun takePaused(slot: Surface, now: Long, keepMs: Long): Paused? {
        val p = when (slot) {
            Surface.PRACTICE -> practicePaused
            Surface.SOULS -> realPaused
            Surface.OTHER, Surface.UNKNOWN -> null
        } ?: return null
        clearPaused(slot)
        if (now - p.at >= keepMs) return null
        return p
    }

    fun clearPaused(slot: Surface) {
        when (slot) {
            Surface.PRACTICE -> practicePaused = null
            Surface.SOULS -> realPaused = null
            Surface.OTHER, Surface.UNKNOWN -> Unit
        }
    }

    /** Glem en pause, der hører til et bestemt værktøj (fx når collagen er gemt). */
    fun forgetPaused(tool: String, practice: Boolean) {
        if (practice) { if (practicePaused?.tool == tool) practicePaused = null }
        else if (realPaused?.tool == tool) realPaused = null
    }

    fun clearAllPaused() {
        realPaused = null
        practicePaused = null
    }

    // ------------------------------------------------------------------ skærmbilledets identitet

    /** Fastlåser det vindue, værktøjet må læse fra. False: ukendt flade, intet må læses. */
    fun beginCapture(onlySouls: Boolean = true): Boolean {
        val w = window
        if (!allowed(onlySouls, surface) || w == null) {
            clearCapture()
            return false
        }
        captureTarget = w
        captureSurface = surface
        return true
    }

    /**
     * Kontrolleres lige før et skærmbillede tages. Ethvert ukendt eller ændret vindue afvises.
     * Kan vinduet bare ikke læses lige nu (fx midt i en animation), afvises kun dette ene billede.
     * Er det et andet vindue, ryddes målet, til fladen er læst igen (se [restoreCapture]).
     */
    fun verifyCapture(windowId: Int, packageName: String?, practiceVisible: Boolean, onlySouls: Boolean): Boolean {
        val target = captureTarget ?: return false
        val actual = classify(windowId, packageName, practiceVisible)
        if (actual == Surface.UNKNOWN) return false
        val ok = actual == captureSurface &&
            allowed(onlySouls, actual) &&
            target.id == windowId &&
            target.packageName == packageName
        if (!ok) clearCapture()
        return ok
    }

    /**
     * Fronten er læst igen uden ændring, men et enkelt skævt opslag havde ryddet målet: lås det samme vindue igen.
     * Ellers ville et kørende værktøj få nej til alle billeder, til det blev startet forfra.
     */
    fun restoreCapture(toolSurface: Surface, onlySouls: Boolean) {
        if (captureTarget == null && surface == toolSurface) beginCapture(onlySouls)
    }

    fun clearCapture() {
        captureTarget = null
        captureSurface = Surface.UNKNOWN
        generation++
    }
}

/** Debug-billeder (PNG af skærmen) må kun skrives i en debug-build og kun når logtaggen selv er slået til. */
fun debugImageAllowed(debuggable: Boolean, loggable: Boolean): Boolean = debuggable && loggable
