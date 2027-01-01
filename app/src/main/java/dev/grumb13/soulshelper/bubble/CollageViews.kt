package dev.grumb13.soulshelper.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.collage.CollageLayout
import dev.grumb13.soulshelper.collage.CollageRenderer
import dev.grumb13.soulshelper.collage.CollageState
import dev.grumb13.soulshelper.collage.CollageStyle
import dev.grumb13.soulshelper.collage.Slot
import kotlin.math.hypot

/** Lille tegning af collagen for det valgte antal hold: grøn = hold, blå = gear. Følger målene i [CollageLayout]. */
@SuppressLint("ViewConstructor")
class LayoutSketch(ctx: Context, teams: Int, private val gear: Boolean, ratio: Float) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.HEAVY }
    private val layout = CollageLayout.of((0 until teams).toList(), if (gear) listOf(0, 1) else listOf(0), { ratio }, false, 300f)

    init { contentDescription = CollageLayout.rows(teams, gear).joinToString(", then ", "Layout: ") { "$it in a row" } }

    override fun onDraw(c: Canvas) {
        val k = minOf(width / layout.width, height / layout.height)
        c.translate((width - layout.width * k) / 2, (height - layout.height * k) / 2)
        for (cell in layout.cells) {
            p.color = if (cell.slot.page == 0) 0xFFA6E36B.toInt() else 0xFF6FB4FF.toInt()
            c.drawRoundRect(cell.x * k, cell.y * k, (cell.x + cell.w) * k, (cell.y + cell.h) * k, context.dp(3f), context.dp(3f), p)
            if (cell.slot.page > 0) continue
            p.color = Ui.BG; p.textSize = minOf(context.dp(16f), cell.w * k * 0.8f)
            c.drawText("${cell.slot.team + 1}", (cell.x + cell.w / 2) * k, (cell.y + cell.h / 2) * k + p.textSize * 0.36f, p)
        }
    }
}

/** Collagen på skærmen, tegnet præcis som filen bliver. Tryk eller knib zoomer, og træk flytter udsnittet. */
@SuppressLint("ViewConstructor")
class CollagePreview(ctx: Context, private val state: CollageState, private val style: () -> CollageStyle, private val high: Int,
                     private val picture: (Slot) -> Bitmap?) : View(ctx) {
    private var zoom = 1f; private var px = 0f; private var py = 0f      // px, py: midten af udsnittet i collagens mål
    private var look = style()
    private var layout = measure()

    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(zoom * d.scaleFactor, d.focusX, d.focusY); return true }
    })
    private val moves = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent) = performClick().let { zoomTo(if (zoom > 1f) 1f else 3f, e.x, e.y); true }
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
            if (zoom <= 1f) return false
            px += dx / k(); py += dy / k(); hold(); return true
        }
    })

    init {
        background = Ui.rounded(ctx, 0xFF07070F.toInt(), 14f); clipToOutline = true
        contentDescription = "Preview of the collage"
        px = layout.width / 2; py = layout.height / 2
    }

    private fun measure() = CollageRenderer.layout(state, look, 300f) { s -> picture(s)?.let { it.width to it.height } }

    /** Samme valg og zoom, men nye miniaturebilleder (målene kan have ændret sig). */
    fun picturesChanged() { layout = measure(); hold(); requestLayout(); invalidate() }

    fun update() { look = style(); layout = measure(); zoom = 1f; hold(); requestLayout() }

    /** Skærmpunkter pr. enhed i collagen. */
    private fun k() = zoom * minOf(width / layout.width, height / layout.height)

    private fun zoomTo(z: Float, x: Float, y: Float) {
        val ax = px + (x - width / 2f) / k(); val ay = py + (y - height / 2f) / k()
        zoom = z.coerceIn(1f, 8f)
        px = ax - (x - width / 2f) / k(); py = ay - (y - height / 2f) / k()
        hold()
    }

    /** Udsnittet må ikke glide ud over collagens kant. */
    private fun hold() {
        fun fix(v: Float, size: Float, view: Int): Float { val half = view / k() / 2; return if (half * 2 >= size) size / 2 else v.coerceIn(half, size - half) }
        if (width > 0 && height > 0) { px = fix(px, layout.width, width); py = fix(py, layout.height, height) }
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val mw = MeasureSpec.getSize(w)
        setMeasuredDimension(mw, minOf(high, (mw * layout.height / layout.width).toInt()))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = hold()

    override fun performClick(): Boolean { super.performClick(); return true }

    @SuppressLint("ClickableViewAccessibility")   // performClick kaldes fra onSingleTapUp
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (zoom > 1f || e.pointerCount > 1) parent.requestDisallowInterceptTouchEvent(true)
        pinch.onTouchEvent(e)
        if (!pinch.isInProgress) moves.onTouchEvent(e)
        return true
    }

    override fun onDraw(c: Canvas) {
        c.translate(width / 2f, height / 2f); c.scale(k(), k()); c.translate(-px, -py)
        CollageRenderer.draw(c, layout, look.crop, picture)
    }
}

