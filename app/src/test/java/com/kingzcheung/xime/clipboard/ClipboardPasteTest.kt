package com.kingzcheung.xime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardPasteTest {
    private val pinned = listOf(ClipboardItem(1, "示例密码 Abc-123", isPinned = true))

    /** A fixed record, also when picked from search results, is committed privately (no learning, no plugin event). */
    @Test fun pinnedTextIsCommittedPrivately() {
        assertEquals(ClipboardPasteMode.PRIVATE, clipboardPasteMode("示例密码 Abc-123", pinned))
    }

    @Test fun ordinaryHistoryIsAnOrdinaryPaste() {
        assertEquals(ClipboardPasteMode.PASTE, clipboardPasteMode("最近复制的文字", pinned))
        assertEquals(ClipboardPasteMode.PASTE, clipboardPasteMode("示例密码 Abc-123", emptyList()))
    }

    @Test fun eitherDatabaseFeedCanAlreadyKnowAboutAPrivatePaste() {
        val text = "仅收藏中可见"
        val normal = ClipboardItem(2, text)
        for (item in listOf(normal.copy(isPinned = true), normal.copy(grouped = true),
            normal.copy(sensitive = true), normal.copy(isQuickSend = true))) {
            assertEquals(ClipboardPasteMode.PRIVATE, clipboardPasteMode(text, emptyList(), listOf(item)))
        }
        assertEquals(ClipboardPasteMode.PRIVATE, clipboardPasteMode(text, listOf(normal.copy(isPinned = true)), listOf(normal)))
        assertEquals(ClipboardPasteMode.PASTE, clipboardPasteMode(text, pinned, listOf(normal)))
    }
}
