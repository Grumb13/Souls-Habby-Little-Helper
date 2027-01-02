package dev.grumb13.soulshelper.game

/**
 * Det markerede sted i ord, til skærmlæsere. Pladserne er de samme, som markeringen tegnes efter; tallene begynder
 * ved 1 og tæller fra øverste venstre hjørne.
 */
object Where {
    /** Et felt på en plade med [columns] kolonner, talt række for række. */
    fun cell(i: Int, columns: Int) = "row ${i / columns + 1}, column ${i % columns + 1}"

    /** Kortet på plads [slot] i Find a Hero: 1×3, 2×2 eller 2×3 kort. */
    fun hero(t: HeroTable, slot: Int): String {
        val y = t.ys[slot]; val x = t.xs[slot]; val near = t.cardH / 2
        // Kort i samme række kan ligge et par pixels forskudt.
        val tops = t.ys.sorted().fold(listOf<Float>()) { l, v -> if (l.isEmpty() || v - l.last() > near) l + v else l }
        val row = tops.indexOfLast { it <= y }
        val card = t.xs.indices.count { kotlin.math.abs(t.ys[it] - y) <= near && t.xs[it] < x } + 1
        return when {
            tops.size == 1 -> "card $card from the left"
            tops.size == 2 -> "${if (row == 0) "top" else "bottom"} row, card $card from the left"
            else -> "row ${row + 1}, card $card from the left"
        }
    }

    /** De kort, der skal vendes i Pet Memory, eller null når intet foreslås. */
    fun pets(st: PetMemory.State): String? {
        if (st.phase != PetMemory.Phase.PLAY || st.checking) return null
        if (st.partner >= 0) return "Turn ${pet(st.partner)}"
        if (st.next < 0) return null
        val two = st.pair.indices.filter { st.pair[it] == st.next && it !in st.done }
        return if (two.size == 2) "Turn ${pet(two[0])}, and ${pet(two[1])}" else null
    }

    private fun pet(i: Int) = "row ${i / PetGrid.COLS + 1}, card ${i % PetGrid.COLS + 1}"

    /** Mimic Capture: hver anden kolonne sidder et halvt felt lavere, så pladsen tælles ned ad kolonnen. */
    fun mimic(i: Int) = "column ${i % Mimic.N + 1}, row ${i / Mimic.N + 1}"

    fun swap(s: SweetGift.Swap) = "${cell(s.from, SweetGift.N)}, with ${cell(s.to, SweetGift.N)}"
}
