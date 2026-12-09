package com.kingzcheung.xime.clipboard.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * 12-08 平板/手机剪贴板同步不了：本机接收端口没了，界面还显示已连接。等连接的循环一出错就退出、
 * 不告诉任何人，之后再也不重开。这里锁住新规矩：偶发的失败接着等，真停了要报出来让上层重开。
 */
class AcceptLoopTest {
    @Test fun aSingleFailureKeepsListening() = runBlocking {
        val script = ArrayDeque(listOf<() -> Int>({ throw IOException("Too many open files") }, { 1 }, { 2 }))
        val served = mutableListOf<Int>()
        val errors = mutableListOf<Exception>()
        val job = launch {
            acceptLoop(accept = { script.removeFirstOrNull()?.invoke() ?: throw IOException("done") },
                closed = { false }, onClient = { served += it }, onError = { errors += it },
                maxFailures = 100, retryDelayMs = 1)
        }
        withTimeout(2_000) { while (served.size < 2) delay(5) }
        job.cancelAndJoin()
        assertEquals(listOf(1, 2), served)
        assertTrue(errors.first().message!!.contains("open files"))
    }

    @Test fun repeatedFailuresEndTheLoopSoTheCallerReopens() = runBlocking {
        var calls = 0
        val ended = acceptLoop<Int>(accept = { calls++; throw IOException("EINVAL") }, closed = { false },
            onClient = {}, maxFailures = 3, retryDelayMs = 1)
        assertTrue(ended)
        assertEquals(3, calls)
    }

    @Test fun aSocketClosedByAnyoneElseEndsTheLoop() = runBlocking {
        val server = ServerSocket()
        server.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        val result = async(Dispatchers.IO) {
            acceptLoop(accept = { server.accept() }, closed = { server.isClosed }, onClient = { it.close() })
        }
        // A real connection is served first, then the socket goes away underneath the loop.
        Socket().use { it.connect(server.localSocketAddress, 1_000) }
        delay(50)
        server.close()
        assertTrue(withTimeout(2_000) { result.await() })
    }

    @Test fun cancellingIsNotReportedAsAFailure() = runBlocking {
        var ended: Boolean? = null
        val job = launch(Dispatchers.IO) {
            ended = acceptLoop<Int>(accept = { Thread.sleep(20); throw IOException("closed by stop()") },
                closed = { false }, onClient = {}, maxFailures = 1_000, retryDelayMs = 1)
        }
        delay(60)
        job.cancelAndJoin()
        assertFalse(ended == true)
    }
}
