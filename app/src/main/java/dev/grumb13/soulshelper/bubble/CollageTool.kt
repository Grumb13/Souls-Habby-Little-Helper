package dev.grumb13.soulshelper.bubble

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.Prefs
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.CollageStore
import dev.grumb13.soulshelper.collage.SessionGuard
import dev.grumb13.soulshelper.collage.Slot
import java.util.concurrent.Executors

/** Mål og farver i værktøjets bjælke, ark og knapper. */
internal const val COLLAGE_WRAP = -2
internal const val SMALL_GAP_DP = 4
internal const val THUMB_CACHE_INITIAL = 16
internal const val THUMB_CACHE_LOAD = 0.75f
internal const val BAR_RADIUS_DP = 20f
internal const val BAR_PADDING_DP = 10
internal const val BAR_EDGE_GAP_DP = 20
internal const val BAR_MAX_WIDTH_DP = 440
internal const val BAR_BOTTOM_GAP_DP = 16
internal const val BAR_TOP_GAP_DP = 10
internal const val BAR_LABEL_TEXT_SP = 10f
internal const val BAR_LABEL_SPACING = 0.09f
internal const val BAR_TITLE_TEXT_SP = 15f
internal const val BAR_SUB_TEXT_SP = 11.5f
internal const val ROTATE_HALF_TURN_DEG = 180f
internal const val DISABLED_ALPHA = 0.3f
internal const val CAMERA_BUTTON_RADIUS_DP = 27f
internal const val CAMERA_BUTTON_DP = 54
internal const val CAMERA_ICON_DP = 26
/** Lys kant om kameraet (0x99FFFFFF som negativ Int). */
internal const val CAMERA_OUTLINE = -0x66000001
internal const val CAMERA_OUTLINE_DP = 1.5f
internal const val STRIP_CELL_WIDTH_DP = 20
internal const val STRIP_CELL_HEIGHT_DP = 8
internal const val STRIP_TEXT_SP = 11f
internal const val BUTTONS_TOP_PADDING_DP = 9
internal const val FLY_END_SCALE = 0.08f
internal const val FLY_END_ALPHA = 0.4f
internal const val FLY_DURATION_MS = 380L
internal const val COLLAGE_SHEET_RADIUS_DP = 26f
internal const val COLLAGE_SHEET_PADDING_H_DP = 14
internal const val COLLAGE_SHEET_PADDING_TOP_DP = 10
internal const val SHEET_MAX_WIDTH_DP = 460
internal const val SHEET_INNER_PADDING_DP = 28
internal const val COLLAGE_GRABBER_COLOR = 0x33FFFFFF
internal const val COLLAGE_GRABBER_RADIUS_DP = 2f
internal const val COLLAGE_GRABBER_WIDTH_DP = 36
internal const val COLLAGE_GRABBER_HEIGHT_DP = 4
internal const val COLLAGE_GRABBER_BOTTOM_GAP_DP = 10
internal const val HEADER_BOTTOM_PADDING_DP = 8
internal const val HEADER_ICON_TILE_DP = 34
internal const val HEADER_ICON_TILE_RADIUS = 11f
internal const val HEADER_TITLE_TEXT_SP = 15f
internal const val HEADER_SUB_TEXT_SP = 11.5f
internal const val HEADER_ICON_GAP_DP = 10
internal const val SCROLL_MIN_HEIGHT_DP = 80
internal const val SHEET_RESERVED_HEIGHT_DP = 130
internal const val ACTIONS_TOP_GAP_DP = 12
internal const val ROOM_MARGIN_DP = 24
internal const val SEGMENT_MIN_WIDTH_DP = 36
internal const val SKETCH_HEIGHT_DP = 150
internal const val SKETCH_TOP_GAP_DP = 12
internal const val SKETCH_CAPTION_TEXT_SP = 11.5f
internal const val SKETCH_CAPTION_TOP_PADDING_DP = 6
internal const val GRID_GAP_DP = 6
internal const val GRID_LABEL_HEIGHT_DP = 34
internal const val GRID_TEAM_GAP_DP = 10
internal const val GRID_RESERVED_HEIGHT_DP = 186
internal const val SLOT_MAX_WIDTH_DP = 110
internal const val SLOT_MIN_WIDTH_DP = 36
internal const val GRID_TEAM_TEXT_SP = 11f
internal const val TEAM_BG = 0x0AFFFFFF
internal const val TEAM_RADIUS_DP = 9f
internal const val TEAM_STROKE_SELECTED_DP = 2f
internal const val SLOT_EDGE_DEFAULT = 0x14FFFFFF
internal const val SLOT_BG = 0x08FFFFFF
internal const val SLOT_RADIUS_DP = 10f
internal const val SLOT_STROKE_IDLE_DP = 1f
internal const val SLOT_STROKE_ACTIVE_DP = 2f
internal const val PLUS_ICON_DP = 18
internal const val SLOT_PAGE_TEXT_SP = 10f
internal const val PICTURE_RESERVED_HEIGHT_DP = 150
internal const val PREVIEW_MAX_HEIGHT_DP = 310
internal const val PREVIEW_HEIGHT_DIVISOR = 5
internal const val PREVIEW_BOTTOM_GAP_DP = 10
internal const val CROP_TOP_PADDING_DP = 4
internal const val CROP_BOTTOM_PADDING_DP = 8
internal const val CROP_LABEL_TEXT_SP = 12f
internal const val CROP_LABEL_WIDTH_DP = 52
internal const val CROP_MAX_PERCENT = 45
internal const val SEEK_ROW_HEIGHT_DP = 44
internal const val CHOICE_MIN_HEIGHT_DP = 76
internal const val CHOICE_PADDING_H_DP = 14
internal const val CHOICE_PADDING_V_DP = 12
internal const val CHOICE_RADIUS_DP = 18f
internal const val CHOICE_OUTLINE = 0x24FFFFFF
internal const val RIPPLE_COLOR = 0x33FFFFFF
internal const val CHOICE_ICON_TILE_DP = 48
internal const val CHOICE_ICON_TILE_RADIUS = 14f
internal const val CHOICE_TITLE_TEXT_SP = 15f
internal const val CHOICE_SUB_TEXT_SP = 12f
internal const val CHOICE_ICON_GAP_DP = 12
internal const val CHOICE_BOTTOM_GAP_DP = 8
internal const val NOTE_MIN_HEIGHT_DP = 44
internal const val NOTE_PADDING_START_DP = 12
internal const val NOTE_PADDING_END_DP = 4
internal const val NOTE_BG = 0x0AFFFFFF
internal const val NOTE_RADIUS_DP = 12f
internal const val NOTE_TEXT_SP = 12f
internal const val NOTE_TEXT_VERTICAL_PADDING_DP = 8
internal const val NOTE_ACTION_TEXT_SP = 12.5f
internal const val NOTE_ACTION_PADDING_DP = 12
internal const val NOTE_TOP_GAP_DP = 8
internal const val BUTTON_MIN_HEIGHT_DP = 44
internal const val BUTTON_PADDING_DP = 4
internal const val BUTTON_DISABLED_ALPHA = 0.4f
internal const val BUTTON_WIDE_TEXT_CHARS = 13
internal const val BUTTON_WIDE_WEIGHT = 1.4f
internal const val BUTTON_GAP_DP = 6
internal const val ROUND_BG = 0x12FFFFFF
internal const val ROUND_RADIUS_DP = 17f
internal const val ROUND_SIZE_DP = 34
internal const val ROUND_ICON_DP = 18
internal const val ROUND_ICON_SIZE_DP = 18
internal const val ROUND_TOUCH_DP = 44

