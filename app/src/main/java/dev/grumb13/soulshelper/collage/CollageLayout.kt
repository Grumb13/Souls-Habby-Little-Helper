package dev.grumb13.soulshelper.collage

/** Beskæring i procent af billedets højde: top og bund for hold, så top og bund for gear. */
class Crop(val on: Boolean, val cut: IntArray) {
    /** Første og sidste række (eksklusiv), der er med. */
    fun rows(page: Int, height: Int): Pair<Int, Int> {
        if (!on) return 0 to height
        val top = (height * cut[page * 2] / 100).coerceIn(0, height - 1)
        return top to (height - height * cut[page * 2 + 1] / 100).coerceIn(top + 1, height)
    }
}

/** Målene for den færdige collage. Ren Kotlin; [CollageRenderer] tegner den. */
class CollageLayout private constructor(val width: Float, val height: Float, val unit: Float, val cells: List<Cell>, val labels: List<Label>) {
    class Label(val team: Int, val x: Float, val y: Float)   // y: tekstens grundlinje
    class Cell(val slot: Slot, val x: Float, val y: Float, val w: Float, val h: Float) {
        /** x, y, bredde og højde for et billede i feltet: midt i og aldrig strakt. */
        fun fit(pw: Float, ph: Float): List<Float> {
            val k = minOf(w / pw, h / ph)
            return listOf(x + (w - pw * k) / 2, y + (h - ph * k) / 2, pw * k, ph * k)
        }
    }

    companion object {
        /** [ratio]: højde/bredde for hver side. [down]: holdene under hinanden, ellers ved siden af hinanden. */
        fun of(teams: List<Int>, pages: List<Int>, ratio: (Int) -> Float, down: Boolean, names: Boolean, picture: Float): CollageLayout {
            val u = picture / 300f; val gap = 14 * u; val name = if (names) 44 * u else 0f
            val hs = pages.map { picture * ratio(it) }
            val cells = ArrayList<Cell>(); val labels = ArrayList<Label>()
            val step = if (down) hs.max() + gap + name else picture + gap
            teams.forEachIndexed { i, t ->
                val x0 = if (down) gap else gap + i * step
                val y0 = if (down) gap + name + i * step else maxOf(name, gap)
                if (names) labels += Label(t, x0 + 2 * u, y0 - 13 * u)
                var x = x0; var y = y0
                pages.forEachIndexed { j, p ->
                    cells += Cell(Slot(t, p), x, y, picture, hs[j])
                    if (down) x += picture + gap else y += hs[j] + gap
                }
            }
            return if (down) CollageLayout(gap + pages.size * (picture + gap), gap + teams.size * step, u, cells, labels)
            else CollageLayout(gap + teams.size * step, maxOf(name, gap) + hs.sum() + pages.size * gap, u, cells, labels)
        }
    }
}
