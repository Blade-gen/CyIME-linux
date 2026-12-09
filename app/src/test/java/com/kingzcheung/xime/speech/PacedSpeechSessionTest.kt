package com.kingzcheung.xime.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** 极速版逐字打出接在会话上：说话中只出前缀，结束后不再有迟到的预览。 */
class PacedSpeechSessionTest {
    private class Engine : LocalSpeechEngine {
        private val words = "今天下午三点在二楼会议室开会别迟到"
        private var heard = 0
        override val hasRefinement = false
        override val isStreaming = true
        override val lockedChinese = true
        override fun detector(): SpeechDetector = object : SpeechDetector {
            override fun speech(frame: FloatArray) = frame.any { kotlin.math.abs(it) > .03f }
            override fun reset() { }
        }
        // 每 0.6 s 多 3 个字，像 Paraformer。
        override fun accept(samples: FloatArray): String { heard += samples.size; return words.take(heard / 9600 * 3) }
        override fun finishStream() = words.take(heard / 9600 * 3 + 2)
        override fun refine(samples: FloatArray) = ""
        override fun reset() { heard = 0 }
        override fun close() { }
    }
    private fun pcm(samples: Int, value: Int) = ByteArray(samples * 2) { if (it % 2 == 0) value.toByte() else (value shr 8).toByte() }

    @Test fun `paced text is always a prefix and stops before the final text`() {
        val out = Collections.synchronizedList(mutableListOf<String>())
        val s = LocalSpeechSession(Engine(), { out.add(it) }, {}, pace = true)
        repeat(30) { s.acceptPcm(pcm(1600, 1600)); Thread.sleep(20) }
        val final = s.finish()
        val after = out.size
        Thread.sleep(500)
        assertEquals("nothing arrives after finish", after, out.size)
        assertTrue(final.isNotEmpty())
        assertEquals("the final text is on screen", final, out.last())
        out.forEach { assertTrue("$it is not a prefix of $final", final.startsWith(it)) }
        // 逐字：相邻两次显示最多差一个字（第一下可带积压，这里 3 字一块不会积压）。
        val steps = out.zipWithNext { a, b -> b.length - a.length }
        assertTrue("steps $steps", steps.count { it > 1 } <= 1)
    }
}
