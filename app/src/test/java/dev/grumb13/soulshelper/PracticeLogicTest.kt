package dev.grumb13.soulshelper

import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.Mimic
import dev.grumb13.soulshelper.game.SweetGift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logik-regression for testbænkens brætregler: Lucky-mål, Mimic-hop og Sweet-accept. */
class PracticeLogicTest {
    @Test fun luckyHonoursTwentyAndTwentyFiveGoals() {
        assertEquals(20, LuckyPractice.goal(false))
        assertEquals(25, LuckyPractice.goal(true))

        assertFalse(LuckyPractice.reached(19, 20))
        assertTrue(LuckyPractice.reached(20, 20))
        assertFalse(LuckyPractice.reached(20, 25))
        assertTrue(LuckyPractice.reached(25, 25))

        assertEquals(20, LuckyPractice.flipped(23, 20))
        assertEquals(23, LuckyPractice.flipped(23, 25))
        assertEquals(0, LuckyPractice.flipped(-1, 20))

        // Et bræt med præcis 20 vendte felter er færdigt for mål 20, men ikke for mål 25.
        var mask = 0
        for (r in 0 until 4) for (c in 0 until 5) mask = mask or Board.bit(r, c)
        assertEquals(20, Board.count(mask))
        assertTrue(LuckyPractice.reached(Board.count(mask), LuckyPractice.GOAL_20))
        assertFalse(LuckyPractice.reached(Board.count(mask), LuckyPractice.GOAL_25))
    }

    @Test fun mimicNormalUsesJumpAndChallengeUsesEveryPossibleHop() {
        val open = Mimic.ALL
        val at = 24
        val choices = MimicPractice.choices(open, at)
        assertTrue(choices.isNotEmpty())

        val normal = MimicPractice.next(MimicPractice.Mode.NORMAL, open, at, 5)
        assertEquals(Mimic.jump(open, at), normal)
        assertTrue(choices.contains(normal))

        val challenge = (0 until choices.size).map {
            MimicPractice.next(MimicPractice.Mode.CHALLENGE, open, at, it)
        }
        assertEquals(choices.toSet(), challenge.toSet())
        assertEquals(choices[0], MimicPractice.next(MimicPractice.Mode.CHALLENGE, open, at, choices.size))
        assertEquals(choices[0], MimicPractice.next(MimicPractice.Mode.CHALLENGE, open, at, -choices.size))
        assertTrue(MimicPractice.HOP_PAUSE_MS > 0L)
    }

    @Test fun mimicTrappedOrOnEdgeHasNoHop() {
        val open = Mimic.ALL
        assertEquals(-1, MimicPractice.next(MimicPractice.Mode.NORMAL, open, 0, 0))
        assertEquals(-1, MimicPractice.next(MimicPractice.Mode.CHALLENGE, open, 0, 0))
        assertTrue(MimicPractice.choices(open, 0).isEmpty())
    }

    @Test fun sweetDoesNotResetUntilAccepted() {
        val round = SweetPractice()
        assertEquals(SweetGift.MAX_SWAPS, round.left)
        assertTrue(round.beginDraw())
        assertEquals(0, round.left)
        assertFalse(round.beginDraw())
        assertFalse(round.openEditing())

        round.resolve(won = 3, gold = 1, gate = true)
        assertTrue(round.awaitingAccept)
        assertEquals(0, round.left)
        assertEquals("Golden Gate! The next board is golden", round.pending!!.summary)
        assertFalse(round.beginDraw())
        assertFalse(round.openEditing())

        // Resultatet bliver liggende, indtil spilleren accepterer.
        assertTrue(round.awaitingAccept)
        assertEquals(true, round.accept())
        assertFalse(round.awaitingAccept)
        assertFalse(round.drawing)
        assertEquals(SweetGift.MAX_SWAPS, round.left)
        assertEquals(null, round.accept())
    }

    @Test fun sweetDrawCancelledByPauseKeepsBoardAndSwaps() {
        val round = SweetPractice()
        assertTrue(round.openEditing())
        round.finishEditing(true)
        assertEquals(1, round.left)

        assertTrue(round.beginDraw())
        assertEquals(0, round.left)
        round.cancelDraw()
        assertFalse(round.drawing)
        assertFalse(round.awaitingAccept)
        assertEquals(1, round.left)
    }

    @Test fun sweetEditingCountsOnlyACompletedSwap() {
        val round = SweetPractice()
        assertTrue(round.openEditing())
        round.finishEditing(false)
        assertFalse(round.editing)
        assertEquals(SweetGift.MAX_SWAPS, round.left)

        assertTrue(round.openEditing())
        round.finishEditing(true)
        assertEquals(1, round.left)
        assertTrue(round.openEditing())
        round.finishEditing(true)
        assertEquals(0, round.left)
        assertFalse(round.openEditing())
    }

    @Test fun sweetPendingSummaryForRewards() {
        val round = SweetPractice()
        assertTrue(round.beginDraw())
        round.resolve(won = 4, gold = 2, gate = false)
        assertEquals("Won 4 rewards, 2 gold", round.pending!!.summary)
        assertEquals(false, round.accept())
    }
}
