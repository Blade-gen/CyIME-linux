package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.ui.settings.longPressDurationNote
import org.junit.Assert.*
import org.junit.Test

/**
 * 一根「长按时长」滑条（12-07）：没拖过时字母长按列表 0.4、九键数字 0.3 秒原样；拖过以后按滑条比例变，
 * 默认 0.5 秒时还是原样；最短不低于 [MIN_SCALED_LONG_PRESS_MS]。
 */
class LongPressDurationTest {
    @Test fun untouchedSliderKeepsTheOldTimes() {
        val prefs = KeyboardInputPreferences(symbolLongPressSeconds = 0.2f)
        assertEquals(400L, prefs.scaledLongPressMs(LETTER_BUBBLE_LONG_PRESS_MS))
        assertEquals(300L, prefs.scaledLongPressMs(T9_DIGIT_LONG_PRESS_MS))
        assertEquals(200L, prefs.symbolLongPressMs)
    }

    @Test fun draggedSliderScalesEveryKeyTogether() {
        val half = KeyboardInputPreferences(symbolLongPressSeconds = 0.25f, longPressScalesAll = true)
        assertEquals(200L, half.scaledLongPressMs(LETTER_BUBBLE_LONG_PRESS_MS))
        assertEquals(150L, half.scaledLongPressMs(T9_DIGIT_LONG_PRESS_MS))
        val slow = KeyboardInputPreferences(symbolLongPressSeconds = 1f, longPressScalesAll = true)
        assertEquals(800L, slow.scaledLongPressMs(LETTER_BUBBLE_LONG_PRESS_MS))
        assertEquals(600L, slow.scaledLongPressMs(T9_DIGIT_LONG_PRESS_MS))
    }

    @Test fun defaultPositionIsTheOldFeelEvenAfterDragging() {
        val prefs = KeyboardInputPreferences(symbolLongPressSeconds = 0.5f, longPressScalesAll = true)
        assertEquals(400L, prefs.scaledLongPressMs(LETTER_BUBBLE_LONG_PRESS_MS))
        assertEquals(300L, prefs.scaledLongPressMs(T9_DIGIT_LONG_PRESS_MS))
    }

    @Test fun shortestSliderStillLeavesTimeToTap() {
        val prefs = KeyboardInputPreferences(symbolLongPressSeconds = 0.1f, longPressScalesAll = true)
        assertEquals(MIN_SCALED_LONG_PRESS_MS, prefs.scaledLongPressMs(LETTER_BUBBLE_LONG_PRESS_MS))
        assertEquals(MIN_SCALED_LONG_PRESS_MS, prefs.scaledLongPressMs(T9_DIGIT_LONG_PRESS_MS))
    }

    private fun key(items: List<String> = emptyList(), onLongPress: (() -> Unit)? = null) =
        KeyGestureActions(text = "a", onTap = {}, onPress = {}, onRelease = {}, onPreview = {},
            longPressItems = items, onLongPress = onLongPress)

    @Test fun gestureUsesTheBubbleTimeWhenTheKeyGivesNone() {
        val actions = key(listOf("A")).copy(bubbleTimeoutMillis = 250L)
        assertEquals(250L, actions.longPressDelayMillis(500L))
        assertEquals(400L, key(listOf("A")).longPressDelayMillis(500L))
        // 键自己给了时长（角标长按输入、九键数字）照旧用自己的。
        assertEquals(300L, actions.copy(longPressTimeoutMillis = 300L).longPressDelayMillis(500L))
        // 没有长按列表时跟系统。
        assertEquals(500L, key(onLongPress = {}).longPressDelayMillis(500L))
    }

    @Test fun noteSaysWhatEachLongPressActuallyTakes() {
        val prefs = KeyboardInputPreferences(symbolLongPressSeconds = 0.25f, longPressScalesAll = true)
        assertEquals("字母键长按列表 0.2 秒，九键长按数字 0.15 秒。所有键盘共用；删除键连删、空格、候选和工具栏的长按另算",
            longPressDurationNote(prefs, cornerLongPress = false))
        assertTrue(longPressDurationNote(prefs, cornerLongPress = true).startsWith("长按输入角标 0.25 秒，字母键长按列表 0.2 秒"))
        assertTrue(longPressDurationNote(KeyboardInputPreferences(), false).startsWith("字母键长按列表 0.4 秒，九键长按数字 0.3 秒"))
    }
}
