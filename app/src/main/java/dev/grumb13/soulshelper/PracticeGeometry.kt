package dev.grumb13.soulshelper

import kotlin.math.max
import kotlin.math.min

/** Den ledige tegneflade på testbænken, hvor hverken forklaringspanelet eller bundknapperne dækker. */
data class PracticeArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
}

/**
 * Referencemål i spillets koordinater. Bredden er hele referencebilledet (540 px, eller 360 px for Find a Hero),
 * så alle brætter beholder scannerens proportioner og indbyrdes placeringer. [refTop]..[refBottom] er det
 * lodrette bånd, der faktisk tegnes i, og som skal passe i [PracticeArea].
 */
data class PracticeFrame(val refWidth: Float, val refTop: Float, val refBottom: Float) {
    val refHeight: Float get() = max(1f, refBottom - refTop)
}

/** Skalering og forskydning fra referencekoordinater til skærmpunkter. */
data class PracticeFit(val scale: Float, val xOff: Float, val yOff: Float) {
    fun x(v: Float) = xOff + v * scale
    fun y(v: Float) = yOff + v * scale
}

object PracticeGeometry {
    const val REF_WIDTH = 540f

    val LUCKY = PracticeFrame(refWidth = 540f, refTop = 548f, refBottom = 1012f)
    val PETS = PracticeFrame(refWidth = 540f, refTop = 0f, refBottom = 445f)
    val BINGO = PracticeFrame(refWidth = 540f, refTop = 0f, refBottom = 490f)
    val MIMIC = PracticeFrame(refWidth = 540f, refTop = 0f, refBottom = 480f)
    val HERO = PracticeFrame(refWidth = 360f, refTop = 290f, refBottom = 665f)
    val SWEET = PracticeFrame(refWidth = 540f, refTop = 0f, refBottom = 580f)
    val BOARDS = listOf(LUCKY, PETS, BINGO, MIMIC, HERO, SWEET)

    /** Målt flade: [width]×[height] minus system- og kontrolinsets. Bliver aldrig vendt eller negativ. */
    @Suppress("LongParameterList") // testkaldene sender bredde, højde og de fire indsatser samlet
    fun area(width: Int, height: Int, left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0): PracticeArea {
        val w = max(0, width).toFloat()
        val h = max(0, height).toFloat()
        val l = left.toFloat().coerceIn(0f, w)
        val t = top.toFloat().coerceIn(0f, h)
        val r = (w - right).coerceIn(l, w)
        val b = (h - bottom).coerceIn(t, h)
        return PracticeArea(l, t, r, b)
    }

    /**
     * Passer [frame] ind i [area] med ens skalering i x og y. Brættet centreres i den ledige flade, så det
     * beholder sin form og sit indhold, men aldrig tegnes under panel, bundknapper eller systeminsets.
     */
    fun fit(area: PracticeArea, frame: PracticeFrame): PracticeFit {
        val sx = area.width / frame.refWidth
        val sy = area.height / frame.refHeight
        val s = min(sx, sy)
        val xOff = area.left + (area.width - frame.refWidth * s) / 2f
        val yOff = area.top + (area.height - frame.refHeight * s) / 2f - frame.refTop * s
        return PracticeFit(s, xOff, yOff)
    }

    /**
     * Find a Hero: HeroScanner leder kun fra 42 % af skærmens højde, for dér ligger bordet i spillet.
     * På korte skærme rykkes kortene derfor ned (og gøres om nødvendigt lidt mindre), så øverste række kan ses.
     */
    fun heroFit(area: PracticeArea, height: Int): PracticeFit {
        val fit = fit(area, HERO)
        val line = height * HERO_LINE
        if (fit.y(HERO_CARDS_TOP) >= line || area.bottom <= line) return fit
        val s = min(fit.scale, (area.bottom - line) / (HERO.refBottom - HERO_CARDS_TOP))
        return PracticeFit(s, area.left + (area.width - HERO.refWidth * s) / 2f, line - HERO_CARDS_TOP * s)
    }

    /** Overkanten af øverste kortrække i [HERO], med luft til den gule kant. */
    const val HERO_CARDS_TOP = 438f
    private const val HERO_LINE = 0.43f

    fun fit(area: PracticeArea, refWidth: Float, refTop: Float, refBottom: Float) =
        fit(area, PracticeFrame(refWidth, refTop, refBottom))
}
