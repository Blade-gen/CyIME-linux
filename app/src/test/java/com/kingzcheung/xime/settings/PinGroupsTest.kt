package com.kingzcheung.xime.settings

import com.kingzcheung.xime.settings.PinGroups.Pin
import org.junit.Assert.assertEquals
import org.junit.Test

class PinGroupsTest {
    private val names = mapOf("double_pinyin_flypy" to "小鹤双拼", "rime_ice" to "中文26键", "t9_pinyin" to "中文九键")
    private val name: (String) -> String = { names[it] ?: it }

    @Test fun oldPinsAreGroupedByTheShapeOfTheirCode() {
        assertEquals(PinGroups.T9, PinGroups.legacyGroup("94664"))
        assertEquals(PinGroups.KEY14, PinGroups.legacyGroup("WRT"))
        assertEquals(PinGroups.LETTERS_OLD, PinGroups.legacyGroup("dfa"))
    }

    @Test fun newPinsUseTheSchemaTheyWerePinnedIn() {
        val rows = PinGroups.rows(listOf(Pin("dfa", "地方", 0, "double_pinyin_flypy"), Pin("94664", "中国", 1)), emptyMap(), name)
        assertEquals(listOf("中文九键", "小鹤双拼"), rows.map { it.group })
    }

    @Test fun oldNineKeyPinsJoinTheNewNineKeyGroup() {
        val rows = PinGroups.rows(listOf(Pin("94664", "中国", 0, "t9_pinyin"), Pin("2", "啊", 0)), emptyMap(), name)
        assertEquals(listOf("中文九键"), PinGroups.groups(rows))
    }

    @Test fun aPhrasePinnedOnEveryKeyboardIsOneRowAndUnpinsTogether() {
        val pins = listOf(Pin("wodedizhi", "我的地址", 2), Pin("963334944", "我的地址", 2), Pin("wddz", "我的地址", 0, "double_pinyin_flypy"))
        val rows = PinGroups.rows(pins, mapOf("我的地址" to setOf("wodedizhi", "963334944", "wddz")), name)
        val phrase = rows.first()
        assertEquals(PinGroups.PHRASES, phrase.group)
        assertEquals(2, phrase.pins.size)
        assertEquals("我的短语 · 编码 963334944 / wodedizhi · 第 2 位", PinGroups.detail(phrase))
        // 在双拼里长按固定的那条记了方案，单独一行。
        assertEquals("编码 wddz · 小鹤双拼 · 排第一", PinGroups.detail(rows[1]))
    }

    @Test fun filtersByGroupCurrentSchemaAndSearch() {
        val rows = PinGroups.rows(listOf(Pin("dfa", "地方", 0, "double_pinyin_flypy"), Pin("94664", "中国", 1),
            Pin("abc", "阿布", 0)), emptyMap(), name)
        assertEquals(3, PinGroups.filter(rows, PinGroups.FILTER_ALL, "小鹤双拼", "").size)
        assertEquals(listOf("地方"), PinGroups.filter(rows, PinGroups.FILTER_CURRENT, "小鹤双拼", "").map { it.word })
        assertEquals(listOf("阿布"), PinGroups.filter(rows, PinGroups.LETTERS_OLD, "", "").map { it.word })
        assertEquals(listOf("中国"), PinGroups.filter(rows, PinGroups.FILTER_ALL, "", "9466").map { it.word })
        assertEquals(PinGroups.LETTERS_OLD, PinGroups.groups(rows).last())
    }
}
