package dev.grumb13.soulshelper.bubble

import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.Bingo
import android.graphics.PointF
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.Event
import dev.grumb13.soulshelper.R
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.BingoGrid
import dev.grumb13.soulshelper.game.SweetGift
import dev.grumb13.soulshelper.game.SweetGiftGrid
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.BoardGrid
import dev.grumb13.soulshelper.game.MimicGrid
import dev.grumb13.soulshelper.game.PetGrid
import dev.grumb13.soulshelper.game.PetMemory
import dev.grumb13.soulshelper.game.Shape
import dev.grumb13.soulshelper.game.Suggestion
import kotlin.math.sin

/** En skjult visning skal ikke tegne 60 gange i sekundet. */
private fun ValueAnimator?.run(visible: Boolean) { if (visible) this?.resume() else this?.pause() }

/** Hovedboblen. Tegnes selv, så tilstandene (hvile, åben, arbejder, kører) kan animeres. */
class BubbleView(ctx: Context) : View(ctx) {
    enum class Mode { IDLE, OPEN, BUSY, ACTIVE }

    var mode = Mode.IDLE
        set(v) { field = v; invalidate(); syncAnim() }
    var discPx = ctx.dp(52f)
        set(v) { field = v; requestLayout(); invalidate() }
    val pad = ctx.dp(8f)

    private val logo = ctx.getDrawable(R.drawable.logo)!!
    private val cross = ctx.getDrawable(R.drawable.ic_close)!!.mutate().apply { setTint(Color.WHITE) }
    private var badgeColor = 0xFF3FE0C5.toInt()
    private var badgeIcon = ctx.getDrawable(R.drawable.ic_lucky)!!.mutate().apply { setTint(badgeColor) }

    /** Det lille mærke viser det kørende værktøjs ikon. */
    fun setBadge(ev: Event) {
        badgeColor = ev.color
        badgeIcon = context.getDrawable(ev.icon)!!.mutate().apply { setTint(ev.color) }
        invalidate()
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var phase = 0f
    private var anim: ValueAnimator? = null
    private val noBack = android.graphics.Rect()
    private var gradW = -1; private var gradH = -1; private var gradR = -1f
    private var fillGrad: LinearGradient? = null
    private var idleGrad: RadialGradient? = null

    override fun onMeasure(w: Int, h: Int) {
        val s = (discPx + 2 * pad).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Undgå at Androids kant-tilbage-gestus fanger fingeren, når brugeren trækker i boblen.
        if (width == 0 || height == 0 || (noBack.width() == width && noBack.height() == height)) return
        noBack.set(0, 0, width, height)
        systemGestureExclusionRects = listOf(noBack)
    }

    private fun syncAnim() {
        val need = mode == Mode.BUSY || mode == Mode.ACTIVE
        if (need && anim == null) {
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2400; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
                start()
                if (!isShown) pause()
            }
        } else if (!need) { anim?.cancel(); anim = null }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); syncAnim() }
    override fun onDetachedFromWindow() { anim?.cancel(); anim = null; super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); anim.run(v) }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = discPx / 2f
        val filled = mode != Mode.IDLE
        p.style = Paint.Style.FILL; p.shader = null

        if (mode == Mode.ACTIVE) {   // åndende ring
            val k = (sin(phase * 2 * Math.PI) * 0.5 + 0.5).toFloat()
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f)
            p.color = Ui.withAlpha(Ui.CYAN, (150 - 100 * k).toInt())
            c.drawCircle(cx, cy, r + context.dp(3f) + context.dp(3f) * k, p)
            p.style = Paint.Style.FILL
        }
        if (gradW != width || gradH != height || gradR != r) {
            gradW = width; gradH = height; gradR = r
            fillGrad = LinearGradient(cx - r, cy - r, cx + r, cy + r, Ui.GRAD, null, Shader.TileMode.CLAMP)
            idleGrad = RadialGradient(cx - r * 0.3f, cy - r * 0.44f, r * 1.4f, 0xFF2A2850.toInt(), 0xFF121126.toInt(), Shader.TileMode.CLAMP)
        }
        // Skygge
        p.color = 0x66000000
        c.drawCircle(cx, cy + context.dp(2f), r, p)
        // Skive (alfa nulstilles: en shader arver ellers skyggens gennemsigtighed)
        p.color = Color.BLACK
        p.shader = if (filled) fillGrad else idleGrad
        c.drawCircle(cx, cy, r, p)
        // Kant
        p.shader = fillGrad
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f); p.alpha = 180
        c.drawCircle(cx, cy, r - context.dp(0.75f), p)
        p.shader = null; p.alpha = 255; p.style = Paint.Style.FILL

        when (mode) {
            Mode.IDLE -> { val s = (r * 0.58f).toInt(); logo.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt()); logo.draw(c) }
            Mode.OPEN, Mode.ACTIVE -> { val s = (r * 0.4f).toInt(); cross.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt()); cross.draw(c) }
            Mode.BUSY -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2.5f); p.strokeCap = Paint.Cap.ROUND
                val s = r * 0.38f
                p.color = 0x40FFFFFF; c.drawCircle(cx, cy, s, p)
                p.color = Color.WHITE; c.drawArc(cx - s, cy - s, cx + s, cy + s, phase * 360f * 3, 100f, false, p)
                p.style = Paint.Style.FILL
            }
        }
        if (mode == Mode.ACTIVE) {   // lille mærke med værktøjets ikon
            val br = context.dp(10f); val bx = cx + r * 0.72f; val by = cy + r * 0.72f
            p.color = Ui.BG; c.drawCircle(bx, by, br + context.dp(2f), p)
            val s = (br * 0.62f).toInt()
            badgeIcon.setBounds((bx - s).toInt(), (by - s).toInt(), (bx + s).toInt(), (by + s).toInt()); badgeIcon.draw(c)
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1f); p.color = Ui.withAlpha(badgeColor, 0xCC)
            c.drawCircle(bx, by, br - context.dp(0.5f), p)
            p.style = Paint.Style.FILL
        }
    }
}

