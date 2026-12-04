package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import com.kingzcheung.xime.ui.keyboard.HandwritingCandidateQueue
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HandwritingPartsTest {
    private val table by lazy {
        File("build/generated/stroke-assets/handwriting/hanzi_parts.tsv").useLines { HandwritingParts.parse(it) }
    }
    private fun candidates(text: String) = text.map { HandwritingCandidate(it.toString(), 0.1f) }
    private val first = Segment(0, 4, candidates("土大士圡火"))
    private val last = Segment(4, 5, candidates("召马卫"), wholeCandidates = candidates("炻怊土七焐轺灿框"))

    @Test fun sameStrokeAndBothComponentReadingsAreRequired() {
        assertEquals("炤", table["火召\t4\t5"])
        assertEquals("喆", table["吉吉\t6\t6"])
        assertNull(table["土召\t4\t5"])
        assertNull(table["日非\t4\t8"]) // 同时对应暃、㫵，不能凭部件猜
        assertTrue(table.size > 9000)
    }

    @Test fun fireRankedFifthStillOffersZhaoWithoutDisplacingTheOriginalFirstThree() {
        val split = listOf(first, last)
        val before = HandwritingCandidateQueue().apply { append(split) }
        val enriched = HandwritingParts.suggest(table, split)
        val queue = HandwritingCandidateQueue().apply { append(enriched) }
        assertEquals(before.candidates.take(3), queue.candidates.take(3))
        val index = queue.candidates.indexOf("炤")
        assertTrue(index in 3..10)
        assertEquals("炤", queue.select(index))
        assertNull(queue.select(index))
    }

    @Test fun neverCombineAcrossAPauseOrDifferentStrokeCountsOrTwoSecondaryGuesses() {
        for (segs in listOf(
            listOf(first, last.copy(wholeCandidates = emptyList())),
            listOf(first.copy(strokeCount = 3), last),
            listOf(first, last.copy(candidates = candidates("马召"))),
            listOf(first, first, last),
        )) assertSame(segs, HandwritingParts.suggest(table, segs))
    }
}
