package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.Prefs
import dev.grumb13.soulshelper.PracticePanel
import dev.grumb13.soulshelper.ToolId
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.collage.CollageError
import dev.grumb13.soulshelper.collage.CollageLayout
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.CollageStore
import dev.grumb13.soulshelper.collage.SessionGuard
import dev.grumb13.soulshelper.collage.Slot
import java.util.concurrent.Executors

/**
 * Screenshot: ét billede eller en holdcollage. Her er bjælken med kameraet, og arkene (startvalg, opsætning, billeder, færdig collage). Spilleren skifter selv side
 * i spillet. Vinduer, optagelse og værktøjets start og stop ligger i [HelperService]; alt her kører på main,
 * undtagen filerne ([io]).
 */
class CollageTool(private val svc: HelperService, private val practice: Boolean = false) {
    private enum class Page { START, SETUP, PICTURES, PICTURE, COLLAGE }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val store by lazy { CollageStore(svc, practice) }
    private val prefs by lazy { Prefs(svc, practice) }
    private val state by lazy { CollageState.decode(prefs.collageState) { store.exists(it) }.also { clean(it) } }
    private val thumbs = LinkedHashMap<Long, Bitmap>(16, 0.75f, true)
    private val loading = HashSet<Long>()
    private val sessions = SessionGuard()             // et sent svar fra et gammelt forløb rører ikke det nye
    private val slotImages = HashMap<Slot, ImageView>() // billedfelterne på billedsiden, så en færdig miniature ikke tegner hele arket om
    private var pictureView: ImageView? = null
    private var pictureSlot: Slot? = null
    private var preview: CollagePreview? = null
    private var confirmStartOver = false

    private var bar: LinearLayout? = null
    private var picturesButton: View? = null         // hertil flyver et nyt billede
    private lateinit var barLp: WindowManager.LayoutParams
    private var fly: View? = null
    private var host: FrameLayout? = null            // arkets ramme; svævende billeder under et træk ligger også her
    private var sheet: LinearLayout? = null
    private var page = Page.SETUP
    private var sel: Slot? = null
    private var selTeam: Int? = null
    private var moving: Slot? = null
    private var cropPage = 0
    private var dragging = false
    private var pending = 0L                         // billedet, der er ved at blive gemt
    private var saving = false
    private var problem: Pair<String, String>? = null
    private var shared = false                       // delemenuen er åben: vis collagen igen bagefter
    private val exported = HashMap<String, List<Uri>>()   // det, der ligger i Galleri, så Del og Gem ikke giver to ens

    val taken get() = state.taken

    // ------------------------------------------------------------------ kaldes af tjenesten

