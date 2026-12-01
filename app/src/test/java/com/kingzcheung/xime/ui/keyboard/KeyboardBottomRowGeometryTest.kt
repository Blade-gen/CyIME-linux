package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 键盘下方那排按钮只在竖屏、固定键盘、屏幕够高时出（用户 12-01「如果高度足够的话」）。 */
class KeyboardBottomRowGeometryTest {
    private fun row(width: Int, height: Int, keyboard: Int, hasButtons: Boolean = true, available: Boolean = true) =
        bottomButtonRowDp(hasButtons, available, width, height, keyboard)

    @Test fun tallPhonePortraitGetsTheRow() {
        // 手机竖屏 412×868dp：键盘 300 + 导航条 48 + 这一排 44 = 392，不到 55%（477）
        assertEquals(BOTTOM_BUTTON_ROW_DP, row(412, 868, 300 + 48))
        // 平板竖屏 800×1232dp
        assertEquals(BOTTOM_BUTTON_ROW_DP, row(800, 1232, 420 + 48))
    }

    @Test fun landscapeSplitScreenOrTooTallKeyboardHasNoRow() {
        assertEquals(0, row(868, 412, 220 + 48))
        // 分屏后只剩半屏高
        assertEquals(0, row(412, 430, 300 + 48))
        // 键盘调得很高：加上这一排超过 55%
        assertEquals(0, row(412, 868, 400 + 48))
    }

    @Test fun offFloatingOrEmptyHasNoRow() {
        assertEquals(0, row(412, 868, 348, hasButtons = false))
        assertEquals(0, row(412, 868, 348, available = false))
    }
}
