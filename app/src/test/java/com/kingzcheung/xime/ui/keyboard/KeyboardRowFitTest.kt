package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 他 12-07：没有角标时行高自动收起，比例参照微信键盘；角标开着、关着都要合适。 */
class KeyboardRowFitTest {
    @Test fun withHintsTheDefaultHeightIsUnchanged() {
        for (base in listOf(244, 280, 298, 320, 448))
            assertEquals(base, KeyboardRowFit.defaultPortraitHeight(base, hintsShown = true))
    }

    @Test fun withoutHintsOnlyTheKeyRowsShrink() {
        // 393×852dp 手机：默认 298dp = 候选栏 44 + 按键 254；只收按键那 254。
        val fitted = KeyboardRowFit.defaultPortraitHeight(298, hintsShown = false)
        assertEquals((44f + 254f * KeyboardRowFit.NO_HINT_ROW_FACTOR).toInt().toFloat(), fitted.toFloat(), 1f)
        assertTrue(fitted < 298)
        // 平板竖屏 1280dp 长边：448 → 也收按键行。
        assertTrue(KeyboardRowFit.defaultPortraitHeight(448, hintsShown = false) < 448)
    }

    @Test fun neverBelowTheDefaultFloor() {
        // 小屏手机默认就在 244 下限附近：收了也不低于 244。
        assertEquals(244, KeyboardRowFit.defaultPortraitHeight(250, hintsShown = false))
        assertEquals(244, KeyboardRowFit.defaultPortraitHeight(244, hintsShown = false))
        // 本来就低于下限的默认（极小屏）不再往下收。
        assertEquals(230, KeyboardRowFit.defaultPortraitHeight(230, hintsShown = false))
    }

    @Test fun heightGrowsWithTheScreenEitherWay() {
        var last = 0
        for (base in 244..520 step 4) {
            val h = KeyboardRowFit.defaultPortraitHeight(base, hintsShown = false)
            assertTrue("base=$base", h >= last)
            last = h
        }
    }
}
