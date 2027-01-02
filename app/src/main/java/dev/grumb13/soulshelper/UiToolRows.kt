package dev.grumb13.soulshelper

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

private const val EVENT_ROW_MIN_DP = 56
private const val EVENT_ICON_SIZE_DP = 32
private const val RADIUS_EVENT_ICON_DP = 10f
private const val BANNER_ROW_MIN_DP = 62
private const val ROW_END_PAD_DP = 8
private const val BANNER_FADE_ALPHA = 0x40
private const val RADIUS_BANNER_DP = 12f
private const val BANNER_ICON_SIZE_DP = 40
private const val BANNER_ICON_START_DP = 22
private const val BANNER_TEXT_START_DP = 84
private const val CARD_TEXT_START_DP = 22
private const val PLAIN_TEXT_START_DP = 12
private const val TEXT_SIZE_SUB = 11f
private const val IDLE_ALPHA_SLIDER_MAX = 70
private const val IDLE_ALPHA_MIN = 30
private const val SLIDER_WIDTH_DP = 130
private const val LAYOUT_WRAP_CONTENT = -2

/** Baggrunden til en event-række: bannerkortet, og uden banner en farvet gradient bag ikonet. */
private fun Ui.eventRowBackground(ctx: Context, ban: Int?, color: Int): Drawable {
    val card = bannerCard(
        ctx,
        ban,
        0xFF1A1838.toInt(),
        TEXT_SIZE_SMALL,
        withAlpha(color, BANNER_FADE_ALPHA),
        fadeStart = 0.25f,
        fadeEnd = 0.70f
    )
    if (ban != null) return card
    return android.graphics.drawable.LayerDrawable(arrayOf(card,
        android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(
            withAlpha(color, BANNER_FADE_ALPHA),
            withAlpha(color, 0),
            withAlpha(color, 0)
        )).apply {
            cornerRadius = ctx.dp(RADIUS_BANNER_DP)
        }))
}

/** Række for et event med dets banner bag teksten (eller ikon, når appen er bygget uden bannere). */
fun Ui.eventRow(
    ctx: Context,
    e: Event,
    sub: String,
    control: View? = null
): LinearLayout = row(ctx, e.name, sub, control).apply {
    val ban = e.banner
    // Uden eget banner (Screenshot): samme kort som de andre, med ikonet midt på bannerets plads.
    // I en app helt uden bannere er alle rækker enkle ikonrækker.
    val card = ban != null || Content.tools.any { it.banner != null }
    if (!card) {
        minimumHeight = ctx.dp(EVENT_ROW_MIN_DP)
        addView(iconTile(ctx, e.icon, e.color, EVENT_ICON_SIZE_DP, RADIUS_EVENT_ICON_DP), 0)
    } else {
        minimumHeight = ctx.dp(BANNER_ROW_MIN_DP)
        setPadding(0, ctx.dp(ROW_VERTICAL_PAD_DP), ctx.dp(ROW_END_PAD_DP), ctx.dp(ROW_VERTICAL_PAD_DP))
        background = eventRowBackground(ctx, ban, e.color)
        layoutParams = lp().apply {
            topMargin = ctx.dp(ROW_VERTICAL_PAD_DP)
            bottomMargin = ctx.dp(ROW_VERTICAL_PAD_DP)
        }
        if (ban == null) addView(iconTile(ctx, e.icon, e.color, BANNER_ICON_SIZE_DP, RADIUS_BANNER_DP).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = ctx.dp(BANNER_ICON_START_DP)
        }, 0)
    }
    val col = getChildAt(if (ban == null) 1 else 0) as LinearLayout
    (col.getChildAt(0) as TextView).typeface = BOLD
    (col.layoutParams as LinearLayout.LayoutParams).apply {
        marginStart = ctx.dp(
            if (ban != null) BANNER_TEXT_START_DP else if (card) CARD_TEXT_START_DP else PLAIN_TEXT_START_DP
        )
        marginEnd = ctx.dp(ROW_END_PAD_DP)
    }
}

/**
 * Alle værktøjer i én ens liste, i appen og i boblens ark. Et tryk på en række folder dens
 * indstillinger ud; "Start" virker også, når den er foldet ind.
 */
@Suppress("LongParameterList")   // kaldes fra HelperService og MainActivity med faste parametre
fun Ui.toolList(ctx: Context, prefs: Prefs, inApp: Boolean, onExpanded: ((View) -> Unit)? = null,
             onPractice: ((ToolId) -> Unit)? = null, onStart: (ToolId) -> Unit): View =
    groupList(ctx, Content.tools.map { e ->
        val id = e.tool!!
        val head = eventRow(ctx, e, toolSubtitle(e), button(ctx, "Start", small = true) {
            onStart(id)
        }.apply { contentDescription = "Start ${e.name}" })
        val box = vertical(ctx)
        if (inApp && onPractice != null) box.addView(button(ctx, "Practice ${e.name}", "sec") {
            onPractice(id)
        }, lp())
        toolGoalRow(ctx, prefs, id)?.let { box.addView(it) }
        if (inApp) box.addView(row(ctx, "Show in bubble", null, Ui.Switch(ctx, prefs.inBubble(e.id)) {
            prefs.setInBubble(e.id, it)
        }.apply {
            contentDescription = "Show ${e.name} in bubble"
        }))
        if (id != ToolId.COLLAGE) box.addView(calibrationRow(ctx, prefs, id))
        if (box.childCount == 0) return@map head      // intet at folde ud
        val item = vertical(ctx).apply { addView(head); addView(box, lp()) }
        collapsible(ctx, head, box,
            CollapsibleState(prefs.toolOpen(e.id), { prefs.setToolOpen(e.id, it) }) { onExpanded?.invoke(item) })
        item
    })

