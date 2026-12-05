package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class CursorStepAccumulatorTest {
    @Test fun crossingSlopTakesOneStepAndKeepsOvershootForTheNextEvent() {
        val cursor = CursorStepAccumulator(10f)
        assertEquals(-2, cursor.startDrag(-38f, 24f))
        assertEquals(-1, cursor.move(-6f))
        assertEquals(1, CursorStepAccumulator(10f).startDrag(25f, 24f))
    }

    @Test
    fun `small moves accumulate without requiring one large swipe`() {
        val cursor = CursorStepAccumulator(10f)
        assertEquals(0, cursor.move(4f))
        assertEquals(0, cursor.move(4f))
        assertEquals(1, cursor.move(4f))
        assertEquals(1, cursor.move(8f))
    }

    @Test
    fun `reversing direction does not first consume the old remainder`() {
        val cursor = CursorStepAccumulator(10f)
        assertEquals(1, cursor.move(18f))
        assertEquals(-1, cursor.move(-10f))
        assertEquals(1, cursor.move(10f))
    }

    @Test
    fun `reverse movement accumulates from its own turning point`() {
        val cursor = CursorStepAccumulator(10f)
        assertEquals(1, cursor.move(18f))
        assertEquals(0, cursor.move(-4f))
        assertEquals(0, cursor.move(-4f))
        assertEquals(-1, cursor.move(-2f))
    }

    @Test
    fun `configured distance controls sensitivity in both directions`() {
        assertEquals(3, CursorStepAccumulator(6f).move(18f))
        assertEquals(-3, CursorStepAccumulator(6f).move(-18f))
        val slower = CursorStepAccumulator(24f)
        assertEquals(0, slower.move(18f))
        assertEquals(1, slower.move(6f))
    }

    @Test
    fun `new hold starts without previous gesture remainder`() {
        val previous = CursorStepAccumulator(10f)
        assertEquals(0, previous.move(9f))
        assertEquals(0, CursorStepAccumulator(10f).move(1f))
    }

    @Test
    fun `the same setting moves the same finger distance on tablet and phone`() {
        // SM-X800 at its 300 dpi override, and the S23 Ultra at FHD+ 450 dpi (1080 px over 2.874 in).
        val phoneStep = 10f * cursorUnitPx(KeyboardPhysicalMetrics.from(2.8125f, 375.8f)!!, 2.8125f)
        assertEquals(10f * 2.8125f, phoneStep, 0.001f) // the phone keeps its old feel
        val tabletStep = 10f * cursorUnitPx(KeyboardPhysicalMetrics.from(1.875f, 266.471f)!!, 1.875f)
        assertEquals(phoneStep * 25.4f / 375.8f, tabletStep * 25.4f / 266.471f, 0.0001f)
        assertEquals(1.90f, cursorDistanceMillimeters(10f), 0.01f)
    }

    @Test
    fun `unknown physical density keeps the logical dp step`() {
        assertEquals(1.875f, cursorUnitPx(null, 1.875f))
    }

    @Test
    fun `swiping from the middle to the edge walks one line on phone and tablet`() {
        // Phone: 1080 px wide, 24 characters per line. Tablet portrait: 1752 px wide, 58 per line.
        val phone = lineCursorStepPx(540f, 1f, 24f, fallbackStepPx = 28f, unitPx = 2.8125f)
        assertEquals(24, (540f / phone).toInt())
        val tablet = lineCursorStepPx(876f, 1f, 58f, fallbackStepPx = 18.75f, unitPx = 1.665f)
        assertEquals(58, (876f / tablet).toInt())
        assertEquals(29, (876f / lineCursorStepPx(876f, 0.5f, 58f, 18.75f, 1.665f)).toInt())
    }

    @Test
    fun `without the editor layout the distance setting is used, and steps stay usable`() {
        assertEquals(18.75f, lineCursorStepPx(876f, 1f, 0f, 18.75f, 1.665f))
        assertEquals(3f * 1.665f, lineCursorStepPx(876f, 1f, 2000f, 18.75f, 1.665f))
        assertEquals(40f * 1.665f, lineCursorStepPx(876f, 1f, 3f, 18.75f, 1.665f))
    }

    @Test
    fun `swipe line setting snaps to quarter lines within range`() {
        assertEquals(1f, normalizeCursorSwipeLines(Float.NaN))
        assertEquals(0.5f, normalizeCursorSwipeLines(0.1f))
        assertEquals(3f, normalizeCursorSwipeLines(9f))
        assertEquals(1.25f, normalizeCursorSwipeLines(1.3f))
    }
}
