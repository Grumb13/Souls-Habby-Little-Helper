package dev.grumb13.soulshelper.bubble

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import dev.grumb13.soulshelper.Ui.dp

// Tjenestens vinduer over spillet: mål, overlays og laget med vifte, ark eller guidekort.

/** Genbrugelig WRAP_CONTENT-værdi til layoutparametre. */
private const val WRAP = -2
private const val BUBBLE_START_SCREEN_DIVISOR = 3
private const val SHEET_SIDE_MARGIN_DP = 24
private const val SHEET_BOTTOM_MARGIN_DP = 12
private const val SCRIM_FADE_MS = 160L
private const val SHEET_SLIDE_DP = 24f
private const val SHEET_SLIDE_MS = 260L
private const val SHEET_SLIDE_DECELERATE = 2f

internal fun HelperService.overlayLp(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
    w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
    flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    PixelFormat.TRANSLUCENT,
).apply {
    gravity = Gravity.TOP or Gravity.START
    fitInsetsTypes = 0
    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
}

internal val HelperService.screenW get() = wm.currentWindowMetrics.bounds.width()

internal val HelperService.screenH get() = wm.currentWindowMetrics.bounds.height()

internal val HelperService.insets get() = wm.currentWindowMetrics.windowInsets.getInsets(
    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
)

/** Android kan sige nej til et vindue, mens tjenesten er ved at blive lukket; det må ikke vælte appen. */
internal fun HelperService.put(v: View, lp: WindowManager.LayoutParams) = runCatching {
    wm.addView(v, lp)
}.onFailure { Log.w(HelperService.TAG, "overlay", it) }.isSuccess

@SuppressLint("ClickableViewAccessibility")
internal fun HelperService.addOverlays() {
    removeOverlays()                  // Android kan forbinde tjenesten igen uden at have lukket den
    screenSize = screenW to screenH
    val mv = MarkView(this)
    if (!put(
        mv,
        overlayLp(
            -1,
            -1,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        )
    )) return
    marks = mv

    val hc = HintCard(this).apply { visibility = View.GONE }
    hintLp = overlayLp(
        -1,
        WRAP,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
    )
    hint = hc
    placeHint()
    if (!put(hc, hintLp)) hint = null
    gameCollage.attach(); practiceCollage.attach() // under boblen, som altid skal kunne rammes

    val bv = BubbleView(this).apply { discPx = dp(prefs.bubbleDp.toFloat()) }
    bubbleLp = overlayLp(WRAP, WRAP, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
    val size = (bv.discPx + 2 * bv.pad).toInt()
    // Kun siden og højden er gemt: skærmen kan have andre mål end sidst (foldet, drejet).
    bubbleLp.x = edgeX(savedRight(), size, bv.pad)
    bubbleLp.y = clampY(if (prefs.bubbleY >= 0) prefs.bubbleY else screenH / BUBBLE_START_SCREEN_DIVISOR, size)
    bv.setOnTouchListener(BubbleTouch(this))
    bv.setOnClickListener { onBubbleTap() }   // kun skærmlæsere: BubbleTouch tager alle almindelige tryk
    if (put(bv, bubbleLp)) bubble = bv
    applyAlpha()
}

internal fun HelperService.removeOverlays() {
    listOfNotNull(layer, bubble, marks, hint).forEach { v -> runCatching { wm.removeView(v) } }
    gameCollage.detach(); practiceCollage.detach()
    layer = null; bubble = null; marks = null; hint = null
}

/**
 * Laget tager fokus, så Tilbage lukker det i stedet for at ramme spillet. Spillets vindue er så ikke
 * "aktivt", men [gameWindow] falder tilbage til det øverste app-vindue, så værktøj og lag bliver stående.
 */
internal fun HelperService.showLayer(v: View, onBack: () -> Unit = { closeLayer() }) {
    closeLayer()
    val host =
        BackHost(this, v, marks?.rootWindowInsets?.isVisible(WindowInsets.Type.statusBars()) == false, onBack)
    if (runCatching {
        wm.addView(host, overlayLp(-1, -1, WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM))
    }.onFailure { Log.w(HelperService.TAG, "layer", it) }.isFailure) return
    layer = host
    bubble?.visibility = View.GONE
    collage.refresh()
}

internal fun HelperService.closeLayer() {
    val gone = layer?.content
    layer?.let { runCatching { wm.removeView(it) } }
    layer = null
    gone?.let { gameCollage.closed(it); practiceCollage.closed(it) }
    if (shouldShow()) bubble?.visibility = View.VISIBLE
    if (tool == null && bubble?.mode == BubbleView.Mode.OPEN) setMode(BubbleView.Mode.IDLE)
    collage.refresh()
}

/** Fælles ramme for ark og guidekort: mørk baggrund, tryk udenfor lukker. */
internal fun HelperService.scrim(card: View, gravity: Int, widthDp: Int): FrameLayout = FrameLayout(this).apply {
    setBackgroundColor(0x8C05050F.toInt())
    setOnClickListener { closeLayer() }
    card.isClickable = true
    val w = minOf(screenW - dp(SHEET_SIDE_MARGIN_DP), dp(widthDp))
    addView(card, FrameLayout.LayoutParams(w, WRAP, gravity).apply {
        if (gravity and Gravity.BOTTOM == Gravity.BOTTOM) bottomMargin = insets.bottom + dp(SHEET_BOTTOM_MARGIN_DP)
    })
    alpha = 0f; animate().alpha(1f).setDuration(SCRIM_FADE_MS).start()
    card.translationY = dp(SHEET_SLIDE_DP)
    card.animate().translationY(0f).setDuration(SHEET_SLIDE_MS)
        .setInterpolator(DecelerateInterpolator(SHEET_SLIDE_DECELERATE)).start()
}

/** En ulæselig rod giver aldrig tilladelse til at læse skærmen. */
internal fun HelperService.packageOf(w: AccessibilityWindowInfo): String? = runCatching {
    val root = w.root ?: return@runCatching null
    try { root.packageName?.toString() } finally {
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) root.recycle()
    }
}.getOrNull()

internal fun HelperService.gameWindow(): AccessibilityWindowInfo? = runCatching {
    val all = windows
    val apps = all.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }
    apps.firstOrNull { it.isActive } ?: apps.singleOrNull { it.isFocused } ?: run {
        // Vores eget lag har fokus, eller det er lige lukket, og Android har ikke givet spillet fokus tilbage
        // endnu.
        val foreign = all.any {
            (it.isActive || it.isFocused) && it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
        }
        apps.firstOrNull()?.takeIf { sessions.stillInFront(it.id, foreign) }
    }
}.getOrNull()
