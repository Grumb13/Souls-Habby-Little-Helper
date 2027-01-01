package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.game.Transition.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class TransitionTest {
    private fun r(mask: Int, cur: Shape?, hold: Shape?, unknown: Boolean = false) =
        Detector.Result(mask, cur, hold, unknown)
    private val m0 = Board.place(0, Shape.O, 0, 0)

    @Test fun swapWithHold() =
        assertEquals(Kind.SWAP, Transition.classify(r(m0, Shape.T, Shape.L), r(m0, Shape.L, Shape.T)))

    @Test fun emptyHoldFilled() =
        assertEquals(Kind.HOLD_FILLED, Transition.classify(r(m0, Shape.T, null), r(m0, Shape.PLUS, Shape.T)))

    @Test fun currentPlaced() {
        val after = Board.place(m0, Shape.PLUS, 2, 2)
        assertEquals(Kind.PLACED, Transition.classify(r(m0, Shape.PLUS, Shape.L), r(after, Shape.O, Shape.L)))
    }

    @Test fun holdBlockPlacedAfterSwap() {
        val after = Board.place(m0, Shape.L, 3, 3)
        assertEquals(Kind.PLACED, Transition.classify(r(m0, Shape.PLUS, Shape.L), r(after, Shape.O, Shape.PLUS)))
    }

    @Test fun partialFlipMidAnimationIsNotTrusted() {
        val half = m0 or Board.bit(2, 2) or Board.bit(1, 2)        // kun 2 af korsets 5 felter vendt endnu
        assertEquals(Kind.OTHER, Transition.classify(r(m0, Shape.PLUS, Shape.L), r(half, Shape.O, Shape.L)))
    }

    @Test fun holdChangedWithoutReasonIsNotTrusted() {
        val after = Board.place(m0, Shape.PLUS, 2, 2)
        assertEquals(Kind.OTHER, Transition.classify(r(m0, Shape.PLUS, Shape.L), r(after, Shape.O, Shape.T)))
    }

    @Test fun unknownOrMissingBlocksAreNotTrusted() {
        assertEquals(Kind.OTHER, Transition.classify(r(m0, Shape.T, null, unknown = true), r(m0, Shape.L, Shape.T)))
        assertEquals(Kind.OTHER, Transition.classify(r(m0, Shape.T, Shape.L), r(m0, null, Shape.T)))
    }

    @Test fun newRoundIsNotTrusted() =
        assertEquals(Kind.OTHER, Transition.classify(r(m0, Shape.T, Shape.L), r(0, Shape.O, null)))
}
