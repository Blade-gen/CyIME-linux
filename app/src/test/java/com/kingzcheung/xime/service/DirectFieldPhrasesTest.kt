package com.kingzcheung.xime.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectFieldPhrasesTest {
    @Test
    fun multiCharKeyIsTextOnlyWhenItIsACell() {
        val cells = listOf("+", "-", "13800138000", "1", "2")
        assertTrue(DirectFieldPhrases.isCellText("13800138000", cells))
        assertFalse(DirectFieldPhrases.isCellText("+", cells))
        assertFalse(DirectFieldPhrases.isCellText("delete", cells))
        assertFalse(DirectFieldPhrases.isCellText("clear_all", cells))
    }
}
