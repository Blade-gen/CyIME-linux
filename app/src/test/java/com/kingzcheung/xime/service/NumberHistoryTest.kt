package com.kingzcheung.xime.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class NumberHistoryTest {
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun onlyFourToFifteenAsciiDigitsAreLearned() {
        val m = NumberMemory()
        assertFalse(m.record("123", 1))
        assertTrue(m.record("1234", 1))
        assertTrue(m.record("123456789012345", 1))
        // 银行卡、身份证长度不记。
        assertFalse(m.record("6222020200112233445", 1))
        assertFalse(m.record("12a4", 1))
        assertFalse(m.record("１２３４", 1))
    }

    @Test
    fun suggestedAfterTwoUsesFromTwoTypedDigits() {
        val m = NumberMemory()
        m.record("13812345678", 1)
        // 只打过一次：不给。
        assertEquals(emptyList<String>(), m.suggestions("13"))
        m.record("13812345678", 2)
        assertEquals(listOf("13812345678"), m.suggestions("13"))
        assertEquals(listOf("13812345678"), m.suggestions("1381234567"))
        // 打一位不给，打完整串不给（和打的一样）。
        assertEquals(emptyList<String>(), m.suggestions("1"))
        assertEquals(emptyList<String>(), m.suggestions("13812345678"))
        assertEquals(emptyList<String>(), m.suggestions("139"))
    }

    @Test
    fun moreUsesFirstThenMostRecent() {
        val m = NumberMemory()
        repeat(3) { m.record("1300000000", 10L + it) }
        repeat(2) { m.record("1311111111", 20L + it) }
        repeat(2) { m.record("1322222222", 30L + it) }
        assertEquals(listOf("1300000000", "1322222222", "1311111111"), m.suggestions("13"))
    }

    @Test
    fun keepsAtMostMaxEntriesDroppingTheWeakest() {
        val m = NumberMemory()
        m.record("99990000", 0); m.record("99990000", 0)
        for (i in 0 until NumberMemory.MAX_ENTRIES + 10) m.record((10000 + i).toString(), 1L + i)
        assertEquals(2, m.count("99990000"))
        assertFalse(m.contains("10000"))
        assertTrue(m.contains((10000 + NumberMemory.MAX_ENTRIES + 9).toString()))
    }

    @Test
    fun roundTripsAndForgetsOldSingleUses() {
        val now = 100 * day
        val m = NumberMemory()
        m.record("1234567", now - 40 * day)          // 一次，40 天前：忘掉
        m.record("7654321", now - 10 * day)          // 一次，10 天前：留着
        m.record("5555555", now - 90 * day); m.record("5555555", now - 90 * day) // 两次：留着
        val back = NumberMemory.parse(m.serialize() + "garbage\nabc\t1\t1\n", now)
        assertFalse(back.contains("1234567"))
        assertEquals(1, back.count("7654321"))
        assertEquals(2, back.count("5555555"))
    }

    @Test
    fun writeAndReadFile() {
        val dir = Files.createTempDirectory("numhist").toFile()
        try {
            val file = File(dir, NumberHistory.FILE_NAME)
            assertEquals(emptyList<String>(), NumberMemory.read(file).suggestions("12"))
            val m = NumberMemory()
            m.record("12345", System.currentTimeMillis()); m.record("12345", System.currentTimeMillis())
            NumberMemory.write(file, m.serialize())
            NumberMemory.write(file, m.serialize())
            assertEquals(listOf("12345"), NumberMemory.read(file).suggestions("12"))
            assertFalse(File(file.path + ".tmp").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun trackerHandsOverRunWhenNextNumberStarts() {
        val t = NumberRunTracker()
        var text = "电话 "
        for (c in "13812345678") { text += c; assertNull(t.onDigit(text)) }
        text += "，再打 2"
        assertEquals("13812345678", t.onDigit(text))
        // 太短的不交。
        text += " 9"
        assertNull(t.onDigit(text))
    }

    @Test
    fun trackerSkipsUsernamesDecimalsAndEmails() {
        assertNull(NumberRunTracker.learnableRun("user1234"))
        assertNull(NumberRunTracker.learnableRun("3.1415"))
        assertNull(NumberRunTracker.learnableRun("a@1234"))
        assertNull(NumberRunTracker.learnableRun("12:30"))
        assertEquals("1234", NumberRunTracker.learnableRun("编号１２３４"))
        // 带横杠的号码连横杠一起取（12-01）。
        assertEquals("010-12345678", NumberRunTracker.learnableRun("010-12345678"))
        val t = NumberRunTracker()
        t.onDigit("user1234")
        assertNull(t.onDigit("user1234 5"))
    }

    @Test
    fun resetAndNotLearnableContextDropTheRun() {
        val t = NumberRunTracker()
        t.onDigit("1234")
        t.reset()
        assertNull(t.onDigit("5"))
        // 删了一位再打：从输入框重新读整串，接着跟。
        t.onDigit("12345")
        t.reset()
        t.onDigit("12346")
        assertNull(t.onDigit("123467"))
        assertEquals("123467", t.onDigit("123467 8"))
        // 上一串打完后到了不该记的地方（null）：上一串照样交出，新的不跟。
        t.onDigit("99998")
        assertEquals("99998", t.onDigit(null))
        assertNull(t.onDigit("1"))
    }

    @Test
    fun deleteAfterFinishedNumberStillRecordsIt() {
        // 12-01：打完号码，接着打中文时删了一个字，再打号码。以前删字就把上一串丢了，打几次都记不上。
        val t = NumberRunTracker()
        var text = "电话 "
        for (c in "13812345678") { text += c; t.onDigit(text) }
        text += "好的谢谢"
        assertTrue(t.pending)
        assertEquals("13812345678", t.onDelete(text))
        assertFalse(t.pending)
        // 交过了：下一串开始时不再交一次。
        assertNull(t.onDigit(text.dropLast(1) + "1"))
    }

    @Test
    fun deleteInsideTheNumberDropsIt() {
        val t = NumberRunTracker()
        var text = ""
        for (c in "13812345679") { text += c; t.onDigit(text) }
        // 光标还在这串后面删：是在改，打错的不记。
        assertNull(t.onDelete(text))
        // 删了一位改对：从输入框重新读整串，接着跟，打完照常交出。
        text = text.dropLast(1) + "8"
        assertNull(t.onDigit(text))
        assertEquals("13812345678", t.onDigit("$text 1"))
        // 读不到输入框：丢掉。
        t.onDigit("99998888")
        assertNull(t.onDelete(null))
        // 太短的不交。
        t.onDigit("12")
        assertNull(t.onDelete("12，"))
    }

    @Test
    fun typedTwiceWithDeletesInBetweenIsSuggested() {
        // 整个流程：打号码 → 打别的、删字 → 再打号码 → 打别的、删字 → 打开头两位就给出。
        val m = NumberMemory()
        val t = NumberRunTracker()
        fun typeNumber(prefix: String, number: String): String {
            var text = prefix
            for (c in number) { text += c; t.onDigit(text)?.let { m.record(it, 1) } }
            return text
        }
        repeat(2) {
            val text = typeNumber("", "13812345678") + "收到了吗"
            t.onDelete(text)?.let { m.record(it, 1) }
        }
        assertEquals(listOf("13812345678"), m.suggestions("13"))
    }

    @Test
    fun hyphenNumbersAreLearnedButSumsAreNot() {
        // 12-01：他在日本，090-1234-5678 这类要记。
        assertTrue(NumberMemory.learnable("090-1234-5678"))
        assertTrue(NumberMemory.learnable("03-1234-5678"))
        assertTrue(NumberMemory.learnable("010-12345678"))
        assertTrue(NumberMemory.learnable("123-4567"))      // 邮编
        assertTrue(NumberMemory.learnable("2026-12-01"))    // 日期
        // 两段、不像号码的是算式。
        assertFalse(NumberMemory.learnable("12-3456"))
        assertFalse(NumberMemory.learnable("100-25"))
        assertFalse(NumberMemory.learnable("1-2-3"))        // 不到 4 位
        assertFalse(NumberMemory.learnable("090--1234"))
        assertFalse(NumberMemory.learnable("-0901234"))
        assertFalse(NumberMemory.learnable("1-2-3-4-5-6"))
    }

    @Test
    fun hyphenRunTakesTheWholeNumber() {
        assertEquals("090-1234", NumberRunTracker.hyphenRun("电话090-1234"))
        assertEquals("０９０－１２", NumberRunTracker.hyphenRun("０９０－１２"))
        assertEquals("090-1234-5678", NumberRunTracker.learnableRun("090-1234-5678"))
        assertEquals("090-12", NumberRunTracker.learnableRun("０９０－１２"))
        assertNull(NumberRunTracker.hyphenRun("0901234"))
        assertNull(NumberRunTracker.hyphenRun("090-"))
        assertNull(NumberRunTracker.hyphenRun("5*3-2"))
        assertNull(NumberRunTracker.hyphenRun("-090-1"))
        assertNull(NumberRunTracker.hyphenRun("1-2-3-4-5"))
    }

    @Test
    fun hyphenNumberSuggestedFromFirstDigitsWithOrWithoutHyphen() {
        val m = NumberMemory()
        repeat(2) { m.record("090-1234-5678", 1) }
        assertEquals(listOf("090-1234-5678"), m.suggestions("09"))
        assertEquals(listOf("090-1234-5678"), m.suggestions("0901"))
        assertEquals(listOf("090-1234-5678"), m.suggestions("090-12"))
        assertEquals(emptyList<String>(), m.suggestions("090-2"))
        assertEquals(emptyList<String>(), m.suggestions("09012345678"))
    }

    @Test
    fun trackerFollowsHyphenNumberAndDropsSums() {
        val m = NumberMemory()
        val t = NumberRunTracker()
        fun type(prefix: String, keys: String): String {
            var text = prefix
            for (c in keys) {
                text += c
                if (c in '0'..'9') t.onDigit(text)?.let { m.record(it, 1) }
            }
            return text
        }
        repeat(2) {
            val text = type("", "090-1234-5678") + "です"
            t.onDelete(text)?.let { m.record(it, 1) }
        }
        assertEquals(listOf("090-1234-5678"), m.suggestions("09"))
        // 算式 12-3 打完接着打别的：不记。
        val text = type("", "12-3") + "="
        assertNull(t.onDelete(text))
        // 号码打到横杠后删字是在改它：不记。
        type("", "090-1234-")
        assertNull(t.onDelete("090-1234-"))
    }
}
