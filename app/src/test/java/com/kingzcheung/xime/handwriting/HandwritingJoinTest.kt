package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 停顿后接着写同一个字：队列末尾的字和新一批的第一段合起来重认。 */
class HandwritingJoinTest {
    private fun stroke(x0: Float, x1: Float) = listOf(x0 to 0f, x1 to 10f)
    private fun cands(vararg pairs: Pair<String, Float>) = pairs.map { HandwritingCandidate(it.first, it.second) }

    /** 上一批：「广」三笔，落在 x 0..10。 */
    private val tail = Segment(0, 3, cands("广" to .8f), ink = listOf(stroke(0f, 10f), stroke(1f, 9f), stroke(2f, 8f)))

    @Test fun `压在原处且合起来像一个字时合成一个字`() {
        val points = listOf(stroke(3f, 9f), stroke(4f, 8f))
        val segments = listOf(Segment(0, 2, cands("尸" to .7f)))
        var asked: Int? = null
        val out = HandwritingJoin.join(tail, points, segments, 20) { ink -> asked = ink.size; cands("庐" to .3f, "尸" to .1f) }
        assertEquals(5, asked)
        assertEquals("庐", out.single().candidates.first().char)
        assertSame(tail, out.single().joins)
        assertEquals("尸", out.single().separate.single().char)
        // 合起来的笔画留着，再停一下接着写还能接上
        assertEquals(5, out.single().ink.size)
    }

    @Test fun `往右写下一个字且合起来不够像时不合`() {
        val points = listOf(stroke(14f, 22f), stroke(15f, 21f))
        val segments = listOf(Segment(0, 2, cands("尸" to .7f)))
        val out = HandwritingJoin.join(tail, points, segments, 20) { cands("庐" to .3f) }
        assertNull(out.single().joins)
        assertEquals("尸", out.single().candidates.first().char)
        assertEquals(2, out.single().ink.size)
    }

    @Test fun `合起来非常像一个字时不看位置也合`() {
        val points = listOf(stroke(14f, 22f), stroke(15f, 21f))
        val segments = listOf(Segment(0, 2, cands("尸" to .7f)))
        val out = HandwritingJoin.join(tail, points, segments, 20) { cands("庐" to .6f) }
        assertEquals("庐", out.single().candidates.first().char)
    }

    @Test fun `合起来分数太低或笔画太多时不合`() {
        val points = listOf(stroke(3f, 9f), stroke(4f, 8f))
        val segments = listOf(Segment(0, 2, cands("尸" to .7f)))
        assertNull(HandwritingJoin.join(tail, points, segments, 20) { cands("庐" to .1f) }.single().joins)
        assertNull(HandwritingJoin.join(tail, points, segments, 4) { cands("庐" to .9f) }.single().joins)
        assertNull(HandwritingJoin.join(null, points, segments, 20) { cands("庐" to .9f) }.single().joins)
    }

    @Test fun `新一批有几段时只合第一段并去掉末段的整字备选`() {
        val points = listOf(stroke(3f, 9f), stroke(4f, 8f), stroke(14f, 22f))
        val segments = listOf(Segment(0, 2, cands("尸" to .7f)), Segment(2, 1, cands("一" to .9f), wholeCandidates = cands("尺" to .2f)))
        val out = HandwritingJoin.join(tail, points, segments, 20) { cands("庐" to .4f) }
        assertEquals(listOf("庐", "一"), out.map { it.candidates.first().char })
        assertTrue(out.last().wholeCandidates.isEmpty())
        assertTrue(out.first().ink.isEmpty())
        assertEquals(1, out.last().ink.size)
    }
}
