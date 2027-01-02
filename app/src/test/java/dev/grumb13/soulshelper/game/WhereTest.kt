package dev.grumb13.soulshelper.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Stederne i ord skal pege på samme felt som markeringen. */
class WhereTest {
    private fun table(rows: Int, columns: Int) = HeroTable(
        List(rows * columns) { 60f + it % columns * 100f },
        List(rows * columns) { 200f + it / columns * 140f + it % 2 * 2f },   // lidt skæv, som i en optagelse
        80f, 110f
    )

    @Test fun firstAndLastCell() {
        assertEquals("row 1, column 1", Where.cell(0, Bingo.N))
        assertEquals("row 5, column 5", Where.cell(Bingo.CELLS - 1, Bingo.N))
        assertEquals("column 1, row 1", Where.mimic(0))
        assertEquals("column 7, row 7", Where.mimic(Mimic.CELLS - 1))
        assertEquals("column 3, row 2", Where.mimic(Mimic.N + 2))
    }

    @Test fun heroCards() {
        assertEquals("card 1 from the left", Where.hero(table(1, 3), 0))
        assertEquals("card 3 from the left", Where.hero(table(1, 3), 2))
        assertEquals("top row, card 2 from the left", Where.hero(table(2, 2), 1))
        assertEquals("bottom row, card 1 from the left", Where.hero(table(2, 2), 2))
        assertEquals("top row, card 3 from the left", Where.hero(table(2, 3), 2))
        assertEquals("bottom row, card 3 from the left", Where.hero(table(2, 3), 5))
    }

    @Test fun sweetSwapAcrossRows() {
        val s = SweetGift.Swap(SweetGift.cell(0, 5), SweetGift.cell(5, 0))
        assertEquals("row 1, column 6, with row 6, column 1", Where.swap(s))
    }

    @Test fun pets() {
        val pair = List(PetGrid.CARDS) { if (it == 0 || it == 11) 3 else -1 }
        fun state(phase: PetMemory.Phase, next: Int, partner: Int, checking: Boolean = false) =
            PetMemory.State(phase, pair, emptySet(), emptySet(), next, partner, checking)
        val play = PetMemory.Phase.PLAY
        assertEquals("Turn row 1, card 1, and row 3, card 4", Where.pets(state(play, 3, -1)))
        assertEquals("Turn row 3, card 4", Where.pets(state(play, 3, 11)))
        assertNull(Where.pets(state(play, -1, -1)))
        assertNull(Where.pets(state(play, 3, -1, checking = true)))
        assertNull(Where.pets(state(PetMemory.Phase.LOOK, 3, -1)))
    }
}
