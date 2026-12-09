package com.kingzcheung.xime.clipboard

import org.junit.Assert.*
import org.junit.Test

class VerificationCodeExtractorTest {
    @Test fun recognizesKeywordsBeforeAndAfterAllSupportedLengths() {
        for (code in listOf("0123", "012345", "0123456", "01234567")) {
            for (word in listOf("验证码", "确认码", "認証コード", "確認コード", "認証番号", "OTP", "verification code", "ワンタイムパスワード")) {
                assertEquals("$word $code", code, VerificationCodeExtractor.extract("$word: $code"))
                assertEquals("$code $word", code, VerificationCodeExtractor.extract("$code はあなたの $word"))
            }
        }
    }
    @Test fun acceptsFullWidthDigitsAndLeadingZero() {
        assertEquals("012345", VerificationCodeExtractor.extract("確認コードは０１２３４５です。"))
        assertEquals("012345", VerificationCodeExtractor.extract("確認コード（6桁）は012345です。"))
    }
    @Test fun ignoresUnrelatedNumbersAndRequiresKeyword() {
        assertNull(VerificationCodeExtractor.extract("订单123456，金额8888，电话13812345678"))
        assertEquals("123456", VerificationCodeExtractor.extract("客服4001234567，验证码123456，5分钟内有效。"))
        assertNull(VerificationCodeExtractor.extract("验证码123456789"))
        assertNull(VerificationCodeExtractor.extract("验证码A123456B"))
        assertNull(VerificationCodeExtractor.extract("验证码。订单123456"))
        assertNull(VerificationCodeExtractor.extract("123456"))
        assertEquals("123456", VerificationCodeExtractor.extract("認証コード\n123456"))
        assertNull(VerificationCodeExtractor.extract("验证码有效期2026年10月1日"))
        assertNull(VerificationCodeExtractor.extract("确认码请咨询电话03-1234-5678"))
    }
    @Test fun recognizesMoreWordingsSeenInRealMessages() {
        // 12-08「自动提取验证码不太稳定」：这些常见写法以前一个都认不出来。
        assertEquals("482913", VerificationCodeExtractor.extract("【某银行】您的动态密码为482913，5分钟内有效，请勿泄露。"))
        assertEquals("482913", VerificationCodeExtractor.extract("您的一次性密碼是 482913"))
        assertEquals("7731", VerificationCodeExtractor.extract("登录码：7731（10分钟内有效）"))
        assertEquals("482913", VerificationCodeExtractor.extract("動態口令 482913"))
        assertEquals("482913", VerificationCodeExtractor.extract("[네이버] 인증번호 [482913]을 입력해주세요."))
        assertEquals("48291", VerificationCodeExtractor.extract("Telegram code: 48291\n\nDo not give this code to anyone"))
        assertEquals("482913", VerificationCodeExtractor.extract("Your code is 482913"))
        assertEquals("482913", VerificationCodeExtractor.extract("Use 482913 as your sign-in code"))
        assertEquals("482913", VerificationCodeExtractor.extract("Your passcode: 482913"))
        assertEquals("482913", VerificationCodeExtractor.extract("認証用コード：482913"))
    }
    @Test fun joinsCodesWrittenInTwoGroups() {
        assertEquals("482913", VerificationCodeExtractor.extract("Your WhatsApp code: 482-913"))
        assertEquals("482913", VerificationCodeExtractor.extract("验证码 482 913，请勿告诉他人"))
        assertEquals("48291374", VerificationCodeExtractor.extract("verification code 4829-1374"))
        // 电话、日期里的一段照旧不算。
        assertNull(VerificationCodeExtractor.extract("确认码请咨询电话03-1234-5678"))
        assertNull(VerificationCodeExtractor.extract("验证码有效期至2026-10-01"))
    }
    @Test fun skipsCardAndAccountNumbersNextToTheCode() {
        assertEquals("5678", VerificationCodeExtractor.extract("【某银行】尾号1234验证码5678"))
        assertEquals("482913", VerificationCodeExtractor.extract("您尾号为 1234 的卡正在支付，验证码482913"))
        assertEquals("482913", VerificationCodeExtractor.extract("订单号 77881234 的验证码：482913"))
        assertEquals("482913", VerificationCodeExtractor.extract("Card ending in 1234: your verification code is 482913"))
    }
    @Test fun senderSignatureIsNotTheCode() {
        // 以前「【12306】」和验证码离关键词一样近，两个都像，就一个都不给。
        assertEquals("472910", VerificationCodeExtractor.extract("【12306】验证码：472910。如非本人操作请忽略"))
        assertEquals("472910", VerificationCodeExtractor.extract("验证码：472910。如非本人操作请忽略【95588】"))
        assertEquals("482913", VerificationCodeExtractor.extract("【某服务】验证码【482913】，5分钟内有效"))
    }
    @Test fun codeThatIsNotAVerificationCodeIsIgnored() {
        assertNull(VerificationCodeExtractor.extract("Use promo code 2026 at checkout"))
        assertNull(VerificationCodeExtractor.extract("ZIP code 94103"))
        assertNull(VerificationCodeExtractor.extract("Your discount code 5521 expires soon"))
    }
    @Test fun doesNotGuessBetweenEquallyPlausibleCodes() {
        assertNull(VerificationCodeExtractor.extract("验证码:1234，确认码:5678"))
    }
}
