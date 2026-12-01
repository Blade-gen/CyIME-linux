package com.kingzcheung.xime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工具栏占位空位（用户 12-01）：代替「靠左、居中、靠右」，用空位把按钮挤到边上。 */
class ToolbarBlanksTest {
    @Test fun blankIdsAreRecognisedAndResolved() {
        assertTrue(ToolbarBlanks.isBlank("blank1"))
        assertTrue(ToolbarBlanks.isBlank("blank${ToolbarBlanks.MAX}"))
        assertFalse(ToolbarBlanks.isBlank("blank0"))
        assertFalse(ToolbarBlanks.isBlank("blank${ToolbarBlanks.MAX + 1}"))
        assertFalse(ToolbarBlanks.isBlank("blankx"))
        assertFalse(ToolbarBlanks.isBlank("emoji"))
        assertEquals(ToolbarButtonItem.Blank("blank3"), resolveToolbarButtonItem("blank3", emptyList()))
        assertEquals(ToolbarBlanks.LABEL, ToolbarButtonItem.Blank("blank3").label)
    }

    @Test fun onlyOneUnplacedBlankIsOffered() {
        val pool = listOf("emoji", "voice") + ToolbarBlanks.ALL_IDS
        // 什么都没放：只列 blank1
        assertEquals(listOf("emoji", "voice", "blank1"), ToolbarBlanks.keepOneFree(pool, emptyList()))
        // 放了 blank1、blank2：这两个照列，再多列一个 blank3
        assertEquals(listOf("emoji", "voice", "blank1", "blank2", "blank3"),
            ToolbarBlanks.keepOneFree(pool, listOf("emoji", "blank1", "blank2")))
        assertNull(ToolbarBlanks.nextFree(ToolbarBlanks.ALL_IDS))
    }

    /** 一个按钮靠右：前面放空位；几个空位是不同的 id，存取都不会被去重合并。 */
    @Test fun blanksSurviveSavingTheToolbar() {
        val toolbar = listOf("blank1", "blank2", "blank3", "blank4", "blank5", "voice")
        val layout = QuickActionLayout.normalize(toolbar, listOf("settings"))
        assertEquals(toolbar, layout.toolbar)
        assertEquals(toolbar, ToolbarButton.normalizeIds(toolbar))
        val order = layout.editorOrder(ToolbarBlanks.keepOneFree(listOf("voice", "settings", "emoji") + ToolbarBlanks.ALL_IDS, toolbar))
        assertEquals(toolbar + listOf("#menu", "settings", "#unused", "emoji", "blank6"), order)
        assertEquals(layout, QuickActionLayout.fromEditorOrder(order))
    }
}
