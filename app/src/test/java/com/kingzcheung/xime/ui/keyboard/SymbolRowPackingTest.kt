package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.keyboard.commonSymbolsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 他 12-07：手机 7 列时 “” 跑到第一排末尾，和 “ ” 分开了。成对键和单个开头、结尾要挨在一排。 */
class SymbolRowPackingTest {
    private val pairOf = { s: String -> com.kingzcheung.xime.service.PairedSymbols.wholePairCaret(s) != null }

    @Test fun pairGroupsNeverSplitAcrossRowsAtAnyWidth() {
        for (label in listOf("中文", "ABC", "あいう")) {
            val symbols = commonSymbolsFor(label)
            for (columns in 3..12) {
                val rows = packSymbolRows(symbols, columns)
                assertEquals("$label $columns 一个都不少、不多", symbols.sorted(), rows.flatten().sorted())
                assertTrue("$label $columns 每排不超过列数", rows.all { it.size in 1..columns })
                for (row in rows) for ((index, key) in row.withIndex()) if (pairOf(key)) {
                    assertEquals("$label $columns $key", listOf(key.take(1), key.drop(1)), row.subList(index + 1, index + 3))
                }
                // 只有最后一排可以不满（补位只往前挪单个符号，不留空格）。
                assertTrue("$label $columns", rows.dropLast(1).all { it.size == columns } || rows.size == 1)
            }
        }
    }

    @Test fun sevenColumnsLikeHisPhone() {
        val rows = packSymbolRows(commonSymbolsFor("中文"), 7)
        assertEquals(listOf("，", "。", "？", "！", "、", "：", "；"), rows[0])
        assertEquals(listOf("“”", "“", "”", "（）", "（", "）", "…"), rows[1])
        assertEquals(listOf("《》", "《", "》", "～", "【】", "【", "】"), rows[2])
    }

    @Test fun sixColumnsKeepTheDesignedRows() {
        val symbols = commonSymbolsFor("中文")
        assertEquals(symbols.chunked(6).take(4), packSymbolRows(symbols, 6).take(4))
    }

    @Test fun pagesWithoutPairKeysAreUnchanged() {
        val symbols = (1..40).map { "s$it" }
        for (columns in 1..9) assertEquals(symbols.chunked(columns), packSymbolRows(symbols, columns))
    }
}
