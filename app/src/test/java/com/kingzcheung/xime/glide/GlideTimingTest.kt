package com.kingzcheung.xime.glide

import org.junit.Assert.assertEquals
import org.junit.Test

class GlideTimingTest {
    // 相同直线，区别仅在经过 D 的速度。使用极小的人工键盘，隔离汉字、词频和短语表。
    private val keyboard = GlideKeyboard(1f, "abcdefg".associateWith { (it - 'a').toFloat() to 0f })
    private val glide = SyllableGlide(keyboard, listOf("abcefg", "abcdefg"))
    private val xs = FloatArray(49) { it / 8f }
    private val ys = FloatArray(xs.size)
    private val uniform = LongArray(xs.size) { it * 4L }
    private val pause = LongArray(xs.size) { uniform[it] + (it - 22).coerceIn(0, 4) * 25L }

    @Test fun deliberateSlowdownDistinguishesHitFromPassThrough() {
        assertEquals("abcefg", glide.decode(xs, ys, ts = uniform).first())
        assertEquals("abcdefg", glide.decode(xs, ys, ts = pause).first())
        // 换起始时刻、整笔等比例变速，不改变相对速度。
        val slower = LongArray(xs.size) { 9_000_000_000L + 3 * pause[it] }
        assertEquals(glide.decode(xs, ys, ts = pause), glide.decode(xs, ys, ts = slower))
    }

    @Test fun unreliableTimesLeaveGeometryAlone() {
        val original = glide.decode(xs, ys)
        for (bad in listOf(uniform, LongArray(xs.size), pause.copyOf(25), pause.copyOf().apply { this[34] = 0 })) {
            assertEquals(original, glide.decode(xs, ys, ts = bad))
        }
        val sparse = FloatArray(7) { it.toFloat() }
        assertEquals(glide.decode(sparse, FloatArray(7)),
            glide.decode(sparse, FloatArray(7), ts = LongArray(7) { pause[it * 8] }))
    }
}