/**
 * Screenshot: ét billede eller en holdcollage. Her er bjælken med kameraet, og arkene (startvalg, opsætning, billeder,
 * færdig collage). Spilleren skifter selv side i spillet. Vinduer, optagelse og værktøjets start og stop ligger i
 * [HelperService]; alt her kører på main, undtagen filerne ([io]).
 */
class CollageTool(internal val svc: HelperService, internal val practice: Boolean = false) {
    internal enum class Page { START, SETUP, PICTURES, PICTURE, COLLAGE }

    internal val main = Handler(Looper.getMainLooper())
    internal val io = Executors.newSingleThreadExecutor()
    internal val store by lazy { CollageStore(svc, practice) }
    internal val prefs by lazy { Prefs(svc, practice) }
    internal val state by lazy { CollageState.decode(prefs.collageState) { store.exists(it) }.also { clean(it) } }
    internal val thumbs = LinkedHashMap<Long, Bitmap>(THUMB_CACHE_INITIAL, THUMB_CACHE_LOAD, true)
    internal val loading = HashSet<Long>()
    internal val sessions = SessionGuard()             // et sent svar fra et gammelt forløb rører ikke det nye
    // billedfelterne på billedsiden, så en færdig miniature ikke tegner hele arket om
    internal val slotImages = HashMap<Slot, ImageView>()
    internal var pictureView: ImageView? = null
    internal var pictureSlot: Slot? = null
    internal var preview: CollagePreview? = null
    internal var confirmStartOver = false

