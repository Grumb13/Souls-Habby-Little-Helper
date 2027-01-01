package dev.grumb13.soulshelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import dev.grumb13.soulshelper.Ui.dp
import dev.grumb13.soulshelper.game.Board
import kotlin.random.Random

private const val WRAP_CONTENT_SIZE = -2
private const val HERO_CARDS_3 = 3
private const val HERO_CARDS_4 = 4
private const val HERO_CARDS_6 = 6
private const val HERO_INITIAL_SWAP_MS = 260L
private const val HERO_CARDS_LABEL_MARGIN_END_DP = 8
private const val HERO_SLOT3_X0 = 86f
private const val HERO_SLOT3_X1 = 180f
private const val HERO_SLOT3_X2 = 273f
private const val HERO_SLOT3_Y = 531f
private const val HERO_SLOT4_X0 = 127f
private const val HERO_SLOT4_X1 = 233f
private const val HERO_SLOT4_Y0 = 485f
private const val HERO_SLOT4_Y1 = 586f
private const val HERO_SLOT6_X0 = 90f
private const val HERO_SLOT6_X1 = 180f
private const val HERO_SLOT6_X2 = 270f
private const val HERO_SLOT6_Y0 = 485f
private const val HERO_SLOT6_Y1 = 586f
private const val HERO_LOOK_TO_SHUFFLE_MS = 450L
private const val HERO_LOOK_MS = 1800L
private const val HERO_PICK_TAIL_MS = 650L
private const val HERO_SWAP_MIN_MS = 240L
private const val HERO_SWAP_JITTER_MAX_MS = 70
private const val HERO_SWAP_GAP_MS = 85L
private const val HERO_WIDE_CARD_W_REF = 80f
private const val HERO_NARROW_CARD_W_REF = 70f
private const val HERO_WIDE_CARD_H_REF = 104f
private const val HERO_NARROW_CARD_H_REF = 90f
private const val HERO_TABLE_LEFT_REF = 24f
private const val HERO_TABLE_TOP_REF = 425f
private const val HERO_TABLE_RIGHT_REF = 336f
private const val HERO_TABLE_BOTTOM_REF = 652f
private const val HERO_TARGET_CENTER_X_REF = 180f
private const val HERO_TARGET_CENTER_Y_REF = 360f
private const val HERO_TARGET_CARD_W_REF = 62f
private const val HERO_TARGET_CARD_H_REF = 80f
private const val HERO_TARGET_LABEL_SIZE_REF = 14f
private const val HERO_TARGET_LABEL_OFFSET_Y_REF = 49f
private const val HERO_FLIP_MS = 280f
private const val HERO_FLIP_MIDPOINT = 0.5f
private const val HERO_HERO_BORDER_REF = 3.5f

/**
 * Syntetisk Find a Hero (3, 4 eller 6 kort) med 60 fps blandingsanimation, der passer med HeroScanner + HeroTracker.
 */
@SuppressLint("ViewConstructor")
private class HeroBenchView(ctx: Context, private val onStatus: (String) -> Unit) : BenchView(ctx) {
    private class Card(var x: Float, var y: Float, val hero: Boolean, val figure: Int)
    private val art = PracticeCards()

    private val handler = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(SystemClock.uptimeMillis())
    private val modes = intArrayOf(HERO_CARDS_3, HERO_CARDS_4, HERO_CARDS_6)
    private var modeIdx = 2   // starter med 6 kort

    private var cards = emptyList<Card>()
    private var order = mutableListOf<Card>()
    private var faceUp = false
    private var phase = "IDLE"   // IDLE, LOOK, SHUFFLE, PICK, REVEAL
    private var swapsLeft = 0
    private var swapA: Card? = null; private var swapB: Card? = null
    private var fromAx = 0f; private var fromAy = 0f; private var fromBx = 0f; private var fromBy = 0f
    private var swapStart = 0L; private var swapDur = HERO_INITIAL_SWAP_MS
    private var tickerUntil = 0L
    private var ticking = false
    private val heroFit get() = PracticeGeometry.heroFit(area(), height)
    private val deck = HeroDeck()
    private val painter = HeroPainter()

    /** Holder billedstrømmen i gang under LOOK og SHUFFLE, så VirtualDisplay leverer frames til HeroTracker. */
    private val frameTicker = object : Runnable {
        override fun run() {
            if (!ticking) return
            val keep = phase == "LOOK" || phase == "SHUFFLE" || SystemClock.uptimeMillis() < tickerUntil
            if (!keep) { ticking = false; return }
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun setTicker(active: Boolean) {
        removeCallbacks(frameTicker)
        ticking = active
        if (active) postOnAnimation(frameTicker)
    }

    override val primaryLabel = "Start round"

    init {
        onStatus("Allow screen recording, then tap Start round")
    }

    override fun extraControl(ctx: Context): View = Ui.horizontal(ctx).apply {
        addView(Ui.text(ctx, "Cards", sp = 12f, color = Ui.MUTED, face = Ui.BOLD),
                LinearLayout.LayoutParams(WRAP_CONTENT_SIZE, WRAP_CONTENT_SIZE).apply {
            marginEnd = ctx.dp(HERO_CARDS_LABEL_MARGIN_END_DP)
        })
        addView(Ui.segmented(ctx, listOf("3", "4", "6"), modeIdx) { i ->
            modeIdx = i
            PracticePanel.forTool(ToolId.HERO)?.reset()
            resetIdle()
            onStatus("${modes[modeIdx]} cards selected · tap Start round")
        })
    }

    private var revealAt = 0L

    private fun resetIdle() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); setTicker(false)
        phase = "IDLE"; faceUp = false; swapA = null; swapB = null; tickerUntil = 0L
        if (width > 0) deck.setupCards()
        invalidate()
    }

