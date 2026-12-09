package com.kingzcheung.xime.clipboard.sync

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class LanSyncDiagnosticsTest {
    private val pc = WindowsPeer("pc", "研究室电脑", "https://192.168.2.103:18740", "a".repeat(64), "b".repeat(43))

    @Test fun diagnosesNoWifiAndDifferentSubnets() {
        val noWifi = LanSyncDiagnostics.diagnose(
            SocketTimeoutException("failed to connect to /192.168.2.103 after 4000ms"),
            pc.origin,
            LocalLanInfo(hasWifiOrLan = false, ipv4Addresses = emptyList()),
        )
        assertEquals("手机未连接 Wi-Fi", noWifi.summary)
        assertTrue(noWifi.hint.contains("移动数据"))
        assertTrue(noWifi.suggestWebDav)

        val mismatch = LanSyncDiagnostics.diagnose(
            SocketTimeoutException("failed to connect to /192.168.2.103 after 4000ms"),
            pc.origin,
            LocalLanInfo(hasWifiOrLan = true, ipv4Addresses = listOf("172.18.33.80" to 17)),
        )
        assertEquals("不在同一网段或电脑已换地址", mismatch.summary)
        assertTrue(mismatch.hint.contains("通过网盘同步"))
        assertTrue(mismatch.suggestWebDav)
    }

    @Test fun diagnosesRefusedAndIsolationTimeoutOnSameSubnet() {
        val sameLan = LocalLanInfo(hasWifiOrLan = true, ipv4Addresses = listOf("172.18.33.80" to 17))
        val target = "https://172.18.33.69:18740"

        val refused = LanSyncDiagnostics.diagnose(
            ConnectException("failed to connect to /172.18.33.69 (port 18740): ECONNREFUSED (Connection refused)"),
            target,
            sameLan,
        )
        assertEquals("电脑未响应同步端口", refused.summary)
        assertFalse(refused.suggestWebDav)

        val timeout = LanSyncDiagnostics.diagnose(
            NoRouteToHostException("No route to host"),
            target,
            sameLan,
        )
        assertEquals("连接超时或被网络拦截", timeout.summary)
        assertTrue(timeout.hint.contains("设备隔离"))
        assertTrue(timeout.hint.contains("公用网络"))
        assertTrue(timeout.suggestWebDav)
    }

    @Test fun preservesSslAndTransferFailures() {
        val sameLan = LocalLanInfo(hasWifiOrLan = true, ipv4Addresses = listOf("172.18.33.80" to 17))
        val ssl = LanSyncDiagnostics.diagnose(SSLHandshakeException("电脑证书已变化，请重新配对"), pc.origin, sameLan)
        assertEquals("电脑证书已变化，请重新配对", ssl.summary)
        assertTrue(ssl.hint.contains("重新扫码"))
        assertFalse(ssl.suggestWebDav)

        val transfer = LanSyncDiagnostics.diagnose(WindowsSecureTransport.TransferFailure(401), pc.origin, sameLan)
        assertEquals("电脑已撤销配对，请重新连接", transfer.summary)
        assertFalse(transfer.suggestWebDav)
    }

    @Test fun transportTestConnectionStoresAndClearsDiagnosis() = runBlocking {
        val lan = LocalLanInfo(hasWifiOrLan = true, ipv4Addresses = listOf("172.18.33.80" to 17))
        var succeed = false
        val transport = WindowsSecureTransport(
            exchange = { _, _, _, _, _ ->
                if (!succeed) throw SocketTimeoutException("timeout")
                200 to JSONObject().put("v", 2)
            },
            peer = { pc },
            lanInfo = { lan },
        )

        val error = transport.testConnection()
        assertEquals("不在同一网段或电脑已换地址", error)
        assertNotNull(transport.lastDiagnosis)
        assertTrue(transport.lastDiagnosis!!.suggestWebDav)

        succeed = true
        assertNull(transport.testConnection())
        assertNull(transport.lastDiagnosis)
    }

    @Test fun verificationCodeSenderReportsLanFailureAndHttpRefusalReasons() = runBlocking {
        val lan = LocalLanInfo(hasWifiOrLan = true, ipv4Addresses = listOf("172.18.33.80" to 17))
        var unreachableNotified = 0
        val timeoutSender = VerificationCodeSender(
            exchange = { _, _, _, _, _ -> throw SocketTimeoutException("timeout") },
            now = { 10_000L },
            retryWaits = longArrayOf(0),
            lanInfo = { lan },
            onUnreachable = { unreachableNotified++ },
        )
        val timeoutResult = timeoutSender.deliverDetailed(pc, "123456", 10_000L)
        assertFalse(timeoutResult.delivered)
        assertEquals(1, unreachableNotified)
        assertTrue(timeoutResult.reason.contains("不在同一网段或电脑已换地址"))
        assertTrue(timeoutResult.reason.contains("验证码仅走局域网直连"))

        var calls401 = 0
        val revokedSender = VerificationCodeSender(
            exchange = { _, _, _, _, _ -> calls401++; 401 to null },
            now = { 10_000L },
            retryWaits = longArrayOf(0, 0),
        )
        val revokedResult = revokedSender.deliverDetailed(pc, "123456", 10_000L)
        assertFalse(revokedResult.delivered)
        assertEquals(1, calls401)
        assertEquals("对端已撤销配对，请重新连接", revokedResult.reason)
    }
}