    fun attach() {
        bar = Ui.vertical(svc).apply {
            background = Ui.rounded(svc, Ui.PANEL, 20f, Ui.LINE)
            setPadding(dp(10), dp(10), dp(10), dp(10)); visibility = View.GONE
        }
        barLp = svc.overlayLp(-1, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        if (!svc.put(bar!!, barLp)) bar = null
    }

    fun detach() {
        sessions.next(); pending = 0; confirmStartOver = false
        thumbs.clear(); picturesButton = null
        PracticePanel.forTool(ToolId.COLLAGE)?.visibility = View.VISIBLE; land()
        bar?.let { runCatching { svc.wm.removeView(it) } }; bar = null; host = null; sheet = null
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
        problem = null; confirmStartOver = false
        if (shared && taken > 0) { shared = false; open(Page.COLLAGE) } else { shared = false; refresh() }
    }

    fun stopped() {
        // [saving] bliver stående: filen skrives færdig, og svaret rydder op (se [export]).
        sessions.next(); pending = 0; confirmStartOver = false
        state.cancelRetake(); problem = null; land()
        if (!svc.collageOpen(host)) { thumbs.clear(); slotImages.clear(); pictureView = null; pictureSlot = null; preview = null }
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
        barLp.width = minOf(room - dp(20), dp(440))
        barLp.x = i.left + (room - barLp.width) / 2
        barLp.y = if (prefs.collageBarBottom) i.bottom + dp(16) else i.top + dp(10)
        b.visibility = View.VISIBLE
        runCatching { svc.wm.updateViewLayout(b, barLp) }
    }

    // ------------------------------------------------------------------ bjælken

    private fun fillBar(b: LinearLayout) {
        b.removeAllViews(); picturesButton = null
        val s = state.current; val n = taken
        val (title, sub) = problem ?: when {
            saving -> "Saving your collage" to "This takes a few seconds."
            s == null -> "All pictures taken" to "Check them, or tap Done."
            state.retaking -> "Retake ${state.name(s)}" to "The old one stays until you take a new one."
            else -> state.name(s) to "Open it in the game, then tap the camera."
        }
        val col = Ui.vertical(svc).apply {
            addView(Ui.text(svc, "Team collage · $n of ${state.slots.size}".uppercase(), 10f, Ui.DIM, Ui.BOLD).apply { letterSpacing = 0.09f })
            addView(Ui.text(svc, title, 15f, Ui.ON, Ui.HEAVY).apply { setPadding(0, dp(2), 0, 0) })
            addView(Ui.text(svc, sub, 11.5f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val top = Ui.horizontal(svc).apply { addView(col, Ui.lp(0, -2, 1f).apply { marginStart = dp(4) }) }
        top.addView(round(R.drawable.ic_chev, if (prefs.collageBarBottom) "Move bar up" else "Move bar down", if (prefs.collageBarBottom) 180f else 0f) {
            prefs.collageBarBottom = !prefs.collageBarBottom; refresh()
        })
        // Bliver stående uden virkning, når alt er taget: ellers rammer et dobbelttryk den knap, der rykker ind på pladsen.
        val ready = s != null && !saving
        top.addView(FrameLayout(svc).apply {
            isEnabled = ready; if (!ready) alpha = 0.3f
            background = Ui.gradient(svc, 27f); contentDescription = "Take picture"
            foreground = Ui.rounded(svc, 0, 27f, 0x99FFFFFF.toInt(), 1.5f)
            addView(Ui.icon(svc, R.drawable.ic_camera, Ui.ON, 26), FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            setOnClickListener { snap() }
        }, LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginStart = dp(4) })
        b.addView(top)
        if (PracticePanel.forTool(ToolId.COLLAGE) != null) {
            // En kolonne pr. hold. Ingen private skærmbilleder i miniatureoversigten.
            val strip = Ui.horizontal(svc).apply { gravity = Gravity.CENTER }
            for (team in 0 until state.teams) {
                val column = Ui.vertical(svc)
                for (slot in state.team(team)) {
                    val filled = state.shot(slot) != null
                    val tone = if (!filled) Ui.LINE else if (slot.page == 0) Ui.GREEN else Ui.CYAN
                    column.addView(View(svc).apply {
                        background = Ui.rounded(svc, tone, 2f, if (slot == s) Ui.ON else 0)
                        contentDescription = state.name(slot) + if (filled) ", taken" else ", empty"
                    }, Ui.lp(dp(20), dp(8)).apply { topMargin = dp(2) })
                }
                strip.addView(column, Ui.lp(-2).apply { marginEnd = dp(4) })
            }
            strip.addView(Ui.text(svc, if (state.gear) "Team · Gear below" else "One slot per team", 11f, Ui.MUTED))
            b.addView(strip, Ui.lp().apply { topMargin = dp(4) })
        }
        if (saving) return
        b.addView(buttons(
            button("Pictures $n") { if (!svc.busy) { state.cancelRetake(); open(Page.PICTURES) } }.also { picturesButton = it },
            if (state.retaking) button("Cancel retake") { if (!svc.busy) { if (state.cancelRetake()) open(Page.PICTURES) else refresh() } }
            else button("Retake last", on = state.last != null) { if (!svc.busy) state.last?.let { problem = null; state.retake(listOf(it), false); refresh() } },
            button("Done", if (s == null) "pri" else "sec", n > 0) { if (!svc.busy) { state.cancelRetake(); open(Page.COLLAGE) } },
        ).apply { setPadding(0, dp(9), 0, 0) })
    }

    private fun snap() {
        if (svc.busy || saving || state.current == null) return
        land(); problem = null; confirmStartOver = false
        val id = System.currentTimeMillis(); pending = id
        val token = sessions.current
        svc.takePicture({ if (pending == id) pending = 0; trouble("Android refused the picture", "Wait a moment and tap the camera again.") }) { shot, still ->
            var small: Bitmap? = null
            var fail: CollageError? = null
            try { small = store.save(id, shot) } catch (e: Throwable) {
                Log.w(HelperService.TAG, "collage picture", e)
                fail = e as? CollageError
            } finally { shot.recycle() }
            main.post {
                if (pending == id) pending = 0       // fra nu af holder [state] på det
                if (!still() || !sessions.isCurrent(token)) { clean(state); return@post }
                val saved = small
                if (saved == null) {
                    val e = fail
                    trouble(e?.title ?: "The picture wasn't saved", e?.advice ?: "Is the phone's storage full?")
                    return@post
                }
                remember(id, saved)
                val back = state.take(id)
                changed()
                if (back) open(Page.PICTURES) else { refresh(); fly(saved) }
            }
        }
    }

    private fun trouble(title: String, sub: String) { problem = title to sub; refresh() }

    /** Billedet flyver ned i "Pictures", så man ser, at det blev taget. */
    private fun fly(b: Bitmap) {
        val to = picturesButton ?: return
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val v = ImageView(svc).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER }
        val box = FrameLayout(svc).apply { addView(v, FrameLayout.LayoutParams(-1, -1)) }
        val lp = svc.overlayLp(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        if (runCatching { svc.wm.addView(box, lp) }.isFailure) return
        fly = box
        box.post {
            val at = IntArray(2).also { to.getLocationOnScreen(it) }
            v.animate().scaleX(0.08f).scaleY(0.08f).alpha(0.4f)
                .translationX(at[0] + to.width / 2f - box.width / 2f).translationY(at[1] + to.height / 2f - box.height / 2f)
                .setDuration(380).withEndAction { if (fly === box) land() }.start()
        }
    }

    private fun land() { fly?.let { runCatching { svc.wm.removeView(it) } }; fly = null }

    // ------------------------------------------------------------------ arkene

    private fun forget() { sel = null; selTeam = null; moving = null; dragging = false; confirmStartOver = false }

    private fun open(p: Page) {
        page = p; if (p != Page.PICTURE) forget()
        val h = host
        if (h != null && svc.collageOpen(h)) { render(); return }
        val card = Ui.vertical(svc).apply { background = Ui.rounded(svc, Ui.SHEET, 26f, Ui.LINE); setPadding(dp(14), dp(10), dp(14), dp(14)) }
        sheet = card
        host = svc.showSheet(card) { back() }
        render()
    }

    private fun back() = when (page) { Page.COLLAGE, Page.PICTURE -> if (saving) Unit else open(Page.PICTURES); Page.SETUP -> open(Page.START); else -> svc.closeLayer() }

    private fun render() {
        val card = sheet ?: return
        if (dragging) return
        slotImages.clear(); pictureView = null; pictureSlot = null; preview = null
        val y = (card.getChildAt(2) as? ScrollView)?.scrollY ?: 0
        card.removeAllViews()
        val body = Ui.vertical(svc)
        val (title, sub) = when (page) {
            Page.START -> Content.collage.name to "What do you want to take?"
            Page.SETUP -> "Team collage" to "Your teams and gear in one picture"
            Page.PICTURES -> "Pictures" to picturesHelp()
            Page.PICTURE -> (sel?.let { state.name(it) } ?: "") to null
            Page.COLLAGE -> "Your collage" to collageHelp()
        }
        val acts: View? = when (page) { Page.START -> start(body); Page.SETUP -> setup(body); Page.PICTURES -> pictures(body); Page.PICTURE -> picture(body); Page.COLLAGE -> collage(body) }
        card.addView(View(svc).apply { background = Ui.rounded(svc, 0x33FFFFFF, 2f) }, LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10) })
        card.addView(Ui.horizontal(svc).apply {
            setPadding(0, 0, 0, dp(8))
            if (page != Page.START && page != Page.PICTURES) addView(round(R.drawable.ic_back, "Back") { back() })
            else addView(Ui.iconTile(svc, R.drawable.ic_collage, Content.collage.color, 34, 11f))
            addView(Ui.vertical(svc).apply {
                addView(Ui.text(svc, title, 15f, Ui.ON, Ui.HEAVY))
                sub?.let { addView(Ui.text(svc, it, 11.5f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) }) }
            }, Ui.lp(0, -2, 1f).apply { marginStart = dp(10) })
            addView(round(R.drawable.ic_close, "Close") { svc.closeLayer() })
        })
        val max = maxOf(dp(80), roomH() - dp(130))
        val scroll = object : ScrollView(svc) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; addView(body) }
        card.addView(scroll)
        acts?.let { card.addView(it, Ui.lp().apply { topMargin = dp(12) }) }
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
    }