    override fun onInsetsChanged() {
        if (width > 0 && height > 0) {
            if (cards.isNotEmpty() && phase != "SHUFFLE") {
                val at = deck.slotCoords(order.size)
                for (i in order.indices) { order[i].x = at[i].first; order[i].y = at[i].second }
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        if (cards.isEmpty()) deck.setupCards()
        else {
            val at = deck.slotCoords(order.size)
            for (i in order.indices) { order[i].x = at[i].first; order[i].y = at[i].second }
        }
    }

    override fun onPrimary() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); setTicker(false)
        if (width == 0) return
        deck.setupCards()
        faceUp = true; phase = "LOOK"; tickerUntil = 0L
        onStatus("Find the hero shown above (${modes[modeIdx]} cards)")
        setTicker(true)
        handler.postDelayed({
            faceUp = false
            phase = "SHUFFLE"
            swapsLeft = dev.grumb13.soulshelper.game.HeroTracker.usualSwaps(cards.size)
            onStatus("Shuffling…")
            invalidate()
            handler.postDelayed({ startNextSwap() }, HERO_LOOK_TO_SHUFFLE_MS)
        }, HERO_LOOK_MS)
    }

    private fun startNextSwap() {
        if (phase != "SHUFFLE") return
        if (swapsLeft <= 0) {
            phase = "PICK"
            // Fortsæt billeder i 650 ms efter sidste bytte, så HeroTracker straks ser END_MS (500 ms) ro.
            tickerUntil = SystemClock.uptimeMillis() + HERO_PICK_TAIL_MS
            onStatus("Pick the hero card!")
            invalidate()
            return
        }
        swapsLeft--
        val n = order.size
        val i = rnd.nextInt(n); val j = (i + 1 + rnd.nextInt(n - 1)) % n
        val a = order[i]; val b = order[j]
        order[i] = b; order[j] = a
        swapA = a; swapB = b
        fromAx = a.x; fromAy = a.y; fromBx = b.x; fromBy = b.y
        swapDur = HERO_SWAP_MIN_MS + rnd.nextInt(HERO_SWAP_JITTER_MAX_MS)
        swapStart = SystemClock.uptimeMillis()
        postOnAnimation(stepAnim)
    }

    private val stepAnim = object : Runnable {
        override fun run() {
            val a = swapA ?: return; val b = swapB ?: return
            val f = ((SystemClock.uptimeMillis() - swapStart).toFloat() / swapDur).coerceIn(0f, 1f)
            a.x = fromAx + (fromBx - fromAx) * f; a.y = fromAy + (fromBy - fromAy) * f
            b.x = fromBx + (fromAx - fromBx) * f; b.y = fromBy + (fromAy - fromBy) * f
            invalidate()
            if (f < 1f) {
                postOnAnimation(this)
            } else {
                swapA = null; swapB = null
                handler.postDelayed({ startNextSwap() }, HERO_SWAP_GAP_MS)
            }
        }
    }

    override fun onStopBench() {
        handler.removeCallbacksAndMessages(null)
        removeCallbacks(stepAnim); setTicker(false)
        swapA = null; swapB = null; tickerUntil = 0L
        if (phase == "LOOK" || phase == "SHUFFLE") resetIdle()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || phase != "PICK") return true
        val k = heroFit.scale
        val hw = (if (cards.size == HERO_CARDS_3) HERO_WIDE_CARD_W_REF else HERO_NARROW_CARD_W_REF) * k / 2f
        val hh = (if (cards.size == HERO_CARDS_3) HERO_WIDE_CARD_H_REF else HERO_NARROW_CARD_H_REF) * k / 2f
        val card = order.firstOrNull {
            e.x in it.x - hw..it.x + hw && e.y in it.y - hh..it.y + hh
        }
        if (card != null) {
            faceUp = true; phase = "REVEAL"; revealAt = SystemClock.uptimeMillis()
            onStatus(if (card.hero) "Correct! You found the hero card" else "Missed — try another round")
            invalidate()
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        painter.draw(c)
    }

