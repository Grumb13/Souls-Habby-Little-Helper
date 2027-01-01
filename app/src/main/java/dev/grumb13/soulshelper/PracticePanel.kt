package dev.grumb13.soulshelper

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.HeroTracker
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.MimicTracker
import dev.grumb13.soulshelper.game.PetMemory

/** Kun synlig i øvelsen. Ingen adgang til testpladens facit. */
internal class PracticePanel(ctx: Context, val tool: ToolId, accent: Int) : LinearLayout(ctx) {
    private val header = Ui.text(ctx, "", 12f, accent, Ui.HEAVY)
    private val note = Ui.text(ctx, "", 12f, Ui.ON, Ui.BOLD)
    private val detail = Ui.text(ctx, "", 11.5f, Ui.MUTED)
    private val diagram = Diagram(ctx)
    private val body = Ui.vertical(ctx)
    private val scroll = ScrollView(ctx)
    private val intro = when (tool) {
        ToolId.HERO -> "Watch the spaces, not the backs. Two lighter spaces reveal a swap, even when cards overlap."
        ToolId.PETS -> "The helper compares visible pictures. Matching numbers mean it remembers a pair."
        ToolId.BINGO -> "You pick one tile. The game picks another at random. Each complete line lights a chest, up to four."
        ToolId.MIMIC -> "Block the way to the edge. The helper looks for a large enclosure that can hold the Mimic."
        ToolId.LUCKY -> "The helper weighs placements for the current block and Hold. More tiles now doesn't always mean fewer moves later."
        ToolId.SWEET -> "The helper compares up to two swaps for a better gate chance or more gold tiles."
        ToolId.COLLAGE -> "Choose a team and its gear, then take each picture. Filled slots in the camera bar show what you have saved."
    }