/** Det gennemsigtige lag over spillet: kalibreringsmarkører og forslaget, i skærmkoordinater. */
class MarkView(ctx: Context) : View(ctx) {
    private var grid: BoardGrid? = null
    private var ox = 0f
    private var oy = 0f
    private var sug: Suggestion? = null
    private var calibrating = false
    private var t = 0f
    private var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loc = IntArray(2)

    /** Eksemplet i appen: koordinaterne er viewets egne, ikke skærmens. */
    var local = false

    private var petGrid: PetGrid? = null
    private var pets: PetMemory.State? = null

    /** Pet Memory: samme tal og farve på to kort = et par. */
    fun showPets(g: PetGrid, ox: Float, oy: Float, st: PetMemory.State) {
        clear()
        petGrid = g; pets = st; this.ox = ox; this.oy = oy
    }

    private var bingoGrid: BingoGrid? = null
    private var bingoCell = 0

    /** Magic Bingo: feltet, der skal åbnes. */
    fun showBingo(g: BingoGrid, ox: Float, oy: Float, cell: Int) {
        clear()
        bingoGrid = g; bingoCell = cell; this.ox = ox; this.oy = oy
        startAnim(1400, true)
    }

    private var mimicGrid: MimicGrid? = null
    private var mimicCell = 0

    /** Mimic Capture: feltet, der skal bombes. */
    fun showMimic(g: MimicGrid, ox: Float, oy: Float, cell: Int) {
        clear()
        mimicGrid = g; mimicCell = cell; this.ox = ox; this.oy = oy
        startAnim(1400, true)
    }

    private var sweetGrid: SweetGiftGrid? = null
    private var sweetSwap = SweetGift.Swap(0, 0)

