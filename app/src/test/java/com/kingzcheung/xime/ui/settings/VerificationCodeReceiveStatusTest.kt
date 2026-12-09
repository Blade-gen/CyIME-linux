package com.kingzcheung.xime.ui.settings

import com.kingzcheung.xime.clipboard.SmsCodeInbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设置页告诉用户短信到没到 CyIME：收不到时提示系统的验证码保护（12-08「不太稳定」）。 */
class VerificationCodeReceiveStatusTest {
    private val fmt: (Long) -> String = { "T$it" }

    @Test fun offShowsNothing() {
        assertTrue(verificationCodeReceiveStatus(false, SmsCodeInbox.Status(5, 5), fmt).isEmpty())
    }

    @Test fun neverReceivedPointsAtSystemProtection() {
        assertEquals(listOf(SMS_NOT_RECEIVED, SMS_BLOCKED_HINT), verificationCodeReceiveStatus(true, SmsCodeInbox.Status(0, 0), fmt))
    }

    @Test fun lastSmsSaysWhetherACodeWasRecognized() {
        assertEquals(listOf("最近收到短信：T9，认出了验证码"), verificationCodeReceiveStatus(true, SmsCodeInbox.Status(9, 9), fmt))
        assertEquals(listOf("最近收到短信：T9，里面没认出验证码"), verificationCodeReceiveStatus(true, SmsCodeInbox.Status(9, 0), fmt))
        assertEquals(listOf("最近收到短信：T9，里面没认出验证码", "最近认出验证码：T4"),
            verificationCodeReceiveStatus(true, SmsCodeInbox.Status(9, 4), fmt))
    }

    @Test fun sendStatusShowsDeliveryResultOrReason() {
        val relay = com.kingzcheung.xime.clipboard.sync.VerificationCodeRelay.DeliveryStatus(9, false, "不在同一网段")
        assertTrue(verificationCodeSendStatus(false, true, true, relay, fmt).isEmpty())
        assertTrue(verificationCodeSendStatus(true, false, true, relay, fmt).isEmpty())
        assertTrue(verificationCodeSendStatus(true, true, false, relay, fmt).isEmpty())
        assertEquals(
            listOf("开启后还没有发送过验证码（仅通过局域网直连发送，不经网盘）。"),
            verificationCodeSendStatus(true, true, true, com.kingzcheung.xime.clipboard.sync.VerificationCodeRelay.DeliveryStatus(), fmt),
        )
        assertEquals(
            listOf("最近发送验证码：T9，已发到其他设备"),
            verificationCodeSendStatus(true, true, true, com.kingzcheung.xime.clipboard.sync.VerificationCodeRelay.DeliveryStatus(9, true), fmt),
        )
        assertEquals(
            listOf("最近发送验证码失败（T9）：不在同一网段"),
            verificationCodeSendStatus(true, true, true, relay, fmt),
        )
    }
}
