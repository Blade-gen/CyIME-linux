package com.kingzcheung.xime.speech.caption

import org.junit.Assert.assertEquals
import org.junit.Test

class StableTextTest {
    @Test fun `words are only added at the end and the trailing mark waits`() {
        val s = StableText()
        assertEquals("今", s.partial("今天是。")) // first reading: its last words wait
        assertEquals("今天是", s.partial("今天是星期二。"))
        assertEquals("今天是星期二", s.partial("今天是星期二。"))
        assertEquals("今天是星期二。", s.final("今天是星期二。"))
    }

    @Test fun `a reading that changes shown words does not touch the screen`() {
        val s = StableText()
        s.partial("我们要做一个说话人")
        assertEquals("我们要做一个说话人", s.partial("我们要做一个说话人识别"))
        assertEquals("我们要做一个说话人", s.partial("我们要作一个说话人识别的"))
        assertEquals("我们要做一个说话人", s.partial("我们要做一个说话人识别的测试"))
    }

    @Test fun `marks moved by a new reading leave the screen alone`() {
        val s = StableText()
        assertEquals("好的", s.partial("好的我们"))
        assertEquals("好的，我们", s.partial("好的，我们明天"))
        assertEquals("好的，我们明天", s.partial("好的我们明天见。")) // the comma already shown stays
    }

    @Test fun `two readings agreeing on a different start rewrite once`() {
        val s = StableText()
        s.partial("天呢")
        assertEquals("天呢", s.partial("天呢我就"))
        assertEquals("天呢", s.partial("今天呢我就先和大家"))
        assertEquals("今天呢我就先和大家", s.partial("今天呢我就先和大家聊聊"))
    }

    @Test fun `english keeps its spaces`() {
        val s = StableText()
        s.partial("hello there my")
        assertEquals("hello there my", s.partial("hello there my friend"))
        assertEquals("hello there my friend", s.partial("Hello there, my friend, how"))
    }
}
