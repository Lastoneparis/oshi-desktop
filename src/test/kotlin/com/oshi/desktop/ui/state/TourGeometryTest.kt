package com.oshi.desktop.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ The coach mark's geometry, in window pixels. */
class TourGeometryTest {
    private val screen = PxRect(0f, 0f, 1180f, 800f)

    @Test fun `the hole is the control grown by the padding, square for a circle, and stays in the window`() {
        val r = TourGeometry.spotlight(PxRect(100f, 100f, 140f, 120f), 6f, screen, SpotShape.ROUNDED)
        assertEquals(PxRect(94f, 94f, 146f, 126f), r)
        val c = TourGeometry.spotlight(PxRect(100f, 100f, 140f, 120f), 6f, screen, SpotShape.CIRCLE)
        assertEquals(c.width, c.height, 0.01f)
        assertEquals(120f, c.centerX, 0.01f); assertEquals(110f, c.centerY, 0.01f)
        val edge = TourGeometry.spotlight(PxRect(0f, 0f, 30f, 30f), 6f, screen, SpotShape.ROUNDED)
        assertEquals(0f, edge.left, 0f); assertEquals(0f, edge.top, 0f)
    }

    @Test fun `a control counts as on screen when at least half of it is`() {
        assertTrue(TourGeometry.isVisible(PxRect(10f, 10f, 50f, 50f), screen))
        assertTrue(TourGeometry.isVisible(PxRect(-10f, 10f, 30f, 50f), screen))
        assertFalse(TourGeometry.isVisible(PxRect(-30f, 10f, 10f, 50f), screen))
        assertFalse("empty (clipped away by a scroller)", TourGeometry.isVisible(PxRect(10f, 10f, 10f, 50f), screen))
        assertFalse(TourGeometry.isVisible(PxRect(2000f, 10f, 2100f, 50f), screen))
    }

    @Test fun `the blockers cover everything but the hole, and nothing of it`() {
        val hole = PxRect(200f, 300f, 260f, 340f)
        val b = TourGeometry.blockers(hole, screen)
        assertEquals(4, b.size)
        // No blocker overlaps the hole: a click there reaches the real control.
        for (r in b) assertTrue("$r overlaps the hole", r.intersect(hole).isEmpty)
        // The bands add up to the window minus the hole.
        val area = b.sumOf { (it.width * it.height).toDouble() }
        assertEquals((screen.width * screen.height - hole.width * hole.height).toDouble(), area, 0.5)
        // Sample points: inside the hole, nobody; outside, exactly one band.
        for ((x, y) in listOf(230f to 320f, 201f to 301f)) assertTrue(b.none { it.contains(x, y) })
        for ((x, y) in listOf(10f to 10f, 230f to 700f, 100f to 320f, 900f to 320f)) assertEquals(1, b.count { it.contains(x, y) })
        // A hole at the window's edge: the empty bands are dropped.
        assertEquals(3, TourGeometry.blockers(PxRect(0f, 300f, 60f, 340f), screen).size)
    }

    @Test fun `the tooltip goes below, else above, else beside, and never leaves the window`() {
        val tipW = 300f; val tipH = 120f
        val (x1, y1) = TourGeometry.tooltipPosition(PxRect(500f, 100f, 560f, 140f), tipW, tipH, screen, 16f, 18f)
        assertEquals(158f, y1, 0.01f)
        assertEquals(380f, x1, 0.01f)
        val (_, y2) = TourGeometry.tooltipPosition(PxRect(500f, 700f, 560f, 740f), tipW, tipH, screen, 16f, 18f)
        assertEquals(700f - 18f - tipH, y2, 0.01f)
        // Near the left edge: kept inside the margin.
        val (x3, _) = TourGeometry.tooltipPosition(PxRect(0f, 100f, 40f, 140f), tipW, tipH, screen, 16f, 18f)
        assertEquals(16f, x3, 0.01f)
        // A hole as tall as the window: beside it.
        val (x4, _) = TourGeometry.tooltipPosition(PxRect(10f, 10f, 330f, 790f), tipW, tipH, screen, 16f, 18f)
        assertEquals(348f, x4, 0.01f)
        // No hole: centred.
        val (x5, y5) = TourGeometry.tooltipPosition(null, tipW, tipH, screen, 16f, 18f)
        assertEquals(440f, x5, 0.01f); assertEquals(340f, y5, 0.01f)
    }

    @Test fun `a menu row's tooltip goes beside it, where the menu cannot cover it`() {
        val row = PxRect(40f, 120f, 340f, 170f)
        val (x, y) = TourGeometry.tooltipPosition(row, 300f, 120f, screen, 16f, 18f, beside = true)
        assertEquals(358f, x, 0.01f)
        assertEquals(145f - 60f, y, 0.01f)
        // No room on the right: on the left.
        val rightRow = PxRect(850f, 120f, 1170f, 170f)
        val (lx, _) = TourGeometry.tooltipPosition(rightRow, 300f, 120f, screen, 16f, 18f, beside = true)
        assertEquals(850f - 18f - 300f, lx, 0.01f)
    }
}
