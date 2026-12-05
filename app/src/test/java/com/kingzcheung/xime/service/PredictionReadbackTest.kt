package com.kingzcheung.xime.service

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock

class PredictionReadbackTest {
    @Test fun onlyTheMatchingCommitReceiptCanIgnoreARepeatedOldRead() = runTest {
        val manager = PredictionManager(mock(), backgroundScope, {})
        manager.replaceCommittedText("明天")
        manager.committedToEditor("开会", "明天")
        assertEquals("明天开会", manager.lastCommittedText)
        assertTrue(manager.matchesCommittedContext("明天", 2, 4))
        assertFalse(manager.matchesCommittedContext("明天", 4, 2))
        manager.committedToEditor("讨论", "明天开会")
        assertFalse(manager.matchesCommittedContext("内容已改", 4, 6))
        manager.committedToEditor("方案", "明天开会讨论")
        assertFalse(manager.matchesCommittedContext("明天开会讨论", 6, 5))
    }

    @Test fun emptyImmediateReadThenOldReceiptPreservesOnlyTheMatchingCommit() = runTest {
        for (empty in listOf(null, "")) {
            val manager = PredictionManager(mock(), backgroundScope, {})
            manager.replaceCommittedText("学校明天")
            manager.committedToEditor("放假", empty)
            assertTrue(manager.matchesCommittedContext("学校明天", 4, 6))
            assertEquals("学校明天放假", manager.lastCommittedText)
            assertFalse(manager.matchesCommittedContext("学校明天", 4, 6))
            manager.committedToEditor("出发", empty)
            assertFalse(manager.matchesCommittedContext("学校明天放假", 6, 5))
        }
    }

    @Test fun deletingOrMovingTheCaretCannotReuseACommitReceipt() = runTest {
        val manager = PredictionManager(mock(), backgroundScope, {})
        manager.committedToEditor("开会", "明天")
        manager.deleteLastChar()
        assertEquals("明天开", manager.lastCommittedText)
        assertFalse(manager.matchesCommittedContext("明天", 2, 4))
        manager.committedToEditor("会", "明天开")
        assertFalse(manager.matchesCommittedContext("明天开", -1, 4))
        assertFalse(manager.matchesCommittedContext("明天开", 3, 4))
    }

    @Test fun repeatedSuffixMayStillBeTheOldSnapshot() = runTest {
        val manager = PredictionManager(mock(), backgroundScope, {})
        manager.replaceCommittedText("哈哈")
        manager.committedToEditor("哈", "哈哈")
        assertEquals("哈哈哈", manager.lastCommittedText)
        assertTrue(manager.matchesCommittedContext("哈哈哈", 2, 3))
        assertFalse(manager.matchesCommittedContext("哈哈", 3, 2))
        manager.committedToEditor("哈", "哈哈哈哈")
        assertEquals("哈哈哈哈", manager.lastCommittedText)
    }

    @Test fun movingWithinTheDraftCannotAppendAtThePreviousPosition() = runTest {
        val manager = PredictionManager(mock(), backgroundScope, {})
        manager.replaceCommittedText("明天出差")
        manager.committedToEditor("开会", "明天")
        assertEquals("明天开会", manager.lastCommittedText)
        assertTrue(manager.matchesCommittedContext("明天", 2, 4))
        assertFalse(manager.matchesCommittedContext("明天出差开会", 4, 6))
    }

    @Test fun recoveredDraftCanSupplyTheMissingPrefixButCannotCrossFields() = runTest {
        val manager = PredictionManager(mock(), backgroundScope, {})
        manager.committedToEditor("开会", "明天")
        assertTrue(manager.matchesCommittedContext("明天开会", 2, 4))
        assertEquals("明天开会", manager.lastCommittedText)
        manager.committedToEditor("讨论", "明天开会")
        manager.clearCommittedText()
        assertFalse(manager.matchesCommittedContext("明天开会", 4, 6))
        manager.committedToEditor("方案", "请".repeat(25))
        assertTrue(manager.matchesCommittedContext("请".repeat(25), 40, 42))
        manager.committedToEditor("方案", "旧稿")
        manager.replaceCommittedText("新稿")
        assertFalse(manager.matchesCommittedContext("旧稿", 2, 4))
    }
}
