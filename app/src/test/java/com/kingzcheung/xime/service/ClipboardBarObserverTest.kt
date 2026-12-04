package com.kingzcheung.xime.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipboardBarObserverTest {
    @Test fun hiddenCopiesDoNotTouchCandidatesAndReshowReplaysOnlyTheLatest() = runTest {
        val source = MutableStateFlow("first")
        val seen = mutableListOf<String>()
        val observer = ClipboardBarObserver(backgroundScope) { source.collect { seen += it } }
        observer.update(windowShown = false, editorReady = true)
        observer.update(windowShown = true, editorReady = false)
        runCurrent()
        assertEquals(0, source.subscriptionCount.value)
        observer.update(true, true)
        runCurrent()
        repeat(30) { observer.update(true, true) }
        runCurrent()
        assertEquals(listOf("first"), seen)
        assertEquals(1, source.subscriptionCount.value)
        source.value = "queued just before hide"
        observer.stop()
        runCurrent()
        assertEquals(0, source.subscriptionCount.value)
        source.value = "hidden"
        runCurrent()
        assertEquals(listOf("first"), seen)
        source.value = "latest"
        observer.update(true, true)
        runCurrent()
        assertEquals(listOf("first", "latest"), seen)
        observer.update(windowShown = true, editorReady = false)
        runCurrent()
        assertEquals(0, source.subscriptionCount.value)
    }
}
