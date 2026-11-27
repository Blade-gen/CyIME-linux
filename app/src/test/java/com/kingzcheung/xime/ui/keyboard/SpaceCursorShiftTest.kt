package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.viewmodel.ShiftMode
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceCursorShiftTest {
    @After fun reset() = SpaceCursorShift.end()

    @Test fun `held shift selects only while it is held`() {
        SpaceCursorShift.begin()
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
        assertTrue(SpaceCursorShift.selecting(ShiftMode.HELD))
        assertTrue(SpaceCursorShift.selecting(ShiftMode.HELD))
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
    }

    @Test fun `one-shot shift keeps selecting for the whole drag after it is spent`() {
        SpaceCursorShift.begin()
        assertTrue(SpaceCursorShift.selecting(ShiftMode.SINGLE))
        assertTrue(SpaceCursorShift.selecting(ShiftMode.OFF))
        SpaceCursorShift.end()
        SpaceCursorShift.begin()
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
    }

    @Test fun `one-shot shift tapped after the drag started does not latch`() {
        SpaceCursorShift.begin()
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
        assertFalse(SpaceCursorShift.selecting(ShiftMode.SINGLE))
    }

    @Test fun `caps lock does not select and nothing selects outside a space drag`() {
        SpaceCursorShift.begin()
        assertFalse(SpaceCursorShift.selecting(ShiftMode.CAPS))
        SpaceCursorShift.end()
        assertFalse(SpaceCursorShift.selecting(ShiftMode.HELD))
    }

    @Test fun `bottom strip long-press select extends every step regardless of shift and ends with the drag`() {
        SpaceCursorShift.begin(select = true)
        assertTrue(SpaceCursorShift.selecting(ShiftMode.OFF))
        assertTrue(SpaceCursorShift.selecting(ShiftMode.CAPS))
        SpaceCursorShift.end()
        SpaceCursorShift.begin()
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
    }

    @Test fun `bottom strip hint fades while dragging or selecting`() {
        org.junit.Assert.assertEquals(1f, bottomLiftHintAlpha(0f, 0f), 0f)
        org.junit.Assert.assertEquals(0f, bottomLiftHintAlpha(1f, 0f), 0f)
        // 弹簧略过头（>1）时不变成负数
        org.junit.Assert.assertEquals(0f, bottomLiftHintAlpha(0f, 1.2f), 0f)
        org.junit.Assert.assertEquals(0.5f, bottomLiftHintAlpha(0.5f, 0.2f), 1e-6f)
    }

    @Test fun `keyboard swipe selects only with held shift, not with a lit one-shot shift`() {
        SpaceCursorShift.begin(oneShotShift = false)
        assertFalse(SpaceCursorShift.selecting(ShiftMode.SINGLE))
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
        assertTrue(SpaceCursorShift.selecting(ShiftMode.HELD))
        assertFalse(SpaceCursorShift.selecting(ShiftMode.OFF))
        assertFalse(SpaceCursorShift.selecting(ShiftMode.CAPS))
    }
}
