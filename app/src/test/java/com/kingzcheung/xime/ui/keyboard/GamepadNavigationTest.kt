package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 手柄按位置挪焦点（1.16，用户 11-29）：九键、26 键都用同一套，不为布局单独写走法。 */
class GamepadNavigationTest {
    private fun box(x: Float, y: Float, w: Float = 10f, h: Float = 10f) = GamepadBox(x, y, x + w, y + h)

    /** 26 键：三排字母（第二、三排往右错开）、底排「123 , 空格 。 回车」，上面一条候选栏。 */
    private val qwerty: List<Pair<String, GamepadBox>> = buildList {
        "qwertyuiop".forEachIndexed { i, c -> add(c.toString() to box(i * 10f, 0f)) }
        "asdfghjkl".forEachIndexed { i, c -> add(c.toString() to box(5f + i * 10f, 10f)) }
        add("shift" to box(0f, 20f, 15f))
        "zxcvbnm".forEachIndexed { i, c -> add(c.toString() to box(15f + i * 10f, 20f)) }
        add("delete" to box(85f, 20f, 15f))
        add("123" to box(0f, 30f, 15f))
        add("，" to box(15f, 30f))
        add("space" to box(25f, 30f, 50f))
        add("。" to box(75f, 30f))
        add("enter" to box(85f, 30f, 15f))
    }
    private val candidates = listOf("候选一" to box(2f, -10f, 20f, 8f), "候选二" to box(30f, -10f, 20f, 8f),
        "候选三" to box(60f, -10f, 20f, 8f))

    private fun at(layout: List<Pair<String, GamepadBox>>, name: String) = layout.first { it.first == name }.second

    private fun go(layout: List<Pair<String, GamepadBox>>, from: String, direction: GamepadDirection, anchor: String? = null) =
        nextGamepadTarget(at(layout, from), layout, direction, (anchor?.let { at(layout, it) } ?: at(layout, from)).cx)

    @Test fun `qwerty starts on G`() {
        assertEquals("g", gamepadStartTarget(qwerty))
    }

    @Test fun `left and right walk the same row and stop at the edge`() {
        assertEquals("h", go(qwerty, "g", GamepadDirection.RIGHT))
        assertEquals("f", go(qwerty, "g", GamepadDirection.LEFT))
        assertNull(go(qwerty, "a", GamepadDirection.LEFT))
        assertNull(go(qwerty, "p", GamepadDirection.RIGHT))
        assertEquals("delete", go(qwerty, "m", GamepadDirection.RIGHT))
    }

    @Test fun `up and down keep the column through the wide space bar`() {
        assertEquals("space", go(qwerty, "v", GamepadDirection.DOWN))
        assertEquals("space", go(qwerty, "n", GamepadDirection.DOWN))
        // 从空格往上回到进来时的那一列。
        assertEquals("v", go(qwerty, "space", GamepadDirection.UP, anchor = "v"))
        assertEquals("n", go(qwerty, "space", GamepadDirection.UP, anchor = "n"))
        assertNull(go(qwerty, "space", GamepadDirection.DOWN))
        assertNull(go(qwerty, "q", GamepadDirection.UP))
    }

    @Test fun `moving up from the top row enters the candidate bar and comes back to the same column`() {
        val layout = qwerty + candidates
        assertEquals("候选二", go(layout, "t", GamepadDirection.UP))
        assertEquals("候选一", go(layout, "q", GamepadDirection.UP))
        assertEquals("候选三", go(layout, "候选二", GamepadDirection.RIGHT))
        assertEquals("t", go(layout, "候选二", GamepadDirection.DOWN, anchor = "t"))
    }

    /** 九键：左栏四格（一格比键矮）、中间三列数字、右边一列功能键、底排。 */
    private val t9: List<Pair<String, GamepadBox>> = buildList {
        for (i in 0 until 4) add("栏$i" to box(0f, i * 7.5f, 15f, 7.5f))
        add("符号" to box(0f, 30f, 15f))
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9").forEachIndexed { i, d ->
            add(d to box(15f + (i % 3) * 20f, (i / 3) * 10f, 20f))
        }
        listOf("delete", "重输", "0", "enter").forEachIndexed { i, k -> add(k to box(75f, i * 10f, 15f)) }
        add("123" to box(15f, 30f, 20f))
        add("space" to box(35f, 30f, 20f))
        add("中英" to box(55f, 30f, 20f))
    }

    @Test fun `t9 starts on 5`() {
        assertEquals("5", gamepadStartTarget(t9.filter { !it.first.startsWith("栏") }))
    }

    @Test fun `t9 left rail is one column`() {
        assertEquals("栏0", go(t9, "1", GamepadDirection.LEFT))
        // 4 挨着左栏第二、三格，取先找到的那格；往右回到数字键。
        val fromFour = go(t9, "4", GamepadDirection.LEFT)
        assertTrue(fromFour.toString(), fromFour == "栏1" || fromFour == "栏2")
        assertEquals("栏2", go(t9, "栏1", GamepadDirection.DOWN, anchor = "栏1"))
        assertEquals("栏0", go(t9, "栏1", GamepadDirection.UP, anchor = "栏1"))
        assertEquals("符号", go(t9, "栏3", GamepadDirection.DOWN, anchor = "栏3"))
        assertEquals("4", go(t9, "栏2", GamepadDirection.RIGHT))
        assertEquals("delete", go(t9, "3", GamepadDirection.RIGHT))
    }

    /** 平板横屏九键量到的位置（11-29）：左栏四格每格 126 高，数字键每排 156 高、隔 16，两边的中心对不齐。 */
    private val t9Tablet: List<Pair<String, GamepadBox>> = buildList {
        for (i in 0 until 4) add("栏$i" to GamepadBox(490f, 964f + i * 126f, 760f, 1090f + i * 126f))
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9").forEachIndexed { i, d ->
            val left = 784f + (i % 3) * 418f
            val top = 962f + (i / 3) * 172f
            add(d to GamepadBox(left, top, left + 396f, top + 156f))
        }
    }

    @Test fun `t9 up and down from a number key stay in the number column`() {
        assertEquals("4", go(t9Tablet, "7", GamepadDirection.UP))
        assertEquals("1", go(t9Tablet, "4", GamepadDirection.UP))
        assertEquals("4", go(t9Tablet, "1", GamepadDirection.DOWN))
        assertEquals("7", go(t9Tablet, "4", GamepadDirection.DOWN))
        assertEquals("栏2", go(t9Tablet, "栏3", GamepadDirection.UP))
        assertEquals("栏1", go(t9Tablet, "栏0", GamepadDirection.DOWN))
    }

    @Test fun `entering the candidate bar lands on the first visible candidate`() {
        // 从右边的键往上走，正上方是「候选三」；进栏时落在首选上。
        val entered = at(candidates, "候选三")
        assertEquals("候选一", firstVisibleInRow(candidates, entered, bar = null))
        // 栏滑过了、首选只露出一半：落在整个露出来的最左边那个。
        assertEquals("候选二", firstVisibleInRow(candidates, entered, bar = GamepadBox(10f, -10f, 100f, -2f)))
        // 另一排的不算。
        assertNull(firstVisibleInRow(listOf("别处" to box(0f, 40f, 20f, 8f)), entered, bar = null))
    }

    @Test fun `empty boxes are never targets`() {
        val layout = listOf("a" to box(0f, 0f), "hidden" to GamepadBox(10f, 0f, 10f, 10f), "b" to box(20f, 0f))
        assertEquals("b", go(layout, "a", GamepadDirection.RIGHT))
    }
}
