package dev.grumb13.soulshelper.game

import dev.grumb13.soulshelper.game.ScanDecider.Reason
import dev.grumb13.soulshelper.game.ScanDecider.Step
import dev.grumb13.soulshelper.game.Transition.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * Tests for the extracted scan loop (ScanDecider) against the v0.3.4 logic (LegacyLoop, a direct
 * port of HelperService.onReading + the old Transition.classify) and against the real per-frame
 * readings from SOULS51.mp4 (v034-probe.txt, 250 ms steps, target 20).
 */
class ScanDeciderTest {
    private val target = 20

    private fun mask(rows: List<String>): Int {
        var m = 0
        for (r in rows.indices) for (c in rows[r].indices) if (rows[r][c] == '#') m = m or Board.bit(r, c)
        return m
    }

    // Board from SOULS51.mp4 at 44.0 s: 19/20, current=O, hold=PLUS (possible, reachable).
    private val board19 = mask(listOf("#####", "####.", ".####", "#####", ".#..."))
    private fun r(mask: Int, cur: Shape?, hold: Shape?, unknown: Boolean = false, preview: Int = 0) =
        Detector.Result(mask, cur, hold, unknown, preview)
    private fun sug(res: Detector.Result?, target: Int = this.target): Suggestion? =
        res?.takeUnless { it.isPreview }?.let {
            Solver.suggest(it.mask, it.current, it.hold, target, null, it.holdUnknown)
        }
    private fun label(s: Suggestion?): String = when (s) {
        null -> "none"
        is Suggestion.Place -> "Place(h=${s.useHold},${s.shape},${s.row},${s.col})"
        is Suggestion.PutInHold -> "PutInHold(${s.shape})"
        is Suggestion.FlipAll -> "FlipAll(${s.tickets})"
        Suggestion.Done -> "Done"
        Suggestion.NoBlock -> "NoBlock"
    }

    private interface Loop {
        fun onReading(res: Detector.Result?, sug: Suggestion?, now: Long): Step
        fun onTouch(now: Long) {}
    }

    private class NewLoop(target: Int) : Loop {
        val d = ScanDecider(target)
        override fun onReading(res: Detector.Result?, sug: Suggestion?, now: Long) = d.onReading(res, sug, now)
        override fun onTouch(now: Long) = d.onTouch(now)
    }

    /** Direct port of the v0.3.4 HelperService.onReading decision order and old Transition.classify. */
    private class LegacyLoop(private val target: Int) : Loop {
        var shownKey: String? = null
        var shownRes: Detector.Result? = null
        var pendingKey: String? = null
        var changes = 0; var blockRuns = 0; var coveredRuns = 0; var hidden = false
        private var coveredSince = 0L
        private var lastTouch = Long.MIN_VALUE / 4
        private fun show(res: Detector.Result, s: Suggestion, delay: Long): Step {
            hidden = false; shownKey = "$target ${res.key}"; shownRes = res
            return Step.Show(res, s, delay)
        }
        private fun idle(s: Suggestion?) = if (s == Suggestion.Done) 4000L else 2000L
        override fun onTouch(now: Long) { lastTouch = now; changes = 0; pendingKey = null }
        override fun onReading(res: Detector.Result?, sug: Suggestion?, now: Long): Step =
            if (res == null) coveredReading(now) else regularReading(res, sug, now)

        private fun coveredReading(now: Long): Step {
            if (coveredRuns++ == 0) coveredSince = now
            var hide = false
            if (coveredRuns == 3 && !hidden) { hidden = true; hide = true }
            pendingKey = null; changes = 0
            val away = now - coveredSince
            val d = when { coveredRuns < 8 -> 350L; away < 60_000L -> 2000L; else -> 5000L }
            return if (hide) Step.Hide(Reason.COVERED, d) else Step.Keep(d)
        }

        private fun blockReading(res: Detector.Result): Step? {
            if (res.current != null) { blockRuns = 0; return null }
            if (res.isPreview) blockRuns = 0
            return if (res.isPreview || blockRuns++ < 8) Step.Keep(if (res.isPreview) 1000L else 350L) else null
        }

        private fun regularReading(res: Detector.Result, sug: Suggestion?, now: Long): Step {
            coveredRuns = 0
            val block = blockReading(res)
            if (block != null) return block
            val key = "$target ${res.key}"
            return if (hidden && key == shownKey) {
                pendingKey = null; changes = 0
                show(res, sug!!, idle(sug))
            } else when {
                key == shownKey -> {
                    pendingKey = null; changes = 0
                    Step.Keep(if (now - lastTouch < 2000L) 350L else idle(sug))
                }
                else -> pendingOrClassified(res, sug, key)
            }
        }

