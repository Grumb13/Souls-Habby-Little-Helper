package dev.grumb13.soulshelper.collage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageTest {
    private fun full(teams: Int = 3, gear: Boolean = true) = CollageState(teams, gear).apply {
        var id = 1L
        while (current != null) take(id++)
    }
    private fun s(t: Int, p: Int) = Slot(t, p)

    @Test fun orderIsTeamThenGear() {
        val c = CollageState(2, true)
        val seen = ArrayList<Slot>()
        while (true) { seen += c.current ?: break; c.take(seen.size.toLong()) }
        assertEquals(listOf(s(0, 0), s(0, 1), s(1, 0), s(1, 1)), seen)
        assertEquals(4, c.taken)
        c.take(99)                                  // alt er taget: intet sker
        assertEquals(4, c.taken); assertFalse(99L in c.refs())
    }

    @Test fun oneTeamWithoutGear() {
        val c = CollageState(1, false)
        assertEquals(listOf(s(0, 0)), c.slots)
        c.take(5); assertNull(c.current); assertEquals("Team 1", c.name(s(0, 0)))
    }

    @Test fun emptySlotCanBeChosen() {
        val c = CollageState(3, true)
        c.aim(s(2, 1)); assertEquals(s(2, 1), c.current)
        c.take(1); assertEquals(1L, c.shot(s(2, 1))); assertEquals(s(0, 0), c.current)
    }

    @Test fun swapAlsoWithEmptyAndUndo() {
        val c = CollageState(2, true); c.take(1); c.take(2)
        c.swap(s(0, 0), s(0, 1)); assertEquals(2L, c.shot(s(0, 0))); assertEquals(1L, c.shot(s(0, 1)))
        c.swap(s(0, 0), s(1, 1)); assertNull(c.shot(s(0, 0))); assertEquals(2L, c.shot(s(1, 1)))
        c.undo(); assertEquals(2L, c.shot(s(0, 0))); assertNull(c.shot(s(1, 1))); assertNull(c.undoLabel)
        c.swap(s(0, 0), s(0, 0)); assertNull(c.undoLabel)
    }

    @Test fun gearFollowsTheTeam() {
        val c = full()                              // hold 1: 1,2 · hold 2: 3,4 · hold 3: 5,6
        c.moveTeam(0, 2)
        assertEquals(listOf(3L, 4L, 5L, 6L, 1L, 2L), c.slots.map { c.shot(it) })
        c.undo(); assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), c.slots.map { c.shot(it) })
        c.moveTeam(0, -1); c.moveTeam(2, 3); assertNull(c.undoLabel)
    }

    @Test fun deleteAndUndo() {
        val c = full()
        c.delete(s(1, 0)); assertEquals(s(1, 0), c.current); assertEquals(5, c.taken)
        assertTrue("fortryd skal kunne finde filen", 3L in c.refs())
        c.undo(); assertEquals(6, c.taken)
        c.deleteTeam(1); assertEquals(2, c.teams); assertEquals(listOf(1L, 2L, 5L, 6L), c.slots.map { c.shot(it) })
        c.undo(); assertEquals(3, c.teams); assertEquals(6, c.taken)
        val one = full(1); one.deleteTeam(0); assertEquals(1, one.teams); assertEquals(2, one.taken)
    }

    @Test fun retakeKeepsTheOldOneUntilTheNewIsTaken() {
        val c = full()
        c.retake(listOf(s(1, 0)), back = true)
        assertTrue(c.retaking); assertEquals(3L, c.shot(s(1, 0)))
        assertTrue("tilbage til billederne", c.cancelRetake())
        assertFalse(c.retaking)
        assertEquals(3L, c.shot(s(1, 0)))
        c.retake(listOf(s(1, 0)), back = true)
        assertTrue(c.take(50)); assertEquals(50L, c.shot(s(1, 0))); assertTrue(3L in c.refs())
        c.undo(); assertEquals(3L, c.shot(s(1, 0)))
    }

    @Test fun retakeTeamTakesBothAndUndoesBoth() {
        val c = full()
        c.retake(c.team(1), back = true)
        assertFalse(c.take(50)); assertEquals(s(1, 1), c.current); assertTrue(c.take(51))
        assertEquals(listOf(50L, 51L), c.team(1).map { c.shot(it) })
        c.undo(); assertEquals(listOf(3L, 4L), c.team(1).map { c.shot(it) })
    }

    @Test fun retakeLast() {
        val c = CollageState(2, true); assertNull(c.last)
        c.take(1); assertEquals(s(0, 0), c.last)
        c.retake(listOf(c.last!!), back = false); assertFalse(c.take(2))
        assertEquals(2L, c.shot(s(0, 0))); assertEquals(s(0, 1), c.current)
        c.delete(s(0, 0)); assertNull(c.last)
    }

    @Test fun fewerTeamsHidesButKeeps() {
        val c = full(3)
        c.setup(2, true); assertEquals(4, c.taken); assertNull(c.current)
        c.addTeam(); assertEquals(6, c.taken)
        c.setup(3, false); assertEquals(3, c.taken); assertEquals(listOf(s(0, 0), s(1, 0), s(2, 0)), c.slots)
        c.setup(5, true); c.addTeam(); assertEquals(5, c.teams)
    }

    @Test fun survivesRestart() {
        val c = full(4); c.delete(s(2, 1))
        val d = CollageState.decode(c.encode()) { true }
        assertEquals(c.encode(), d.encode()); assertEquals(s(2, 1), d.current)
        assertEquals("en fil, der er væk, giver en tom plads", 6, CollageState.decode(c.encode()) { it != 1L }.taken)
        for (bad in listOf(null, "", "x", "9;1;", "2;1;7-0:3 a-b:c 0-0:4")) CollageState.decode(bad) { true }.let {
            assertTrue(it.teams in 1..5)
            assertTrue(it.taken <= 1)
        }
    }

    @Test fun clearForgetsEverything() {
        val c = full()
        c.clear()
        assertEquals(0, c.taken)
        assertTrue(c.refs().isEmpty())
        assertEquals(3, c.teams)
    }

    // ---------------------------------------------------------------- mål

    private fun inside(c: CollageLayout.Cell, l: CollageLayout) =
        c.x >= 0 && c.y >= 0 && c.x + c.w <= l.width + 0.1f && c.y + c.h <= l.height + 0.1f

    private fun apart(a: CollageLayout.Cell, b: CollageLayout.Cell) =
        a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y

    private fun nameOnPicture(t: CollageLayout.Label, c: CollageLayout.Cell) =
        t.y > c.y && t.y < c.y + c.h && t.x >= c.x && t.x < c.x + c.w

    private fun check(l: CollageLayout) {
        for (c in l.cells) assertTrue(inside(c, l))
        for (a in l.cells) for (b in l.cells) if (a !== b)
            assertTrue("felter overlapper", apart(a, b))
        for (t in l.labels) for (c in l.cells) assertFalse("navn oven i billede", nameOnPicture(t, c))
    }

    @Test fun rowsForEveryCount() {
        assertEquals(listOf(listOf(1), listOf(2), listOf(2, 1), listOf(2, 2), listOf(2, 2, 1)), (1..5).map {
            CollageLayout.rows(it, true)
        })
        assertEquals(listOf(listOf(1), listOf(2), listOf(3), listOf(4), listOf(3, 2)), (1..5).map {
            CollageLayout.rows(it, false)
        })
    }

    private fun checkLayout(n: Int, pages: List<Int>, names: Boolean, r: Float) {
        val l = CollageLayout.of((0 until n).toList(), pages, { if (it == 0) r else 1.5f }, names, 1080f)
        assertEquals(n * pages.size, l.cells.size); assertEquals(if (names) n else 0, l.labels.size)
        check(l)
        // Målene følger billedbredden, så loftet i CollageStore rammer præcist.
        val half = CollageLayout.of((0 until n).toList(), pages, { if (it == 0) r else 1.5f }, names, 540f)
        assertEquals(l.width / 2, half.width, 0.1f); assertEquals(l.height / 2, half.height, 0.1f)
    }

    private fun checkLayoutRatios(n: Int, pages: List<Int>, names: Boolean) {
        for (r in listOf(2.2f, 1.04f)) checkLayout(n, pages, names, r)
    }

    @Test fun layoutFitsForEveryCount() {
        for (n in 1..5) for (pages in listOf(
            listOf(0),
            listOf(0, 1)
        )) for (names in listOf(false, true)) checkLayoutRatios(n, pages, names)
    }

    private fun layoutAt(n: Int, pages: List<Int>, r: Float, w: Float) =
        CollageLayout.of((0 until n).toList(), pages, { r }, true, w)

    private fun checkSavedPicture(n: Int, pages: List<Int>, r: Float) {
        val k = layoutAt(n, pages, r, 1080f).let { CollageLayout.shrink(it.width, it.height) }
        val l = layoutAt(n, pages, r, 1080f * k)
        assertTrue("$n hold", maxOf(l.width, l.height) <= CollageLayout.MAX_SIDE + 0.5f); assertTrue(k <= 1f)
    }

    @Test fun savedPictureIsNeverTooLarge() {
        for (n in 1..5) for (pages in listOf(listOf(0), listOf(0, 1))) for (r in listOf(2.2f, 1.04f)) {
            checkSavedPicture(n, pages, r)
        }
        assertEquals(1f, CollageLayout.shrink(900f, 1200f), 0f)      // små billeder gøres aldrig større
    }

    @Test fun picturesAreNeverLoadedTooSmall() {
        assertEquals(1, CollageLayout.sample(1080, 1080f)); assertEquals(1, CollageLayout.sample(1080, 541f))
        assertEquals(2, CollageLayout.sample(1080, 540f))
        assertEquals(2, CollageLayout.sample(1080, 290f))
        assertEquals(4, CollageLayout.sample(1080, 200f))
        assertEquals(1, CollageLayout.sample(0, 500f))
    }

    @Test fun gearStandsRightOfItsTeam() {
        val l = CollageLayout.of(listOf(0, 1, 3), listOf(0, 1), { 2f }, true, 1080f)      // hold 3 er tomt og udeladt
        val at = l.cells.associateBy { it.slot }
        val row = listOf(s(0, 0), s(0, 1), s(1, 0), s(1, 1)).map { at.getValue(it) }
        assertEquals(1, row.map { it.y }.distinct().size); assertEquals(row.map { it.x }.sorted(), row.map { it.x })
        assertTrue("luften skal vise, hvad der hører sammen", row[2].x - row[1].x > row[1].x - row[0].x)
        assertEquals(row[0].x, at.getValue(s(3, 0)).x); assertTrue(at.getValue(s(3, 0)).y > row[0].y + row[0].h)
    }

    @Test fun onlyTeamsWithPicturesAreFilled() {
        val c = CollageState(4, true); assertTrue(c.filled.isEmpty())
        c.aim(s(1, 1)); c.take(1); c.aim(s(3, 0)); c.take(2)
        assertEquals(listOf(1, 3), c.filled)
    }

    @Test fun fitNeverStretches() {
        val cell = CollageLayout.Cell(s(0, 0), 10f, 20f, 100f, 220f)
        val fit = cell.fit(200f, 240f)
        val x = fit[0]; val y = fit[1]; val w = fit[2]; val h = fit[3]
        assertEquals(200f / 240f, w / h, 0.001f)
        assertEquals(100f, w, 0.01f)
        assertEquals(10f, x, 0.01f)
        assertEquals(20f + (220f - 120f) / 2, y, 0.01f)
        assertEquals(120f, h, 0.01f)
    }

    @Test fun cropIsPercentOfTheHeight() {
        val c = Crop(true, intArrayOf(10, 20, 45, 45))
        assertEquals(100 to 800, c.rows(0, 1000)); assertEquals(450 to 550, c.rows(1, 1000))
        assertEquals(0 to 1000, Crop(false, intArrayOf(10, 20, 45, 45)).rows(0, 1000))
        assertTrue(c.rows(1, 1).let { it.second > it.first })
    }
}
