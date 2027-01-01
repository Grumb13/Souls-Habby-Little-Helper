package dev.grumb13.soulshelper.game

import kotlin.math.min

private const val GRID_STRIDE = 3
private const val SCREEN_ASPECT_W = 9f
private const val SCREEN_ASPECT_H = 16f
private const val SWEET_CX_FRAC = 0.5f
private const val SWEET_CX_OFFSET = 0.566f
private const val SWEET_CY_FRAC = 0.50f
private const val TALL_SCREEN_RATIO = 1.85f
private const val SHORT_SCREEN_ZOOM = 0.62f
private const val TALL_SCREEN_ZOOM = 0.82f
private const val MAX_ZOOM = 1.121f
private const val GRID_Y_MIN_FRAC = 0.36f
private const val GRID_Y_MAX_FRAC = 0.64f
private const val GRID_Y_STEP = 3f
private const val ZOOM_STEP = 0.02f
private const val FINE_Z_RANGE = 3
private const val FINE_Y_RANGE = 6
private const val FINE_X_RANGE = 8
private const val FINE_STEP = 0.75f
private const val FINE_ZOOM_STEP = 0.005f
private const val REFINE_Z_RANGE = 2
private const val REFINE_STEP = 0.35f
private const val REFINE_ZOOM_STEP = 0.002f

internal object SweetGiftLocator {
    internal fun locate(s: SmallImage): Pair<SweetGiftGrid, Float> {
        // Skala relativt til effW = min(w, h * 9/16) (uændret på 16:9..23:9 portræt, tåler foldables/tablets).
        val effW = min(s.w.toFloat(), s.h * SCREEN_ASPECT_W / SCREEN_ASPECT_H)
        val base = effW / SweetGiftScanner.WIDTH
        val start = SweetGiftGrid(cxFor(s, base), s.h * SWEET_CY_FRAC, base)
        // Grov søgning (udvidet nedad på korte/brede skærme som 16:9, tablets og foldables).
        val coarseGrids = Grids()
        coarse(s, base, coarseGrids)
        var top = pick(s, coarseGrids, start, -1f)
        // Fin-søgning i x, y og skala (0,5 px opløsning).
        val fineGrids = Grids()
        addFine(fineGrids, top.first, base)
        top = pick(s, fineGrids, top.first, top.second)
        val refineGrids = Grids()
        addRefine(refineGrids, top.first, base)
        top = pick(s, refineGrids, top.first, top.second)
        return top
    }

    private fun cxFor(s: SmallImage, sc: Float): Float =
        s.w * SWEET_CX_FRAC + SWEET_CX_OFFSET * SweetGiftGrid.PITCH * sc

    private fun coarse(s: SmallImage, base: Float, grids: Grids) {
        val short = s.h < s.w * TALL_SCREEN_RATIO
        var k = if (short) SHORT_SCREEN_ZOOM else TALL_SCREEN_ZOOM
        while (k <= MAX_ZOOM) {
            val sc = base * k
            val cx0 = cxFor(s, sc)
            var y = s.h * GRID_Y_MIN_FRAC
            while (y <= s.h * GRID_Y_MAX_FRAC) {
                grids.add(cx0, y, sc)
                y += GRID_Y_STEP * base
            }
            k += ZOOM_STEP
        }
    }

    private fun addFine(grids: Grids, c: SweetGiftGrid, base: Float) {
        for (dk in -FINE_Z_RANGE..FINE_Z_RANGE)
            for (dy in -FINE_Y_RANGE..FINE_Y_RANGE)
                for (dx in -FINE_X_RANGE..FINE_X_RANGE) {
                grids.add(
                    c.cx + dx * FINE_STEP * base, c.cy + dy * FINE_STEP * base,
                    c.scale * (1f + dk * FINE_ZOOM_STEP)
                )
            }
    }

    private fun addRefine(grids: Grids, c: SweetGiftGrid, base: Float) {
        for (dk in -REFINE_Z_RANGE..REFINE_Z_RANGE)
            for (dy in -FINE_Z_RANGE..FINE_Z_RANGE)
                for (dx in -FINE_Z_RANGE..FINE_Z_RANGE) {
                grids.add(
                    c.cx + dx * REFINE_STEP * base, c.cy + dy * REFINE_STEP * base,
                    c.scale * (1f + dk * REFINE_ZOOM_STEP)
                )
            }
    }

    private fun pick(
        s: SmallImage,
        grids: Grids,
        old: SweetGiftGrid,
        fitOld: Float,
    ): Pair<SweetGiftGrid, Float> {
        val i = grids.best(s, Native.SWEET, fitOld) { x, y, k -> SweetGiftMeasure.fit(s, SweetGiftGrid(x, y, k)) }
        if (i < 0) return old to fitOld
        val g = grids.at.let {
            SweetGiftGrid(
                it[i * GRID_STRIDE],
                it[i * GRID_STRIDE + 1],
                it[i * GRID_STRIDE + 2],
            )
        }
        return g to SweetGiftMeasure.fit(s, g)
    }
}