    internal var bar: LinearLayout? = null
    internal var picturesButton: View? = null         // hertil flyver et nyt billede
    internal lateinit var barLp: WindowManager.LayoutParams
    internal var fly: View? = null
    internal var host: FrameLayout? = null            // arkets ramme; svævende billeder under et træk ligger også her
    internal var sheet: LinearLayout? = null
    internal var page = Page.SETUP
    internal var sel: Slot? = null
    internal var selTeam: Int? = null
    internal var moving: Slot? = null
    internal var cropPage = 0
    internal var dragging = false
    internal var pending = 0L                         // billedet, der er ved at blive gemt
    internal var saving = false
    private var running = false                       // startet og ikke stoppet siden
    internal var problem: Pair<String, String>? = null
    internal var shared = false                       // delemenuen er åben: vis collagen igen bagefter
    internal val exported = HashMap<String, List<Uri>>()   // det, der ligger i Galleri, så Del og Gem ikke giver to ens

    val taken get() = state.taken

    // ------------------------------------------------------------------ kaldes af tjenesten

    fun attach() {
        bar = Ui.vertical(svc).apply {
            background = Ui.rounded(svc, Ui.PANEL, BAR_RADIUS_DP, Ui.LINE)
            setPadding(dp(BAR_PADDING_DP), dp(BAR_PADDING_DP), dp(BAR_PADDING_DP), dp(BAR_PADDING_DP))
            visibility = View.GONE
        }
        barLp = svc.overlayLp(
            -1,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )
        if (!svc.put(bar!!, barLp)) bar = null
    }

    fun detach() {
        sessions.next(); pending = 0; confirmStartOver = false
        thumbs.clear(); picturesButton = null
        PracticePanel.forTool(ToolId.COLLAGE)?.visibility = View.VISIBLE; land()
        bar?.let { runCatching { svc.wm.removeView(it) } }; bar = null; running = false
        dropSheet()
    }

    /** Laget [v] er lukket. Var det vores ark, slippes dets visninger; forløbet og billederne røres ikke. */
    fun closed(v: View) { if (v === host) dropSheet() }

    private fun dropSheet() {
        host = null; sheet = null; dragging = false
        slotImages.clear(); pictureView = null; pictureSlot = null; preview = null
    }

    /** Android mangler hukommelse: de små billeder kan hentes igen. */
    fun trim() { if (!svc.collageOpen(host)) thumbs.clear() }

    fun destroy() { sessions.next(); io.shutdown() } // en collage på vej til Galleri må gøres færdig

    /** Det, der skal skjules på ældre Android, mens skærmbilledet tages. */
    val overlay: View? get() = bar

    fun openStart() { forget(); open(Page.START) }
    fun openSetup() { forget(); open(Page.SETUP) }

    /** Værktøjet kører nu (også igen efter en pause): vis bjælken. */
    fun started() {
        running = true; problem = null; confirmStartOver = false
        if (shared && taken > 0) { shared = false; open(Page.COLLAGE) } else { shared = false; refresh() }
    }

    /** Et værktøj er stoppet. Kun en collage, der har kørt, har et forløb at afslutte og filer at rydde op i. */
    fun toolStopped() { if (running || pending != 0L) stopped() else refresh() }

    fun stopped() {
        running = false
        // [saving] bliver stående: filen skrives færdig, og svaret rydder op (se [export]).
        sessions.next(); pending = 0; confirmStartOver = false
        state.cancelRetake(); problem = null; land()
        if (!svc.collageOpen(host)) thumbs.clear()
        refresh(); clean(state)
    }

    /** Bjælken ses kun, når værktøjet kører, og intet ark ligger over spillet. */
    fun refresh() {
        val b = bar ?: return
        val shown = svc.collageBar() && practice == (svc.sessions.surface == SessionController.Surface.PRACTICE)
        // Øvelsesvejledningen må ikke ende på holdbillederne. Vis i stedet status i kamerabjælken.
        PracticePanel.forTool(ToolId.COLLAGE)?.visibility = if (shown) View.GONE else View.VISIBLE
        if (!shown) { b.visibility = View.GONE; return }
        fillBar(b)
        val i = svc.insets; val room = svc.screenW - i.left - i.right
        barLp.gravity = (if (prefs.collageBarBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.START
        barLp.width = minOf(room - dp(BAR_EDGE_GAP_DP), dp(BAR_MAX_WIDTH_DP))
        barLp.x = i.left + (room - barLp.width) / 2
        barLp.y = if (prefs.collageBarBottom) i.bottom + dp(BAR_BOTTOM_GAP_DP) else i.top + dp(BAR_TOP_GAP_DP)
        b.visibility = View.VISIBLE
        runCatching { svc.wm.updateViewLayout(b, barLp) }
    }

}
