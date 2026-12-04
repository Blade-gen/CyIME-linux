package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.geometry.Offset
import com.kingzcheung.xime.glide.GlideTracker
import com.kingzcheung.xime.keyboard.LetterKeyRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户 12-04：「角标滑动输入符号、滑行输入、键盘上手写三选一，不能互相干涉；手写的触发阈值高一点，
 * 不能稍微动一点就开始手写。」
 */
class KeyboardHandwritingTest {
    private val base = KeyboardInputPreferences(cursorGesture = CursorGestureMode.SPACE)
    private val w = 50f
    private val h = 60f
    private val keys: Map<Char, LetterKeyRect> = buildMap {
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f).forEachIndexed { row, (letters, inset) ->
            letters.forEachIndexed { index, char -> put(char, LetterKeyRect((inset + index) * w, row * h, w, h)) }
        }
    }

    @Test fun `three choices are mutually exclusive and default stays symbols`() {
        assertFalse(KeyboardInputPreferences().keyboardHandwriting)
        assertEquals(LetterDragChoice.SYMBOLS, LetterDragChoice.of(base))
        val hw = LetterDragChoice.HANDWRITING.applyTo(base.copy(glideTyping = true, chineseGlideTyping = true))
        assertEquals(LetterDragChoice.HANDWRITING, LetterDragChoice.of(hw))
        assertFalse(hw.glideTyping || hw.chineseGlideTyping)
        assertTrue(hw.keyboardHandwritingActive)
        val glide = LetterDragChoice.GLIDE.applyTo(hw)
        assertEquals(LetterDragChoice.GLIDE, LetterDragChoice.of(glide))
        assertFalse(glide.keyboardHandwriting)
        assertTrue(glide.glideTyping && glide.chineseGlideTyping)
        // 只开了中文滑行的人选滑行：不替他打开英文滑行。
        val chineseOnly = LetterDragChoice.GLIDE.applyTo(base.copy(chineseGlideTyping = true))
        assertFalse(chineseOnly.glideTyping)
        val symbols = LetterDragChoice.SYMBOLS.applyTo(glide)
        assertEquals(LetterDragChoice.SYMBOLS, LetterDragChoice.of(symbols))
        assertFalse(symbols.glideTyping || symbols.chineseGlideTyping || symbols.keyboardHandwriting)
    }

    @Test fun `old saved state with both on behaves as glide`() {
        val both = base.copy(glideTyping = true, keyboardHandwriting = true)
        assertEquals(LetterDragChoice.GLIDE, LetterDragChoice.of(both))
        assertFalse(both.keyboardHandwritingActive)
    }

    @Test fun `keyboard swipe cursor locks handwriting and corners go to long press`() {
        val cursor = base.copy(cursorGesture = CursorGestureMode.KEYBOARD, keyboardHandwriting = true)
        assertFalse(cursor.keyboardHandwritingActive)
        assertNotNull(LetterDragChoice.lockFor(cursor, LetterDragChoice.HANDWRITING))
        assertNull(LetterDragChoice.lockFor(cursor, LetterDragChoice.SYMBOLS))
        val hw = base.copy(keyboardHandwriting = true)
        assertNull(LetterDragChoice.lockFor(hw, LetterDragChoice.HANDWRITING))
        assertTrue(InputGestureLocks.of(hw).any { it.option == InputGestureLock.Option.SYMBOL_INPUT_MODE })
    }

    @Test fun `handwriting claims only after one and a half keys`() {
        assertTrue(KEYBOARD_HANDWRITING_CLAIM_KEYS > GlideTracker.MIN_SPAN_KEYS * 1.5f)
        // 从 g 键中间横着划 0.8 个键：滑行早就接管了，手写还不算。
        val start = Offset(5.5f * w, 1.5f * h)
        val short = KeyboardInkTracker(keys, touchSlop = 8f, x = start.x, y = start.y, downTime = 0L, holdMs = 300L)
        assertFalse(short.move(start.x + 0.8f * w, start.y, 30L))
        assertFalse(short.claimed)
        // 再划到 1.6 个键：开始手写。
        assertTrue(short.move(start.x + 1.6f * w, start.y, 60L))
        assertTrue(short.claimed)
    }

    @Test fun `holding before moving is not handwriting`() {
        val start = Offset(5.5f * w, 1.5f * h)
        val held = KeyboardInkTracker(keys, touchSlop = 8f, x = start.x, y = start.y, downTime = 0L, holdMs = 300L)
        assertFalse(held.move(start.x + 2f * w, start.y, 500L))
        assertTrue(held.abandoned)
        val outside = KeyboardInkTracker(keys, touchSlop = 8f, x = 5f * w, y = 4f * h, downTime = 0L, holdMs = 300L)
        assertTrue("从字母区外起笔不手写", outside.abandoned)
    }

    @Test fun `short drift on a letter still types the letter when handwriting owns the drag`() {
        val down = Offset(25f, 30f)
        // 横着 1.2 个键：滑行的接管距离已过（不算点按），手写的还没到，照点按出字。
        val up = Offset(25f + 1.2f * w, 30f)
        assertFalse(glideDriftIsTap(down, up, w, h, slop = 8f, letterGlide = true))
        assertTrue(glideDriftIsTap(down, up, w, h, slop = 8f, letterGlide = true, claimSpanKeys = KEYBOARD_HANDWRITING_CLAIM_KEYS))
    }

}