        private fun pendingOrClassified(res: Detector.Result, sug: Suggestion?, key: String): Step {
            val old = shownRes
            val step = if (sug != null && old != null && key != shownKey) oldClassify(old, res) else Kind.OTHER
            return when {
                step != Kind.OTHER -> {
                    pendingKey = null; changes = 0
                    show(res, sug!!, 350L)
                }
                key != pendingKey -> pendingChange(key)
                else -> {
                    pendingKey = null; changes = 0
                    show(res, sug!!, idle(sug))
                }
            }
        }

        private fun pendingChange(key: String): Step {
            pendingKey = key
            if (changes++ < 4) return Step.Keep(350L)
            pendingKey = null; changes = 0; shownKey = null; shownRes = null; hidden = false
            return Step.Settle(2000L)
        }

        /** v0.3.4 Transition.classify: PLACED without the new.current != old.current check. */
        private fun oldClassify(old: Detector.Result, new: Detector.Result): Kind {
            if (unreadable(old, new)) return Kind.OTHER
            return if (new.mask == old.mask) classifySameMask(old, new) else classifyPlaced(old, new)
        }

        private fun unreadable(old: Detector.Result, new: Detector.Result): Boolean {
            if (old.holdUnknown || new.holdUnknown) return true
            return old.current == null || new.current == null
        }

        private fun classifySameMask(old: Detector.Result, new: Detector.Result): Kind = when {
            old.hold != null && new.current == old.hold && new.hold == old.current -> Kind.SWAP
            old.hold == null && new.hold == old.current -> Kind.HOLD_FILLED
            else -> Kind.OTHER
        }

        private fun classifyPlaced(old: Detector.Result, new: Detector.Result): Kind {
            if (new.mask and old.mask != old.mask) return Kind.OTHER
            val placed = listOf(old.current to old.hold, old.hold to old.current).any { (shape, holdAfter) ->
                shape != null && new.hold == holdAfter &&
                    (0 until Board.N).any { rr ->
                        (0 until Board.N).any { cc ->
                            Board.isValid(old.mask, shape, rr, cc) && Board.place(old.mask, shape, rr, cc) == new.mask
                        }
                    }
            }
            return if (placed) Kind.PLACED else Kind.OTHER
        }
    }

    /** Seed a loop so the initial suggestion for [res] is on screen. Returns the time of the showing reading. */
    private fun seed(loop: Loop, res: Detector.Result, t0: Long = 0, target: Int = this.target): Long {
        loop.onReading(res, sug(res, target), t0)
        val t = t0 + 350
        val s = loop.onReading(res, sug(res, target), t)
        assertTrue("seed should show, got $s", s is Step.Show)
        return t
    }

    // ---------------------------------------------------------------- P1.1: false Done at 19/20

    @Test fun oneMisreadTileAt19NeverShowsDoneWithNewLoop() {
        val old = r(board19, Shape.O, Shape.PLUS)
        var shownDoneOld = 0
        for (i in 0 until Board.CELLS) {
            if (board19 and (1 shl i) != 0) continue
            val bad = r(board19 or (1 shl i), Shape.O, Shape.PLUS)
            assertEquals(Suggestion.Done, sug(bad))
            val legacy = LegacyLoop(target); val t = seed(legacy, old)
            if (legacy.onReading(bad, sug(bad), t + 350) is Step.Show) shownDoneOld++
            val nw = NewLoop(target); seed(nw, old)
            val step = nw.onReading(bad, sug(bad), t + 350)
            assertFalse("new loop showed Done after one misread bit $i: $step",
                step is Step.Show && step.sug == Suggestion.Done)
            // Next correct reading brings the right suggestion back quickly (<= 700 ms after the misread).
            val back = nw.onReading(old, sug(old), t + 700)
            assertTrue("hint must come back on the correct reading, got $back",
                back is Step.Show && back.sug != Suggestion.Done)
        }
        assertEquals("legacy loop fast-publishes Done for 5 of the 6 bits", 5, shownDoneOld)
    }