    init {
        orientation = VERTICAL
        background = Ui.rounded(ctx, Ui.PANEL, 16f, Ui.LINE)
        setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(5))
        header.minHeight = ctx.dp(36); header.gravity = android.view.Gravity.CENTER_VERTICAL
        addView(header, Ui.lp())
        val row = Ui.horizontal(ctx)
        row.addView(diagram, Ui.lp(ctx.dp(84), ctx.dp(64)).apply { marginEnd = ctx.dp(8) })
        row.addView(body, Ui.lp(0, -2, 1f))
        body.addView(note); body.addView(detail)
        // Fast højde: brættet må ikke flytte sig, når forklaringen får diagram eller flere linjer midt i en runde.
        val fixed = if (tool == ToolId.COLLAGE) -2 else ctx.dp(70f * ctx.resources.configuration.fontScale.coerceIn(1f, 1.3f)).toInt()
        scroll.addView(row); addView(scroll, Ui.lp(-1, fixed))
        header.setOnClickListener { expand(scroll.visibility != VISIBLE) }
        expand(true); reset()
    }

    /** Højden med forklaringen åben. Pladsen holdes fri, selv når panelet er foldet sammen. */
    var openHeight = 0
        private set

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (scroll.visibility == VISIBLE) openHeight = b - t
    }

    private fun expand(on: Boolean) {
        header.text = if (on) "How it works    ▴" else "How it works    ▾"
        header.contentDescription = if (on) "Collapse explanation" else "Show how it works"
        scroll.visibility = if (on) VISIBLE else GONE
    }

    // Lad store skrifttyper rulle inden i kortet i stedet for at dække brættet.
    // Testbænken sætter [heightLimit], så panelet aldrig overlapper bundknapperne.
    var heightLimit: Int = -1
        set(value) {
            if (field != value) { field = value; requestLayout() }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val share = when (tool) {
            ToolId.HERO -> 0.245f
            ToolId.SWEET -> 0.165f
            ToolId.COLLAGE -> 0.13f
            else -> 0.215f
        }
        val total = MeasureSpec.getSize(heightMeasureSpec)
        val height = if (heightLimit > 0) minOf(total, heightLimit) else total
        val max = (height * share).toInt()
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST))
    }

    fun reset() = hint("", intro)
    fun hint(title: String, sub: String?) {
        diagram.visibility = GONE
        note.text = title; note.visibility = if (title.isEmpty()) GONE else VISIBLE
        detail.text = sub ?: intro
    }

    fun tiles(open: Int, suggested: Int, description: String) {
        diagram.show(5, 5, description) { i ->
            val bit = 1 shl i
            Cell(when {
                suggested and bit != 0 -> Ui.CYAN
                open and bit != 0 -> 0xFF68439D.toInt()
                else -> Ui.LINE
            }, if (suggested and bit != 0) "+" else "")
        }
    }

    fun swap(from: Int, to: Int) {
        diagram.show(6, 6, "Swap row ${from / 6 + 1}, column ${from % 6 + 1} with row ${to / 6 + 1}, column ${to % 6 + 1}", Pair(from, to)) { i ->
            Cell(if (i == from || i == to) Ui.CYAN else Ui.LINE)
        }
    }

    fun pets(st: PetMemory.State) {
        if (st.checking || st.known == 0) return
        detail.text = context.getString(R.string.practice_pet_pairs, st.known)
        diagram.show(4, 3, "Remembered pairs: ${st.known}") { i ->
            val id = st.pair.getOrNull(i) ?: -1
            Cell(if (i in st.done) 0xFF237763.toInt() else if (id >= 0) 0xFF68439D.toInt() else Ui.LINE,
                if (id < 0) "?" else (id + 1).toString())
        }
    }

    fun mimic(st: MimicTracker.State, a: Mimic.Advice) {
        if (a.cell < 0 || st.at < 0) return
        val hops = Mimic.hops(st.open and Mimic.bit(a.cell).inv(), st.at)
        val count = java.lang.Long.bitCount(hops)
        val description = resources.getQuantityString(R.plurals.practice_mimic_hops, count, count)
        detail.text = context.getString(R.string.practice_mimic_key, detail.text, description)
        diagram.show(7, 7, description) { i ->
            val bit = Mimic.bit(i)
            Cell(when {
                i == st.at -> Ui.ON
                i == a.cell -> 0xFFFFCB55.toInt()
                hops and bit != 0L -> Ui.CYAN
                a.walls and bit != 0L -> 0xFFBA89FF.toInt()
                st.open and bit == 0L -> 0
                else -> 0xFF525269.toInt()
            })
        }
    }

    fun hero(st: HeroTracker.State, size: Int, pair: Pair<Int, Int>?) {
        if (size !in listOf(3, 4, 6) || st.slot !in 0 until size) return
        val cols = if (size == 4) 2 else 3
        val label = if (st.swaps == 0) "Gold marks the hero. Watch which two spaces clear." else
            "${st.swaps}/${HeroTracker.usualSwaps(size)} swaps detected" + (pair?.let { " · ${it.first + 1} ↔ ${it.second + 1}" } ?: "")
        detail.text = label
        diagram.show(cols, size / cols, "$label. Hero at ${st.slot + 1}", pair) { i ->
            Cell(when {
                i == st.slot -> if (st.sure) 0xFFFFD469.toInt() else 0xFFFF954A.toInt()
                i == pair?.first || i == pair?.second -> Ui.CYAN
                else -> 0xFF42455D.toInt()
            }, (i + 1).toString())
        }
    }

    private data class Cell(val color: Int, val label: String = "")
    private class Diagram(ctx: Context) : View(ctx) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.HEAVY }
        private var cells = emptyList<Cell>()
        private var cols = 1
        private var rows = 1
        private var pair: Pair<Int, Int>? = null
        private val dash = DashPathEffect(floatArrayOf(ctx.dp(3f), ctx.dp(2f)), 0f)
        fun show(w: Int, h: Int, description: String, link: Pair<Int, Int>? = null, cell: (Int) -> Cell) {
            cols = w; rows = h; cells = List(w*h, cell); pair = link
            contentDescription = description; visibility = VISIBLE; invalidate()
        }
        override fun onDraw(c: Canvas) {
            val pitch = minOf(width.toFloat()/cols, height/(rows + if (cols == 7) 0.5f else 0f))
            val r = pitch * 0.42f
            fun x(i: Int) = width/2f + (i % cols - (cols-1)/2f)*pitch
            fun y(i: Int) = height/2f + (i / cols - (rows-1)/2f + if (cols != 7) 0f else if (i%cols%2 == 1) 0.25f else -0.25f)*pitch
            for ((i, cell) in cells.withIndex()) {
                pen.color = cell.color
                c.drawRoundRect(x(i)-r,y(i)-r,x(i)+r,y(i)+r,r*0.32f,r*0.32f,pen)
            }
            pair?.let { (a,b) ->
                pen.color = Ui.CYAN; pen.pathEffect = dash; pen.strokeWidth = context.dp(2f)
                c.drawLine(x(a),y(a),x(b),y(b),pen); pen.pathEffect = null
            }
            pen.textSize = r * 1.15f
            for ((i, cell) in cells.withIndex()) if (cell.label.isNotEmpty()) {
                pen.color = if (cell.color == Ui.CYAN || cell.color == 0xFFFFD469.toInt() || cell.color == 0xFFFF954A.toInt()) Ui.BG else Ui.ON
                c.drawText(cell.label,x(i),y(i)-(pen.ascent()+pen.descent())/2,pen)
            }
        }
    }

    companion object {
        // Kun hovedtråden. Afmeldes ved pause; svag, så en gammel aktivitet aldrig fastholdes.
        private var ref: java.lang.ref.WeakReference<PracticePanel>? = null
        var active: PracticePanel?
            get() = ref?.get()
            set(v) { ref = v?.let { java.lang.ref.WeakReference(it) } }
        fun forTool(id: ToolId?) = active?.takeIf { it.tool == id }
    }
}