    /** Sweet Gift: de to felter, der skal bytte plads. */
    fun showSweet(g: SweetGiftGrid, ox: Float, oy: Float, swap: SweetGift.Swap) {
        clear()
        sweetGrid = g; sweetSwap = swap; this.ox = ox; this.oy = oy
        startAnim(1400, true)
    }

    private fun drawSweet(c: Canvas, g: SweetGiftGrid) {
        val ax = g.x(sweetSwap.from); val ay = g.y(sweetSwap.from)
        val bx = g.x(sweetSwap.to); val by = g.y(sweetSwap.to)
        tileMark(c, ax, ay, g.half, 5f * g.scale)
        tileMark(c, bx, by, g.half, 5f * g.scale)
        // Stregen går fra prik til prik, så parret også ses, når felterne ligger langt fra hinanden.
        val d = kotlin.math.hypot(bx - ax, by - ay)
        if (d > 0f) {
            val ux = (bx - ax) / d; val uy = (by - ay) / d; val gap = context.dp(14f)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
            for (k in 0..1) {
                p.strokeWidth = context.dp(if (k == 0) 6f else 3f); p.color = if (k == 0) 0x990B0B1A.toInt() else Color.WHITE
                c.drawLine(ax + ux * gap, ay + uy * gap, bx - ux * gap, by - uy * gap, p)
            }
        }
        tapDot(c, ax, ay); tapDot(c, bx, by)
    }

    private var hero: android.graphics.RectF? = null
    private var heroSure = true

    /** Find a Hero: kortet med helten. Midten holdes fri, for mærket kommer med på optagelsen. */
    fun showHero(card: android.graphics.RectF, sure: Boolean) {
        clear()
        hero = card; heroSure = sure; ox = 0f; oy = 0f
        if (sure) startAnim(1400, true)
    }

    private fun drawHero(c: Canvas, r: android.graphics.RectF) {
        if (!heroSure) { drawHeroGuess(c, r); return }
        val col = Ui.CYAN
        val rad = r.width() * 0.08f; val grow = context.dp(3f) + context.dp(3f) * sin(t * Math.PI.toFloat())
        p.shader = null; p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(8f); p.color = Ui.withAlpha(col, 70)
        c.drawRoundRect(r.left - grow, r.top - grow, r.right + grow, r.bottom + grow, rad, rad, p)
        p.strokeWidth = context.dp(3f); p.color = col
        c.drawRoundRect(r, rad, rad, p)
    }

    /** Et gæt må ikke ligne et svar: stiplet, stille ramme og et spørgsmålstegn i hjørnet. */
    private fun drawHeroGuess(c: Canvas, r: android.graphics.RectF) {
        val col = 0xFFFFB45C.toInt(); val rad = r.width() * 0.08f
        p.shader = null; p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(3f); p.color = col; p.pathEffect = heroDash
        c.drawRoundRect(r, rad, rad, p)
        p.pathEffect = null
        val br = context.dp(13f)
        p.style = Paint.Style.FILL
        p.color = 0xE60B0B1A.toInt(); c.drawCircle(r.left, r.top, br + context.dp(1.5f), p)
        p.color = col; c.drawCircle(r.left, r.top, br, p)
        p.color = 0xFF0B0B1A.toInt(); p.textAlign = Paint.Align.CENTER; p.typeface = Ui.HEAVY; p.textSize = br * 1.4f
        c.drawText("?", r.left, r.top - (p.ascent() + p.descent()) / 2, p)
    }
    private val heroDash = android.graphics.DashPathEffect(floatArrayOf(ctx.dp(9f), ctx.dp(7f)), 0f)

    private var tiles: List<PointF>? = null
    private var tileW = 0f
    private var tileH = 0f

    /** Kalibreringen af Magic Bingo og Mimic Capture: et kort omrids af hvert målt felt. */
    fun showCalibration(g: BingoGrid, ox: Float, oy: Float) =
        showTiles(List(Bingo.CELLS) { PointF(g.x(it), g.y(it)) }, g.half, g.half, null, ox, oy)

