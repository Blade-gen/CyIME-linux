package com.kingzcheung.xime.rime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T9 编码显示状态构建测试。
 *
 * 编码必须反映本帧输入，不能用上一帧掩盖新增/删除的按键。
 */
class T9DisplayHelperTest {
    @Test fun manualBreakIsVisibleAtTheEndAndBackspaceRemovesOnlyThatBreak() {
        // 逐键原生回显 3、1、4、退格、退格。按 1 后首选从「的」变「额」，分词时保留 d。
        fun show(raw: String, preedit: String, vararg marks: Int) =
            editablePreeditText(t9MarkedPreedit(raw, preedit, marks, false, 'd'), "t9_pinyin", false)
        assertEquals("d", show("3", "d"))
        assertEquals("d'", show("3'", "e ", 1))
        assertEquals("d'", show("3'", "e", 1))
        assertEquals("e'h", show("3'4", "e h", 1))
        assertEquals("d'", show("3'", "e ", 1))
        assertEquals("d", show("3", "d"))
        assertEquals("ni hao", show("64426", "ni hao"))
        assertEquals("ni'hao", show("64'426", "ni hao", 2))
        assertEquals("ni gan'ma", show("64426'62", "ni gan ma", 5))
        assertEquals("ni'gan'ma", show("64'426'62", "ni gan ma", 2, 5))
        assertEquals("ni hao", show("ni'426", "ni hao"))
        assertEquals("ni hao'", show("ni'426", "ni hao", 5))
        assertEquals("ni'hao'", show("ni'426", "ni hao", 2, 5))
    }

    @Test fun doublePinyinUsesPhysicalKeyBoundariesInBothDisplayModes() {
        assertEquals("tan'qin", t9MarkedPreedit("85'72", "tan qin", intArrayOf(2), true))
        assertEquals("tj'qb", t9MarkedPreedit("85'72", "tj qb", intArrayOf(2), true))
        assertEquals("zhi qian'hao", t9MarkedPreedit("8476'42", "zhi qian hao", intArrayOf(4), true))
        assertEquals("d'h", t9MarkedPreedit("3'4", "d h", intArrayOf(1), true))
        assertEquals("ting'", t9MarkedPreedit("85'", "ting ", intArrayOf(2), true))
    }


    @Test
    fun `正常路径 - preedit 字母编码直接显示`() {
        val state = buildT9DisplayState(
            partialTexts = emptyList(),
            preeditText = "huange",
            inputText = "482643",
            candidates = listOf("换个"),
            comments = listOf("huan ge"),
        )
        assertEquals("huange", state.displayText)
        assertTrue(state.isComposing)
    }

    @Test
    fun `preedit 缺失 - 保留本帧按键`() {
        val state = buildT9DisplayState(
            partialTexts = emptyList(),
            preeditText = "",
            inputText = "4826435",
            candidates = listOf("广东了"),
            comments = listOf("guang dong le"),
        )
        assertEquals("4826435", state.displayText)
        assertTrue(state.isComposing)
    }

    @Test
    fun `preedit 含未转换数字 - 保留当前编码`() {
        val state = buildT9DisplayState(
            partialTexts = emptyList(),
            preeditText = "4826435",
            inputText = "4826435",
            candidates = emptyList(),
            comments = emptyList(),
        )
        assertEquals("4826435", state.displayText)
        assertTrue(state.isComposing)
    }

    @Test
    fun `preedit 混合字母与数字 - 不丢掉未解码的按键`() {
        val state = buildT9DisplayState(
            partialTexts = emptyList(),
            preeditText = "huange5",
            inputText = "4826435",
            candidates = listOf("换个"),
            comments = listOf("huan ge"),
        )
        assertEquals("huange5", state.displayText)
    }

    @Test
    fun `preedit 与 input 均空 - 非合成态`() {
        val state = buildT9DisplayState(
            partialTexts = emptyList(),
            preeditText = "",
            inputText = "",
            candidates = emptyList(),
            comments = emptyList(),
        )
        assertEquals("", state.displayText)
        assertFalse(state.isComposing)
    }

    @Test fun `输入已清空时不留下旧拼音`() {
        val state = buildT9DisplayState(emptyList(), "guang g", "", emptyList(), emptyList())
        assertEquals("", state.displayText)
        assertFalse(state.isComposing)
    }

    @Test
    fun `RightCommit 展示态 - partial 拼接显示已提交文本`() {
        val state = buildT9DisplayState(
            partialTexts = listOf("可恨"),
            preeditText = "",
            inputText = "3",
            candidates = emptyList(),
            comments = emptyList(),
        )
        assertEquals("可恨", state.displayText)
        assertTrue(state.isComposing)
    }

    @Test
    fun `partial 与 preedit 并存 - 合并显示`() {
        val state = buildT9DisplayState(
            partialTexts = listOf("可恨"),
            preeditText = "e",
            inputText = "3",
            candidates = listOf("恶"),
            comments = listOf("e"),
        )
        assertTrue(state.displayText.contains("可恨"))
        assertTrue(state.displayText.contains("e"))
        assertFalse(state.displayText.any { it.isDigit() })
    }

    @Test
    fun `新增按键和切换输入框都不借上一帧`() {
        assertEquals("ni hao 6", t9RawPreedit("ni hao 6", "644266", "ni hao", previousComposing = true, sameComposition = true))
        assertEquals("qu a 6744", t9RawPreedit("qu a 6744", "7826744", "stamping", previousComposing = true, sameComposition = false))
        assertEquals("qu a 6744", t9RawPreedit("qu a 6744", "7826744", "stamping", previousComposing = false, sameComposition = true))
    }

    @Test fun `guangh guangga 和退格显示各自的输入状态`() {
        val first = t9RawPreedit("guang g", "482644", "", false, false)
        val second = t9RawPreedit("4826442", "4826442", first, true, true)
        val deleted = t9RawPreedit("guang g", "482644", second, true, true)
        assertEquals("guang g", first)
        assertEquals("4826442", second)
        assertEquals(first, deleted)
        assertEquals("4826442", t9RawPreedit("", "4826442", first, true, true))
    }

    @Test
    fun `引擎编码全是字母 - 照用 - 没有输入 - 给空`() {
        assertEquals("qu a", t9RawPreedit("qu a", "782", "stamping", previousComposing = true, sameComposition = false))
        assertEquals("", t9RawPreedit("", "", "stamping", previousComposing = true, sameComposition = true))
    }
}
