package dev.grumb13.soulshelper.game

import kotlin.math.abs

private const val ICON_HALF = 15f
private const val ICON_GRID = 6
private const val ICON_SAME = 21f
private const val ICON_MAX_INTRA = 26f
private const val ICON_MIN_INTER = 23.5f
private const val FLAT_SPREAD = 16
private const val FLAT_CELL_DIVISOR = 6

internal object SweetGiftIcons {
    /** 6×6 RGB-fingeraftryk af et bolsje eller en kage (±15 referencepixels omkring centrum). */
    internal fun iconPatch(s: SmallImage, cx: Float, cy: Float, scale: Float): IntArray {
        val half = ICON_HALF * scale
        val step = (2f * half) / ICON_GRID
        val l = cx - half
        val t = cy - half
        val out = IntArray(ICON_GRID * ICON_GRID * SweetGiftScanner.CHANNELS)
        var idx = 0
        for (r in 0 until ICON_GRID) {
            val y0 = t + r * step
            val y1 = y0 + step
            for (c in 0 until ICON_GRID) {
                val x0 = l + c * step
                val x1 = x0 + step
                out[idx++] = s.mean(0, x0, y0, x1, y1)
                out[idx++] = s.mean(1, x0, y0, x1, y1)
                out[idx++] = s.mean(2, x0, y0, x1, y1)
            }
        }
        return out
    }

    internal fun isFlat(patch: IntArray): Boolean {
        val cells = ICON_GRID * ICON_GRID
        for (ch in 0 until SweetGiftScanner.CHANNELS) {
            var sum = 0
            for (i in 0 until cells) sum += patch[i * SweetGiftScanner.CHANNELS + ch]
            val mean = sum / cells
            var varied = 0
            for (i in 0 until cells) {
                val diff = abs(patch[i * SweetGiftScanner.CHANNELS + ch] - mean)
                if (diff > FLAT_SPREAD) varied++
            }
            if (varied > cells / FLAT_CELL_DIVISOR) return false
        }
        return true
    }

    internal fun patchDist(a: IntArray, b: IntArray): Float {
        var sum = 0
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum.toFloat() / a.size
    }

    /**
     * Grupperer 6 ikoner med union-find ved [ICON_SAME] og tjekker, at grupperingen er konsistent
     * (ingen sammenkædede par i samme gruppe må være klart forskellige).
     */
    internal fun clusterIcons(patches: Array<IntArray>): List<Int>? {
        val parent = IntArray(SweetGift.N) { it }
        for (i in 0 until SweetGift.N) for (j in i + 1 until SweetGift.N) unionIcons(parent, patches, i, j)
        val roots = IntArray(SweetGift.N) { findRoot(parent, it) }
        // Sikkerhedstjek mod transitiv fejl-kædning og tvivlsomme glimt på skillegrænsen.
        return if (iconsValid(patches, roots)) SweetGift.canonicalize(roots) else null
    }

    private fun findRoot(parent: IntArray, x: Int): Int {
        var cur = x
        while (parent[cur] != cur) { parent[cur] = parent[parent[cur]]; cur = parent[cur] }
        return cur
    }

    private fun unionIcons(parent: IntArray, patches: Array<IntArray>, i: Int, j: Int) {
        if (patchDist(patches[i], patches[j]) < ICON_SAME) {
            val ri = findRoot(parent, i); val rj = findRoot(parent, j)
            if (ri != rj) parent[rj] = ri
        }
    }

    private fun iconsValid(patches: Array<IntArray>, roots: IntArray): Boolean {
        for (i in 0 until SweetGift.N) for (j in i + 1 until SweetGift.N) {
            val d = patchDist(patches[i], patches[j])
            val same = roots[i] == roots[j]
            val bad = same && d > ICON_MAX_INTRA || !same && d < ICON_MIN_INTER
            if (bad) return false
        }
        return true
    }
}
