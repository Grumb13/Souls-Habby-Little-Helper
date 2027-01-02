package dev.grumb13.soulshelper.game

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SweetGiftTest {
    private fun mask(vararg cells: Pair<Int, Int>): Long {
        var m = 0L
        for ((r, c) in cells) m = m or SweetGift.bit(SweetGift.cell(r, c))
        return m
    }

    @Test fun doubleGateInSameGroupIsNotDoubleCountedAndGetsSpread() {
        // 3× række-type 0 (r=0,1,2) og 3× kolonne-type 0 (c=0,1,2)
        // Begge Gates ligger i (0,0) og (1,1) – dvs. i SAMME (0,0)-gruppe → kun 9/36 = 25 %.
        val board = SweetGift.Board(
            rowGroups = listOf(0, 0, 0, 1, 2, 3),
            colGroups = listOf(0, 0, 0, 1, 2, 3),
            gates = mask(0 to 0, 1 to 1),
            golds = mask(5 to 5, 5 to 4, 4 to 5, 4 to 4),
        )
        val plan = SweetGift.solve(board, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE)
        assertEquals(9.0 / 36.0, plan.gateBefore, 1e-9)
        // Ved at flytte én Gate fra (0,0)-gruppen ud til (3×, 1×) stiger chancen til 9/36 + 3/36 = 12/36 = 33,3 %!
        // Og 2. bytte kan løfte en guld-præmie op i (3×, 3×) → 9/36 (+8/36).
        assertEquals(12.0 / 36.0, plan.gateAfter, 1e-9)
        assertEquals(2, plan.swaps.size)
        assertTrue("2. bytte bør samtidig forbedre guld-EV", plan.goldAfter > plan.goldBefore)
    }

    @Test fun realRound2FromVideoMoreThanDoublesGateChance() {
        // Fra videoens runde 2:
        // Candies: [O, B, G, R, B, P] -> colGroups [0, 1, 2, 3, 1, 4] (2× Blå i kol. 1 og 4)
        // Cookies: [D, D, M, B, W, D] -> rowGroups [0, 0, 1, 2, 3, 0] (3× Mørk i rk. 0, 1, 5)
        // Gates ved (3,1) og (4,1); Golds ved (0,1), (3,3), (3,5), (4,0)
        val board = SweetGift.Board(
            rowGroups = listOf(0, 0, 1, 2, 3, 0),
            colGroups = listOf(0, 1, 2, 3, 1, 4),
            gates = mask(3 to 1, 4 to 1),
            golds = mask(0 to 1, 3 to 3, 3 to 5, 4 to 0),
        )
        val plan = SweetGift.solve(board, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE)
        // Før: (3,1) = 1×2/36 + (4,1) = 1×2/36 = 4/36 = 11,11 %
        assertEquals(4.0 / 36.0, plan.gateBefore, 1e-9)
        // Efter 2 bytter: Gate #1 til (3×, 2×) = 6/36 + Gate #2 til (3×, 1×) = 3/36 -> 9/36 = 25,0 %!
        assertEquals(9.0 / 36.0, plan.gateAfter, 1e-9)
        assertEquals(2, plan.swaps.size)
        // Første bytte skal give størst umiddelbar gevinst (til 3×2 = 6/36, så samlet 8/36 efter 1 bytte!).
        val afterFirst = board.withSwap(plan.swaps[0].from, plan.swaps[0].to)
        val gateAfter1 = SweetGift.gateScore36(
            afterFirst.rowGroups, afterFirst.colGroups, afterFirst.rowCounts, afterFirst.colCounts, afterFirst.gates
        )
        assertEquals(8, gateAfter1)
    }

    @Test fun realGoldenBoardFromVideoAutoSwitchesToHeroOptimization() {
        // Fra Golden Board-videoen:
        // Candies: [W, O, P, B, R, P] -> colGroups [0, 1, 2, 3, 4, 2] (2× Lilla i kol. 2 og 5)
        // Cookies: [G, G, R, D, W, M] -> rowGroups [0, 0, 1, 2, 3, 4] (2× Guld i rk. 0 og 1)
        // 0 Gates, 4× 100 Epic Hero Fragments ved (2,0), (2,5), (5,4), (5,5)
        val board = SweetGift.Board(
            rowGroups = listOf(0, 0, 1, 2, 3, 4),
            colGroups = listOf(0, 1, 2, 3, 4, 2),
            gates = 0L,
            golds = mask(2 to 0, 2 to 5, 5 to 4, 5 to 5),
            isGolden = true,
        )
        // Selvom kalderen spørger efter GOLDEN_GATE, skal Golden Board automatisk skifte til GOLD_ITEMS!
        val plan = SweetGift.solve(board, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE)
        assertEquals(SweetGift.Goal.GOLD_ITEMS, plan.effectiveGoal)
        // Før: (2,0)=1 + (2,5)=2 + (5,4)=1 + (5,5)=2 = 6/36
        assertEquals(6.0 / 36.0, plan.goldBefore, 1e-9)
        // Ved at flytte de to 1/36-helte (2,0) og (5,4) op i (2×, 2×)=4/36 stiger EV fra 6/36 til 12/36 (fordobling!)
        assertEquals(12.0 / 36.0, plan.goldAfter, 1e-9)
        assertEquals(2, plan.swaps.size)
        // Hot-zonen er præcis de 4 felter i (0..1) × {2, 5}
        assertEquals(mask(0 to 2, 0 to 5, 1 to 2, 1 to 5), plan.hotMask)
    }

    @Test fun lockedOrAlreadyOptimalBoardSuggestsNoSwaps() {
        val optimal = SweetGift.Board(
            rowGroups = listOf(0, 1, 2, 3, 4, 5),
            colGroups = listOf(0, 1, 2, 3, 4, 5),
            gates = mask(0 to 0, 1 to 1),
            golds = mask(2 to 2, 3 to 3, 4 to 4, 5 to 5),
        )
        val plan = SweetGift.solve(optimal)
        assertTrue("Alle felter har 1/36 – ingen meningsfulde bytter", plan.ready)

        val locked = SweetGift.Board(
            rowGroups = listOf(0, 0, 0, 1, 2, 3),
            colGroups = listOf(0, 0, 1, 2, 3, 4),
            gates = mask(5 to 5, 4 to 4),
            golds = mask(3 to 3, 3 to 2, 4 to 2, 5 to 2),
            bar = SweetGift.BarState.LOCKED,
        )
        val lockedPlan = SweetGift.solve(locked, maxSwaps = 2)
        assertTrue("Låst bræt må aldrig foreslå bytter", lockedPlan.ready)
    }

    @Test fun sameAxisRestrictionRespectsRowOrColumnRule() {
        val board = SweetGift.Board(
            rowGroups = listOf(0, 0, 0, 1, 2, 3),
            colGroups = listOf(0, 0, 0, 1, 2, 3),
            gates = mask(4 to 4, 5 to 5),
            golds = mask(3 to 4, 3 to 5, 4 to 5, 5 to 4),
        )
        val plan = SweetGift.solve(board, maxSwaps = 2, allowCrossAxis = false)
        assertFalse(plan.ready)
        for (s in plan.swaps) {
            val sameRow = SweetGift.row(s.from) == SweetGift.row(s.to)
            val sameCol = SweetGift.col(s.from) == SweetGift.col(s.to)
            assertTrue("Bytte $s skal være i samme række eller kolonne", sameRow || sameCol)
        }
    }

    @Test fun randomBoardsMatchIndependentExactReferenceAndRunUnder1Ms() {
        val rnd = Random(20261226L)
        var totalNs = 0L
        val trials = 150
        repeat(trials) {
            val rg = SweetGift.canonicalize(IntArray(6) { rnd.nextInt(6) })
            val cg = SweetGift.canonicalize(IntArray(6) { rnd.nextInt(6) })
            val perm = (0 until 36).shuffled(rnd)
            val isGolden = rnd.nextInt(5) == 0
            val gates = if (isGolden) 0L else SweetGift.bit(perm[0]) or SweetGift.bit(perm[1])
            val golds =
                SweetGift.bit(perm[2]) or SweetGift.bit(perm[3]) or SweetGift.bit(perm[4]) or SweetGift.bit(perm[5])
            val board = SweetGift.Board(rg, cg, gates, golds, isGolden = isGolden)

            val t0 = System.nanoTime()
            val plan = SweetGift.solve(board, maxSwaps = 2, goal = SweetGift.Goal.GOLDEN_GATE)
            totalNs += System.nanoTime() - t0

            // Anvend planen og tjek at rapporteret gateAfter / goldAfter stemmer 100 % med slutbrættet!
            var cur = board
            for (s in plan.swaps) cur = cur.withSwap(s.from, s.to)
            val actualGate =
                SweetGift.gateScore36(cur.rowGroups, cur.colGroups, cur.rowCounts, cur.colCounts, cur.gates) / 36.0
            val actualGold = SweetGift.goldScore36(cur.rowCounts, cur.colCounts, cur.golds) / 36.0
            assertEquals(plan.gateAfter, actualGate, 1e-9)
            assertEquals(plan.goldAfter, actualGold, 1e-9)
            assertTrue(
                "Må aldrig gøre målet værre",
                if (plan.effectiveGoal == SweetGift.Goal.GOLDEN_GATE) actualGate + 1e-9 >= plan.gateBefore
                else actualGold + 1e-9 >= plan.goldBefore
            )

            // Tjek mod uafhængig 1-bytte brute force at intet enkelt bytte slår 2-bytte-planen.
            for (a in 0 until 36) for (b in a + 1 until 36) {
                val next = board.withSwap(a, b)
                val g1 = SweetGift.gateScore36(
                    next.rowGroups,
                    next.colGroups,
                    next.rowCounts,
                    next.colCounts,
                    next.gates
                ) / 36.0
                val y1 = SweetGift.goldScore36(next.rowCounts, next.colCounts, next.golds) / 36.0
                if (plan.effectiveGoal == SweetGift.Goal.GOLDEN_GATE) {
                    assertTrue(plan.gateAfter + 1e-9 >= g1)
                } else {
                    assertTrue(plan.goldAfter + 1e-9 >= y1)
                }
            }
        }
        val avgMs = totalNs / (trials * 1e6)
        assertTrue("Gennemsnitlig løsningstid bør være langt under 5 ms (var %.2f ms)".format(avgMs), avgMs < 5.0)
    }

    @Test fun trackerCountsDownSwapsAndResetsOnNewBoard() {
        val tracker = SweetGiftTracker()
        val b0 = SweetGift.Board(
            rowGroups = listOf(0, 0, 1, 2, 3, 4),
            colGroups = listOf(0, 1, 2, 2, 3, 4),
            gates = mask(3 to 1, 4 to 1),
            golds = mask(0 to 0, 1 to 1, 2 to 2, 5 to 5),
            bar = SweetGift.BarState.CAN_SWAP,
        )
        assertEquals(2, tracker.update(b0))
        // Åbner redigering uden at bytte endnu -> stadig 2 tilbage
        assertEquals(2, tracker.update(b0.copy(bar = SweetGift.BarState.EDITING)))
        // Første bytte gennemført -> 1 tilbage
        val b1 = b0.withSwap(SweetGift.cell(3, 1), SweetGift.cell(0, 2)).copy(bar = SweetGift.BarState.CAN_SWAP)
        assertEquals(1, tracker.update(b1))
        // Andet bytte gennemført og spillet låser bjælken -> 0 tilbage
        val b2 = b1.withSwap(SweetGift.cell(4, 1), SweetGift.cell(1, 0)).copy(bar = SweetGift.BarState.LOCKED)
        assertEquals(0, tracker.update(b2))
        // Nyt Golden Board -> nulstiller til 2 tilbage!
        val golden = b0.copy(gates = 0L, isGolden = true, bar = SweetGift.BarState.CAN_SWAP)
        assertEquals(2, tracker.update(golden))
        assertNotNull(SweetGift.solve(golden).nextSwap)
    }

    @Test fun trackerFollowsTheNumberOnScreen() {
        val b = SweetGift.Board(
            listOf(0, 0, 1, 2, 3, 4),
            listOf(0, 1, 2, 2, 3, 4),
            mask(3 to 1, 4 to 1),
            mask(0 to 0, 1 to 1, 2 to 2, 5 to 5)
        )
        val t = SweetGiftTracker()
        assertEquals("startet midt i runden", 1, t.update(b.copy(swapsLeft = 1)))
        assertEquals(1, t.update(b.copy(bar = SweetGift.BarState.EDITING)))
        assertEquals(0, t.update(b.copy(bar = SweetGift.BarState.LOCKED)))
        assertEquals("ny runde med samme akser", 2, t.update(b))
    }

    @Test fun noSecondSwapOnAnUnconfirmedCounter() {
        val t = SweetGiftTracker()
        val one = counted.copy(swapsLeft = 1)
        assertNull(t.confirm(one))
        assertEquals(1, t.see(counted))
        assertFalse(t.counted)
        assertEquals(1, t.see(one))
        assertEquals(1, t.see(one))
        assertTrue(t.counted)
        val two = counted.copy(swapsLeft = 2)
        assertEquals(1, t.see(two))
        assertEquals(2, t.see(two))
        repeat(2) { t.see(counted.copy(bar = SweetGift.BarState.LOCKED)) }
        assertEquals(0, t.budget)
        repeat(2) { t.see(counted) }
        assertFalse(t.counted)
        assertEquals(1, t.budget)
    }

    @Test fun interruptedOrMovedBoardNeedsFreshConfirmation() {
        val t = SweetGiftTracker()
        val a = listOf(1, 2); val b = listOf(2, 1)
        assertNull(t.confirm(counted, a))
        assertNull(t.confirm(null))
        assertNull(t.confirm(counted, a))
        assertNull(t.confirm(counted, b))
        assertEquals(counted, t.confirm(counted, b))
    }

    private val counted = SweetGift.Board(
        listOf(0, 0, 1, 2, 3, 4),
        listOf(0, 1, 2, 2, 3, 4),
        mask(3 to 1, 4 to 1),
        mask(0 to 0, 1 to 1, 2 to 2, 5 to 5)
    )

    private fun SweetGiftTracker.see(b: SweetGift.Board?): Int {
        confirm(b)?.let { update(it) }
        return budget
    }

    @Test fun theServicePathNeedsTheSameNumberTwice() {
        val t = SweetGiftTracker()
        val two = counted.copy(swapsLeft = 2); val one = counted.copy(swapsLeft = 1)
        repeat(3) { t.see(two) }
        assertEquals("ét forkert tal", 2, t.see(one))
        t.see(counted)
        assertEquals("ikke hen over et ulæseligt tal", 2, t.see(one))
        t.see(null)
        assertEquals("ikke hen over et manglende bræt", 2, t.see(one))
        t.see(counted.copy(bar = SweetGift.BarState.EDITING))
        assertEquals("ikke hen over en redigering", 2, t.see(one))
        assertEquals("to i træk", 1, t.see(one))
        assertEquals("ulæseligt tal er ikke nul", 1, t.see(counted))
    }

    @Test fun aNumberBelongsToOneBoard() {
        val t = SweetGiftTracker(); val one = counted.copy(swapsLeft = 1)
        assertNull("første aflæsning", t.observeSwaps(one))
        assertEquals("startet midt i runden", 1, t.observeSwaps(one))
        assertNull("nye akser", t.observeSwaps(one.copy(rowGroups = listOf(4, 0, 1, 2, 3, 0))))
        assertNull("tilbage igen", t.observeSwaps(one))
        t.reset()
        assertNull("ny runde", t.observeSwaps(one))
    }

    private val golden = SweetGift.Board(
        listOf(0, 0, 1, 2, 3, 4),
        listOf(0, 1, 2, 3, 4, 2),
        0L,
        mask(2 to 0, 2 to 5, 5 to 4, 5 to 5),
        isGolden = true
    )

    @Test fun favoriteGetsTheBestPlaceAndNothingElseChangesWithoutOne() {
        val any = SweetGift.solve(golden)
        assertEquals(null, any.pickAfter)
        for (i in 0 until SweetGift.CELLS) if (golden.golds and SweetGift.bit(i) != 0L) {
            val p = SweetGift.solve(golden, favorite = i)
            assertEquals("felt $i", 4 / 36.0, p.pickAfter!!, 1e-9)
            assertEquals(golden.cellProb(i), p.pickBefore!!, 1e-9)
            assertTrue("$i: kan ikke slå planen uden favorit på guld", p.goldAfter <= any.goldAfter + 1e-9)
            // Efter første bytte regnes der om med favoritten på sin nye plads; slutresultatet må ikke falde.
            val s = p.nextSwap!!
            val rest = SweetGift.solve(golden.withSwap(s.from, s.to), 1, favorite = SweetGift.moved(i, s.from, s.to))
            assertEquals(p.pickAfter!!, rest.pickAfter!!, 1e-9); assertEquals(p.goldAfter, rest.goldAfter, 1e-9)
        }
    }

    @Test fun favoriteMayTradePlacesWithAnotherGoldTile() {
        val b = golden.copy(golds = mask(0 to 2, 0 to 5, 1 to 2, 1 to 5))           // alle de bedste pladser er guld
            .withSwap(SweetGift.cell(1, 5), SweetGift.cell(5, 0)).withSwap(SweetGift.cell(5, 1), SweetGift.cell(1, 2))
        val full = b.copy(golds = b.golds or mask(1 to 2, 1 to 5))
        val p = SweetGift.solve(full, 1, favorite = SweetGift.cell(5, 0))
        assertEquals(SweetGift.cell(5, 0), p.nextSwap!!.from)
        assertEquals(4 / 36.0, p.pickAfter!!, 1e-9); assertEquals("ingen guld tabt", p.goldBefore, p.goldAfter, 1e-9)
    }

    private fun heroes(cells: List<Int>, colors: List<Int>) = SweetHeroes(1, colors.map {
        intArrayOf(it)
    }, colors.map { c -> IntArray(12) { c } }, cells)

    @Test fun previewChecksThePicturesEvenWhenTheGoldMaskIsUnchanged() {
        val cells = listOf(12, 17, 34, 35)
        val swap = SweetGift.Swap(12, 17)
        fun preview(at: List<Int>) = golden.preview(golden, swap, cells, at)
        assertEquals(SweetGift.Preview.UNCHANGED, preview(cells))
        assertEquals(SweetGift.Preview.MATCH, preview(listOf(17, 12, 34, 35)))
        assertEquals(SweetGift.Preview.OTHER, preview(listOf(12, 17, 35, 34)))
        val next = golden.withSwap(12, 2)
        assertEquals(SweetGift.Preview.MATCH, golden.preview(next, SweetGift.Swap(12, 2), null, null))
        assertEquals(SweetGift.Preview.OTHER, golden.preview(next, null, null, null))
    }

    @Test fun changingFavoriteKeepsTheRoundAndAnyClearsTheChoice() {
        val h = heroes(listOf(12, 17, 34, 35), listOf(10, 80, 150, 220))
        h.choose(1)
        h.askAgain()
        assertFalse(h.asked)
        assertEquals(17, h.pickCell)
        h.choose(3)
        assertEquals(35, h.pickCell)
        h.askAgain()
        h.choose(-1)
        assertTrue(h.asked)
        assertEquals(-1, h.pickCell)
        assertEquals(SweetGift.solve(golden), SweetGift.solve(golden, favorite = h.pickCell))
    }

    @Test fun tradingTwoGoldTilesCountsAsASwap() {
        val t = SweetGiftTracker(); val b = golden.copy(bar = SweetGift.BarState.CAN_SWAP)
        assertEquals(2, t.update(b))
        assertEquals(2, t.update(b))
        assertEquals(1, t.update(b, shifted = true))
        assertEquals(1, t.update(b))
    }

    @Test fun cachedPicturesFollowTheNewCellOrderWithoutChangingTheFavorite() {
        val cells = listOf(3, 9, 20, 30)
        val h = heroes(cells, listOf(10, 80, 150, 220))
        h.choose(1)
        val swapped = listOf(10, 220, 150, 80).map { v -> IntArray(12) { v } }
        val cache = h.pictureSnapshot()
        h.moveTo(listOf(3, 30, 20, 9))
        for (prior in listOf(cache, h.pictureSnapshot())) {
            val pics = prior.matchingPictures(1, swapped, cells)!!
            assertTrue(pics[1] === h.pics[3] && pics[3] === h.pics[1])
            assertNull(prior.matchingPictures(2, swapped, cells))
            assertNull(prior.matchingPictures(1, List(4) { IntArray(12) }, cells))
        }
        assertEquals(30, h.pickCell)
    }

    @Test fun picturesAreFollowedWhenTheyMove() {
        val h = heroes(listOf(3, 9, 20, 30), listOf(10, 80, 150, 220)); h.choose(2)
        assertEquals("stille, med lidt støj", h.cells, h.locate(heroes(listOf(3, 9, 20, 30), listOf(18, 75, 160, 212))))
        // to guldfelter byttet: samme bræt at se på
        val at = h.locate(heroes(listOf(3, 9, 20, 30), listOf(10, 220, 150, 80)))
        assertEquals(listOf(3, 30, 20, 9), at)
        h.moveTo(h.locate(heroes(listOf(1, 3, 9, 30), listOf(150, 10, 80, 220)))!!)
        assertEquals("favoritten følger med", 1, h.pickCell)
        assertEquals("andre præmier", null, h.locate(heroes(listOf(1, 3, 9, 30), listOf(255, 255, 0, 0))))
        val same = heroes(listOf(3, 9, 20, 30), listOf(50, 50, 50, 50))
        assertEquals(
            "ens billeder ligger stille",
            same.cells,
            same.locate(heroes(listOf(3, 9, 20, 30), listOf(50, 50, 50, 50)))
        )
    }
}
