package dev.grumb13.soulshelper

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTest {
    @After fun off() { Speed.clear(); Speed.on = false }

    @Test fun nothingIsKeptWhenOff() {
        assertEquals(5, Speed.time(ToolId.PETS, Speed.Part.READ) { 5 })
        assertTrue(Speed.stats(ToolId.PETS).isEmpty())
    }

    @Test fun medianTailAndWorst() {
        Speed.on = true
        for (ms in 100 downTo 1) Speed.add(ToolId.PETS, Speed.Part.READ, ms * 1_000_000L)
        val s = Speed.stats(ToolId.PETS).getValue(Speed.Part.READ)
        assertEquals(100, s.count)
        assertEquals(50.5f, s.median, 0.6f); assertEquals(95f, s.p95, 1f); assertEquals(100f, s.max, 0f)
        assertTrue(Speed.stats(ToolId.BINGO).isEmpty())
    }

    @Test fun onlyTheLatestAreKept() {
        Speed.on = true
        Speed.add(ToolId.HERO, Speed.Part.FRAME, 900_000_000L)
        repeat(2000) { Speed.add(ToolId.HERO, Speed.Part.FRAME, 1_000_000L) }
        val s = Speed.stats(ToolId.HERO).getValue(Speed.Part.FRAME)
        assertEquals(2001, s.count); assertEquals(1f, s.max, 0f)
    }
}