    private fun roomH() = svc.screenH - svc.insets.top - svc.insets.bottom - dp(24)
    private val sheetW get() = minOf(svc.screenW - dp(24), dp(460)) - dp(28)

    private fun start(body: LinearLayout): View? {
        val n = taken
        fun go() { svc.closeLayer(); svc.startCollage() }
        body.addView(choice(R.drawable.ic_camera, "Take screenshot", "Saved to your Gallery right away") { single() })
        if (n == 0) { body.addView(choice(R.drawable.ic_collage, "Team collage", "1 to 5 teams in one picture") { open(Page.SETUP) }); return null }
        body.addView(choice(R.drawable.ic_collage, "Continue collage", "$n of ${state.slots.size} pictures taken") { go() })
        return buttons(button("Change or start over") { open(Page.SETUP) })
    }

    private fun setup(body: LinearLayout): View {
        val n = taken; val all = state.slots.size; val stored = state.stored; val hidden = state.hidden
        fun set(teams: Int, gear: Boolean) { confirmStartOver = false; state.setup(teams, gear); changed(); render() }
        body.addView(Ui.group(svc,
            Ui.row(svc, "Teams", null, Ui.segmented(svc, (1..CollageState.MAX_TEAMS).map { "$it" }, state.teams - 1) { set(it + 1, state.gear) }.apply {
                for (i in 0 until childCount) (getChildAt(i) as TextView).minWidth = dp(36)
            }),
            Ui.row(svc, "Per team", null, Ui.segmented(svc, listOf("Team", "Team + gear"), if (state.gear) 1 else 0) { set(state.teams, it == 1) }),
        ))
        body.addView(LayoutSketch(svc, state.teams, state.gear, svc.screenH / svc.screenW.toFloat()), Ui.lp(-1, dp(150)).apply { topMargin = dp(12) })
        body.addView(Ui.text(svc, if (state.gear) "Green is the team, blue is its gear" else "This is how your picture will look", 11.5f, Ui.MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
        fun go() { svc.closeLayer(); svc.startCollage() }
        fun startOver() { confirmStartOver = false; state.clear(); changed(); go() }
        if (stored == 0) return buttons(button("Start · $all picture${if (all > 1) "s" else ""}", "pri") { go() })
        if (confirmStartOver) {
            val pics = if (stored > 1) "pictures" else "picture"
            val extra = if (hidden > 0) ", including the $hidden hidden" else ""
            body.addView(note("Delete all $stored $pics$extra? This can't be undone."))
            return buttons(
                button("Cancel") { confirmStartOver = false; render() },
                button(if (hidden > 0) "Delete all & start" else "Delete & start over", "danger") { startOver() })
        }
        val msg = if (n == 0) "You have $hidden hidden picture${if (hidden > 1) "s" else ""} from last time."
        else "You have $n of $all pictures from last time" + (if (hidden > 0) ", plus $hidden hidden." else ".")
        body.addView(note(msg))
        return buttons(button("Start over", "danger") { confirmStartOver = true; render() }, button("Continue", "pri") { go() })
    }

    // ------------------------------------------------------------------ billedsiden

    private fun picturesHelp(): String {
        moving?.let { return "Tap the new place for ${state.name(it)}." }
        selTeam?.let { return if (state.gear) "Team ${it + 1}: team and gear move together." else "Team ${it + 1} selected" }
        sel?.let { return "${state.name(it)} selected" }
        return "$taken of ${state.slots.size} taken. Tap to change, drag to swap."
    }

    private fun pictures(body: LinearLayout): View {
        val teams = state.teams; val pages = state.pages; val rows = CollageLayout.rows(teams, state.gear)
        // Felterne gøres så store, at det hele kan ses uden at rulle, når der er plads til det.
        val shape = state.slots.firstNotNullOfOrNull { s -> thumb(s)?.let { it.height / it.width.toFloat() } } ?: (svc.screenH / svc.screenW.toFloat())
        val gap = dp(6); val lab = dp(34); val apart = dp(10); val across = rows.max()   // apart: luft mellem to hold
        val free = roomH() - dp(130 + 56)
        val w = minOf((sheetW - (across - 1) * apart) / (across * pages.size) - gap, ((free / rows.size - lab - 2 * gap) / shape).toInt(), dp(110))
        val cw = maxOf(w, dp(36)); val ch = (cw * shape).toInt()
        val drag = CollageDrag(host!!, { dragging = it }) { from, to ->
            if (from is Slot && to is Slot) state.swap(from, to) else if (from is Int && to is Int) state.moveTeam(from, to)
            edited()
        }
        fun label(t: Int) = Ui.text(svc, "Team ${t + 1}", 11f, if (selTeam == t) Ui.AMBER else Ui.MUTED, Ui.BOLD).apply {
            gravity = Gravity.CENTER; maxLines = 1
            background = Ui.rounded(svc, 0x0AFFFFFF, 9f, if (selTeam == t) Ui.AMBER else 0, 2f)
            contentDescription = "Team ${t + 1}, move, retake or delete"
            setOnClickListener { if (moving == null) { sel = null; selTeam = if (selTeam == t) null else t; render() } }
            drag.add(this, t, t, moving == null) { null }
        }
        fun slot(s: Slot): View {
            val has = state.shot(s) != null; val b = thumb(s); val next = !has && s == state.current
            return FrameLayout(svc).apply {
                val edge = when { sel == s || moving == s -> Ui.AMBER; next -> Ui.CYAN; else -> 0x14FFFFFF }
                background = Ui.rounded(svc, 0x08FFFFFF, 10f); clipToOutline = true
                foreground = Ui.rounded(svc, 0, 10f, edge, if (edge == 0x14FFFFFF) 1f else 2f)
                contentDescription = state.name(s) + if (has) "" else ", empty"
                if (has) addView(ImageView(svc).apply {
                    setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP
                    slotImages[s] = this
                }, FrameLayout.LayoutParams(-1, -1))
                else addView(Ui.vertical(svc).apply {
                    gravity = Gravity.CENTER
                    val c = if (next) Ui.CYAN else Ui.DIM
                    addView(Ui.icon(svc, R.drawable.ic_plus, c, 18))
                    addView(Ui.text(svc, CollageState.PAGES[s.page], 10f, c, Ui.BOLD).apply { gravity = Gravity.CENTER })
                }, FrameLayout.LayoutParams(-1, -1))
                setOnClickListener { tap(s, has) }
                drag.add(this, s, s.team, has && moving == null) { b }
            }
        }
        // Samme opstilling som den færdige collage: holdnavnet over holdets billeder.
        val grid = Ui.vertical(svc); var n = 0
        for (count in rows) grid.addView(Ui.horizontal(svc).apply {
            repeat(count) { i ->
                val t = n++
                addView(Ui.vertical(svc).apply {
                    addView(label(t), Ui.lp(-1, lab).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) })
                    addView(Ui.horizontal(svc).apply { for (s in state.team(t)) addView(slot(s), LinearLayout.LayoutParams(cw, ch).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) }) })
                }, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = apart })
            }
        }, Ui.lp(-2, -2))
        body.addView(grid, Ui.lp(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
        // Linjen har altid sin plads, så felterne ikke flytter sig under fingeren, når den dukker op.
        body.addView(note(state.undoLabel ?: "", "Undo") { state.undo(); edited() }.apply { if (state.undoLabel == null) visibility = View.INVISIBLE })

        val t = selTeam; val s = sel
        return when {
            moving != null -> buttons(button("Cancel") { moving = null; render() })
            t != null -> buttons(
                button("Earlier", on = t > 0) { state.moveTeam(t, t - 1); edited(t - 1) },
                button("Later", on = t < teams - 1) { state.moveTeam(t, t + 1); edited(t + 1) },
                button("Retake") { retake(state.team(t)) },
                button("Delete", "danger", teams > 1) { state.deleteTeam(t); edited() })
            s != null -> buttons(
                button("View") { page = Page.PICTURE; render() },
                button("Retake") { retake(listOf(s)) },
                button("Swap", on = state.slots.size > 1) { moving = s; sel = null; render() },
                button("Delete", "danger") { state.delete(s); edited() })
            else -> buttons(*listOfNotNull(
                if (teams < CollageState.MAX_TEAMS) button("Add team") { state.addTeam(); edited() } else null,
                button(if (taken < state.slots.size) "Keep going" else "Back to game") { svc.closeLayer() },
                button("Done", "pri", taken > 0) { open(Page.COLLAGE) }).toTypedArray())
        }
    }

    private fun tap(s: Slot, has: Boolean) {
        val m = moving
        when {
            m == s -> { moving = null; render() }
            m != null -> { state.swap(m, s); edited() }
            has -> { selTeam = null; sel = if (sel == s) null else s; render() }
            else -> { state.aim(s); svc.closeLayer() }
        }
    }

    private fun retake(list: List<Slot>) { state.retake(list, true); problem = null; svc.closeLayer() }

    private fun edited(team: Int? = null) { forget(); selTeam = team; changed(); page = Page.PICTURES; render() }

    private fun picture(body: LinearLayout): View {
        val s = sel!!
        val b = thumb(s); val h = roomH() - dp(150)
        val iv = ImageView(svc).apply { setImageBitmap(b); adjustViewBounds = true; maxHeight = h; contentDescription = state.name(s) }
        pictureView = iv; pictureSlot = s
        body.addView(iv, Ui.lp(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
        return buttons(button("Retake") { retake(listOf(s)) }, button("Delete", "danger") { state.delete(s); edited() })
    }

    // ------------------------------------------------------------------ den færdige collage

    /** Et hold helt uden billeder er slet ikke med; mangler kun det ene, står dets plads tom. */
    private fun collageHelp(): String {
        val holes = (0 until state.teams).map { t -> state.team(t).count { state.shot(it) == null } }
        val gaps = holes.filter { it < state.pages.size }.sum()
        return when {
            gaps > 0 -> "$gaps missing picture${if (gaps > 1) "s are" else " is"} left empty."
            holes.any { it > 0 } -> "Teams without pictures are left out."
            else -> "Tap or pinch to zoom."
        }
    }

    private fun collage(body: LinearLayout): View {
        val view = CollagePreview(svc, state, { prefs.collageStyle() }, minOf(dp(310), roomH() * 2 / 5)) { thumb(it) }
        preview = view
        body.addView(view, Ui.lp().apply { bottomMargin = dp(10) })
        val rows = arrayListOf<View>(Ui.row(svc, "Crop", if (prefs.collageCrop) "Remembered for next time" else "Off: the full screen is used",
            Ui.Switch(svc, prefs.collageCrop) { prefs.collageCrop = it; cropPage = 0; render() }.apply { contentDescription = "Crop" }))
        if (prefs.collageCrop) rows += Ui.vertical(svc).apply {
            setPadding(0, dp(4), 0, dp(8))
            val p = if (state.gear) cropPage else 0
            if (state.gear) addView(Ui.row(svc, "Crop all pictures of", null, Ui.segmented(svc, CollageState.PAGES, p) { cropPage = it; render() }))
            listOf("Top", "Bottom").forEachIndexed { i, l ->
                addView(Ui.horizontal(svc).apply {
                    addView(Ui.text(svc, l, 12f, Ui.MUTED), LinearLayout.LayoutParams(dp(52), -2))
                    addView(SeekBar(svc).apply {
                        max = 45; progress = prefs.collageCut(p * 2 + i); contentDescription = "Crop ${l.lowercase()}"
                        progressTintList = ColorStateList.valueOf(Ui.VIOLET); thumbTintList = ColorStateList.valueOf(Ui.ON)
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(b: SeekBar?, v: Int, user: Boolean) { if (user) { prefs.setCollageCut(p * 2 + i, v); view.update() } }
                            override fun onStartTrackingTouch(b: SeekBar?) { this@apply.parent.requestDisallowInterceptTouchEvent(true) }
                            override fun onStopTrackingTouch(b: SeekBar?) = Unit
                        })
                    }, Ui.lp(0, dp(44), 1f))
                })
            }
        }
        rows += Ui.row(svc, "Team numbers", null, Ui.Switch(svc, prefs.collageNames) { prefs.collageNames = it; view.update() }.apply { contentDescription = "Team numbers" })
        if (state.filled.size > 1) rows += Ui.row(svc, "Share as", if (split) "Easier to read" else null,
            Ui.segmented(svc, listOf("One picture", "One per team"), if (split) 1 else 0) { prefs.collageSplit = it == 1; render() })
        body.addView(Ui.group(svc, *rows.toTypedArray()))
        problem?.let { (a, b) -> body.addView(note("$a. $b")) }
        if (saving) return buttons(button("Saving…", on = false) {})
        return buttons(button("Edit") { problem = null; open(Page.PICTURES) }, button("Save & share") { export(true) }, button("Save to Gallery", "pri") { export(false) })
    }

    /** Ét billede pr. hold er lettere at læse, når der er mange hold. Spillerens eget valg går forud. */
    private val split get() = state.filled.size > 1 && (prefs.collageSplit ?: (state.filled.size > 2))

    /** Alt lægges i Galleri; [share] åbner bagefter Androids delemenu med netop de filer. Gem er altid den samlede collage. */
    private fun export(share: Boolean) {
        if (saving || taken == 0) return
        val style = prefs.collageStyle(); val split = share && split
        val key = "$split ${state.encode()} ${style.names} ${style.crop.on} ${style.crop.cut.joinToString()}"
        val was = state.encode(); val copy = CollageState.decode(was) { true }      // [state] hører til main
        val old = exported[key]
        val token = sessions.current
        saving = true; problem = null; render()
        io.execute {
            var uris: List<Uri>? = null
            var fail: CollageError? = null
            try { uris = old?.takeIf { l -> l.all { store.published(it) } } ?: store.export(copy, style, split) }
            catch (e: Throwable) {
                Log.w(HelperService.TAG, "collage", e)
                fail = e as? CollageError
            }
            main.post {
                // Er spillet forladt imens, ligger filen alligevel i Galleri: ryd op, men åbn intet.
                val live = sessions.isCurrent(token)
                saving = false
                val result = uris
                if (result == null) {
                    val e = fail ?: CollageError(CollageError.Kind.UNKNOWN)
                    problem = e.title to e.advice
                    if (svc.collageOpen(host)) render() else refresh()
                    return@post
                }
                exported[key] = result
                // Er der rettet i imens, er det nye ikke gemt endnu og skal blive.
                val same = state.encode() == was
                if (!share && same) { state.clear(); changed(); thumbs.clear(); exported.clear() }
                when {
                    share && live -> share(result)
                    !share && (same || live) -> svc.collageSaved(this, practice)
                    svc.collageOpen(host) -> render()
                    else -> refresh()
                }
            }
        }
    }

    private fun share(uris: List<Uri>) {
        if (!svc.collageOpen(host)) { refresh(); return }            // spilleren er gået videre imens
        shared = true
        svc.closeLayer()
        if (!send(uris)) { shared = false; trouble("Nothing to share with", "The pictures are in your Gallery.") }
    }

    private fun send(uris: List<Uri>): Boolean {
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.setType("image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return runCatching { svc.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    // ------------------------------------------------------------------ ét skærmbillede

    /** Billedet tages med det samme og lægges i Galleri i fuld størrelse. En collage i gang røres ikke. */
    private fun single() {
        if (svc.busy) return
        svc.closeLayer()
        svc.takePicture({ svc.screenshotFailed("Screenshot failed", "Android refused the picture") }) { shot, still ->
            var uri: Uri? = null
            var fail: CollageError? = null
            try { uri = store.publish(shot, "Screenshot") } catch (e: Throwable) {
                Log.w(HelperService.TAG, "screenshot", e)
                fail = e as? CollageError
            } finally { shot.recycle() }
            main.post {
                if (!still()) return@post
                val saved = uri
                if (saved == null) {
                    val e = fail
                    svc.screenshotFailed("The screenshot wasn't saved", e?.hint ?: "Is the phone's storage full?")
                } else svc.screenshotSaved { if (!send(listOf(saved))) svc.screenshotFailed("Nothing to share with", "The screenshot is in your Gallery") }
            }
        }
    }

    // ------------------------------------------------------------------ billeder og byggeklodser

    /** Gemmer tilstanden og sletter de billeder, ingen bruger mere. */
    private fun changed() { prefs.collageState = state.encode(); clean(state) }

    private fun clean(st: CollageState) {
        val keep = st.refs() + pending
        thumbs.keys.retainAll(keep)
        val now = System.currentTimeMillis()
        runCatching { io.execute { store.clean(keep, now) } }
    }

    /** Det lille billede, eller null mens det hentes; så opdateres kun det, der viser billedet. */
    private fun thumb(s: Slot): Bitmap? {
        val id = state.shot(s) ?: return null
        thumbs[id]?.let { return it }
        val token = sessions.current
        if (loading.add(id)) runCatching { io.execute {
            val b = runCatching { store.thumb(id) }.getOrNull()
            main.post {
                loading.remove(id)
                if (b == null) return@post
                if (id !in state.refs() || (!sessions.isCurrent(token) && !svc.collageOpen(host))) { b.recycle(); return@post }
                remember(id, b)
                if (svc.collageOpen(host)) picturesLoaded(id)
            }
        } }
        return null
    }

    /** Et nyt miniaturebillede er klar: sæt det direkte i felterne, eller tegn collagen om uden at nulstille zoom. */
    private fun picturesLoaded(id: Long) {
        val b = thumbs[id] ?: return
        if (page == Page.COLLAGE) { preview?.picturesChanged(); return }
        val slot = state.slots.firstOrNull { state.shot(it) == id } ?: return
        slotImages[slot]?.setImageBitmap(b)
        if (pictureSlot == slot) pictureView?.setImageBitmap(b)
    }

    private fun remember(id: Long, b: Bitmap) {
        thumbs[id] = b
        while (thumbs.size > MAX_THUMBS) {
            val old = thumbs.keys.iterator().next()
            thumbs.remove(old)
        }
    }

    /** Stor knap på startarket. */
    private fun choice(res: Int, title: String, sub: String, onClick: () -> Unit): View = Ui.horizontal(svc).apply {
        minimumHeight = dp(76); setPadding(dp(14), dp(12), dp(14), dp(12))
        background = Ui.rounded(svc, Ui.CARD, 18f, 0x24FFFFFF)
        foreground = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, Ui.rounded(svc, Ui.ON, 18f))
        addView(Ui.iconTile(svc, res, Content.collage.color, 48, 14f))
        addView(Ui.vertical(svc).apply {
            addView(Ui.text(svc, title, 15f, Ui.ON, Ui.HEAVY))
            addView(Ui.text(svc, sub, 12f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
        }, Ui.lp(0, -2, 1f).apply { marginStart = dp(12) })
        setOnClickListener { onClick() }
        layoutParams = Ui.lp().apply { bottomMargin = dp(8) }
    }

    private fun note(s: String, action: String? = null, onAction: () -> Unit = {}): View = Ui.horizontal(svc).apply {
        minimumHeight = dp(44); setPadding(dp(12), 0, dp(4), 0)
        background = Ui.rounded(svc, 0x0AFFFFFF, 12f)
        addView(Ui.text(svc, s, 12f).apply { setPadding(0, dp(8), 0, dp(8)) }, Ui.lp(0, -2, 1f))
        action?.let { a -> addView(Ui.text(svc, a, 12.5f, Ui.CYAN, Ui.HEAVY).apply { gravity = Gravity.CENTER; setPadding(dp(12), 0, dp(12), 0); setOnClickListener { onAction() } }, LinearLayout.LayoutParams(-2, dp(44))) }
        layoutParams = Ui.lp().apply { topMargin = dp(8) }
    }

    private fun button(label: String, kind: String = "sec", on: Boolean = true, onClick: () -> Unit) = Ui.button(svc, label, kind, small = true, onClick).apply {
        minHeight = dp(44); maxLines = 2; setPadding(dp(4), 0, dp(4), 0)
        isEnabled = on; if (!on) alpha = 0.4f
    }

    private fun buttons(vararg b: View) = Ui.horizontal(svc).apply {
        b.forEachIndexed { i, v -> addView(v, Ui.lp(0, -1, if ((v as TextView).text.length > 13) 1.4f else 1f).apply { if (i > 0) marginStart = dp(6) }) }
    }

    /** Rund knap på 34 dp med et trykfelt på 44 dp. */
    private fun round(res: Int, desc: String, turn: Float = 0f, onClick: () -> Unit): View = FrameLayout(svc).apply {
        contentDescription = desc
        addView(View(svc).apply { background = Ui.rounded(svc, 0x12FFFFFF, 17f) }, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        addView(Ui.icon(svc, res, Ui.ON, 18).apply { rotation = turn }, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = svc.dp(v)

    private companion object { const val MAX_THUMBS = 12 }
}
