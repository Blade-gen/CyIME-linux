package com.kingzcheung.xime.service

import org.junit.Assert.*
import org.junit.Test

class KeyTouchTimingTest {
    private val timing = KeyTouchTiming()
    private fun down(id: Int, ms: Long): KeyTouchTiming.Press {
        timing.begin(id, false, ms * 1_000_000, ms * 1_000_000 + 300)
        return checkNotNull(timing.pressAt(ms))
    }

    @Test fun eachPointerUsesItsOwnPressEvenWhenAnotherFingerIsStillDown() {
        val first = down(7, 100)
        val second = down(3, 113)
        timing.begin(7, true, 140_000_000, 141_000_000)
        timing.duringTap(first) {
            val sample = checkNotNull(timing.sample())
            assertEquals("up", sample.trigger)
            assertEquals(100_000_000L, sample.down)
            assertEquals(140_000_000L, sample.event)
            assertEquals(141_000_000L, sample.received)
        }
        timing.begin(3, true, 156_000_000, 157_000_000)
        timing.duringTap(second) { assertEquals(113_000_000L, timing.sample()?.down) }
    }

    @Test fun laterFingerReleasesFirstAndSettlesMultipleOlderKeys() {
        val first = down(2, 11)
        val second = down(0, 29)
        val last = down(9, 37)
        timing.begin(9, true, 60_000_000, 61_000_000)
        val samples = mutableListOf<KeyTouchTiming.Sample>()
        for (key in listOf(first, second, last)) {
            timing.duringTap(key) { samples += checkNotNull(timing.sample()) }
        }
        assertEquals(listOf("early", "early", "up"), samples.map { it.trigger })
        assertEquals(listOf(11L, 29L, 37L), samples.map { it.down / 1_000_000 })
        assertTrue(samples.all { it.event == 60_000_000L })
        assertNull(timing.sample())
    }

    @Test fun sameKeyHandoverIsNotCountedAsARelease() {
        val first = down(1, 20)
        val second = down(8, 23)
        timing.duringTap(first) {
            val sample = checkNotNull(timing.sample())
            assertEquals("handover", sample.trigger)
            assertEquals(20_000_000L, sample.down)
            assertEquals(23_000_000L, sample.event)
        }
        timing.begin(8, true, 39_000_000, 39_500_000)
        timing.duringTap(second) { assertEquals("up", timing.sample()?.trigger) }
    }

    @Test fun canceledReusedAndAsynchronousTouchesDoNotBorrowAnUnrelatedTimestamp() {
        val stale = down(1, 1)
        timing.begin(1, true, 2_000_000, 2_001_000, canceled = true)
        assertNull(timing.sample())
        val next = down(1, 4)
        assertNull(timing.pressAt(1))
        timing.duringTap(stale) { assertNull(timing.sample()) }
        timing.duringTap(null) { assertNull(timing.sample()) }
        timing.endDispatch()
        timing.duringTap(next) { assertNull(timing.sample()) }
        timing.reset()
        timing.begin(1, true, 5_000_000, 5_001_000)
        assertNull(timing.sample())
    }

    @Test fun simpleUnwrappedTapsStillUseTheDispatchedUpAndCallbackRunsOnlyOnce() {
        down(1, 1)
        timing.begin(1, true, 6_000_000, 6_004_000)
        var calls = 0
        timing.duringTap(null) { calls++ }
        assertEquals(1, calls)
        assertEquals("up", timing.sample()?.trigger)
        timing.endDispatch()
        assertNull(timing.sample())
    }
}
