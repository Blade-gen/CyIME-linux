package com.kingzcheung.xime.feedback

/**
 * 「问题反馈」录日志时，每一行写进录制文件前先过这里，保证录下来的没有用户打的字。
 *
 * - 调试级（V/D/I）以前只在开发版写，没按公开版审过，可能把候选、编码带进来：
 *   [verbose] 把所有非 ASCII 的文字（汉字、假名、韩文、带音调字母、表情）换成「〔N字〕」，
 *   引号里的内容换成「〔N〕」，再做 [contact]。
 * - 警告、错误（W/E）公开版一直在写、日志查看器能分享，只做 [contact]。
 * - [contact]：9 位以上连着的数字（电话、卡号、身份证）、邮箱、网址。
 *
 * 接收端（feedback_report.py）按同样的规则再过一遍。规则改了两边一起改，测试用同一组例子。
 */
object LogRedactor {
    private val QUOTED = Regex("""'([^'\n]+)'|"([^"\n]+)"""")
    private val LONG_DIGITS = Regex("""(?<![0-9A-Za-z_])[0-9]{9,}(?![0-9A-Za-z_])""")
    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+""")
    private val URL = Regex("""(?i)\b(https?://|www\.)[^\s'"]+""")
    private val MARK = Regex("""[0-9]{1,5}(字|位数)?|网址|邮箱""")

    /** 按级别处理一行日志的正文（不含时间、标签）。 */
    fun line(level: Char, message: String): String =
        if (level == 'W' || level == 'E' || level == 'F') contact(message) else verbose(message)

    fun verbose(message: String): String {
        val noText = foreignText(message)
        val noQuotes = QUOTED.replace(noText) { m ->
            val inner = m.groupValues[1].ifEmpty { m.groupValues[2] }
            val q = if (m.value.startsWith("'")) "'" else "\""
            if (inner.startsWith("〔") && inner.endsWith("〕")) m.value else "$q〔${inner.codePointCount(0, inner.length)}〕$q"
        }
        return contact(noQuotes)
    }

    fun contact(message: String): String {
        var out = URL.replace(message, "〔网址〕")
        out = EMAIL.replace(out, "〔邮箱〕")
        return LONG_DIGITS.replace(out) { "〔${it.value.length}位数〕" }
    }

    /** 非 ASCII 的字母、数字、表情连成一段换成「〔N字〕」；中文标点、箭头、方框线留着。 */
    internal fun foreignText(message: String): String {
        if (message.all { it.code < 0x80 }) return message
        val out = StringBuilder(message.length)
        var run = 0
        var i = 0
        while (i < message.length) {
            // 已经换过的「〔3字〕」原样留着：接收端再过一遍时结果不变。
            val close = if (message[i] == '〔') message.indexOf('〕', i) else -1
            if (close in (i + 1)..(i + 8) && MARK.matches(message.substring(i + 1, close))) {
                if (run > 0) { out.append("〔").append(run).append("字〕"); run = 0 }
                out.append(message, i, close + 1)
                i = close + 1
                continue
            }
            val cp = message.codePointAt(i)
            if (cp >= 0x80 && isText(cp)) {
                run++
            } else {
                if (run > 0) { out.append("〔").append(run).append("字〕"); run = 0 }
                out.appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }
        if (run > 0) out.append("〔").append(run).append("字〕")
        return out.toString()
    }

    private fun isText(cp: Int): Boolean {
        if (cp == 0x3007) return true // 〇
        return when (Character.getType(cp).toByte()) {
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
            Character.MODIFIER_LETTER, Character.OTHER_LETTER, Character.LETTER_NUMBER,
            Character.DECIMAL_DIGIT_NUMBER, Character.OTHER_NUMBER, Character.OTHER_SYMBOL,
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK,
            Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> true
            else -> false
        }
    }
}
