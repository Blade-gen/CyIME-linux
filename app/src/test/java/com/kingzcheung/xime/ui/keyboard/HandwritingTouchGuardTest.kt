package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.handwriting.HandwritingCandidate
import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import com.kingzcheung.xime.handwriting.StrokePoint
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写字时碰到候选栏、旁边的键不算按（群友 12-07「非常容易误触选字」）。 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HandwritingTouchGuardTest {
    private var now = 1_000L
    private val guard = HandwritingTouchGuard { now }

    @Test fun fingerOnThePadBlocksTheCandidateBarAndKeys() {
        guard.strokeStarted()
        assertTrue(HandwritingTouchGuard.blocksCandidatesAt(now + 5_000))
        assertTrue(guard.blocksKey("，"))
    }

    @Test fun aDotRightAfterAStrokeIsNotACandidateTap() {
        guard.strokeStarted(); guard.strokeEnded(hasInk = true)
        now += 120
        assertTrue("抬笔 120 ms 落到候选栏：字顶上的点", HandwritingTouchGuard.blocksCandidatesAt(now))
        now += HandwritingTouchGuard.CANDIDATE_MS
        assertFalse("停一会儿再点：照常选字", HandwritingTouchGuard.blocksCandidatesAt(now))
    }

    @Test fun keysUseTheLongerWindowBecauseTheyFireOnRelease() {
        guard.strokeStarted(); guard.strokeEnded(hasInk = true)
        now += 350
        assertTrue(guard.blocksKey("space"))
        now += 100
        assertFalse(guard.blocksKey("space"))
    }

    @Test fun deleteGesturesAreNeverBlocked() {
        guard.strokeStarted(); guard.strokeEnded(hasInk = true)
        assertFalse(guard.blocksKey("clear_all"))
        assertFalse(guard.blocksKey("undo_clear"))
        assertTrue(guard.blocksKey("delete"))
    }

    @Test fun nothingIsBlockedOnceTheInkIsGone() {
        guard.strokeStarted(); guard.strokeEnded(hasInk = true)
        guard.inkChanged(hasInk = false)
        assertFalse(HandwritingTouchGuard.blocksCandidatesAt(now))
        assertFalse(guard.blocksKey("，"))
    }

    @Test fun sessionDropsAPunctuationTapThatLandsWhileWriting() = runTest {
        val f = Fixture(this)
        val token = f.session.begin(StrokePoint(10f, 10f, 0))
        f.session.press("，")
        f.session.end(token)
        now += 100
        f.session.press("，")
        assertTrue("写了一半的字还在板上", f.session.hasInk)
        advanceUntilIdle()
        // 停顿后照常认这一笔，两下误碰的逗号都没上屏
        assertEquals(listOf("result"), f.events)
    }

    @Test fun sessionKeepsKeysWorkingAfterAPause() = runTest {
        val f = Fixture(this)
        val token = f.session.begin(StrokePoint(10f, 10f, 0))
        f.session.end(token)
        now += 600
        f.session.press("，")
        advanceUntilIdle()
        // 先认完这一笔，再打逗号
        assertEquals(listOf("result", "，"), f.events)
    }

    @Test fun recognitionClearsTheGuardSoTheBarWorksAtOnce() = runTest {
        val f = Fixture(this)
        val token = f.session.begin(StrokePoint(10f, 10f, 0))
        f.session.end(token)
        advanceUntilIdle()
        assertFalse(f.session.hasInk)
        assertFalse(HandwritingTouchGuard.blocksCandidatesAt(now))
    }

    private inner class Fixture(scope: TestScope) {
        val events = mutableListOf<String>()
        val session = HandwritingInputSession(scope, { 1000L }, { strokes ->
            listOf(Segment(0, strokes.size, listOf(HandwritingCandidate("字", 1f))))
        }, {}, { events += "result" }, { events += it }, guard = guard)
    }
}
