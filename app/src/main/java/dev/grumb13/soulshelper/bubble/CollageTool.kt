package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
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
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.CollageStore
import dev.grumb13.soulshelper.collage.Slot
import java.util.concurrent.Executors

/**
 * Team Collage: bjælken med kameraet, og arkene (opsætning, billeder, færdig collage). Spilleren skifter selv side
 * i spillet. Vinduer, optagelse og værktøjets start og stop ligger i [HelperService]; alt her kører på main,
 * undtagen filerne ([io]).
 */
class CollageTool(private val svc: HelperService) {
    private enum class Page { SETUP, PICTURES, PICTURE, COLLAGE }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val store by lazy { CollageStore(svc) }
    private val prefs by lazy { Prefs(svc) }
    private val state by lazy { CollageState.decode(prefs.collageState) { store.exists(it) }.also { clean(it) } }
    private val thumbs = HashMap<Long, Bitmap>()
    private val loading = HashSet<Long>()

    private var bar: LinearLayout? = null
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
    private var exported: Pair<String, Uri>? = null  // seneste collage i Galleri, så Del og Gem ikke giver to ens

    val taken get() = state.taken

    // ------------------------------------------------------------------ kaldes af tjenesten

    fun attach() {
        bar = Ui.vertical(svc).apply {
            background = Ui.rounded(svc, Ui.PANEL, 20f, Ui.LINE)
            setPadding(dp(10), dp(10), dp(10), dp(10)); visibility = View.GONE
        }
        barLp = svc.overlayLp(-1, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        svc.wm.addView(bar, barLp)
    }

    fun detach() { land(); bar?.let { runCatching { svc.wm.removeView(it) } }; bar = null; host = null; sheet = null }

    fun destroy() = io.shutdown()                    // en collage på vej til Galleri må gøres færdig

    /** Det, der skal skjules på ældre Android, mens skærmbilledet tages. */
    val overlay: View? get() = bar

    fun openSetup() { forget(); open(Page.SETUP) }

    /** Værktøjet kører nu (også igen efter en pause): vis bjælken. */
    fun started() {
        problem = null
        if (shared && taken > 0) { shared = false; open(Page.COLLAGE) } else { shared = false; refresh() }
    }

    fun stopped() { state.cancelRetake(); problem = null; land(); if (!svc.collageOpen(host)) thumbs.clear(); refresh() }

    /** Bjælken ses kun, når værktøjet kører, og intet ark ligger over spillet. */
    fun refresh() {
        val b = bar ?: return
        if (!svc.collageBar()) { b.visibility = View.GONE; return }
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
        b.removeAllViews()
        val s = state.current; val n = taken
        val (title, sub) = problem ?: when {
            saving -> "Saving your collage" to "This takes a few seconds."
            s == null -> "All pictures taken" to "Check them, or tap Done."
            state.retaking -> "Retake ${state.name(s)}" to "The old one stays until you take a new one."
            else -> state.name(s) to "Open it in the game, then tap the camera."
        }
        val col = Ui.vertical(svc).apply {
            addView(Ui.text(svc, "Team Collage · $n of ${state.slots.size}".uppercase(), 10f, Ui.DIM, Ui.BOLD).apply { letterSpacing = 0.09f })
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
        if (saving) return
        b.addView(buttons(
            button("Pictures $n") { if (!svc.busy) { state.cancelRetake(); open(Page.PICTURES) } },
            if (state.retaking) button("Cancel retake") { if (!svc.busy) { if (state.cancelRetake()) open(Page.PICTURES) else refresh() } }
            else button("Retake last", on = state.last != null) { if (!svc.busy) state.last?.let { problem = null; state.retake(listOf(it), false); refresh() } },
            button("Done", if (s == null) "pri" else "sec", n > 0) { if (!svc.busy) { state.cancelRetake(); open(Page.COLLAGE) } },
        ).apply { setPadding(0, dp(9), 0, 0) })
    }

    private fun snap() {
        if (svc.busy || saving || state.current == null) return
        land(); problem = null
        val id = System.currentTimeMillis(); pending = id
        svc.takePicture({ trouble("Android refused the picture", "Wait a moment and tap the camera again.") }) { shot, still ->
            val small = try { store.save(id, shot) } catch (e: Exception) { Log.w(HelperService.TAG, "collage picture", e); null } finally { shot.recycle() }
            main.post {
                if (pending == id) pending = 0       // fra nu af holder [state] på det
                if (!still()) return@post
                if (small == null) { trouble("The picture wasn't saved", "Is the phone's storage full?"); return@post }
                thumbs[id] = small
                val back = state.take(id)
                changed()
                if (back) open(Page.PICTURES) else { refresh(); fly(small) }
            }
        }
    }

    private fun trouble(title: String, sub: String) { problem = title to sub; refresh() }

    /** Billedet flyver ned i "Pictures", så man ser, at det blev taget. */
    private fun fly(b: Bitmap) {
        val to = ((bar?.getChildAt(1) as? LinearLayout)?.getChildAt(0) ?: return)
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

    private fun forget() { sel = null; selTeam = null; moving = null; dragging = false }

    private fun open(p: Page) {
        page = p; if (p != Page.PICTURE) forget()
        val h = host
        if (h != null && svc.collageOpen(h)) { render(); return }
        val card = Ui.vertical(svc).apply { background = Ui.rounded(svc, Ui.SHEET, 26f, Ui.LINE); setPadding(dp(14), dp(10), dp(14), dp(14)) }
        sheet = card
        host = svc.showSheet(card) { back() }
        render()
    }

    private fun back() = when (page) { Page.COLLAGE, Page.PICTURE -> open(Page.PICTURES); else -> svc.closeLayer() }

    private fun render() {
        val card = sheet ?: return
        if (dragging) return
        val y = (card.getChildAt(2) as? ScrollView)?.scrollY ?: 0
        card.removeAllViews()
        val body = Ui.vertical(svc)
        val (title, sub) = when (page) {
            Page.SETUP -> "Team Collage" to Content.collage.subtitle
            Page.PICTURES -> "Pictures" to picturesHelp()
            Page.PICTURE -> (sel?.let { state.name(it) } ?: "") to null
            Page.COLLAGE -> "Your collage" to collageHelp()
        }
        val acts = when (page) { Page.SETUP -> setup(body); Page.PICTURES -> pictures(body); Page.PICTURE -> picture(body); Page.COLLAGE -> collage(body) }
        card.addView(View(svc).apply { background = Ui.rounded(svc, 0x33FFFFFF, 2f) }, LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10) })
        card.addView(Ui.horizontal(svc).apply {
            setPadding(0, 0, 0, dp(8))
            if (page == Page.COLLAGE || page == Page.PICTURE) addView(round(R.drawable.ic_back, "Back") { back() })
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
        card.addView(acts, Ui.lp().apply { topMargin = dp(12) })
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
    }

    private fun roomH() = svc.screenH - svc.insets.top - svc.insets.bottom - dp(24)
    private val sheetW get() = minOf(svc.screenW - dp(24), dp(460)) - dp(28)

    private fun setup(body: LinearLayout): View {
        val n = taken; val all = state.slots.size
        fun set(teams: Int, gear: Boolean) { state.setup(teams, gear); changed(); render() }
        body.addView(Ui.group(svc,
            Ui.row(svc, "Teams", null, Ui.segmented(svc, (1..CollageState.MAX_TEAMS).map { "$it" }, state.teams - 1) { set(it + 1, state.gear) }.apply {
                for (i in 0 until childCount) (getChildAt(i) as TextView).minWidth = dp(36)
            }),
            Ui.row(svc, "Per team", null, Ui.segmented(svc, listOf("Team", "Team + gear"), if (state.gear) 1 else 0) { set(state.teams, it == 1) }),
        ))
        fun go() { svc.closeLayer(); svc.startCollage() }
        if (n == 0) return buttons(button("Start · $all picture${if (all > 1) "s" else ""}", "pri") { go() })
        body.addView(note("You have $n of $all pictures from last time."))
        return buttons(button("Start over", "danger") { state.clear(); changed(); go() }, button("Continue", "pri") { go() })
    }

    // ------------------------------------------------------------------ billedsiden

    private fun picturesHelp(): String {
        moving?.let { return "Tap the new place for ${state.name(it)}." }
        selTeam?.let { return if (state.gear) "Team ${it + 1}: team and gear move together." else "Team ${it + 1} selected" }
        sel?.let { return "${state.name(it)} selected" }
        return "$taken of ${state.slots.size} taken. Tap to change, drag to swap."
    }

    private fun pictures(body: LinearLayout): View {
        val down = prefs.collageDown; val teams = state.teams; val pages = state.pages
        body.addView(picker())
        // Felterne gøres så store, at det hele kan ses uden at rulle, når der er plads til det.
        val shape = state.slots.firstNotNullOfOrNull { s -> thumb(s)?.let { it.height / it.width.toFloat() } } ?: (svc.screenH / svc.screenW.toFloat())
        val gap = dp(6); val lab = dp(34); val labW = dp(68)
        val free = roomH() - dp(130 + 62 + 56)
        val w = if (down) minOf((sheetW - labW) / pages.size - gap, ((free / teams - gap) / shape).toInt(), dp(92))
            else minOf(sheetW / teams - gap, (((free - lab) / pages.size - gap) / shape).toInt(), dp(84))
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
                if (has) addView(ImageView(svc).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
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
        val grid = Ui.vertical(svc).apply { gravity = Gravity.CENTER_HORIZONTAL }
        fun line(vararg v: Pair<View, LinearLayout.LayoutParams>) = grid.addView(Ui.horizontal(svc).apply {
            v.forEach { (x, lp) -> addView(x, lp.apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) }) }
        }, Ui.lp(-2, -2))
        if (down) for (t in 0 until teams) line(label(t) to LinearLayout.LayoutParams(labW - gap, lab), *state.team(t).map { slot(it) to LinearLayout.LayoutParams(cw, ch) }.toTypedArray())
        else {
            line(*(0 until teams).map { label(it) to LinearLayout.LayoutParams(cw, lab) }.toTypedArray())
            for (p in pages) line(*(0 until teams).map { slot(Slot(it, p)) to LinearLayout.LayoutParams(cw, ch) }.toTypedArray())
        }
        body.addView(grid, Ui.lp())
        // Linjen har altid sin plads, så felterne ikke flytter sig under fingeren, når den dukker op.
        body.addView(note(state.undoLabel ?: "", "Undo") { state.undo(); edited() }.apply { if (state.undoLabel == null) visibility = View.INVISIBLE })

        val t = selTeam; val s = sel
        return when {
            moving != null -> buttons(button("Cancel") { moving = null; render() })
            t != null -> buttons(
                button(if (down) "Move up" else "Move left", on = t > 0) { state.moveTeam(t, t - 1); edited(t - 1) },
                button(if (down) "Move down" else "Move right", on = t < teams - 1) { state.moveTeam(t, t + 1); edited(t + 1) },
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
        body.addView(ImageView(svc).apply { setImageBitmap(b); adjustViewBounds = true; maxHeight = h; contentDescription = state.name(s) }, Ui.lp(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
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
        body.addView(view, Ui.lp().apply { bottomMargin = dp(10) })
        body.addView(picker())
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
                        progressTintList = android.content.res.ColorStateList.valueOf(Ui.VIOLET); thumbTintList = android.content.res.ColorStateList.valueOf(Ui.ON)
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
        body.addView(Ui.group(svc, *rows.toTypedArray()))
        problem?.let { (a, b) -> body.addView(note("$a. $b")) }
        if (saving) return buttons(button("Saving…", on = false) {})
        return buttons(button("Edit") { problem = null; open(Page.PICTURES) }, button("Share") { export(true) }, button("Save to Gallery", "pri") { export(false) })
    }

    /** Collagen lægges altid i Galleri; [share] åbner bagefter Androids delemenu med netop den fil. */
    private fun export(share: Boolean) {
        if (saving || taken == 0) return
        val style = prefs.collageStyle()
        val key = "${state.encode()} ${style.down} ${style.names} ${style.crop.on} ${style.crop.cut.joinToString()}"
        val copy = CollageState.decode(state.encode()) { true }      // [state] hører til main
        val old = exported?.takeIf { it.first == key }?.second
        saving = true; problem = null; render()
        io.execute {
            val uri = try { old?.takeIf { store.published(it) } ?: store.export(copy, style) }
                catch (e: Throwable) { Log.w(HelperService.TAG, "collage", e); null }
            main.post {
                saving = false
                if (uri == null) {
                    problem = "The collage wasn't saved" to "Your pictures are kept. Is the phone's storage full?"
                    if (svc.collageOpen(host)) render() else refresh()
                    return@post
                }
                exported = key to uri
                if (share) share(uri) else {
                    state.clear(); changed(); thumbs.clear()
                    svc.collageSaved()
                }
            }
        }
    }

    private fun share(uri: Uri) {
        if (!svc.collageOpen(host)) { refresh(); return }            // spilleren er gået videre imens
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }
        shared = true
        svc.closeLayer()
        runCatching { svc.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { shared = false; trouble("Nothing to share with", "The collage is in your Gallery.") }
    }

    // ------------------------------------------------------------------ billeder og byggeklodser

    /** Gemmer tilstanden og sletter de billeder, ingen bruger mere. */
    private fun changed() { prefs.collageState = state.encode(); clean(state) }

    private fun clean(st: CollageState) {
        val keep = st.refs() + pending
        thumbs.keys.retainAll(keep)
        runCatching { io.execute { store.clean(keep) } }
    }

    /** Det lille billede, eller null mens det hentes; så tegnes siden igen, når det er klar. */
    private fun thumb(s: Slot): Bitmap? {
        val id = state.shot(s) ?: return null
        thumbs[id]?.let { return it }
        if (loading.add(id)) runCatching { io.execute {
            val b = runCatching { store.thumb(id) }.getOrNull()
            main.post { loading.remove(id); if (b != null) { thumbs[id] = b; if (svc.collageOpen(host)) render() } }
        } }
        return null
    }

    private fun picker(): View {
        val row = Ui.horizontal(svc)
        listOf("Across" to "Teams side by side, gear below", "Down" to "Teams below each other, gear to the right").forEachIndexed { i, (l, d) ->
            val on = prefs.collageDown == (i == 1)
            row.addView(Ui.horizontal(svc).apply {
                gravity = Gravity.CENTER; contentDescription = "$l. $d"; isSelected = on
                background = Ui.rounded(svc, Ui.CARD, 14f, if (on) Ui.CYAN else 0x14FFFFFF, if (on) 2f else 1f)
                addView(LayoutIcon(svc, i == 1), LinearLayout.LayoutParams(dp(34), dp(32)))
                addView(Ui.text(svc, l, 12.5f, if (on) Ui.ON else Ui.MUTED, Ui.HEAVY).apply { setPadding(dp(10), 0, 0, 0) })
                setOnClickListener { prefs.collageDown = i == 1; render() }
            }, Ui.lp(0, dp(52), 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        return row.apply { layoutParams = Ui.lp().apply { bottomMargin = dp(8) } }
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
}
