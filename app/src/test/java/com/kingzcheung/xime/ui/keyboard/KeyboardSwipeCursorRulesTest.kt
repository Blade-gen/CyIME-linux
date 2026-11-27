package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSwipeCursorRulesTest {
    @Test fun `swipe starts only when clearly horizontal and past the distance`() {
        assertFalse(keyboardSwipeCursorStarts(50f, 0f, 60f))
        assertTrue(keyboardSwipeCursorStarts(61f, 0f, 60f))
        assertTrue(keyboardSwipeCursorStarts(-61f, 10f, 60f))
        // 斜着划（竖向超过横向的四分之一）不算。
        assertFalse(keyboardSwipeCursorStarts(80f, 25f, 60f))
    }

    @Test fun `single finger is followed from its down`() {
        val f = KeyboardSwipeFingers<Int>()
        f.onEvent(listOf(1), suppress = false, active = false)
        assertEquals(1, f.tracked)
        f.release(1)
        assertNull(f.tracked)
    }

    @Test fun `finger on shift is not followed, the other finger is`() {
        val f = KeyboardSwipeFingers<Int>()
        // 第一根按在 Shift 上：Shift 一按下就打开屏蔽标记。
        f.onEvent(listOf(1), suppress = true, active = false)
        assertNull(f.tracked)
        // Shift 一直按着，另一根按在字母上：照常跟。
        f.onEvent(listOf(2), suppress = true, active = false)
        assertEquals(2, f.tracked)
        // 松开滑动的手指、再按一次：还能跟（Shift 没松）。
        f.release(2)
        f.onEvent(emptyList(), suppress = true, active = false)
        f.onEvent(listOf(3), suppress = true, active = false)
        assertEquals(3, f.tracked)
    }

    @Test fun `shift pressed before the swipe started stops it, as before`() {
        val f = KeyboardSwipeFingers<Int>()
        f.onEvent(listOf(1), suppress = false, active = false)
        f.onEvent(listOf(2), suppress = true, active = false)
        assertNull(f.tracked)
    }

    @Test fun `shift pressed while already moving the cursor does not interrupt`() {
        val f = KeyboardSwipeFingers<Int>()
        f.onEvent(listOf(1), suppress = false, active = false)
        f.onEvent(listOf(2), suppress = true, active = true)
        assertEquals(1, f.tracked)
    }

    @Test fun `language key opening its menu later stops a finger that had not started`() {
        val f = KeyboardSwipeFingers<Int>()
        f.onEvent(listOf(1), suppress = false, active = false)
        f.onEvent(emptyList(), suppress = true, active = false)
        assertNull(f.tracked)
    }
}