    @Test fun placedTransitionRequiresTheCurrentBlockToChange() {
        val old = r(board19, Shape.O, Shape.PLUS)
        var placed = 0
        for (i in 0 until Board.CELLS) {
            if (board19 and (1 shl i) != 0) continue
            val sameCur = r(board19 or (1 shl i), Shape.O, Shape.PLUS)
            if (Transition.classify(old, sameCur) == Kind.PLACED) placed++
            // A real placement with a newly drawn block of another shape is still trusted.
            val newCur = r(board19 or (1 shl i), Shape.T, Shape.PLUS)
            val valid = (0 until Board.N).any { rr -> (0 until Board.N).any { cc ->
                Board.isValid(board19, Shape.O, rr, cc) &&
                    Board.place(board19, Shape.O, rr, cc) == (board19 or (1 shl i)) } }
            if (valid) assertEquals(Kind.PLACED, Transition.classify(old, newCur))
        }
        assertEquals("a glare leaves the same current block; must not fast-publish PLACED", 0, placed)
    }

    @Test fun doneAlwaysNeedsTwoReadingsEvenViaPlaced() {
        val old = r(board19, Shape.O, Shape.PLUS)
        // Valid final placement of the O block; the new block is T, so Transition says PLACED.
        val fin = r(board19 or Board.bit(1, 4), Shape.T, Shape.PLUS)
        assertEquals(Kind.PLACED, Transition.classify(old, fin))
        assertEquals(Suggestion.Done, sug(fin))
        val nw = NewLoop(target); val t = seed(nw, old)
        val first = nw.onReading(fin, sug(fin), t + 350)
        assertFalse("Done shown on the first (unconfirmed) reading: $first", first is Step.Show)
        val second = nw.onReading(fin, sug(fin), t + 700)
        assertTrue(
            "Done after two identical readings, got $second",
            second is Step.Show && second.sug == Suggestion.Done
        )
    }

    @Test fun doneIsNeverShownWhenTheBlockBoxIsUnreadable() {
        val dec = NewLoop(target); val t = seed(dec, r(board19, Shape.O, Shape.PLUS))
        val bad = r(board19 or Board.bit(1, 4), null, null)      // 20 bits, no block read
        for (k in 1..30) {
            val s = dec.onReading(bad, sug(bad), t + k * 350L)
            assertFalse("Done shown without a readable current block: $s", s is Step.Show && s.sug == Suggestion.Done)
        }
        val legacy = LegacyLoop(target); val t0 = seed(legacy, r(board19, Shape.O, Shape.PLUS))
        var legacyDone = false
        for (k in 1..30) if (legacy.onReading(bad, sug(bad), t0 + k * 350L).let {
            it is Step.Show && it.sug == Suggestion.Done
        }) legacyDone = true
        assertTrue("legacy loop falls through to Done", legacyDone)
    }

    @Test fun misreadPreviewAfterRealPreviewNeverBecomesDone() {
        val dec = NewLoop(target); var t = seed(dec, r(board19, Shape.O, Shape.PLUS))
        val prev = r(board19, null, null, preview = 7)
        repeat(3) {
            t += 350
            dec.onReading(prev, sug(prev), t).let { assertTrue(it is Step.Keep || it is Step.Preview) }
        }
        val bad = r(board19 or Board.bit(1, 4), null, null, preview = 0)   // preview not recognised, 20 bits
        for (k in 1..25) {
            t += 350
            val s = dec.onReading(bad, sug(bad), t)
            assertFalse("Done from a misread preview: $s", s is Step.Show && s.sug == Suggestion.Done)
        }
    }

    // ---------------------------------------------------------------- P2.1: preview cadence after touch

    @Test fun previewScansFastRightAfterTouch() {
        val dec = NewLoop(target); var t = seed(dec, r(board19, Shape.O, Shape.PLUS))
        val prev = r(board19, null, null, preview = 7)
        t += 350
        dec.onTouch(t)
        val fast = dec.onReading(prev, sug(prev), t + 150)
        assertEquals(ScanDecider.CONFIRM_MS, fast.delayMs)
        // Outside the touch window the old calm preview cadence applies.
        val calm = dec.onReading(prev, sug(prev), t + 150 + ScanDecider.TOUCH_WINDOW_MS + 1)
        assertEquals(ScanDecider.PREVIEW_MS, calm.delayMs)
        val legacy = LegacyLoop(target); val tl = seed(legacy, r(board19, Shape.O, Shape.PLUS))
        legacy.onTouch(tl + 350)
        assertEquals(1000L, legacy.onReading(prev, sug(prev), tl + 500).delayMs)
    }

    // ---------------------------------------------------------------- P2.2: stale hint on a new round

    private class VisibilityTrack(var visible: Boolean) {
        var stale = 0L
        var firstShow = -1L