/** Underteksten under værktøjets navn i listen. */
private fun Ui.toolSubtitle(e: Event): String = when (e.tool) {
    ToolId.LUCKY -> "Shows where each block goes"
    ToolId.PETS -> "Start it before the round begins"
    ToolId.BINGO -> "Marks the best slot to open"
    ToolId.MIMIC -> "Marks the best tile to bomb"
    ToolId.SWEET -> "Shows what to swap before you draw"
    ToolId.HERO -> "Follows the card. Needs screen recording"
    ToolId.COLLAGE, null -> e.subtitle
}

/** Værktøjets mål-række (Lucky, Bingo, Sweet), eller null når det ikke har et mål i listen. */
private fun Ui.toolGoalRow(ctx: Context, prefs: Prefs, id: ToolId): View? = when (id) {
    ToolId.LUCKY -> luckyGoalRow(ctx, prefs)
    ToolId.BINGO -> bingoGoalRow(ctx, prefs)
    ToolId.SWEET -> sweetGoalRow(ctx, prefs)
    else -> null
}

/** Målet i Lucky Puzzle, ens i appen og boblen. */
fun Ui.luckyGoalRow(ctx: Context, prefs: Prefs): View =
    row(ctx, "Goal per round", "80 % opens the round chest",
        segmented(ctx, listOf("80 %", "Full"), if (prefs.luckyFull) 1 else 0) { prefs.luckyFull = it == 1 })

/** Værktøjets gemte kalibrering, med en knap der sletter den, så der måles forfra ved næste start. */
fun Ui.calibrationRow(ctx: Context, prefs: Prefs, id: ToolId): View {
    // Find a Hero måler bordet i hver runde under optagelsen, så der er intet at gemme.
    if (id == ToolId.HERO) return row(ctx, "Calibration", "Measured live in every round, nothing is saved")
    val sub = text(ctx, "", TEXT_SIZE_SUB, MUTED).apply { setPadding(0, ctx.dp(2), 0, 0) }
    lateinit var delete: View
    fun paint() {
        val has = prefs.savedGrid(id) != null
        sub.text = if (has) "Saved, and used on every start" else "Not saved yet. Made on the next start"
        delete.visibility = if (has) View.VISIBLE else View.GONE
    }
    delete = button(ctx, "Delete", "danger", small = true) { prefs.setSavedGrid(id, null); paint() }
    delete.contentDescription = "Delete saved calibration"
    paint()
    return row(ctx, "Calibration", null, delete).apply { (getChildAt(0) as LinearLayout).addView(sub) }
}

/** Målet i Sweet Gift, ens i appen og boblen. */
fun Ui.sweetGoalRow(ctx: Context, prefs: Prefs): View =
    row(ctx, "Goal", "The Golden Board always goes for gold tiles",
        segmented(ctx, listOf("Gate", "Gold"), if (prefs.sweetGold) 1 else 0) { prefs.sweetGold = it == 1 })

/** Målet i Magic Bingo, ens i appen og boblen. Tallene er regnet ud i BingoTest.goalOdds. */
fun Ui.bingoGoalRow(ctx: Context, prefs: Prefs): View =
    row(ctx, "Goal", "Most: 96.7 % get 3 or more, 25.9 % get 4\nFour: 94.7 % get 3 or more, 26.2 % get 4",
        segmented(ctx, listOf("Most", "Four"), if (prefs.bingoFour) 1 else 0) { prefs.bingoFour = it == 1 })

/** Boblens synlighed i hvile, ens i appen og boblen. */
fun Ui.opacityRow(ctx: Context, prefs: Prefs): View = row(ctx, "Idle opacity", null, SeekBar(ctx).apply {
    max = IDLE_ALPHA_SLIDER_MAX; progress = prefs.idleAlpha - IDLE_ALPHA_MIN
    progressTintList = ColorStateList.valueOf(VIOLET); thumbTintList = ColorStateList.valueOf(ON)
    contentDescription = "Idle opacity"
    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) {
            if (user) prefs.idleAlpha = v + IDLE_ALPHA_MIN
        }
        override fun onStartTrackingTouch(s: SeekBar?) = Unit
        override fun onStopTrackingTouch(s: SeekBar?) = Unit
    })
    layoutParams = LinearLayout.LayoutParams(ctx.dp(SLIDER_WIDTH_DP), LAYOUT_WRAP_CONTENT)
})
