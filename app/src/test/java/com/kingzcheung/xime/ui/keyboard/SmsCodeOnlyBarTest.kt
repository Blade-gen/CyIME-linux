package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 手写页、语音常驻时候选栏只出刚到的短信验证码，别的复制内容不出（12-08）。 */
class SmsCodeOnlyBarTest {
    @Test fun keepsOnlyTheSmsCode() {
        val display = CandidateBarState.ClipboardDisplay(candidates = listOf("482913", "刚复制的一段话"), smsVerificationCode = "482913",
            extractedCount = 1)
        assertEquals(CandidateBarState.ClipboardDisplay(candidates = listOf("482913"), smsVerificationCode = "482913"),
            CandidateBarState.smsCodeOnly(display))
    }

    @Test fun copiedTextAloneLeavesTheBarEmpty() {
        val display = CandidateBarState.ClipboardDisplay(candidates = listOf("刚复制的一段话"))
        assertEquals(CandidateBarState.Idle, CandidateBarState.smsCodeOnly(display))
    }
}
