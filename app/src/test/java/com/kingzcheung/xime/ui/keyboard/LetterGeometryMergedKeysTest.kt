package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「邻键纠错」写着「按到旁边的键时也能出想打的词」。自建合并键布局（a、s 合一个键）以前凑不齐 26 个字母，
 * 邻键表交空的，开关开着也不纠。现在合并键上的字母都记在这个键的位置。
 */
class LetterGeometryMergedKeysTest {
    /** QWERTY 三排，第二排 a、s 合成一个两格宽的键。 */
    private fun layOut(geometry: LetterGeometry) {
        val rows = listOf(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
            listOf("as", "d", "f", "g", "h", "j", "k", "l"), listOf("z", "x", "c", "v", "b", "n", "m"))
        rows.forEachIndexed { row, keys ->
            var left = row * 0.5f
            keys.forEach { key ->
                val width = key.length.toFloat()
                geometry.place(if (key.length == 1) key else key.uppercase(), Rect(left, row.toFloat(), left + width, row + 1f), key)
                left += width
            }
        }
    }

    private fun neighbors(encoded: String) =
        encoded.split(';').associate { it.substringBefore(':')[0] to it.substringAfter(':') }

    @Test fun mergedKeysCompleteTheTableWhenSpread() {
        var published = ""
        layOut(LetterGeometry({ published = it }, spreadMergedKeys = true))
        val table = neighbors(published)
        assertEquals(('a'..'z').toSet(), table.keys)
        // 同一个键上的字母不互为邻键；旁边的键照常是邻键。
        assertFalse('s' in table.getValue('a'))
        assertTrue('q' in table.getValue('a') || 'w' in table.getValue('a'))
        assertTrue('d' in table.getValue('a'))
        assertTrue('a' in table.getValue('d'))
    }

    @Test fun withoutSpreadMergedLayoutsStillPublishNothing() {
        var published = "unset"
        layOut(LetterGeometry({ published = it }))
        assertEquals("", published)
    }
}
