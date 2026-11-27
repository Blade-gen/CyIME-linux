package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.keyboard.KeyboardPage
import com.kingzcheung.xime.keyboard.MainType
import com.kingzcheung.xime.keyboard.PanelType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 方案还在准备时，加载样子只出现在中文主键盘上，别的界面不挡（用户 11-25）。 */
class SchemePreparingShownTest {
    private fun shown(page: KeyboardPage, overlay: Boolean = false, voice: Boolean = false,
        handwriting: Boolean = false, ascii: Boolean = false) =
        schemePreparingShown(page, overlay, voice, handwriting, ascii)

    @Test fun showsOnChineseMainKeyboard() {
        assertTrue(shown(KeyboardPage.Main(MainType.FULL)))
        assertTrue(shown(KeyboardPage.Main(MainType.STROKE)))
    }

    @Test fun hiddenEverywhereElse() {
        assertFalse(shown(KeyboardPage.Main(MainType.HANDWRITING)))
        assertFalse(shown(KeyboardPage.Main(MainType.VOICE)))
        assertFalse(shown(KeyboardPage.Panel(PanelType.NUMBER, MainType.FULL)))
        assertFalse(shown(KeyboardPage.Panel(PanelType.COMMON_SYMBOL, MainType.FULL)))
        assertFalse(shown(KeyboardPage.Main(MainType.FULL), overlay = true))
        assertFalse(shown(KeyboardPage.Main(MainType.FULL), voice = true))
        assertFalse(shown(KeyboardPage.Main(MainType.FULL), handwriting = true))
        assertFalse(shown(KeyboardPage.Main(MainType.FULL), ascii = true))
    }
}
