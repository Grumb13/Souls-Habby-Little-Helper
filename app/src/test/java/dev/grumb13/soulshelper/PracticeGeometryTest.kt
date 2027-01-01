package dev.grumb13.soulshelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geometri-regression: alle brætter skal passe i den fælles målte flade uden at miste proportioner. */
class PracticeGeometryTest {
    private val eps = 0.01f

    @Test fun areaExcludesPanelControlsAndInsets() {
        val a = PracticeGeometry.area(1080, 2400, left = 20, top = 300, right = 30, bottom = 420)
        assertEquals(20f, a.left, eps)
        assertEquals(300f, a.top, eps)
        assertEquals(1050f, a.right, eps)
        assertEquals(1980f, a.bottom, eps)
        assertEquals(1030f, a.width, eps)
        assertEquals(1680f, a.height, eps)
    }

    @Test fun areaNeverInvertsWhenInsetsAreTooLarge() {
        val a = PracticeGeometry.area(320, 480, left = 400, top = 600, right = 400, bottom = 600)
        assertTrue(a.left <= a.right)
        assertTrue(a.top <= a.bottom)
        assertEquals(0f, a.width, eps)
        assertEquals(0f, a.height, eps)
    }

    @Test fun widthLimitedFitFillsWidthAndCentresVertically() {
        val area = PracticeArea(100f, 400f, 900f, 1800f)
        val frame = PracticeGeometry.LUCKY
        val fit = PracticeGeometry.fit(area, frame)
        val expected = area.width / frame.refWidth
        assertEquals(expected, fit.scale, eps)
        assertEquals(area.left, fit.x(0f), eps)
        assertEquals(area.right, fit.x(frame.refWidth), eps)
        assertEquals((area.top + area.bottom) / 2f, (fit.y(frame.refTop) + fit.y(frame.refBottom)) / 2f, eps)
        assertTrue(fit.y(frame.refTop) >= area.top - eps)
        assertTrue(fit.y(frame.refBottom) <= area.bottom + eps)
    }

    @Test fun heightLimitedFitFillsHeightAndCentresHorizontally() {
        val area = PracticeArea(0f, 0f, 1080f, 600f)
        val frame = PracticeGeometry.HERO
        val fit = PracticeGeometry.fit(area, frame)
        val expected = area.height / frame.refHeight
        assertEquals(expected, fit.scale, eps)
        assertEquals(area.top, fit.y(frame.refTop), eps)
        assertEquals(area.bottom, fit.y(frame.refBottom), eps)
        assertEquals(area.width / 2f, fit.x(frame.refWidth / 2f), eps)
        assertTrue(fit.x(0f) >= area.left - eps)
        assertTrue(fit.x(frame.refWidth) <= area.right + eps)
    }

    @Test fun heroCardsStayBelowTheScannersTopLine() {
        for ((w, h) in listOf(
            1080 to 1920,
            720 to 1280,
            1080 to 2400,
            1440 to 3120
        )) for (top in listOf(0.12f, 0.2f, 0.28f)) {
            val area = PracticeGeometry.area(w, h, 0, (h * top).toInt(), 0, (h * 0.14f).toInt())
            val fit = PracticeGeometry.heroFit(area, h)
            assertTrue("$w x $h", fit.y(PracticeGeometry.HERO_CARDS_TOP) >= 0.43f * h - 0.1f)
            assertTrue(fit.y(PracticeGeometry.HERO.refBottom) <= area.bottom + 0.1f)
            assertTrue(fit.x(0f) >= area.left - 0.1f && fit.x(PracticeGeometry.HERO.refWidth) <= area.right + 0.1f)
        }
    }

    @Test fun scalingIsIsotropicForEveryFrame() {
        val area = PracticeGeometry.area(1080, 2400, 0, 360, 0, 520)
        for (frame in PracticeGeometry.BOARDS) {
            val fit = PracticeGeometry.fit(area, frame)
            val dx = fit.x(10f) - fit.x(0f)
            val dy = fit.y(frame.refTop + 10f) - fit.y(frame.refTop)
            assertEquals(dx, dy, eps)
            assertEquals(fit.scale, dx / 10f, eps)
        }
    }

    @Test fun everyBoardFitsInsideCommonAreas() {
        val areas = listOf(
            PracticeGeometry.area(1080, 2400, 0, 360, 0, 520),
            PracticeGeometry.area(1080, 1500, 0, 260, 0, 400),
            PracticeGeometry.area(2400, 1080, 80, 120, 80, 160),
            PracticeGeometry.area(720, 1000, 0, 250, 0, 300),
        )
        for (area in areas) for (frame in PracticeGeometry.BOARDS) {
            val fit = PracticeGeometry.fit(area, frame)
            assertTrue("scale for ${frame.refWidth}", fit.scale > 0f)
            assertTrue("left ${frame.refWidth}", fit.x(0f) >= area.left - eps)
            assertTrue("right ${frame.refWidth}", fit.x(frame.refWidth) <= area.right + eps)
            assertTrue("top ${frame.refTop}", fit.y(frame.refTop) >= area.top - eps)
            assertTrue("bottom ${frame.refBottom}", fit.y(frame.refBottom) <= area.bottom + eps)
        }
    }
}