        fun observe(step: Step, reading: Detector.Result, next: Detector.Result, t: Long) {
            if (step is Step.Hide || step is Step.Settle) visible = false
            if (step is Step.Show) {
                visible = true
                if (reading == next && firstShow < 0) firstShow = t
            }
        }
    }

    @Test fun newEmptyBoardClearsOldHintAtOnce() {
        val doneBoard = r(board19 or Board.bit(1, 4), Shape.H3, Shape.O)
        assertEquals(Suggestion.Done, sug(doneBoard))
        val empty = r(0, null, null)
        val next = r(Board.bit(4, 4), Shape.L, null)

        val legacy = LegacyLoop(target); var tl = seed(legacy, doneBoard)
        val nl = NewLoop(target); var tn = seed(nl, doneBoard)
        tl += 350; tn += 350
        legacy.onTouch(tl); nl.onTouch(tn)
        tl += 150; tn += 150
        // Old loop keeps "Chest reached" on the empty board...
        assertTrue("legacy keeps the stale hint", legacy.onReading(empty, null, tl) is Step.Keep)
        // ...new loop hides it at once.
        val hide = nl.onReading(empty, null, tn)
        assertTrue("new loop hides stale hint at once, got $hide", hide is Step.Hide && hide.reason == Reason.STALE)

        val old = VisibilityTrack(true); val nw = VisibilityTrack(false)
        for (k in 1..22) {
            tl += 350; tn += 350
            val reading = if (k <= 5) empty else next
            if (reading == empty) {
                if (old.visible) old.stale += 350
                if (nw.visible) nw.stale += 350
            }
            old.observe(legacy.onReading(reading, sug(reading), tl), reading, next, tl)
            nw.observe(nl.onReading(reading, sug(reading), tn), reading, next, tn)
        }
        assertEquals("new loop must not show the old hint on the new empty board", 0L, nw.stale)
        assertTrue("old hint visible on the new board for >= 1.4 s: ${old.stale} ms", old.stale >= 1400)
        assertEquals("both loops confirm the new block at the same time", old.firstShow, nw.firstShow)
        assertTrue("new block confirmed", nw.firstShow > 0)
    }

    // ---------------------------------------------------------------- P2.3: A/B livelock

    @Test fun alternatingNewAndStaleReadingsConvergeOnTheNewBoard() {
        val a = r(board19, Shape.O, Shape.PLUS)
        val b = r(board19 or Board.bit(4, 0) or Board.bit(4, 2) or Board.bit(4, 3), Shape.O, Shape.PLUS)
        assertEquals(Kind.OTHER, Transition.classify(a, b))
        val legacy = LegacyLoop(25); seed(legacy, a, 0, 25)
        val nw = NewLoop(25); seed(nw, a, 0, 25)
        var legacyShowsB = false; var newShowsBAt = -1L
        var t = 350L
        for (i in 0 until 8) {
            t += 350
            val reading = if (i % 2 == 0) b else a
            val so = legacy.onReading(reading, sug(reading, 25), t)
            if (so is Step.Show && so.res.key == b.key) legacyShowsB = true
            val sn = nw.onReading(reading, sug(reading, 25), t)
            if (sn is Step.Show && sn.res.key == b.key && newShowsBAt < 0) newShowsBAt = t
        }
        assertTrue("new loop must converge on B after two B readings, got $newShowsBAt", newShowsBAt in 1..1400)
        assertFalse("legacy loop never confirms B", legacyShowsB)
    }

    // ---------------------------------------------------------------- P2.5: animation settles fast again

