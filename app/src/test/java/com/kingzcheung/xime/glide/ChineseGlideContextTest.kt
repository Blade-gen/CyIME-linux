package com.kingzcheung.xime.glide

import org.junit.Assert.assertEquals
import org.junit.Test

/** 中文滑行抬手时取哪份前文（按前文怎么排序见 GlideRankingTest）。 */
class ChineseGlideContextTest {
    @Test fun releaseUsesThePreviewLeftOfTheSameGesture() {
        var reads = 0
        val read = { reads++; "明天kai hui" }
        // 这一笔开过预览：光标前已有预览写进去的组合文字，用预览开头取的那份，不再现读。
        assertEquals("明天", ChineseGlideContext.leftAtRelease(7, 7, "明天", read))
        assertEquals(null, ChineseGlideContext.leftAtRelease(7, 7, null, read))
        assertEquals(0, reads)
        // 没开预览、或预览是上一笔的：抬手时现读。
        assertEquals("明天kai hui", ChineseGlideContext.leftAtRelease(7, -1, null, read))
        assertEquals("明天kai hui", ChineseGlideContext.leftAtRelease(8, 7, "明天", read))
        assertEquals(2, reads)
    }
}
