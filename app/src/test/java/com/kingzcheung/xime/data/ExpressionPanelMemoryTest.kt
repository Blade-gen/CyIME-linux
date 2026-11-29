package com.kingzcheung.xime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpressionPanelMemoryTest {
    @Test fun pluginPagesCarryTheirPluginSoSameNamesStayApart() {
        val builtin = EmojiCategory(name = "动物", icon = "🐶", emojis = emptyList())
        val plugin = EmojiCategory(name = "动物", icon = "🐶", emojis = emptyList(), isPlugin = true, pluginId = "cats")
        assertEquals("动物", ExpressionPanelMemory.emojiPageKey(builtin))
        assertEquals("plugin:cats:动物", ExpressionPanelMemory.emojiPageKey(plugin))
    }

    @Test fun aPageThatIsGoneFallsBackToTheDefault() {
        val keys = listOf("最近使用", "笑脸", "手势", "plugin:cats:动物")
        assertEquals(2, ExpressionPanelMemory.indexOf(keys, "手势"))
        assertEquals(3, ExpressionPanelMemory.indexOf(keys, "plugin:cats:动物"))
        assertNull(ExpressionPanelMemory.indexOf(keys, "plugin:dogs:动物"))
        assertNull(ExpressionPanelMemory.indexOf(keys, null))
    }
}
