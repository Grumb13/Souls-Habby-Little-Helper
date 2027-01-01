package dev.grumb13.soulshelper.game

private const val GOLD_SIDE_MIN = 0.15f
private const val GOLD_EDGE_MIN = 0.18f
private const val AXIS_LINE_OFFSET = 3f
private const val MAX_LUM = 255
private const val AXIS_SAMPLE_HALF = 18f
private const val AXIS_SPREAD_MIN = 65
private const val AXIS_BRIGHT_MIN = 165
private const val WOOD_HALF_FRAC = 0.28f
private const val WOOD_SPAN = 2f
private const val WOOD_STEPS = 10
private const val WOOD_STEPS_F = 10f
private const val WOOD_R_MIN = 140
private const val WOOD_R_MAX = 240
private const val WOOD_RG_MIN = 22
private const val WOOD_RG_MAX = 80
private const val WOOD_GB_MIN = 30
private const val WOOD_GB_MAX = 95
private const val GOLD_EDGE_INNER = 0.385f
private const val GOLD_EDGE_OUTER = 0.435f
private const val GOLD_EDGE_SPAN = 0.28f
private const val FOUR_SIDES = 4
private const val GOLD_SAMPLE_R = 180
private const val GOLD_SAMPLE_G = 140
private const val GOLD_SAMPLE_RB = 75
private const val GOLD_SAMPLE_GB = 42
private const val GOLD_SAMPLE_RANGE = 4
private const val GOLD_STEP_DIVISOR = 4f
private const val MIN_GOLD_SIDES = 3

internal object SweetGiftTiles {
    /**
     * Under træk-animation har spillet en kraftig lys pink/hvid markering rundt om en hel kolonne eller række,
     * mens resten af brættet dæmpes. Vi opdager det ved at sammenligne den øverste mørke gitterlinje lige over
     * hver kolonne (og venstre linje for hver række): i rolig tilstand er den mørkebrun hele vejen hen.
     */
    internal fun hasDimmedAxisHighlight(s: SmallImage, g: SweetGiftGrid): Boolean {
        val k = g.scale
        val p = g.pitch
        val topLineY = g.cy - AXIS_LINE_OFFSET * p
        val leftLineX = g.cx - AXIS_LINE_OFFSET * p
        var minTop = MAX_LUM; var maxTop = 0
        var minLeft = MAX_LUM; var maxLeft = 0
        for (i in 0 until SweetGift.N) {
            val cx = g.x(i)
            val tl = SweetGiftMeasure.lum(
                s, cx - AXIS_SAMPLE_HALF * k, topLineY - 2 * k,
                cx + AXIS_SAMPLE_HALF * k, topLineY + 2 * k
            )
            if (tl < minTop) minTop = tl
            if (tl > maxTop) maxTop = tl
            val cy = g.y(i * SweetGift.N)
            val ll = SweetGiftMeasure.lum(
                s, leftLineX - 2 * k, cy - AXIS_SAMPLE_HALF * k,
                leftLineX + 2 * k, cy + AXIS_SAMPLE_HALF * k
            )
            if (ll < minLeft) minLeft = ll
            if (ll > maxLeft) maxLeft = ll
        }
        // Hvis 1 kolonne/række har en hvid/pink ramme (lys > 170) mens andre er mørkebrune (< 105), er vi midt i et
        // træk!
        return (maxTop - minTop > AXIS_SPREAD_MIN && maxTop > AXIS_BRIGHT_MIN) ||
            (maxLeft - minLeft > AXIS_SPREAD_MIN && maxLeft > AXIS_BRIGHT_MIN)
    }

    /** Andel af feltets midte der har Golden Gates varme trædør-farve (0..1). */
    internal fun woodDoorFraction(px: Pixels, cx: Float, cy: Float, pitch: Float): Float {
        val rad = pitch * WOOD_HALF_FRAC
        val step = (WOOD_SPAN * rad) / WOOD_STEPS_F
        var hit = 0; var all = 0
        for (ry in 0..WOOD_STEPS) {
            val y = (cy - rad + ry * step).toInt()
            if (y !in 0 until px.height) continue
            for (rx in 0..WOOD_STEPS) {
                val x = (cx - rad + rx * step).toInt()
                if (x !in 0 until px.width) continue
                val p = px[x, y]
                val r = (p shr SweetGiftScanner.RED_SHIFT) and SweetGiftScanner.BYTE_MASK
                val g = (p shr SweetGiftScanner.GREEN_SHIFT) and SweetGiftScanner.BYTE_MASK
                val b = p and SweetGiftScanner.BYTE_MASK
                all++
                val wood = r in WOOD_R_MIN..WOOD_R_MAX &&
                    r - g in WOOD_RG_MIN..WOOD_RG_MAX &&
                    g - b in WOOD_GB_MIN..WOOD_GB_MAX
                if (wood) hit++
            }
        }
        return if (all == 0) 0f else hit.toFloat() / all
    }

    /**
     * Er feltet en guld-indrammet top-præmie? Kræver skarp guldkant på mindst 3 af 4 sider individuelt
     * samt samlet dækning >= [GOLD_EDGE_MIN], så gule/orange normal-ikoner mod 1–2 kanter aldrig slår ud.
     */
    internal fun isGoldTile(px: Pixels, cx: Float, cy: Float, pitch: Float): Boolean {
        val sides = goldSides(px, cx, cy, pitch)
        var totalHit = 0; var totalAll = 0; var passed = 0
        for (s in 0 until FOUR_SIDES) {
            val hit = sides[s]
            val all = sides[FOUR_SIDES + s]
            totalHit += hit; totalAll += all
            if (all > 0 && hit.toFloat() / all >= GOLD_SIDE_MIN) passed++
        }
        return totalAll > 0 && passed >= MIN_GOLD_SIDES &&
            totalHit.toFloat() / totalAll >= GOLD_EDGE_MIN
    }

    private fun goldSides(px: Pixels, cx: Float, cy: Float, pitch: Float): IntArray {
        val d0 = pitch * GOLD_EDGE_INNER
        val d1 = pitch * GOLD_EDGE_OUTER
        val span = pitch * GOLD_EDGE_SPAN
        val counts = IntArray(FOUR_SIDES * 2)
        fun sample(side: Int, x: Float, y: Float) {
            val ix = x.toInt(); val iy = y.toInt()
            if (ix !in 0 until px.width || iy !in 0 until px.height) return
            val p = px[ix, iy]
            val r = (p shr SweetGiftScanner.RED_SHIFT) and SweetGiftScanner.BYTE_MASK
            val g = (p shr SweetGiftScanner.GREEN_SHIFT) and SweetGiftScanner.BYTE_MASK
            val b = p and SweetGiftScanner.BYTE_MASK
            counts[FOUR_SIDES + side]++
            val gold = r > GOLD_SAMPLE_R && g > GOLD_SAMPLE_G &&
                r - b > GOLD_SAMPLE_RB && g - b > GOLD_SAMPLE_GB
            if (gold) counts[side]++
        }
        for (t in 0..2) {
            val d = d0 + (d1 - d0) * (t / 2f)
            for (u in -GOLD_SAMPLE_RANGE..GOLD_SAMPLE_RANGE) {
                val off = span * (u / GOLD_STEP_DIVISOR)
                sample(0, cx + off, cy - d)
                sample(1, cx + off, cy + d)
                sample(2, cx - d, cy + off)
                sample(FOUR_SIDES - 1, cx + d, cy + off)
            }
        }
        return counts
    }
}
