package com.kingzcheung.xime.ui.settings

import org.junit.Assert.assertTrue
import org.junit.Test

class BlurOffReasonTest {
    @Test
    fun powerSaveIsNamedFirst() {
        assertTrue(blurOffText(powerSave = true, developerOff = true).startsWith("省电模式开着"))
    }

    @Test
    fun developerOptionIsNamed() {
        assertTrue(blurOffText(powerSave = false, developerOff = true).contains("停用窗口级模糊"))
    }

    @Test
    fun otherCasesSayItComesBack() {
        assertTrue(blurOffText(powerSave = false, developerOff = false).contains("恢复后自动用上"))
    }
}
