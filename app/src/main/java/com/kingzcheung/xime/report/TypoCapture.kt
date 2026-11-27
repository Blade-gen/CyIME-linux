package com.kingzcheung.xime.report

/**
 * 「打错的句子」怎么从打字里认出来。纯逻辑，不碰安卓，测试见 TypoCaptureTest。
 *
 * - 删了重打：一段上屏紧接着被整段删掉（和「删掉刚打的词不学习」同一个判断，见 RejectedCommit），
 *   之后同一个输入框里接着上屏的文字就是想打的；停手 [PAUSE_MS]、换输入框、收起键盘时结算。
 *   删掉后什么都没打，或者打的和删的长短差太多（多半是改了主意，不是打错），不算。
 * - 首选不对：上屏的不是打完这串键时的首选，而且有 [PICKED_MIN_HAN] 个汉字以上（单个词选第二个太常见，不记）。
 * - 打不出来：用户自己点「打错了」，由 [stuck] 直接生成，不经过这里的状态。
 *
 * 只认带汉字的上屏。是否在记（开关、无痕、密码框）由调用方判断，这里只管配对。
 */
class TypoCapture(
    private val newId: () -> String,
    private val today: () -> String,
) {
    /** 一次上屏，和它前面那串按键、打完这串键时的候选。 */
    data class Commit(
        val text: String,
        val keys: String,
        val shown: List<String>,
        val method: String,
        val methodName: String,
        val at: Long,
    )

    private var last: Commit? = null
    private var wrong: Commit? = null
    private val right = StringBuilder()
    private var rightKeys = ""
    private var rightPicked = false
    private var rightCommits = 0
    private var lastAt = 0L

    /** 一段文字上屏；返回因此结算出的报告。 */
    @Synchronized
    fun committed(commit: Commit): List<TypoReport> {
        val out = ArrayList<TypoReport>(1)
        expire(commit.at, out)
        val pending = wrong
        if (pending != null) {
            right.append(commit.text)
            rightCommits++
            rightKeys = if (rightCommits == 1) commit.keys else ""
            rightPicked = rightPicked || isPicked(commit)
            lastAt = commit.at
            if (right.length > pending.text.length * 2 + SLACK) finish()?.let(out::add)
        } else if (isPicked(commit) && hanCount(commit.text) >= PICKED_MIN_HAN) {
            out += report(TypoReport.Kind.PICKED, commit, wrongText = commit.shown.first(),
                right = commit.text, from = TypoReport.RightFrom.PICKED, rightKeys = commit.keys)
        }
        last = commit.takeIf { hanCount(it.text) > 0 }
        return out
    }

    /**
     * 刚上屏的一段被整段删掉了（[word] 是 RejectedCommit 交出的那段，去掉了两头标点）。
     * 正在改的时候又把改的那段删了：从改的里面去掉它，接着等。
     */
    @Synchronized
    fun wholeDeleted(word: String, at: Long): List<TypoReport> {
        val out = ArrayList<TypoReport>(1)
        expire(at, out)
        val gone = last
        last = null
        if (gone == null || core(gone.text) != core(word)) return out
        if (wrong != null) {
            val tail = gone.text
            if (right.endsWith(tail)) right.setLength(right.length - tail.length)
            rightCommits = (rightCommits - 1).coerceAtLeast(0)
            rightKeys = ""
            lastAt = at
            return out
        }
        if (hanCount(gone.text) < RETYPED_MIN_HAN) return out
        wrong = gone
        right.setLength(0)
        rightKeys = ""
        rightPicked = false
        rightCommits = 0
        lastAt = at
        return out
    }

    /** 换了输入框、收起键盘：结算正在等的那条。 */
    @Synchronized
    fun ended(): List<TypoReport> {
        last = null
        return if (wrong != null) listOfNotNull(finish()) else emptyList()
    }

    /** 时间过去了（没有新上屏也会调用，如打开「打错的句子」页前）。 */
    @Synchronized
    fun tick(now: Long): List<TypoReport> = ArrayList<TypoReport>(1).also { expire(now, it) }

    /** 「打不出来」：正在打的这串键和候选。没有候选或候选没有汉字时没有可报的。 */
    fun stuck(keys: String, shown: List<String>, method: String, methodName: String): TypoReport? {
        val first = shown.firstOrNull { hanCount(it) > 0 } ?: return null
        return TypoReport(newId(), TypoReport.Kind.STUCK, today(), method, methodName, keys,
            shown.take(TypoReport.MAX_SHOWN), first)
    }

    private fun expire(now: Long, out: MutableList<TypoReport>) {
        if (wrong != null && now - lastAt > PAUSE_MS) finish()?.let(out::add)
    }

    private fun finish(): TypoReport? {
        val w = wrong ?: return null
        val r = core(right.toString())
        val keys = rightKeys
        val picked = rightPicked
        wrong = null
        right.setLength(0)
        rightKeys = ""
        rightPicked = false
        rightCommits = 0
        val wrongCore = core(w.text)
        if (hanCount(r) == 0 || r == wrongCore) return null
        // 长短差太多：多半是换了一句话说，不是把同一句打对。
        if (r.length * 2 < wrongCore.length || r.length > wrongCore.length * 2 + SLACK) return null
        return report(TypoReport.Kind.RETYPED, w, wrongText = wrongCore, right = r,
            from = if (picked) TypoReport.RightFrom.PICKED else TypoReport.RightFrom.RETYPED, rightKeys = keys)
    }

    private fun report(kind: TypoReport.Kind, c: Commit, wrongText: String, right: String,
        from: TypoReport.RightFrom, rightKeys: String) = TypoReport(
        id = newId(), kind = kind, day = today(), method = c.method, methodName = c.methodName,
        keys = c.keys, shown = c.shown.take(TypoReport.MAX_SHOWN), wrong = wrongText,
        right = right, rightFrom = from, rightKeys = rightKeys,
    )

    private fun isPicked(c: Commit): Boolean {
        val first = c.shown.firstOrNull() ?: return false
        return c.keys.isNotEmpty() && core(first) != core(c.text)
    }

    companion object {
        /** 删掉后停手多久算改完。 */
        const val PAUSE_MS = 15_000L
        const val PICKED_MIN_HAN = 4
        const val RETYPED_MIN_HAN = 2
        private const val SLACK = 6

        fun hanCount(text: String): Int =
            text.codePoints().filter { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }.count().toInt()

        /** 去掉两头的空白和标点（按逗号、句号选词时带上的「，」「。」），和 RejectedCommit 一样按码点。 */
        fun core(text: String): String {
            var start = 0
            var end = text.length
            while (start < end && !Character.isLetterOrDigit(text.codePointAt(start)))
                start += Character.charCount(text.codePointAt(start))
            while (end > start && !Character.isLetterOrDigit(text.codePointBefore(end)))
                end -= Character.charCount(text.codePointBefore(end))
            return text.substring(start, end)
        }
    }
}

/**
 * 哪些句子不该留：像电话、卡号、验证码、邮箱、网址的，和太长的（多半是粘贴来的整段）。
 * 在记下来之前就丢掉，页面上也看不到。
 */
object TypoPrivacy {
    const val MAX_CHARS = 60
    private val digitRun = Regex("[0-9０-９]{4,}")
    private val hanNumeralRun = Regex("[零〇一二三四五六七八九幺两壹贰叁肆伍陆柒捌玖]{6,}")
    private val contact = Regex("@|https?:|www\\.|\\.com|\\.cn", RegexOption.IGNORE_CASE)

    fun allowed(text: String): Boolean =
        text.length <= MAX_CHARS && !digitRun.containsMatchIn(text) &&
            !hanNumeralRun.containsMatchIn(text) && !contact.containsMatchIn(text)

    fun allowed(report: TypoReport): Boolean =
        allowed(report.wrong) && allowed(report.right) && report.keys.length <= MAX_CHARS * 6

    /** 候选里有不该留的就不带那一个，其余照留。 */
    fun cleanShown(shown: List<String>): List<String> = shown.filter(::allowed)
}