    @Test fun fiveIntermediateStatesDoNotCostTwoSeconds() {
        val a = r(board19, Shape.PLUS, Shape.L)
        val empties = (0 until Board.CELLS).filter { board19 and (1 shl it) == 0 }
        val pairs = ArrayList<Int>()
        for (i in empties.indices) for (j in i + 1 until empties.size) {
            val p = Board.bit(empties[i] / 5, empties[i] % 5) or Board.bit(empties[j] / 5, empties[j] % 5)
            if (Transition.classify(a, r(board19 or p, Shape.T, Shape.L)) == Kind.OTHER) pairs.add(p)
        }
        assertTrue("need 5 OTHER intermediates, have ${pairs.size}", pairs.size >= 5)
        val inter = pairs.take(5).map { r(board19 or it, Shape.T, Shape.L) }
        for (x in inter) assertEquals("intermediate state must be OTHER", Kind.OTHER, Transition.classify(a, x))
        // Final: PLUS placed at (2,1) (new tile (2,0)); a new block O is drawn, hold still L.
        val fin = r(board19 or Board.bit(2, 0), Shape.O, Shape.L)
        assertEquals(Kind.PLACED, Transition.classify(a, fin))
        val firstFinAt = 700L + inter.size * 350L     // 2450 ms

        fun run(loop: Loop, base: Long): Long? {
            var t = base + 350
            while (t <= 6000) {
                val reading = if (t < firstFinAt) inter[((t - 700) / 350).toInt().coerceIn(0, inter.size - 1)] else fin
                val s = loop.onReading(reading, sug(reading, 25), t)
                if (s is Step.Show && s.res.key == fin.key) return t
                t += s.delayMs
            }
            return null
        }
        val old = LegacyLoop(25); val tOld = seed(old, a, 0, 25)
        val nw = NewLoop(25); val tNew = seed(nw, a, 0, 25)
        val oldShow = run(old, tOld); val newShow = run(nw, tNew)
        assertTrue("new loop shows the final board right after the animation, got $newShow (first fin at $firstFinAt)",
            newShow != null && newShow - firstFinAt <= 350)
        assertTrue("legacy loop waits >= 1.9 s (MAX_RUNS wait + IDLE), got $oldShow vs $firstFinAt",
            oldShow != null && oldShow - firstFinAt >= 1900)
    }

    // ---------------------------------------------------------------- P3.9: counters reset

    @Test fun resetAndCoveredReadingsClearAllCounters() {
        val d = ScanDecider(target)
        val emptyBlock = r(board19, null, null)
        d.onReading(emptyBlock, sug(emptyBlock), 0)
        d.onReading(emptyBlock, sug(emptyBlock), 350)
        d.onReading(emptyBlock, sug(emptyBlock), 700)
        assertEquals(3, d.blockRuns)
        d.onReading(null, null, 1000)
        assertEquals(0, d.blockRuns)
        assertEquals(1, d.coveredRuns)
        d.reset()
        assertEquals(0, d.coveredRuns); assertEquals(0, d.blockRuns); assertEquals(0, d.changes)
        // A partial blockRuns streak must not survive a reset and shorten the next wait.
        repeat(7) { d.onReading(emptyBlock, sug(emptyBlock), 2000 + it * 350L) }
        d.reset()
        val step = d.onReading(emptyBlock, sug(emptyBlock), 9000)
        assertFalse("reset must restart blockRuns", step is Step.Show)
        assertEquals(1, d.blockRuns)
    }

    // ---------------------------------------------------------------- egen gennemgang af 0.3.5

    /** "Vent"-kortet skal også væk, når brættet forsvinder eller en ny runde begynder. */
    @Test fun waitCardIsHiddenWhenTheBoardGoesAway() {
        for (next in listOf(null, r(0, null, null))) {
            val d = ScanDecider(target); var t = 0L
            fun feed(x: Detector.Result?): Step { val s = d.onReading(x, sug(x), t); t += 350; return s }
            val a = r(board19, Shape.O, Shape.PLUS); feed(a); feed(a)
            var settled = false
            for (c in 0 until 5) settled = feed(
                r(board19 and Board.bit(0, c).inv(), Shape.O, Shape.PLUS)
            ) is Step.Settle
            assertTrue("noise must end in Settle", settled)
            val steps = List(10) { feed(next) }
            assertEquals("hidden exactly once for $next: $steps", 1, steps.count { it is Step.Hide })
        }
    }

    /** Blok-boksen er tom længe: sig det én gang, og skan roligt i stedet for 3 gange i sekundet. */
    @Test fun longMissingBlockShowsNoBlockOnceAndSlowsDown() {
        for (mask in listOf(board19, 0)) {
            val d = ScanDecider(target); val x = r(mask, null, null)
            val steps = List(30) { d.onReading(x, sug(x), it * 350L) }
            assertEquals("mask $mask: $steps", 1, steps.count { it is Step.Show && it.sug == Suggestion.NoBlock })
            assertEquals(ScanDecider.PREVIEW_MS, steps.last().delayMs)
        }
    }

