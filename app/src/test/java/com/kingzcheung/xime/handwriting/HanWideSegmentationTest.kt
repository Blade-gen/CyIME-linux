package com.kingzcheung.xime.handwriting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 中文写得很宽（宽 ≥ 1.2 倍高）时按并排切；整段像一个字时仍当一个字。 */
class HanWideSegmentationTest {
    /** 两个方块字左右并排：每个字 3 笔，字高 10，字宽 8，中间空 [gap]。 */
    private fun twoChars(gap: Float): List<List<Pair<Float, Float>>> {
        fun box(x0: Float) = listOf(
            listOf(x0 to 0f, x0 + 8f to 0f),
            listOf(x0 to 0f, x0 to 10f),
            listOf(x0 to 10f, x0 + 8f to 10f),
        )
        return box(0f) + box(8f + gap)
    }

    private fun cand(ch: String, score: Float) = listOf(HandwritingCandidate(ch, score))

    private fun fake(merged: Float): (List<List<Pair<Float, Float>>>, Int) -> List<HandwritingCandidate> = { seg, _ ->
        val left = seg.minOf { s -> s.minOf { it.first } }
        when {
            seg.size == 6 -> cand("姓", merged)
            seg.size == 3 && left < 1f -> cand("女", .3f)
            seg.size == 3 -> cand("生", .3f)
            else -> cand("丨", .05f)
        }
    }

    @Test fun `写得宽而整段不像一个字时按位置切成两个字`() {
        val strokes = twoChars(gap = 2f)
        val gaps = List(6) { if (it == 0) 0L else 200L }
        // 旧做法：两段都不够把握（< 0.35）时并回一个字
        val old = OverlappedHandwritingRecognizer().recognize(strokes, gaps, fake(merged = .2f)).segments
        assertEquals(listOf("姓"), old.map { it.candidates.first().char })
        val wide = OverlappedHandwritingRecognizer(hanWideRatio = OverlappedHandwritingRecognizer.HAN_WIDE_RATIO)
            .recognize(strokes, gaps, fake(merged = .2f)).segments
        assertEquals(listOf("女", "生"), wide.map { it.candidates.first().char })
        // 整段当一个字的结果留作备选
        assertEquals("姓", wide.last().wholeCandidates.single().char)
    }

    @Test fun `写得宽但整段很像一个字时仍当一个字`() {
        val segments = OverlappedHandwritingRecognizer(hanWideRatio = OverlappedHandwritingRecognizer.HAN_WIDE_RATIO)
            .recognize(twoChars(gap = 2f), List(6) { if (it == 0) 0L else 200L }, fake(merged = .6f)).segments
        assertEquals(listOf("姓"), segments.map { it.candidates.first().char })
    }

    @Test fun `不宽的字照旧按叠写`() {
        // 两个部件叠在同一处（宽 8 高 10）：不按位置切
        val strokes = twoChars(gap = -8f)
        val segments = OverlappedHandwritingRecognizer(hanWideRatio = OverlappedHandwritingRecognizer.HAN_WIDE_RATIO)
            .recognize(strokes, List(6) { if (it == 0) 0L else 200L }, fake(merged = .2f)).segments
        assertEquals(1, segments.size)
        assertTrue(segments.single().wholeCandidates.isEmpty())
    }
}