/**
 * Træk på billedsiden: et billede ([Slot]) byttes med feltet, det slippes på; et holdnavn (Int) flytter hele holdet.
 * Uden træk er det et almindeligt tryk. [active] melder start og slut, så siden ikke tegnes om under fingeren.
 */
class CollageDrag(private val host: FrameLayout, private val active: (Boolean) -> Unit, private val drop: (Any, Any) -> Unit) {
    private class Spot(val view: View, val key: Any, val team: Int)
    private val spots = ArrayList<Spot>()
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop

    @SuppressLint("ClickableViewAccessibility")
    fun add(v: View, key: Any, team: Int, canDrag: Boolean, image: () -> Bitmap?) {
        spots += Spot(v, key, team)
        if (!canDrag) return
        var x0 = 0f; var y0 = 0f; var ghost: View? = null; var target: Spot? = null
        fun mark(s: Spot?) {
            if (s === target) return
            target?.view?.overlay?.clear()
            target = s
            s?.view?.let { t -> t.overlay.add(Ui.rounded(t.context, 0x3333D3EE, 10f, Ui.CYAN, 3f).apply { setBounds(0, 0, t.width, t.height) }) }
        }
        fun end() { ghost?.let { host.removeView(it) }; ghost = null; v.alpha = 1f; mark(null); active(false) }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; v.parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> {
                    if (ghost == null && hypot(e.rawX - x0, e.rawY - y0) > slop) {
                        ghost = (image()?.let { b -> ImageView(host.context).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP } }
                            ?: Ui.text(host.context, "Team ${team + 1}", 12f, Ui.ON, Ui.HEAVY).apply { gravity = Gravity.CENTER }).apply {
                            background = Ui.rounded(host.context, Ui.PANEL, 10f); clipToOutline = true
                            foreground = Ui.rounded(host.context, 0, 10f, Ui.CYAN, 2f); elevation = host.context.dp(16f)
                        }
                        host.addView(ghost, FrameLayout.LayoutParams(v.width, v.height))
                        v.alpha = 0.3f; active(true)
                    }
                    ghost?.let { g ->
                        val at = IntArray(2).also { host.getLocationOnScreen(it) }
                        g.translationX = e.rawX - at[0] - v.width / 2f; g.translationY = e.rawY - at[1] - v.height * 0.6f
                        mark(over(e.rawX, e.rawY, key))
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val to = target; val dragged = ghost != null
                    end()
                    if (!dragged) v.performClick() else if (to != null && to.key != key) drop(key, to.key)
                }
                MotionEvent.ACTION_CANCEL -> end()
            }
            true
        }
    }

    private fun over(x: Float, y: Float, key: Any): Spot? {
        // Kun den del, der kan ses: et felt rullet ud af listen ligger ellers usynligt under knapperne.
        val hit = spots.firstOrNull { s ->
            val r = Rect(); val on = IntArray(2); val at = IntArray(2)
            s.view.getLocationOnScreen(on); s.view.getLocationInWindow(at)
            s.view.getGlobalVisibleRect(r) && r.contains(x.toInt() - on[0] + at[0], y.toInt() - on[1] + at[1])
        } ?: return null
        // Et hold kan slippes hvor som helst på et andet hold; et billede kun på et billedfelt.
        return if (key is Int) spots.firstOrNull { it.key == hit.team } else hit.takeIf { it.key is Slot }
    }
}