    fun showCalibration(g: SweetGiftGrid, ox: Float, oy: Float) =
        showTiles(List(SweetGift.CELLS) { PointF(g.x(it), g.y(it)) }, g.half, g.half, null, ox, oy)

    fun showCalibration(g: MimicGrid, ox: Float, oy: Float) =
        showTiles(List(Mimic.CELLS) { PointF(g.x(it), g.y(it)) }, MimicGrid.HALF_W * g.scale, MimicGrid.HALF_H * g.scale, g, ox, oy)

    private fun showTiles(at: List<PointF>, w: Float, h: Float, mimic: MimicGrid?, ox: Float, oy: Float) {
        clear()
        tiles = at; tileW = w; tileH = h; hexTiles = mimic != null; this.ox = ox; this.oy = oy
        startAnim(1000, false)
    }
    private var hexTiles = false

    private fun drawTiles(c: Canvas, at: List<PointF>) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f)
        val a = if (t < 0.2f) t / 0.2f else if (t < 0.6f) 1f else (1f - t) / 0.4f
        p.color = Ui.withAlpha(Ui.CYAN, (a * 230).toInt())
        for (o in at) if (hexTiles) { hexagon(o.x, o.y, tileW, tileH); c.drawPath(hex, p) }
        else c.drawRoundRect(o.x - tileW, o.y - tileH, o.x + tileW, o.y + tileH, tileW * 0.22f, tileW * 0.22f, p)
    }

    private fun hexagon(x: Float, y: Float, w: Float, h: Float) {
        hex.rewind()
        hex.moveTo(x - w, y); hex.lineTo(x - w / 2, y - h); hex.lineTo(x + w / 2, y - h)
        hex.lineTo(x + w, y); hex.lineTo(x + w / 2, y + h); hex.lineTo(x - w / 2, y + h); hex.close()
    }

    fun clear() { hero = null; tiles = null; sweetGrid = null; mimicGrid = null; bingoGrid = null; petGrid = null; pets = null; grid = null; sug = null; calibrating = false; stopAnim(); invalidate() }

    fun showCalibration(g: BoardGrid, ox: Float, oy: Float) {
        clear()
        grid = g; this.ox = ox; this.oy = oy; calibrating = true
        startAnim(1000, false)
    }

    fun showSuggestion(g: BoardGrid, ox: Float, oy: Float, s: Suggestion?) {
        clear()
        grid = g; this.ox = ox; this.oy = oy; sug = s; calibrating = false
        // Kun prikken/felterne pulserer; "færdig" og "ingen blok" tegner intet, så ingen 60 fps-animation.
        if (s is Suggestion.Place || s is Suggestion.PutInHold) startAnim(1400, true) else { stopAnim(); invalidate() }
    }

    private fun startAnim(ms: Long, loop: Boolean) {
        stopAnim()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms; interpolator = LinearInterpolator()
            if (loop) repeatCount = ValueAnimator.INFINITE
            // En kalibrering er kun et glimt: ryd den til sidst, så hjørnerne ikke bliver stående.
            addUpdateListener { t = it.animatedValue as Float; if (!loop && t >= 1f) { tiles = null; if (calibrating) { calibrating = false; grid = null } }; invalidate() }
            start()
            if (!isShown) pause()
        }
    }

    private fun stopAnim() { anim?.cancel(); anim = null }
    override fun onDetachedFromWindow() { stopAnim(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); anim.run(v) }

    override fun onDraw(c: Canvas) {
        val pg = petGrid
        val g = grid
        val bg = bingoGrid
        val mg = mimicGrid
        val ts = tiles
        val hr = hero
        val sg = sweetGrid
        if (hr == null && g == null && pg == null && bg == null && mg == null && ts == null && sg == null) return
        if (!local) getLocationOnScreen(loc)
        c.save()
        c.translate(ox - loc[0], oy - loc[1])
        if (hr != null) drawHero(c, hr) else if (ts != null) drawTiles(c, ts) else if (sg != null) drawSweet(c, sg) else if (mg != null) drawMimic(c, mg) else if (bg != null) drawBingo(c, bg) else if (pg != null) drawPets(c, pg) else if (g == null) Unit else if (calibrating) drawCalibration(c, g) else drawSuggestion(c, g)
        c.restore()
    }

    private fun drawBingo(c: Canvas, g: BingoGrid) {
        val x = g.x(bingoCell); val y = g.y(bingoCell); val h = g.half
        tileMark(c, x, y, h, 7f * g.scale)
        tapDot(c, x, y)
    }

    private fun drawMimic(c: Canvas, g: MimicGrid) {
        val x = g.x(mimicCell); val y = g.y(mimicCell); val w = MimicGrid.HALF_W * g.scale; val h = MimicGrid.HALF_H * g.scale
        if (mimicGradW != w || mimicGradH != h) {
            mimicGradW = w; mimicGradH = h
            mimicGrad = LinearGradient(-w, -h, w, h, MARK_GRAD, null, Shader.TileMode.CLAMP)
        }
        hexagon(0f, 0f, w, h)
        c.save()
        c.translate(x, y)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        p.shader = mimicGrad
        c.drawPath(hex, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2f); p.color = 0xE6AAEBFF.toInt()
        c.drawPath(hex, p)
        c.restore()
        tapDot(c, x, y)
    }
    private val hex = android.graphics.Path()
    private val calibRect = RectF()
    private var tileGradH = -1f
    private var tileGrad: LinearGradient? = null
    private var mimicGradW = -1f; private var mimicGradH = -1f
    private var mimicGrad: LinearGradient? = null

    private fun drawPets(c: Canvas, g: PetGrid) {
        val st = pets ?: return
        val hw = g.cardW / 2; val hh = g.cardH / 2; val rad = 8f * g.scale
        val play = st.phase == PetMemory.Phase.PLAY
        for (i in 0 until PetGrid.CARDS) {
            val n = st.pair[i]
            if (n < 0 || i in st.done) continue
            val x = g.x(i); val y = g.y(i); val col = PET_COLORS[n % PET_COLORS.size]
            // Er det ene kort vendt, fremhæves kun makkeren.
            val hot = play && (if (st.partner >= 0) i == st.partner else n == st.next)
            p.shader = null; p.style = Paint.Style.STROKE
            p.strokeWidth = context.dp(if (hot) 3.5f else 2f)
            p.color = Ui.withAlpha(col, if (hot || !play) 255 else 150)
            c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, rad, rad, p)
            // Tallet sidder i hjørnet, så motivet stadig kan ses.
            val br = (if (hot) 15f else 12f) * g.scale
            val bx = x - hw + br * 0.9f; val by = y - hh + br * 0.9f
            p.style = Paint.Style.FILL
            p.color = 0xE60B0B1A.toInt(); c.drawCircle(bx, by, br + context.dp(1.5f), p)
            p.color = col; c.drawCircle(bx, by, br, p)
            p.color = 0xFF0B0B1A.toInt(); p.textAlign = Paint.Align.CENTER; p.typeface = Ui.HEAVY; p.textSize = br * 1.35f
            c.drawText("${n + 1}", bx, by - (p.ascent() + p.descent()) / 2, p)
        }
    }

    private companion object {
        /** Seks tydeligt forskellige farver; tallet gælder også uden farvesyn. */
        val PET_COLORS = intArrayOf(0xFFFFD65C.toInt(), 0xFF33D3EE.toInt(), 0xFFFF7AC6.toInt(), 0xFF7CF08A.toInt(), 0xFFFF9A4D.toInt(), 0xFFC9B3FF.toInt())
        val MARK_GRAD = intArrayOf(0x668B5CFF, 0x6633D3EE)
        val SCAN_GRAD = intArrayOf(0, Ui.CYAN, 0)
    }

    private fun drawCalibration(c: Canvas, g: BoardGrid) {
        val h = g.tileSize / 2
        // Felterne blinker kort, diagonalt fra øverste venstre hjørne.
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f)
        for (r in 0 until Board.N) for (col in 0 until Board.N) {
            val local = ((t * 1.6f) - (r + col) * 0.06f).coerceIn(0f, 1f)
            val a = if (local < 0.3f) local / 0.3f else 1f - (local - 0.3f) / 0.7f
            p.color = Ui.withAlpha(Ui.CYAN, (a * 220).toInt())
            c.drawRoundRect(g.cx(col) - h, g.cy(r) - h, g.cx(col) + h, g.cy(r) + h, g.tileRadius, g.tileRadius, p)
        }
        // Scanlinje
        val y = g.top + (g.bottom - g.top) * (t / 0.65f).coerceAtMost(1f)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        p.shader = LinearGradient(g.left, 0f, g.right, 0f, SCAN_GRAD, null, Shader.TileMode.CLAMP)
        p.alpha = (255 * (1f - t * 0.8f)).toInt()
        c.drawRect(g.left, y - context.dp(1f), g.right, y + context.dp(1f), p)
        p.shader = null; p.alpha = 255
        calibRect.set(g.left, g.top, g.right, g.bottom)
        corners(c, calibRect)
    }

    private fun corners(c: Canvas, b: RectF) {
        val len = context.dp(18f); val o = context.dp(4f)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2.5f); p.strokeCap = Paint.Cap.ROUND; p.color = Ui.CYAN
        val l = b.left - o; val t0 = b.top - o; val r = b.right + o; val bt = b.bottom + o
        c.drawLine(l, t0, l + len, t0, p); c.drawLine(l, t0, l, t0 + len, p)
        c.drawLine(r, t0, r - len, t0, p); c.drawLine(r, t0, r, t0 + len, p)
        c.drawLine(l, bt, l + len, bt, p); c.drawLine(l, bt, l, bt - len, p)
        c.drawLine(r, bt, r - len, bt, p); c.drawLine(r, bt, r, bt - len, p)
    }

    private fun drawSuggestion(c: Canvas, g: BoardGrid) {
        val s = sug ?: return
        val h = g.tileSize / 2
        when (s) {
            // Ét skridt ad gangen: før byttet vises kun ⇌. Ellers lægger et tryk på prikken den aktuelle blok
            // i stedet for den viste. Felterne kommer, så snart byttet er aflæst.
            is Suggestion.Place -> if (s.useHold) {
                val x = g.refX(191f); val y = g.refY(928f)
                ring(c, x, y, 17f * g.scale); tapDot(c, x, y)
            } else {
                // Felterne der vendes: præcis feltets form (53/55 af afstanden, samme hjørneradius som spillet).
                for (r in 0 until Board.N) for (col in 0 until Board.N) {
                    if (s.newCells and Board.bit(r, col) == 0) continue
                    val x = g.cx(col); val y = g.cy(r)
                    tileMark(c, x, y, h, g.tileRadius)
                }
                tapDot(c, g.cx(s.col), g.cy(s.row))
            }
            is Suggestion.PutInHold -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2.5f); p.color = Ui.CYAN
                c.drawRoundRect(g.refX(100f), g.refY(890f), g.refX(175f), g.refY(966f), 14f * g.scale, 14f * g.scale, p)
                tapDot(c, g.refX(137f), g.refY(928f))
            }
            else -> Unit
        }
    }

    /** Et markeret felt: [h] er den halve sidelængde. */
    private fun tileMark(c: Canvas, x: Float, y: Float, h: Float, rad: Float) {
        if (tileGradH != h) {
            tileGradH = h
            tileGrad = LinearGradient(-h, -h, h, h, MARK_GRAD, null, Shader.TileMode.CLAMP)
        }
        c.save()
        c.translate(x, y)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK   // fuld alfa, ellers arver shaderen forrige farves gennemsigtighed
        p.shader = tileGrad
        c.drawRoundRect(-h, -h, h, h, rad, rad, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2f); p.color = 0xE6AAEBFF.toInt()
        val i = p.strokeWidth / 2
        c.drawRoundRect(-h + i, -h + i, h - i, h - i, rad, rad, p)
        c.restore()
    }

    private fun tapDot(c: Canvas, x: Float, y: Float) {
        val r = context.dp(9f)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = 0x990B0B1A.toInt(); c.drawCircle(x, y, r + context.dp(3f), p)
        p.color = Color.WHITE; c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2f)
        p.color = Ui.withAlpha(Color.WHITE, ((1f - t) * 255).toInt())
        c.drawCircle(x, y, r + context.dp(6f) * (0.7f + t), p)
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2.5f); p.color = Ui.CYAN
        c.drawCircle(x, y, r, p)
        p.color = Ui.withAlpha(Ui.CYAN, ((1f - t) * 200).toInt())
        c.drawCircle(x, y, r + context.dp(5f) * t, p)
    }
}