    /** Målet ser nået ud, men blok-boksen er tom: intet Done og ikke det gamle forslag, men "venter på næste blok". */
    @Test fun oldHintIsRemovedWhenGoalSeemsReachedWithoutABlock() {
        val d = ScanDecider(target); val a = r(board19, Shape.O, Shape.PLUS)
        d.onReading(a, sug(a), 0); d.onReading(a, sug(a), 350)
        val x = r(board19 or Board.bit(1, 4), null, null)
        val steps = List(30) { d.onReading(x, sug(x), 700 + it * 350L) }
        assertEquals("$steps", 1, steps.count { it is Step.Hide })
        assertTrue("gone within ${ScanDecider.HIDE_AFTER} readings: $steps", steps.indexOfFirst {
            it is Step.Hide
        } < ScanDecider.HIDE_AFTER)
        assertEquals("$steps", listOf<Suggestion>(Suggestion.NoBlock), steps.filterIsInstance<Step.Show>().map {
            it.sug
        })
        assertEquals(ScanDecider.PREVIEW_MS, steps.last().delayMs)
    }

    /** Fuldt bræt uden en ny blok (fx efter Flip All): "færdig", ikke "venter på næste blok" for evigt. */
    @Test fun fullBoardWithoutABlockIsDone() {
        for (goal in listOf(20, 25)) {
            val d = ScanDecider(goal); val a = r(Board.bit(0, 0).inv() and ((1 shl 25) - 1), Shape.O, Shape.PLUS)
            d.onReading(a, sug(a, goal), 0); d.onReading(a, sug(a, goal), 350)
            val x = r(((1 shl 25) - 1), null, null)
            val steps = List(30) { d.onReading(x, sug(x, goal), 700 + it * 350L) }
            assertEquals("goal $goal: $steps", listOf<Suggestion>(
                Suggestion.Done
            ), steps.filterIsInstance<Step.Show>().map {
                it.sug
            })
        }
        // Skiftevis fuldt og næsten fuldt: aldrig to ens i træk, så aldrig Done.
        val d = ScanDecider(25)
        val x = r(((1 shl 25) - 1), null, null)
        val y = r(Board.bit(2, 2).inv() and ((1 shl 25) - 1), null, null)
        val flicker = List(40) { val z = if (it % 2 == 0) x else y; d.onReading(z, sug(z, 25), it * 350L) }
        assertTrue("$flicker", flicker.none { it is Step.Show && it.sug == Suggestion.Done })
    }

    /** Done, der vises igen efter at have været skjult, kræver også to ens læsninger i træk. */
    @Test fun doneComesBackOnlyAfterTwoReadings() {
        val d = ScanDecider(target); var t = 0L
        fun feed(x: Detector.Result): Step { val s = d.onReading(x, sug(x), t); t += 350; return s }
        val done = r(board19 or Board.bit(1, 4), Shape.T, Shape.PLUS)
        feed(done); assertTrue(feed(done) is Step.Show)
        assertTrue(feed(r(board19 and 1.inv(), Shape.O, Shape.PLUS)) is Step.Hide)
        assertFalse("one reading is not enough", feed(done) is Step.Show)
        assertTrue(feed(done).let { it is Step.Show && it.sug == Suggestion.Done })
    }

    /** A/B/A/B, hvor begge ligner et nået mål: to læsninger af B med A imellem er ikke nok til Done. */
    @Test fun alternatingReadingsNeverConfirmDone() {
        val d = ScanDecider(target); var t = 0L
        fun feed(x: Detector.Result): Step { val s = d.onReading(x, sug(x), t); t += 350; return s }
        val a = r(board19, Shape.O, Shape.PLUS); val b = r(board19 or Board.bit(1, 4), Shape.O, Shape.PLUS)
        feed(a); feed(a)
        repeat(8) {
            assertFalse(feed(if (it % 2 == 0) b else a).let { s -> s is Step.Show && s.sug == Suggestion.Done })
        }
        feed(b)
        assertTrue(feed(b).let { it is Step.Show && it.sug == Suggestion.Done })
    }

    /** Et Hold-byt lige efter Cancel tømmer blok-boksene; det er ikke en ny forhåndsvisning (55,0 s i optagelsen). */
    @Test fun swapRightAfterCancelIsNotAPreview() {
        val d = ScanDecider(target); val a = r(board19, Shape.O, Shape.PLUS)
        d.onReading(a, sug(a), 0); d.onReading(a, sug(a), 350)
        val prev = r(board19, null, null, preview = 7)
        val open = d.onReading(prev, null, 700)
        assertEquals("the step carries the suggestion on screen", sug(a), (open as Step.Preview).sug)
        assertTrue(d.onReading(a, sug(a), 1050) is Step.Show)
        val blank = r(board19, null, null)
        assertTrue(d.onReading(blank, sug(blank), 1400) is Step.Keep)
        val swapped = r(board19, Shape.PLUS, Shape.O)
        assertTrue(d.onReading(swapped, sug(swapped), 1750) is Step.Show)
    }

