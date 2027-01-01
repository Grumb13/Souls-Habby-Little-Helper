package dev.grumb13.soulshelper

import android.annotation.SuppressLint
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
@SuppressLint("ViewConstructor")
internal class PracticePanel(ctx: Context, val tool: ToolId, accent: Int) : LinearLayout(ctx) {
    private val header = Ui.text(ctx, "", sp = 12f, color = accent, face = Ui.HEAVY)
    private val note = Ui.text(ctx, "", sp = 12f, color = Ui.ON, face = Ui.BOLD)
    private val detail = Ui.text(ctx, "", sp = 11.5f, color = Ui.MUTED)
    private val diagram = Diagram(ctx)
    private val body = Ui.vertical(ctx)
    private val scroll = ScrollView(ctx)
    private val intro = when (tool) {
        ToolId.HERO -> "Watch the spaces, not the backs. Two lighter spaces reveal a swap, even when cards overlap."
        ToolId.PETS -> "The helper compares visible pictures. Matching numbers mean it remembers a pair."
        ToolId.BINGO ->
            "You pick one tile. The game picks another at random. Each complete line lights a chest, up to four."
        ToolId.MIMIC -> "Block the way to the edge. The helper looks for a large enclosure that can hold the Mimic."
        ToolId.LUCKY ->
            "The helper weighs placements for the current block and Hold. More tiles now doesn't always mean fewer " +
                "moves later."
        ToolId.SWEET -> "The helper compares up to two swaps for a better gate chance or more gold tiles."
        ToolId.COLLAGE ->
            "Choose a team and its gear, then take each picture. Filled slots in the camera bar show what you have " +
                "saved."
    }

    init {
        orientation = VERTICAL
        background = Ui.rounded(ctx, Ui.PANEL, radiusDp = 16f, strokeColor = Ui.LINE)
        setPadding(ctx.dp(PANEL_SIDE_PAD_DP), 0, ctx.dp(PANEL_SIDE_PAD_DP), ctx.dp(PANEL_BOTTOM_PAD_DP))
        header.minHeight = ctx.dp(HEADER_MIN_HEIGHT_DP); header.gravity = android.view.Gravity.CENTER_VERTICAL
        addView(header, Ui.lp())
        val row = Ui.horizontal(ctx)
        row.addView(diagram, Ui.lp(ctx.dp(DIAGRAM_WIDTH_DP), ctx.dp(DIAGRAM_HEIGHT_DP)).apply {
            marginEnd = ctx.dp(DIAGRAM_MARGIN_END_DP)
        })
        row.addView(body, Ui.lp(0, LAYOUT_WRAP_CONTENT, FULL_WEIGHT))
        body.addView(note); body.addView(detail)
        // Fast højde: brættet må ikke flytte sig, når forklaringen får diagram eller flere linjer midt i en runde.
        val fixed = if (tool == ToolId.COLLAGE) LAYOUT_WRAP_CONTENT
            else ctx.dp(PANEL_EXPANDED_HEIGHT_DP *
                ctx.resources.configuration.fontScale.coerceIn(1f, MAX_FONT_SCALE)).toInt()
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
            ToolId.HERO -> HERO_PANEL_SHARE
            ToolId.SWEET -> SWEET_PANEL_SHARE
            ToolId.COLLAGE -> COLLAGE_PANEL_SHARE
            else -> DEFAULT_PANEL_SHARE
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
        diagram.show(w = 5, h = 5, description) { i ->
            val bit = 1 shl i
            Cell(when {
                suggested and bit != 0 -> Ui.CYAN
                open and bit != 0 -> TILE_OPEN_COLOUR
                else -> Ui.LINE
            }, if (suggested and bit != 0) "+" else "")
        }
    }

    fun swap(from: Int, to: Int) {
        diagram.show(
            w = SWEET_GRID_SIZE,
            h = SWEET_GRID_SIZE,
            "Swap row ${from / SWEET_GRID_SIZE + 1}, column ${from % SWEET_GRID_SIZE + 1} with row " +
                "${to / SWEET_GRID_SIZE + 1}, column ${to % SWEET_GRID_SIZE + 1}",
            Pair(from, to)
        ) { i ->
            Cell(if (i == from || i == to) Ui.CYAN else Ui.LINE)
        }
    }

    fun pets(st: PetMemory.State) {
        if (st.checking || st.known == 0) return
        detail.text = context.getString(R.string.practice_pet_pairs, st.known)
        diagram.show(w = 4, h = 3, "Remembered pairs: ${st.known}") { i ->
            val id = st.pair.getOrNull(i) ?: -1
            Cell(if (i in st.done) PAIR_DONE_COLOUR else if (id >= 0) TILE_OPEN_COLOUR else Ui.LINE,
                if (id < 0) "?" else (id + 1).toString())
        }
    }

    fun mimic(st: MimicTracker.State, a: Mimic.Advice) {
        if (a.cell < 0 || st.at < 0) return
        val hops = Mimic.hops(st.open and Mimic.bit(a.cell).inv(), st.at)
        val count = java.lang.Long.bitCount(hops)
        val description = resources.getQuantityString(R.plurals.practice_mimic_hops, count, count)
        detail.text = context.getString(R.string.practice_mimic_key, detail.text, description)
        diagram.show(w = 7, h = 7, description) { i ->
            val bit = Mimic.bit(i)
            Cell(when {
                i == st.at -> Ui.ON
                i == a.cell -> MIMIC_ADVICE_COLOUR
                hops and bit != 0L -> Ui.CYAN
                a.walls and bit != 0L -> MIMIC_WALL_COLOUR
                st.open and bit == 0L -> 0
                else -> MIMIC_EMPTY_COLOUR
            })
        }
    }

