package com.kingzcheung.xime.ui.keyboard

import org.junit.Test

class HardwareToolbarLengthTest {
    @Test
    fun fullToolbarLengthFollowsItsButtons() {
        // 表情、剪贴板：原来的 232；加语音：原来的 272；再加手写 312。
        org.junit.Assert.assertEquals(232, hardwareToolbarFullLengthDp(2))
        org.junit.Assert.assertEquals(272, hardwareToolbarFullLengthDp(3))
        org.junit.Assert.assertEquals(312, hardwareToolbarFullLengthDp(4))
        // 在「浮窗按钮」里关掉几个：每少一个短 48，全关掉只剩把手、展开键盘、语言键。
        org.junit.Assert.assertEquals(184, hardwareToolbarFullLengthDp(1))
        org.junit.Assert.assertEquals(136, hardwareToolbarFullLengthDp(0))
    }
}
