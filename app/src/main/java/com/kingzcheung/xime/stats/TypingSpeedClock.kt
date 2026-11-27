package com.kingzcheung.xime.stats

/**
 * 打字速度的计时和计字（11-27 他：群友一天平均 255 字/分、最快 570，普通人手机上不可能）。
 *
 * 以前只看「两次上屏」的间隔，间隔超过 8 秒的那次上屏整个不算：慢慢拼一整句的时间和字都丢了，
 * 留下的多是联想、标点、表情、短语这种一点就上屏好几个字的，速度就高得离谱。
 *
 * 现在：
 * - 按键、点候选、上屏都算「在打字」，相邻两下相隔不超过 [gapMs] 的时间算打字时间；停下来想事情的时间不算。
 * - 只有打出来的字进速度（[speedChars]）：语音、粘贴不算；屏幕键盘按一下最多算两个字，
 *   点一下出一长串的（联想、表情、短语）多出来的字不算，这段时间照样计，速度只会算低不会算高。
 * - 最快纪录要一段里打满 [MIN_BURST_MS] 打字时间、至少 [MIN_BURST_CHARS] 个字，几秒钟的快手不算；
 *   一段到键盘收起或停下 [BURST_BREAK_MS] 为止，中间停顿的时间不计。
 *
 * 纯 Kotlin，时间由调用方传进来（SystemClock.elapsedRealtime），电脑上能测。
 */
internal class TypingSpeedClock(private val gapMs: Long = GAP_MS) {
    private var lastAt = 0L
    /** 上次算进速度的上屏之后攒下的打字时间，下一次打出字的上屏时一起记。 */
    private var pendingMs = 0L
    private var burstMs = 0L
    private var burstChars = 0L
    /** 最快纪录（字/分）。 */
    var best = 0L

    /**
     * 按键、点候选：这一下离上一下不超过 [gapMs] 就把这段算进打字时间，超过的不算。
     * 停过 [BURST_BREAK_MS] 以上（或键盘收起）最快纪录那一段才到此为止：聊天时一句一停，停的时间不计，几句连起来算一段。
     * 返回是不是接着在打。
     */
    fun touch(now: Long): Boolean {
        val gap = now - lastAt
        val going = lastAt > 0 && gap in 0..gapMs
        if (going) pendingMs += gap
        else if (lastAt <= 0 || gap !in 0..BURST_BREAK_MS) finishBurst()
        lastAt = now
        return going
    }

    /** 一次上屏记进速度的打字时间和字数。 */
    data class Span(val ms: Long, val chars: Long)

    /**
     * 一次上屏，[chars] 是这次可以算进速度的字数（见 [speedChars]）。
     * [chars] 为 0 时什么都不记，攒下的时间留给下一次打出字的上屏。
     * 停顿后没有按键、上来就上屏的（实体键盘停一会儿再打的第一下）不知道打了多久，字也不算，免得有字没时间把速度算高。
     * [inBest] 为 false（英文按字母算的）时只返回这次的时间和字数，不进最快纪录。
     */
    fun commit(now: Long, chars: Long, inBest: Boolean = true): Span {
        val going = touch(now)
        if (chars <= 0) return NONE
        if (!going && pendingMs == 0L) return NONE
        val ms = pendingMs
        pendingMs = 0
        if (inBest) { burstMs += ms; burstChars += chars }
        return Span(ms, chars)
    }

    /** 键盘收起：这一段结束。 */
    fun stop() {
        finishBurst()
        lastAt = 0
        pendingMs = 0
    }

    /** 包括正在打的这一段在内的最快纪录（统计页不用等键盘收起）。 */
    fun bestIncludingCurrent(): Long = maxOf(best, burstSpeed() ?: 0)

    /** 一段的速度；不到 1 分钟、30 个字，或者快过 [MAX_SPEED]（不是人打得出来的，多半有整段上屏漏进来）都不算。 */
    private fun burstSpeed(): Long? =
        if (burstMs >= MIN_BURST_MS && burstChars >= MIN_BURST_CHARS)
            TypingStatsData.speedOf(burstChars, burstMs)?.takeIf { it <= MAX_SPEED } else null

    private fun finishBurst() {
        burstSpeed()?.let { if (it > best) best = it }
        burstMs = 0; burstChars = 0
    }

    companion object {
        /** 两下之间停这么久算没在打字。 */
        const val GAP_MS = 5_000L
        const val MIN_BURST_MS = 60_000L
        /** 停这么久算这一段打完了（最快纪录按段算）。 */
        const val BURST_BREAK_MS = 120_000L
        const val MIN_BURST_CHARS = 30L
        private val NONE = Span(0, 0)
        /** 屏幕键盘上按一下最多算两个字：简拼、整句够用；按两个键出一长串的短语不算进速度。 */
        const val MAX_CHARS_PER_PRESS = 2L
        /** 最快纪录的上限（字/分）：手机上打中文到不了这么快，超过的那一段不当纪录。 */
        const val MAX_SPEED = 300L
        /** 屏幕键盘：一次上屏超过「按键数 × 4 + 4」个字算整段上屏（联想一下出四字成语、整句、短语都还在里面）。 */
        const val BULK_PER_PRESS = 4L
        const val BULK_FREE = 4L
        /** 没有屏幕按键可数的（实体键盘、手写，手写的笔画不算按键）：一次上屏超过这么多字算整段上屏。 */
        const val BULK_NO_PRESS = 50L

        /**
         * 这次上屏是不是整段上屏（插件、翻译、短语、分词面板之类一下出一大段的），这种不进字数也不进速度，单独记。
         * 粘贴、语音另算，不经过这里。
         */
        fun isBulk(chars: Long, source: TypingStatsData.Source, softKeyboard: Boolean, presses: Long): Boolean =
            if (softKeyboard && source != TypingStatsData.Source.HANDWRITING) chars > presses.coerceAtLeast(0) * BULK_PER_PRESS + BULK_FREE
            else chars > BULK_NO_PRESS

        /**
         * 这次上屏有几个字算进速度。[presses] 是这次上屏前按的键（不含删除键）加点候选的次数。
         * 手写、实体键盘没有屏幕按键可数，字都算。
         */
        fun speedChars(chars: Long, source: TypingStatsData.Source, isPaste: Boolean, softKeyboard: Boolean, presses: Long): Long =
            when {
                isPaste || source == TypingStatsData.Source.VOICE -> 0
                source == TypingStatsData.Source.HANDWRITING || !softKeyboard -> chars
                else -> minOf(chars, presses.coerceAtLeast(0) * MAX_CHARS_PER_PRESS)
            }
    }
}
