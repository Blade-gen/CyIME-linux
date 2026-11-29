package com.kingzcheung.xime.service

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 注音（大千）实体键盘：Shift+数字（Rime）、Ctrl+数字（微软注音）选第 N 个候选，光按数字照旧是注音键（用户 11-22）。 */
class ZhuyinChordSelectTest {
    private fun index(code: Int, shift: Boolean = false, ctrl: Boolean = false, alt: Boolean = false, meta: Boolean = false) =
        zhuyinChordDigitIndex(code, shift, ctrl, alt, meta)

    @Test fun shiftOrCtrlWithNumberRowPicksThatCandidate() {
        for (n in 1..9) {
            assertEquals(n - 1, index(KeyEvent.KEYCODE_0 + n, shift = true))
            assertEquals(n - 1, index(KeyEvent.KEYCODE_0 + n, ctrl = true))
        }
        assertEquals(9, index(KeyEvent.KEYCODE_0, shift = true))
        assertEquals(9, index(KeyEvent.KEYCODE_0, ctrl = true))
    }

    @Test fun plainDigitsStayZhuyinKeys() {
        for (n in 0..9) assertNull(index(KeyEvent.KEYCODE_0 + n))
    }

    @Test fun otherChordsAndKeysAreLeftAlone() {
        assertNull(index(KeyEvent.KEYCODE_1, shift = true, ctrl = true))
        assertNull(index(KeyEvent.KEYCODE_1, ctrl = true, alt = true))
        assertNull(index(KeyEvent.KEYCODE_1, shift = true, meta = true))
        assertNull(index(KeyEvent.KEYCODE_NUMPAD_1, shift = true))
        assertNull(index(KeyEvent.KEYCODE_NUMPAD_1, ctrl = true))
        assertNull(index(KeyEvent.KEYCODE_A, ctrl = true))
        assertNull(index(KeyEvent.KEYCODE_COMMA, shift = true))
    }

    @Test fun chordsPickAssociationsOnlyWhenThereIsOne() {
        // 打字中照旧选候选。
        assertTrue(ZhuyinKeys.chordSelects(index = 3, composing = true, associationCount = 0))
        // 上屏后出着 5 个联想：Shift+1..5 选联想，Shift+6 没有第 6 个，照旧打标点。
        assertTrue(ZhuyinKeys.chordSelects(index = 0, composing = false, associationCount = 5))
        assertTrue(ZhuyinKeys.chordSelects(index = 4, composing = false, associationCount = 5))
        assertFalse(ZhuyinKeys.chordSelects(index = 5, composing = false, associationCount = 5))
        // 没有联想：Shift+1 是「！」，Ctrl+1 交给应用。
        assertFalse(ZhuyinKeys.chordSelects(index = 0, composing = false, associationCount = 0))
        assertTrue(ZhuyinKeys.chordTypesPunctuation(pickedAssociation = false, shift = true))
        assertFalse(ZhuyinKeys.chordTypesPunctuation(pickedAssociation = true, shift = true))
        assertFalse(ZhuyinKeys.chordTypesPunctuation(pickedAssociation = false, shift = false))
    }
}