    // ---------------------------------------------------------------- replay of the real video timeline

    private data class Frame(val t: Long, val res: Detector.Result?, val key: String, val sug: Suggestion?)
    private data class Truth(val start: Long, val end: Long, val key: String, val sug: Suggestion?)
    private data class Shown(val t: Long, val key: String?, val sug: Suggestion?)

    private fun loadFrames(target: Int): List<Frame> {
        val stream = javaClass.classLoader!!.getResourceAsStream("v034-probe.txt")
            ?: error("v034-probe.txt missing from test resources")
        val frames = ArrayList<Frame>()
        stream.bufferedReader().forEachLine { ln ->
            if (ln.isBlank()) return@forEachLine
            val p = ln.split("|")
            val t = (p[0].toDouble() * 1000).roundToInt().toLong()
            if (p[1] != "ok") { frames.add(Frame(t, null, "$target null", null)); return@forEachLine }
            val mask = p[2].toInt()
            fun shape(n: String): Shape? = if (n == "null") null else Shape.valueOf(n)
            val cur = shape(p[3]); val hold = shape(p[4]); val unk = p[5] == "1"
            val prevBits = p[6].toInt()
            val preview = if (prevBits > 0) (1 shl prevBits.coerceAtMost(25)) - 1 else 0
            val res = Detector.Result(mask, cur, hold, unk, preview)
            val s = if (res.isPreview) null else Solver.suggest(mask, cur, hold, target, null, unk)
            frames.add(Frame(t, res, "$target ${res.key}", s))
        }
        return frames
    }

    private fun replay(loop: Loop, frames: List<Frame>, target: Int, touches: List<Long>): List<Shown> {
        val timeline = ArrayList<Shown>()
        var shownKey: String? = null; var shownSug: Suggestion? = null
        var t = frames.first().t
        var idx = 0
        var ti = 0
        while (t <= 70_500) {
            while (ti < touches.size && touches[ti] <= t) loop.onTouch(touches[ti++])
            while (idx + 1 < frames.size && frames[idx + 1].t <= t) idx++
            val f = frames[idx]
            val step = loop.onReading(f.res, f.sug, t)
            when (step) {
                is Step.Show -> { shownKey = "$target ${step.res.key}"; shownSug = step.sug }
                is Step.Hide, is Step.Settle -> { shownKey = null; shownSug = null }
                // Forhåndsvisning: markeringerne står, kortet siger "Choose eller Cancel".
                is Step.Keep, is Step.Preview -> {}
            }
            timeline.add(Shown(t, shownKey, shownSug))
            var next = t + step.delayMs.coerceAtLeast(50)
            // A touch cancels the pending scan and asks for one 150 ms later (HelperService.onGameTouch).
            while (ti < touches.size && touches[ti] < next) {
                val tt = touches[ti++]
                loop.onTouch(tt)
                next = minOf(next, tt + ScanDecider.AFTER_TOUCH_MS)
            }
            t = maxOf(next, t + 50)
        }
        return timeline
    }

    private fun truthSegments(frames: List<Frame>): List<Truth> {
        val out = ArrayList<Truth>()
        var i = 0
        while (i < frames.size) {
            var j = i
            while (j + 1 < frames.size && frames[j + 1].key == frames[i].key) j++
            if (j - i + 1 >= 3) {
                val f = frames[i]
                val judgeable = f.res != null && f.res.current != null && !f.res.isPreview
                out.add(Truth(f.t, frames[j].t + 250, f.key, if (judgeable) f.sug else null))
            }
            i = j + 1
        }
        return out
    }

    private fun truthAt(segs: List<Truth>, t: Long): Truth? {
        var found: Truth? = null
        for (s in segs) { if (s.start <= t) found = s else break }
        return found
    }

    private data class Metrics(
        val wrongDoneMs: Long, val staleMs: Long, val maxStaleMs: Long, val judgedMs: Long, val blankMs: Long,
        val recovery: List<Pair<Long, Long?>>,
    )

    private inner class MetricsAcc {
        var wrongDone = 0L
        var stale = 0L
        var maxStale = 0L
        var run = 0L
        var judged = 0L
        var blank = 0L

        fun add(cur: Shown, truth: Truth, dt: Long) {
            judged += dt
            val ok = cur.key == truth.key && label(cur.sug) == label(truth.sug)
            if (cur.key == null) { blank += dt; run += dt }
            else if (!ok) { stale += dt; run += dt; if (cur.sug == Suggestion.Done) wrongDone += dt }
            else run = 0
            if (run > maxStale) maxStale = run
        }
    }

