package com.kingzcheung.xime.speech.caption

import org.junit.Assert.assertEquals
import org.junit.Test

/** 悬浮字幕：手机不给 16 kHz 时按 48 kHz 抓，三个样本平均成一个，送进和麦克风一样的 16 kHz 识别。 */
class CaptionRecorderDownsampleTest {
    private fun pcm(vararg samples: Int) = ByteArray(samples.size * 2).also { out ->
        samples.forEachIndexed { i, v -> out[i * 2] = v.toByte(); out[i * 2 + 1] = (v shr 8).toByte() }
    }
    private fun samples(bytes: ByteArray, length: Int) = IntArray(length / 2) { i ->
        ((bytes[i * 2 + 1].toInt() shl 8) or (bytes[i * 2].toInt() and 255)).toShort().toInt()
    }

    @Test fun averagesEachThreeSamples() {
        val input = pcm(300, 600, 900, -30000, -30000, -30000, 32767, 32767, 32767)
        val out = ByteArray(6)
        val written = CaptionRecorder.downsample(input, input.size, 3, out)
        assertEquals(6, written)
        assertEquals(listOf(600, -30000, 32767), samples(out, written).toList())
    }

    @Test fun ignoresAnIncompleteTailAndNeverOverflowsTheChunk() {
        val input = pcm(3, 3, 3, 9, 9) // last group short
        val out = ByteArray(2) // room for one sample only
        assertEquals(2, CaptionRecorder.downsample(input, input.size, 3, out))
        assertEquals(listOf(3), samples(out, 2).toList())
    }

    @Test fun fullChunkFromThreeTimesTheBytes() {
        val wide = ByteArray(CaptionRecorder.CHUNK_BYTES * 3)
        val chunk = ByteArray(CaptionRecorder.CHUNK_BYTES)
        assertEquals(CaptionRecorder.CHUNK_BYTES, CaptionRecorder.downsample(wide, wide.size, 3, chunk))
    }
}
