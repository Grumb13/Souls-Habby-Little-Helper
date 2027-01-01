package dev.grumb13.soulshelper.game

import kotlin.math.abs

/**
 * Kalibreringen, når et værktøj tændes (og når pladen har flyttet sig): pladens plads og størrelse måles forfra, og
 * målingen gælder først, når to billeder i træk er enige. Et enkelt billede midt i en animation kan ellers låse
 * gitteret forkert, og så er alle råd bagefter forkerte.
 */
class Calibration {
    private var last: FloatArray? = null

    /** Der er én måling, som venter på at blive bekræftet. */
    val pending get() = last != null

    /** Endnu en måling. Sand, når den passer med den forrige. [scale] er pixels pr. referencepixel. */
    fun confirm(cx: Float, cy: Float, scale: Float): Boolean {
        val l = last
        val same = l != null &&
            abs(l[0] - cx) <= MOVE * scale &&
            abs(l[1] - cy) <= MOVE * scale &&
            abs(l[2] / scale - 1) <= ZOOM
        last = if (same) null else floatArrayOf(cx, cy, scale)
        return same
    }

    /** Pladen blev ikke set: forfra. */
    fun miss() { last = null }

    private companion object {
        const val MOVE = 4f
        const val ZOOM = 0.025f
    }
}

/**
 * En gemt kalibrering: gitterets tre tal ([a], [b] = plads, [c] = størrelse) og den billedstørrelse, de er målt på.
 * Tallene er i pixels, så de gælder kun, når skærmbilledet har præcis samme størrelse.
 */
data class SavedGrid(val w: Int, val h: Int, val a: Float, val b: Float, val c: Float) {
    fun fits(px: Pixels) = px.width == w && px.height == h
    fun encode() = "$w,$h,$a,$b,$c"

    companion object {
        /** Null ved en tom eller ødelagt værdi: så kalibreres der bare igen. */
        fun parse(s: String?): SavedGrid? {
            val t = s?.split(",")?.takeIf { it.size == SAVED_FIELDS } ?: return null
            val w = t[0].toIntOrNull()
            val h = t[1].toIntOrNull()
            val f = t.drop(2).mapNotNull { v -> v.toFloatOrNull()?.takeIf { it.isFinite() } }
            return if (w == null || h == null || f.size < SAVED_FIELDS - 2) null
            else SavedGrid(w, h, f[0], f[1], f[2]).takeIf { w > 0 && h > 0 && f[2] > 0f }
        }

        private const val SAVED_FIELDS = 5
    }
}
