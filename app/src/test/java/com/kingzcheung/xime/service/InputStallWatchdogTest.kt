package com.kingzcheung.xime.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InputStallWatchdogTest {
    @Test fun idleAndHiddenKeyboardDoNotPollTheMainThread() = runTest {
        var posts = 0
        val watch = InputStallWatchdog(backgroundScope, { posts++; it.run(); true },
            { testScheduler.currentTime }, { error("healthy main thread") })
        watch.start()
        advanceTimeBy(60_000)
        assertEquals(1, posts)
        watch.onInput()
        runCurrent()
        assertEquals(2, posts)
        // 已有一次检查在进行，后续输入合并为一次收尾检查。
        repeat(99) { watch.onInput() }
        advanceTimeBy(500)
        assertEquals(2, posts)
        runCurrent()
        assertEquals(3, posts)
        advanceTimeBy(60_000)
        assertEquals(3, posts)
        watch.stop()
        watch.onInput()
        advanceTimeBy(60_000)
        assertEquals(3, posts)
        watch.start()
        runCurrent()
        assertEquals(4, posts)
        watch.stop()
    }

    @Test fun oneBlockedCallbackCannotAccumulateWakeupsOrOutliveHide() = runTest {
        val pending = mutableListOf<Runnable>()
        val reports = mutableListOf<Long>()
        val watch = InputStallWatchdog(backgroundScope, { pending.add(it) },
            { testScheduler.currentTime }, { reports.add(it) })
        watch.start()
        repeat(40) {
            watch.onInput()
            advanceTimeBy(50)
        }
        assertEquals(1, pending.size)
        assertEquals(listOf(1000L), reports)
        watch.stop()
        pending.single().run()
        advanceTimeBy(60_000)
        assertEquals(1, pending.size)
        assertEquals(1, reports.size)
    }
}
