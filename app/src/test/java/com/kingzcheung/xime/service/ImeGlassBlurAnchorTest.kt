package com.kingzcheung.xime.service

import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class ImeGlassBlurAnchorTest {
    @Test fun `blur follows the keyboard when the IME window grows at the top without a new report`() {
        // Status bar hidden: the window gains 96 px at the top, the keyboard stays put on screen,
        // so it moves 96 px down inside the window. The stale bounds must move with it.
        assertEquals(IntOffset(0, 96), blurAnchorShift(IntOffset(0, 1200), IntOffset(0, 1296)))
        // Window shrinks again: blur moves back up.
        assertEquals(IntOffset(0, -96), blurAnchorShift(IntOffset(0, 1296), IntOffset(0, 1200)))
    }

    @Test fun `unchanged anchor or unknown origin keeps bounds as reported`() {
        assertEquals(IntOffset.Zero, blurAnchorShift(IntOffset(0, 1200), IntOffset(0, 1200)))
        assertEquals(IntOffset.Zero, blurAnchorShift(null, IntOffset(0, 1200)))
        assertEquals(IntOffset.Zero, blurAnchorShift(IntOffset(0, 1200), null))
    }

    @Test fun `popup window coordinates map 1 to 1 to IME blur window and shift with getLocationInWindow`() {
        // Compose PopupPositionProvider reports bounds relative to getWindowVisibleDisplayFrame (already IME-window local).
        val popupBounds = androidx.compose.ui.unit.IntRect(532, 755, 593, 821)
        val rect = com.kingzcheung.xime.ui.keyboard.popupWindowBounds(popupBounds)
        assertEquals(532, rect.left)
        assertEquals(755, rect.top)
        assertEquals(593, rect.right)
        assertEquals(821, rect.bottom)

        // When a 45 px status bar hides, the IME window expands upward by 45 px so the keyboard view's
        // locationInWindow y shifts from 831 to 876 (+45) until Compose re-measures.
        val shiftWhenStatusHides = blurAnchorShift(IntOffset(0, 831), IntOffset(0, 876))
        assertEquals(IntOffset(0, 45), shiftWhenStatusHides)
        assertEquals(800, rect.top + shiftWhenStatusHides.y)
    }
}
