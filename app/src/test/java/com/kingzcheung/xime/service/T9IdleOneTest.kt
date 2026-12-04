package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.InputCommandQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class T9IdleOneTest {
    @Test fun digitBackspaceAndRepeatedOneUseTheStateAtTheirOwnTurn() = runBlocking {
        val queue = InputCommandQueue(this, Dispatchers.Default)
        val release = CompletableDeferred<Unit>()
        var digits = ""
        val events = mutableListOf<String>()
        fun one(partial: Boolean = false) = queue.submit {
            if (!commitIdleT9One(partial, { digits.isEmpty() }) { events += it }) events += "分词"
        }
        try {
            queue.submit { release.await(); digits = "2" }
            one()
            queue.submit { digits = "" }
            one()
            one()
            one(partial = true)
            val last = queue.submit { events += "下一键" }
            release.complete(Unit)
            withTimeout(3000) { last.join() }
            assertEquals(listOf("分词", "1", "1", "分词", "下一键"), events)
        } finally { queue.close() }
    }
}
