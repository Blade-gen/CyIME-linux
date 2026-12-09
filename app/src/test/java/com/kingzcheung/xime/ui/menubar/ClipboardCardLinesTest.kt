package com.kingzcheung.xime.ui.menubar

import com.kingzcheung.xime.clipboard.clipboardAutoCardLines
import com.kingzcheung.xime.clipboard.clipboardAutoImageCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12-07：卡片行数、图片张数不再是设置，按面板大小和字号自己算。 */
class ClipboardCardLinesTest {
    /** 常见手机记录区约 220dp，正好是原来默认的 4 行；字放大行数变少，卡片高度不变；列表一条一行（#300）。 */
    @Test fun linesFollowTheRecordsAreaAndTheTextSize() {
        assertEquals(4, clipboardAutoCardLines(220f, 100, 1f, list = false))
        assertEquals(2, clipboardAutoCardLines(220f, 150, 1f, list = false))
        assertEquals(2, clipboardAutoCardLines(220f, 100, 1.6f, list = false))
        assertEquals(1, clipboardAutoCardLines(220f, 100, 1f, list = true))
        // 再矮也至少 2 行，再高最多 8 行。
        assertEquals(2, clipboardAutoCardLines(60f, 100, 1f, list = false))
        assertEquals(8, clipboardAutoCardLines(2000f, 100, 1f, list = false))
        // 一张卡最多占记录区一半。
        listOf(160f, 220f, 300f, 400f).forEach { area ->
            val lines = clipboardAutoCardLines(area, 100, 1f, list = false)
            assertTrue("$area → $lines", lines == 2 || lines * 23f + 16f <= area * .5f)
        }
    }

    /** 平铺时图片最多两行：手机两列 4 张（原来的默认），平板更多；列表一排左右滑放 8 张。 */
    @Test fun picturesInAllTakeAtMostTwoRows() {
        assertEquals(4, clipboardAutoImageCount(400f, list = false))
        assertEquals(8, clipboardAutoImageCount(700f, list = false))
        assertEquals(2, clipboardAutoImageCount(244f, list = false))
        assertEquals(8, clipboardAutoImageCount(400f, list = true))
    }

    /** #497：卡片字号几档，没存过、存了别的数照旧 100（和现在一样大）。 */
    @Test fun cardTextSizeDefaultsToTheCurrentSize() {
        assertEquals(listOf(100, 115, 130, 150), CLIPBOARD_CARD_TEXT_SIZE_CHOICES)
        assertEquals(100, clipboardCardTextPercent(100))
        assertEquals(150, clipboardCardTextPercent(150))
        assertEquals(100, clipboardCardTextPercent(0))
        assertEquals(100, clipboardCardTextPercent(120))
    }
}