    fun hero(st: HeroTracker.State, size: Int, pair: Pair<Int, Int>?) {
        if (size !in listOf(HERO_CARDS_3, HERO_CARDS_4, HERO_CARDS_6) || st.slot !in 0 until size) return
        val cols = if (size == HERO_CARDS_4) 2 else HERO_CARDS_3
        val label = if (st.swaps == 0) "Gold marks the hero. Watch which two spaces clear." else
            "${st.swaps}/${HeroTracker.usualSwaps(size)} swaps detected" + (pair?.let {
                " · ${it.first + 1} ↔ ${it.second + 1}"
            } ?: "")
        detail.text = label
        diagram.show(cols, size / cols, "$label. Hero at ${st.slot + 1}", pair) { i ->
            Cell(when {
                i == st.slot -> if (st.sure) HERO_SURE_COLOUR else HERO_UNSURE_COLOUR
                i == pair?.first || i == pair?.second -> Ui.CYAN
                else -> HERO_EMPTY_COLOUR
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
        private val dash = DashPathEffect(floatArrayOf(ctx.dp(DASH_ON_DP), ctx.dp(2f)), 0f)
        fun show(w: Int, h: Int, description: String, link: Pair<Int, Int>? = null, cell: (Int) -> Cell) {
            cols = w; rows = h; cells = List(w*h, cell); pair = link
            contentDescription = description; visibility = VISIBLE; invalidate()
        }
        override fun onDraw(c: Canvas) {
            val pitch = minOf(width.toFloat()/cols,
                height/(rows + if (cols == MIMIC_COLS) MIMIC_ROW_COMPACT else 0f))
            val r = pitch * CELL_RADIUS_RATIO
            fun x(i: Int) = width/2f + (i % cols - (cols-1)/2f)*pitch
            fun y(i: Int) =
                height/2f + (i / cols - (rows-1)/2f +
                    if (cols != MIMIC_COLS) 0f else if (i%cols%2 == 1) MIMIC_ROW_SHIFT else -MIMIC_ROW_SHIFT)*pitch
            for ((i, cell) in cells.withIndex()) {
                pen.color = cell.color
                c.drawRoundRect(x(i)-r,y(i)-r,x(i)+r,y(i)+r,r*CELL_CORNER_RATIO,r*CELL_CORNER_RATIO,pen)
            }
            pair?.let { (a,b) ->
                pen.color = Ui.CYAN; pen.pathEffect = dash; pen.strokeWidth = context.dp(2f)
                c.drawLine(x(a),y(a),x(b),y(b),pen); pen.pathEffect = null
            }
            pen.textSize = r * CELL_LABEL_SCALE
            for ((i, cell) in cells.withIndex()) if (cell.label.isNotEmpty()) {
                pen.color = if (cell.color == Ui.CYAN ||
                    cell.color == HERO_SURE_COLOUR ||
                    cell.color == HERO_UNSURE_COLOUR) Ui.BG
                    else Ui.ON
                c.drawText(cell.label,x(i),y(i)-(pen.ascent()+pen.descent())/2,pen)
            }
        }
    }

    companion object {
        private const val PANEL_SIDE_PAD_DP = 12
        private const val PANEL_BOTTOM_PAD_DP = 5
        private const val HEADER_MIN_HEIGHT_DP = 36
        private const val DIAGRAM_WIDTH_DP = 84
        private const val DIAGRAM_HEIGHT_DP = 64
        private const val DIAGRAM_MARGIN_END_DP = 8
        private const val PANEL_EXPANDED_HEIGHT_DP = 70f
        private const val MAX_FONT_SCALE = 1.3f
        private const val HERO_PANEL_SHARE = 0.245f
        private const val SWEET_PANEL_SHARE = 0.165f
        private const val COLLAGE_PANEL_SHARE = 0.13f
        private const val DEFAULT_PANEL_SHARE = 0.215f
        private const val SWEET_GRID_SIZE = 6
        private const val TILE_OPEN_COLOUR = 0xFF68439D.toInt()
        private const val PAIR_DONE_COLOUR = 0xFF237763.toInt()
        private const val MIMIC_ADVICE_COLOUR = 0xFFFFCB55.toInt()
        private const val MIMIC_WALL_COLOUR = 0xFFBA89FF.toInt()
        private const val MIMIC_EMPTY_COLOUR = 0xFF525269.toInt()
        private const val HERO_CARDS_4 = 4
        private const val HERO_CARDS_3 = 3
        private const val HERO_CARDS_6 = 6
        private const val FULL_WEIGHT = 1f
        private const val LAYOUT_WRAP_CONTENT = -2
        private const val HERO_SURE_COLOUR = 0xFFFFD469.toInt()
        private const val HERO_UNSURE_COLOUR = 0xFFFF954A.toInt()
        private const val HERO_EMPTY_COLOUR = 0xFF42455D.toInt()
        private const val DASH_ON_DP = 3f
        private const val MIMIC_COLS = 7
        private const val MIMIC_ROW_COMPACT = 0.5f
        private const val MIMIC_ROW_SHIFT = 0.25f
        private const val CELL_RADIUS_RATIO = 0.42f
        private const val CELL_CORNER_RATIO = 0.32f
        private const val CELL_LABEL_SCALE = 1.15f
        // Kun hovedtråden. Afmeldes ved pause; svag, så en gammel aktivitet aldrig fastholdes.
        private var ref: java.lang.ref.WeakReference<PracticePanel>? = null
        var active: PracticePanel?
            get() = ref?.get()
            set(v) { ref = v?.let { java.lang.ref.WeakReference(it) } }
        fun forTool(id: ToolId?) = active?.takeIf { it.tool == id }
    }
}
