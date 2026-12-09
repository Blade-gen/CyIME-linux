package com.kingzcheung.xime.clipboard

/** Local keyword-based extraction; never treats an arbitrary number as an SMS code. */
object VerificationCodeExtractor {
    private val keywords = Regex(
        "验证码|驗證碼|验证代码|驗證代碼|校验码|校驗碼|核验码|核驗碼|确认码|確認碼|动态码|動態碼|认证码|認證碼|安全码|安全碼|" +
            "登录码|登錄碼|授权码|授權碼|短信码|短信碼|随机码|隨機碼|动态密码|動態密碼|一次性密码|一次性密碼|动态口令|動態口令|" +
            "認証(?:用)?(?:コード|番号)|確認(?:用)?(?:コード|番号)|認証碼|確認码|ワンタイム(?:パスワード|コード)|セキュリティコード|パスコード|" +
            "인증\\s?(?:번호|코드)|확인\\s?(?:번호|코드)|승인\\s?번호|" +
            "\\b(?:verification|confirmation|security|authentication|login|sign[ -]?in|one[ -]?time)\\s+(?:code|password|pin)\\b|" +
            // 单独一个 code（Your code is / WhatsApp code / Use code）：邮编、优惠券这类 code 不算。
            "(?<!zip |postal |promo |promotion |discount |coupon |voucher |gift |referral |invite |invitation |area |country |error |product |tracking |qr |source |dress )\\bcode\\b|" +
            "\\bpass ?code\\b|\\bOTP\\b|\\b2FA\\b",
        RegexOption.IGNORE_CASE,
    )
    /** 4–8 位数字；也认 3+3、4+4 中间一个空格或横线的写法（123-456、123 456），取出来去掉分隔。 */
    private val digits = Regex("(?<![0-9A-Za-z])([0-9]{4}[- ][0-9]{4}|[0-9]{3}[- ][0-9]{3}|[0-9]{4,8})(?![0-9A-Za-z])")
    private val sentenceBoundary = Regex("[。.!?！？;；]")
    /** 紧跟在这些词后面的是卡号、账号、订单号的一段，不是验证码（「尾号1234的卡，验证码5678」）。 */
    private val accountBefore = Regex(
        "(?:尾号|尾號|末尾|末四位|后四位|後四位|卡号|卡號|账号|賬號|帳號|账户|賬戶|帳戶|手机号|手機號|订单号|訂單號|单号|單號|编号|編號|工号|工號|" +
            "ending(?: in| with)?|account|acct|card|order|no\\.?)\\s*(?:为|為|是|is)?\\s*[:：]?\\s*$",
        RegexOption.IGNORE_CASE,
    )

    /** 短信开头或结尾的签名【12306】【95588】是发件方，不是验证码；正文里的「验证码【482913】」照常算。 */
    private fun isSenderSignature(text: String, range: IntRange): Boolean {
        if (text.getOrNull(range.first - 1) != '【' || text.getOrNull(range.last + 1) != '】') return false
        return text.take(range.first - 1).isBlank() || text.drop(range.last + 2).isBlank()
    }

    fun isCode(text: String): Boolean = text.length in 4..8 && text.all { it in '0'..'9' }

    fun extract(source: String): String? {
        if (source.length > 16_384) return null
        val text = source.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")
        val words = keywords.findAll(text).toList()
        if (words.isEmpty()) return null
        val scored = digits.findAll(text).mapNotNull { number ->
            val before = text.take(number.range.first).takeLast(12)
            val after = text.drop(number.range.last + 1).take(12)
            if (Regex("[0-9][-/.:]$").containsMatchIn(before) || accountBefore.containsMatchIn(before) ||
                isSenderSignature(text, number.range) ||
                Regex("^[-/.:][0-9]|^\\s*(?:年|月|日|円|元|秒|分钟|分間|minutes?\\b)", RegexOption.IGNORE_CASE).containsMatchIn(after)
            ) return@mapNotNull null
            val distance = words.mapNotNull { word ->
                val gap = when {
                    number.range.last < word.range.first -> text.substring(number.range.last + 1, word.range.first)
                    word.range.last < number.range.first -> text.substring(word.range.last + 1, number.range.first)
                    else -> ""
                }
                if (gap.length > 48 || sentenceBoundary.containsMatchIn(gap) || digits.containsMatchIn(gap)) null
                else gap.length
            }.minOrNull() ?: return@mapNotNull null
            number.value.filter { it in '0'..'9' } to distance
        }.toList()
        val best = scored.minOfOrNull { it.second } ?: return null
        // Equally plausible distinct codes require a manual choice, never guess.
        return scored.filter { it.second == best }.map { it.first }.distinct().singleOrNull()
    }
}
