package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 密码框自动填充建议分页：每条整条放在「<」和收起键中间，放不下的进下一页（12-07）。 */
class AutofillPagesTest {
    @Test fun allFitOnOnePage() {
        assertEquals(listOf(listOf(0, 1)), autofillPages(listOf(100, 120), roomPx = 300, gapPx = 10))
    }

    @Test fun overflowGoesToNextPage() {
        assertEquals(listOf(listOf(0, 1), listOf(2)), autofillPages(listOf(100, 120, 90), roomPx = 300, gapPx = 10))
    }

    @Test fun tooWideChipTakesOwnPageAndIsCapped() {
        assertEquals(listOf(listOf(0), listOf(1)), autofillPages(listOf(Int.MAX_VALUE, 50), roomPx = 300, gapPx = 10))
    }

    @Test fun notYetInflatedIsSkipped() {
        assertEquals(listOf(listOf(1)), autofillPages(listOf(null, 50), roomPx = 300, gapPx = 10))
    }

    @Test fun noRoomNoPages() {
        assertEquals(emptyList<List<Int>>(), autofillPages(listOf(50), roomPx = 0, gapPx = 10))
    }
}