    private inner class HeroDeck {
        fun slotCoords(n: Int): List<Pair<Float, Float>> {
            val fit = heroFit
            val raw = when (n) {
                HERO_CARDS_3 -> listOf(
                    HERO_SLOT3_X0 to HERO_SLOT3_Y, HERO_SLOT3_X1 to HERO_SLOT3_Y, HERO_SLOT3_X2 to HERO_SLOT3_Y
                )
                HERO_CARDS_4 -> listOf(
                    HERO_SLOT4_X0 to HERO_SLOT4_Y0, HERO_SLOT4_X1 to HERO_SLOT4_Y0,
                    HERO_SLOT4_X0 to HERO_SLOT4_Y1, HERO_SLOT4_X1 to HERO_SLOT4_Y1
                )
                else -> listOf(
                    HERO_SLOT6_X0 to HERO_SLOT6_Y0, HERO_SLOT6_X1 to HERO_SLOT6_Y0, HERO_SLOT6_X2 to HERO_SLOT6_Y0,
                    HERO_SLOT6_X0 to HERO_SLOT6_Y1, HERO_SLOT6_X1 to HERO_SLOT6_Y1, HERO_SLOT6_X2 to HERO_SLOT6_Y1
                )
            }
            return raw.map { (x, y) -> fit.x(x) to fit.y(y) }
        }

        fun setupCards() {
            val n = modes[modeIdx]
            val at = slotCoords(n)
            val heroIdx = rnd.nextInt(n)
            val figures = (0 until art.count).shuffled(rnd)
            cards = at.mapIndexed { i, (x, y) -> Card(x, y, i == heroIdx, figures[i]) }
            order = cards.toMutableList()
        }
    }

    private inner class HeroPainter {
        private lateinit var cv: Canvas
        private var k = 0f
        private var cw = 0f
        private var ch = 0f

        fun draw(c: Canvas) {
            cv = c
            cv.drawColor(0xFF463226.toInt())
            if (width == 0) return
            val fit = heroFit
            k = fit.scale
            drawTable(fit)
            cw = (if (cards.size == HERO_CARDS_3) HERO_WIDE_CARD_W_REF else HERO_NARROW_CARD_W_REF) * k
            ch = (if (cards.size == HERO_CARDS_3) HERO_WIDE_CARD_H_REF else HERO_NARROW_CARD_H_REF) * k
            drawTarget(fit)
            val flip = flipFactor()
            if (flip < 1f) postInvalidateOnAnimation()
            drawCards(flip)
        }

        private fun drawTable(fit: PracticeFit) {
            // Varm beige bord (188, 169, 145) – nøjagtig farve for HeroScanner.isTable.
            p.style = Paint.Style.FILL
            p.color = 0xFFBCA991.toInt()
            cv.drawRect(fit.xOff + HERO_TABLE_LEFT_REF * k, fit.yOff + HERO_TABLE_TOP_REF * k,
                    fit.xOff + HERO_TABLE_RIGHT_REF * k, fit.yOff + HERO_TABLE_BOTTOM_REF * k, p)
        }

        private fun drawTarget(fit: PracticeFit) {
            if (phase == "IDLE" || cards.isEmpty()) return
            val targetX = fit.x(HERO_TARGET_CENTER_X_REF)
            val targetY = fit.y(HERO_TARGET_CENTER_Y_REF)
            art.front(cv, targetX, targetY, HERO_TARGET_CARD_W_REF * k, HERO_TARGET_CARD_H_REF * k,
                    cards.first { it.hero }.figure)
            p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.typeface = Ui.HEAVY
            p.textSize = HERO_TARGET_LABEL_SIZE_REF * k
            cv.drawText("Find this hero", targetX, targetY - HERO_TARGET_LABEL_OFFSET_Y_REF * k, p)
        }

        private fun flipFactor(): Float =
            if (phase == "REVEAL") ((SystemClock.uptimeMillis() - revealAt) / HERO_FLIP_MS).coerceIn(0f, 1f) else 1f

        private fun drawCards(flip: Float) {
            val front = faceUp && flip >= HERO_FLIP_MIDPOINT
            val sorted = if (swapA == null) cards else cards.sortedBy { if (it === swapA || it === swapB) 1 else 0 }
            for (card in sorted) {
                if (flip < 1f) {
                    cv.save()
                    cv.scale(kotlin.math.abs(2f * flip - 1f), 1f, card.x, card.y)
                }
                drawCard(card, front)
                if (flip < 1f) cv.restore()
            }
        }

        private fun drawCard(card: Card, front: Boolean) {
            if (front && card.hero) {
                p.color = 0xFFFDD255.toInt()
                cv.drawRect(
                    card.x - cw / 2f - HERO_HERO_BORDER_REF * k,
                    card.y - ch / 2f - HERO_HERO_BORDER_REF * k,
                    card.x + cw / 2f + HERO_HERO_BORDER_REF * k,
                    card.y + ch / 2f + HERO_HERO_BORDER_REF * k,
                    p
                )
            }
            if (front) art.front(cv, card.x, card.y, cw, ch, card.figure)
            else art.back(cv, card.x, card.y, cw, ch)
        }
    }
}

// ------------------------------------------------------------------ 6. Sweet Gift

/** Syntetisk 6×6-bræt med bolsjer, kager, to bytter pr. runde og Golden Board, i mål som SweetGiftScanner. */

internal fun heroBench(ctx: Context, onStatus: (String) -> Unit): BenchView =
    HeroBenchView(ctx, onStatus)
