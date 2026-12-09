package com.kingzcheung.xime.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** 极速版：停顿校正回来时已经接着说了，这段先不改，结束时再改；还停着就马上改。 */
class HeldCorrectionTest {
    private class Engine(private val refineDelayMs: Long) : LocalSpeechEngine {
        private var region = 0
        private var open = false
        override val hasRefinement = true
        override val isStreaming = true
        override val lockedChinese = true
        override fun detector(): SpeechDetector = object : SpeechDetector {
            override fun speech(frame: FloatArray) = frame.any { kotlin.math.abs(it) > .03f }
            override fun reset() { }
        }
        private fun preview() = if (region == 1) "浅绿米灰" else "这些颜色"
        override fun accept(samples: FloatArray): String { if (!open) { open = true; region++ }; return preview() }
        override fun finishStream(): String = preview().also { open = false }
        override fun refine(samples: FloatArray): String { Thread.sleep(refineDelayMs); return if (samples.size > 0 && region >= 1) "嵌绿米灰" else "" }
        override fun reset() { }
        override fun close() { }
    }
    private fun pcm(samples: Int, value: Int) = ByteArray(samples * 2) { if (it % 2 == 0) value.toByte() else (value shr 8).toByte() }

    private fun run(refineDelayMs: Long, gapMs: Long, hold: Boolean): Pair<List<String>, String> {
        val out = Collections.synchronizedList(mutableListOf<String>())
        val s = LocalSpeechSession(Engine(refineDelayMs), { out.add(it) }, {}, holdLateCorrections = hold)
        s.acceptPcm(pcm(16000, 1600)); s.acceptPcm(pcm(19200, 0))   // 1 s 话 + 1.2 s 停顿：第一段结束，开始校正
        Thread.sleep(gapMs)
        s.acceptPcm(pcm(16000, 1600))                                 // 接着说第二段
        Thread.sleep(600)
        val during = out.toList()
        return during to s.finish()
    }

    @Test fun `a correction that comes back after speech resumed waits for the end`() {
        val (during, final) = run(refineDelayMs = 300, gapMs = 0, hold = true)
        assertFalse("rewritten while speaking: $during", during.any { it.contains("嵌") })
        assertTrue(final, final.startsWith("嵌绿米灰"))
    }

    @Test fun `without holding the same correction shows up while speaking`() {
        val (during, final) = run(refineDelayMs = 300, gapMs = 0, hold = false)
        assertTrue(during.toString(), during.any { it.contains("嵌") })
        assertTrue(final.startsWith("嵌绿米灰"))
    }

    @Test fun `a correction that comes back during the pause is shown at once`() {
        val (during, _) = run(refineDelayMs = 0, gapMs = 400, hold = true)
        assertTrue(during.toString(), during.any { it.contains("嵌") })
    }
}
