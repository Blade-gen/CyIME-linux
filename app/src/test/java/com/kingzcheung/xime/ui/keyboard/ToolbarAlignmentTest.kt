package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** 工具栏按钮少时的位置：默认均分（和以前一样），靠边时每格固定宽。 */
class ToolbarAlignmentTest {
    @Test fun unknownOrMissingValueIsSpread() {
        assertEquals(ToolbarAlignment.SPREAD, ToolbarAlignment.of(null))
        assertEquals(ToolbarAlignment.SPREAD, ToolbarAlignment.of("left"))
        assertEquals(ToolbarAlignment.CENTER, ToolbarAlignment.of("center"))
    }

    @Test fun packedSlotsAreFixedUntilTheRowIsFull() {
        assertEquals(56.dp, ToolbarAlignment.packedSlot(360.dp, 3))
        // 挤不下固定宽时和均分一样宽。
        assertEquals(40.dp, ToolbarAlignment.packedSlot(360.dp, 9))
    }
}
