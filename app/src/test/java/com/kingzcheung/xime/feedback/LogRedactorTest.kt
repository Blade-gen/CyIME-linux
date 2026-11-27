package com.kingzcheung.xime.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 和接收端 test_feedback_report.py 用同一组例子：两边规则一样。 */
class LogRedactorTest {
    @Test fun chineseAndQuotedTextAreReplacedInVerboseLines() {
        assertEquals("PinCandidate: text='〔4字〕' pinned=true", LogRedactor.verbose("PinCandidate: text='班味十足' pinned=true"))
        assertEquals("commit 〔5字〕 len=5", LogRedactor.verbose("commit 周末去打球 len=5"))
        assertEquals("pending='〔5〕'", LogRedactor.verbose("pending='hello'"))
        assertEquals("kana 〔3字〕 hangul 〔2字〕 emoji 〔1字〕", LogRedactor.verbose("kana かなカ hangul 한국 emoji 😀"))
    }

    @Test fun punctuationAndAsciiStay() {
        val line = "start app=com.tencent.mm inputType=0x1 imeOptions=0x6 rss 512 MB → 300（主）"
        assertEquals("start app=com.tencent.mm inputType=0x1 imeOptions=0x6 rss 512 MB → 300（〔1字〕）", LogRedactor.verbose(line))
    }

    @Test fun contactLikeTextIsReplacedAtEveryLevel() {
        assertEquals("call 〔11位数〕 now", LogRedactor.line('W', "call 13812345678 now"))
        assertEquals("mail 〔邮箱〕 site 〔网址〕", LogRedactor.line('E', "mail a.b@example.com site https://x.cn/p?q=1"))
        assertEquals("size=12345678 hash=a123456789b", LogRedactor.line('W', "size=12345678 hash=a123456789b"))
    }

    @Test fun warningsKeepTheirChineseButVerboseLinesDoNot() {
        assertEquals("插件未声明同步协议，拒绝启动", LogRedactor.line('W', "插件未声明同步协议，拒绝启动"))
        assertEquals("〔9字〕，〔4字〕", LogRedactor.line('I', "插件未声明同步协议，拒绝启动"))
    }

    @Test fun redactingTwiceChangesNothing() {
        val once = LogRedactor.verbose("text='你好' 中文 13812345678 a@b.cn")
        assertEquals("text='〔2字〕' 〔2字〕 〔11位数〕 〔邮箱〕", once)
        assertEquals(once, LogRedactor.verbose(once))
        assertFalse(once.contains("你好"))
    }
}
