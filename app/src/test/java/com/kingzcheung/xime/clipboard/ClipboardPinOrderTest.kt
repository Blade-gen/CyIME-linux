package com.kingzcheung.xime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 固定内容手动排序（用户 12-01）：拖好的先后存下来，粘贴、再复制、编辑都不改；新固定的排最前。 */
class ClipboardPinOrderTest {
    private val a = ClipboardItem(1, "家里地址", timestamp = 10, isPinned = true)
    private val b = ClipboardItem(2, "公司地址", timestamp = 20, isPinned = true)
    private val c = ClipboardItem(3, "示例账号", timestamp = 30, isPinned = true)
    private val history = ClipboardItem(4, "随手复制", timestamp = 40)
    private val image = ClipboardImage("content://pinned", "image/png", 5)
    private val pins = setOf("text:1", "text:2", "text:3", "image:content://pinned")

    private fun keys(order: List<String>, vararg text: ClipboardItem) =
        clipboardCards(text.toList(), listOf(image), ClipboardFilter.ALL, pins, order).map { it.key }

    @Test fun withoutADraggedOrderFixedRecordsAreNewestFirst() {
        assertEquals(listOf("text:3", "text:2", "text:1", "image:content://pinned", "text:4"),
            keys(emptyList(), a, b, c, history))
    }

    @Test fun theDraggedOrderHoldsWhateverIsCopiedOrPastedLater() {
        val order = listOf("image:content://pinned", "text:1", "text:3", "text:2")
        assertEquals(order + "text:4", keys(order, a, b, c, history))
        // Pasting 「家里地址」 with 「粘贴后移到最前」 or copying it again only changes its time.
        assertEquals(order + "text:4", keys(order, a.copy(timestamp = 99), b, c, history))
    }

    @Test fun newlyFixedRecordsComeFirstAndUnknownKeysAreIgnored() {
        val d = ClipboardItem(5, "新固定的", timestamp = 50, isPinned = true)
        val order = listOf("text:9", "text:2", "text:1", "text:3", "image:content://pinned")
        assertEquals(listOf("text:5", "text:2", "text:1", "text:3", "image:content://pinned", "text:4"),
            clipboardCards(listOf(a, b, c, d, history), listOf(image), ClipboardFilter.ALL, pins + "text:5", order).map { it.key })
    }

    @Test fun theOrderIsSavedAsLines() {
        val order = listOf("text:2", "image:content://x/1", "text:1")
        assertEquals(order, decodePinOrder(encodePinOrder(order)))
        assertEquals(emptyList<String>(), decodePinOrder(null))
    }
}