/** Forslags-/statuskortet øverst (eller nederst) på skærmen. */
class HintCard(ctx: Context) : LinearLayout(ctx) {
    private val tile = FrameLayout(ctx)
    private val small = Ui.text(ctx, "", 10f, Ui.MUTED, Ui.HEAVY).apply { letterSpacing = 0.08f }
    private val big = Ui.text(ctx, "", 14f, Ui.ON, Ui.BOLD)
    private val sub = Ui.text(ctx, "", 12f, Ui.MUTED)
    private val right = FrameLayout(ctx)
    private val picks = Ui.horizontal(ctx)
    private var spinning = false

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(56)
        setPadding(ctx.dp(10), ctx.dp(8), ctx.dp(10), ctx.dp(8))
        val row = Ui.horizontal(ctx)
        row.addView(tile, LayoutParams(ctx.dp(36), ctx.dp(36)))
        val col = Ui.vertical(ctx)
        col.addView(small); col.addView(big, Ui.lp().apply { topMargin = ctx.dp(2) }); col.addView(sub, Ui.lp().apply { topMargin = ctx.dp(1) })
        row.addView(col, Ui.lp(0, -2, 1f).apply { marginStart = ctx.dp(10); marginEnd = ctx.dp(8) })
        row.addView(right, Ui.lp(-2, -2))
        addView(row, Ui.lp())
        addView(picks, Ui.lp().apply { topMargin = ctx.dp(8) })
        elevation = ctx.dp(6f)
    }

    /** Billeder at vælge imellem under teksten, og en knap for "ligegyldigt". [onPick] får billedets nummer eller -1. */
    class Picks(val pics: List<Bitmap>, val selected: Int, val onPick: (Int) -> Unit)

    /** [kind]: "spin", "ok", "err", "shape". [action] vises som knap til højre, [gain] som "+N", [picture] i stedet for ikonet. */
    fun show(kind: String, label: String, title: String, subtitle: String?, shape: Shape? = null, gain: Int? = null,
             action: String? = null, onAction: (() -> Unit)? = null, picture: Bitmap? = null, choose: Picks? = null, onClose: (() -> Unit)? = null) {
        val err = kind == "err"
        background = Ui.rounded(context, Ui.PANEL, 18f, if (err) 0x73FF7A8A else Ui.LINE)
        // Hjulet får lov at køre videre, når kun teksten skifter.
        if (kind != "spin" || !spinning) {
            tile.removeAllViews()
            tile.background = if (err) Ui.rounded(context, 0x29FF7A8A, 11f) else Ui.gradient(context, 11f)
            val inner: View = when {
                picture != null -> photo(picture)
                kind == "spin" -> Spinner(context)
                err -> Ui.icon(context, R.drawable.ic_alert, Ui.RED, 22)
                kind == "shape" && shape != null -> MiniShape(context, shape)
                kind == "shape" -> Ui.icon(context, R.drawable.ic_lucky, Color.WHITE, 20)
                else -> Ui.icon(context, R.drawable.ic_check, Color.WHITE, 18)
            }
            val side = if (picture != null) -1 else -2
            tile.addView(inner, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        }
        spinning = kind == "spin"
        small.text = label.uppercase()
        big.text = title
        sub.text = subtitle ?: ""
        sub.visibility = if (subtitle == null) View.GONE else View.VISIBLE
        right.removeAllViews()
        when {
            // Kortet tager imod tryk, når det har en knap, så det skal også kunne lukkes.
            action != null -> right.addView(Ui.horizontal(context).apply {
                addView(Ui.button(context, action, "sec", small = true) { onAction?.invoke() })
                addView(Ui.icon(context, R.drawable.ic_close, Ui.MUTED, 40).apply {
                    val q = context.dp(11); setPadding(q, q, q, q); contentDescription = "Close"
                    setOnClickListener { onClose?.invoke() }
                })
            })
            gain != null -> right.addView(GainText(context, "+$gain"))
        }
        picks.removeAllViews()
        picks.visibility = if (choose == null) View.GONE else View.VISIBLE
        choose?.let { ch ->
            fun add(v: View, i: Int, name: String) {
                v.contentDescription = name; v.isSelected = i == ch.selected
                picks.addView(v, Ui.lp(0, context.dp(56), 1f).apply { if (i != 0) marginStart = context.dp(6) })
            }
            ch.pics.forEachIndexed { i, b ->
                add(photo(b).apply {
                    val q = context.dp(4); setPadding(q, q, q, q)
                    background = Ui.rounded(context, 0x12FFFFFF, 11f, if (i == ch.selected) Ui.CYAN else Ui.LINE)
                    isFocusable = true; setOnClickListener { ch.onPick(i) }
                }, i, "Reward ${i + 1}")
            }
            add(Ui.button(context, "Any", "sec", small = true) { ch.onPick(-1) }.apply { setPadding(0, 0, 0, 0) }, -1, "Any")
        }
    }

    private fun photo(b: Bitmap) = ImageView(context).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER }

    private class Spinner(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = ctx.dp(2.5f) }
        private val rect = RectF()
        private var a = 0f
        private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 800; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { a = it.animatedValue as Float; invalidate() }
        }
        init { layoutParams = FrameLayout.LayoutParams(ctx.dp(20), ctx.dp(20)) }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(20), context.dp(20))
        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
        override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); anim.run(v) }
        override fun onDraw(c: Canvas) {
            val i = p.strokeWidth; rect.set(i, i, width - i, height - i)
            p.color = 0x40FFFFFF; c.drawOval(rect, p)
            p.color = Color.WHITE; c.drawArc(rect, a, 100f, false, p)
        }
    }

    private class MiniShape(ctx: Context, private val s: Shape?) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(26), context.dp(26))
        override fun onDraw(c: Canvas) {
            val pat = s?.pattern ?: return
            val rows = pat.maxOf { it.first } + 1; val cols = pat.maxOf { it.second } + 1
            val cell = context.dp(8f); val step = context.dp(9f)
            val ox = (width - (cols * step - (step - cell))) / 2f; val oy = (height - (rows * step - (step - cell))) / 2f
            for ((r, col) in pat) c.drawRoundRect(ox + col * step, oy + r * step, ox + col * step + cell, oy + r * step + cell, context.dp(2f), context.dp(2f), p)
        }
    }

    private class GainText(ctx: Context, s: String) : TextView(ctx) {
        init { text = s; textSize = 15f; typeface = Ui.HEAVY; setPadding(ctx.dp(4), 0, ctx.dp(4), 0) }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            super.onSizeChanged(w, h, ow, oh)
            paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, Ui.GRAD, null, Shader.TileMode.CLAMP)
        }
    }
}
