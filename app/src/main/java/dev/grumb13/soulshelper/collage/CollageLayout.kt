package dev.grumb13.soulshelper.collage

/** Beskæringens tal er procent af billedhøjden. */
private const val PERCENT = 100

/** Beskæring i procent af billedets højde: top og bund for hold, så top og bund for gear. */
class Crop(val on: Boolean, val cut: IntArray) {
    /** Første og sidste række (eksklusiv), der er med. */
    fun rows(page: Int, height: Int): Pair<Int, Int> {
        if (!on) return 0 to height
        val top = (height * cut[page * 2] / PERCENT).coerceIn(0, height - 1)
        return top to (height - height * cut[page * 2 + 1] / PERCENT).coerceIn(top + 1, height)
    }
}

/** Målene for den færdige collage. Ren Kotlin; [CollageRenderer] tegner den. */
class CollageLayout private constructor(
    val width: Float,
    val height: Float,
    val unit: Float,
    val cells: List<Cell>,
    val labels: List<Label>
) {
    class Label(val team: Int, val x: Float, val y: Float)   // y: tekstens grundlinje
    class Cell(val slot: Slot, val x: Float, val y: Float, val w: Float, val h: Float) {
        /** x, y, bredde og højde for et billede i feltet: midt i og aldrig strakt. */
        fun fit(pw: Float, ph: Float): List<Float> {
            val k = minOf(w / pw, h / ph)
            return listOf(x + (w - pw * k) / 2, y + (h - ph * k) / 2, pw * k, ph * k)
        }
    }

    companion object {
        /**
         * Et gemt billede er højst så langt på den længste side: den almindelige størrelse i collage-apps, og stor nok
         * til en skærm.
         */
        const val MAX_SIDE = 2048f

        /** Først når der er flere hold end dette, deles de i to rækker. */
        private const val WIDE_LAYOUT_TEAMS = 4

        /** Antal hold i den første række, når holdene deles i to rækker. */
        private const val WIDE_FIRST_ROW = 3

        /** Referencebilledets bredde: alle mål skaleres i forhold til den. */
        private const val BASE_PICTURE_WIDTH = 300f
        private const val EDGE_DP = 14
        private const val INNER_DP = 6
        private const val OUTER_DP = 22
        private const val NAME_HEIGHT_DP = 44
        private const val LABEL_BASELINE_DP = 13

        /** Så meget skal en collage på [w] x [h] gøres mindre for at holde [MAX_SIDE]. Aldrig større. */
        fun shrink(w: Float, h: Float) = minOf(1f, MAX_SIDE / maxOf(w, h))

        /**
         * Hent billedet så mange gange mindre (1, 2, 4 …), men aldrig smallere end [to]. Tegnes det over 2 gange mindre
         * på én gang, bliver tekst grynet.
         */
        fun sample(from: Int, to: Float): Int { var n = 1; while (from / (n * 2) >= to) n *= 2; return n }

        /** Så mange hold i hver række. Fast for hvert antal, så der intet er at vælge. */
        fun rows(teams: Int, gear: Boolean): List<Int> = when {
            gear -> List((teams + 1) / 2) { minOf(2, teams - 2 * it) }
            teams > WIDE_LAYOUT_TEAMS -> listOf(WIDE_FIRST_ROW, teams - WIDE_FIRST_ROW)
            else -> listOf(teams)
        }

        /** Holdene læses fra venstre mod højre, gear til højre for sit hold. [ratio]: højde/bredde for hver side. */
        fun of(
            teams: List<Int>,
            pages: List<Int>,
            ratio: (Int) -> Float,
            names: Boolean,
            picture: Float
        ): CollageLayout {
            val u = picture / BASE_PICTURE_WIDTH
            val edge = EDGE_DP * u
            val inner = INNER_DP * u
            val outer = OUTER_DP * u
            val name = if (names) NAME_HEIGHT_DP * u else 0f
            val hs = pages.map { picture * ratio(it) }
            val block = pages.size * picture + (pages.size - 1) * inner
            val rows = rows(teams.size, pages.size > 1)
            val cells = ArrayList<Cell>(); val labels = ArrayList<Label>()
            var y = maxOf(name, edge); var n = 0
            for (count in rows) {
                repeat(count) { i ->
                    val t = teams[n++]; val x = edge + i * (block + outer)
                    if (names) labels += Label(t, x + 2 * u, y - LABEL_BASELINE_DP * u)
                    pages.forEachIndexed { j, p ->
                        cells += Cell(Slot(t, p), x + j * (picture + inner), y, picture, hs[j])
                    }
                }
                y += hs.max() + maxOf(name, edge)
            }
            return CollageLayout(
                2 * edge + rows.max() * (block + outer) - outer,
                y - maxOf(name, edge) + edge,
                u,
                cells,
                labels
            )
        }
    }
}