    private fun metrics(timeline: List<Shown>, segs: List<Truth>): Metrics {
        val acc = MetricsAcc()
        for (i in timeline.indices) {
            val cur = timeline[i]
            val until = if (i + 1 < timeline.size) timeline[i + 1].t else cur.t + 350
            val dt = until - cur.t
            val truth = truthAt(segs, cur.t)
            if (truth != null && truth.sug != null) acc.add(cur, truth, dt)
        }
        val recovery = ArrayList<Pair<Long, Long?>>()
        for (s in segs) {
            if (s.sug == null) continue
            val hit = timeline.firstOrNull {
                it.t >= s.start && it.t < s.end + 2000 && it.key == s.key && label(it.sug) == label(s.sug)
            }
            recovery.add(s.start to hit?.let { it.t - s.start })
        }
        return Metrics(acc.wrongDone, acc.stale, acc.maxStale, acc.judged, acc.blank, recovery)
    }

    private fun replayLine(name: String, m: Metrics, total: Long): String {
        val rec = m.recovery.map { it.second }
        val ok = rec.filterNotNull()
        return ("%-7s wrongDone=%4d ms  stale=%5d ms (max %4d)  blank=%5d ms  judged=%5d/%5d ms  recovery: n=%d " +
            "ok=%d avg=%d ms max=%d ms  [%s]").format(
            name, m.wrongDoneMs, m.staleMs, m.maxStaleMs, m.blankMs, m.judgedMs, total,
            rec.size, ok.size, if (ok.isEmpty()) -1 else ok.sum() / ok.size, ok.maxOrNull() ?: -1,
            rec.joinToString(",") { it?.toString() ?: "x" })
    }

    @Test fun realVideoTimelineReplay() {
        val frames = loadFrames(target)
        assertTrue("fixture should have ~280 frames", frames.size > 250)
        val segs = truthSegments(frames)
        val total = frames.last().t - frames.first().t
        val touches = ArrayList<Long>()
        var prevKey: String? = null
        for (s in segs) {
            if (prevKey != null && s.key != prevKey) touches.add(maxOf(frames.first().t, s.start - 150))
            prevKey = s.key
        }
        val oldTl = replay(LegacyLoop(target), frames, target, touches)
        val newTl = replay(NewLoop(target), frames, target, touches)
        val mo = metrics(oldTl, segs); val mn = metrics(newTl, segs)
        val out = buildString {
            appendLine("Replay of SOULS51.mp4 per-frame readings (v034-probe.txt, 250 ms, target=20)")
            appendLine(
                "Touches injected 150 ms before each stable board change (${touches.size} touches): scan at " +
                    "touch+150 and 350 ms cadence for 2 s."
            )
            appendLine(
                "Judged window: stable (>=3 frames) readable boards; truth = suggestion of the latest stable segment."
            )
            appendLine(replayLine("before", mo, total))
            appendLine(replayLine("after", mn, total))
            appendLine("Stable segments and recovery (segment start -> time to correct hint, x = never):")
            for (s in segs) {
                if (s.sug == null) continue
                appendLine("  t=%6.2fs key=%s sug=%s  before=%s after=%s".format(
                    s.start / 1000.0, s.key.substringAfter(" ").substringBefore("/"),
                    label(s.sug), mo.recovery.firstOrNull { it.first == s.start }?.second?.let { "${it}ms" } ?: "x",
                    mn.recovery.firstOrNull { it.first == s.start }?.second?.let { "${it}ms" } ?: "x"))
            }
        }
        File("/tmp/v035-replay-metrics.txt").writeText(out)
        println(out)
        assertEquals("no false 'Chest reached' on the real timeline", 0L, mn.wrongDoneMs)
        assertTrue("new loop shows less stale hint than old (${mn.staleMs} vs ${mo.staleMs})", mn.staleMs <= mo.staleMs)
        assertTrue("new loop must not worsen worst-case recovery by > 400 ms",
            (mn.recovery.mapNotNull { it.second }.maxOrNull() ?: 0) <=
                (mo.recovery.mapNotNull { it.second }.maxOrNull() ?: 0) + 400)
        assertTrue("new loop still shows Done in the real timeline", newTl.any { it.sug == Suggestion.Done })
    }
}
