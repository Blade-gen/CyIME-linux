package com.kingzcheung.xime.speech

import java.util.concurrent.Future
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * 逐字打出：识别器一次给出好几个新字时（Paraformer 每 0.6 s 一块，平均 3 个字），第一个字马上出，后面的字隔
 * [minStepMs]..[maxStepMs] 一个一个补出，整批最后一个字最多比一下子全出晚 [maxExtraMs]；积压更多时，
 * 多出来的字和第一个字一起出（宁可一次多出几个，也不让字落在嘴后面）。
 * 只改显示的节奏，不改文字：每次显示的都是目标文字的前缀，目标一到很快追上。
 *
 * - 新目标是已显示文字往后接：只把多出来的字排队打出。
 * - 新目标改了已显示的字（停顿校正）：先退回到相同的前缀，再按同样的节奏接着出。
 * - 一个「字」：汉字等一个字符；英文和数字一整个词；紧跟着的标点随前一个字一起出。
 * - [cancel] 之后不再显示任何东西（结束、出错、取消时由调用方先调它，再自己给最终文字）。
 *
 * 2026-11-30：公开集 90 段 Paraformer 一次新增 1 字的比例 9 %；旧做法「每字 ≤120 ms、
 * 排满 0.6 s」会让 5 个字的最后一个多等 480 ms，改成首字立刻出、每字 30–80 ms、整批多等不超过 200 ms。
 */
internal class SpeechPacer(
    /** 过 delayMs 毫秒后跑 task（测试里换成假时钟）。 */
    private val schedule: (Long, Runnable) -> Future<*>,
    private val emit: (String) -> Unit,
    private val minStepMs: Long = 30,
    private val maxStepMs: Long = 80,
    private val maxExtraMs: Long = 200,
) {
    private val lock = Any()
    private var target = ""
    private var shown = ""
    private var cancelled = false
    private var tick: Future<*>? = null
    private var stepMs = maxStepMs

    /** 识别器的新文字（整串）。 */
    fun offer(text: String) = synchronized(lock) {
        if (cancelled || text == target) return
        target = text
        val keep = commonPrefix(shown, text)
        if (keep < shown.length) shown = text.substring(0, keep)
        val pending = units(text, shown.length)
        if (pending == 0) { if (shown != text) { shown = text; emit(shown) }; return }
        tick?.cancel(false); tick = null
        stepMs = if (pending <= 1) maxStepMs else (maxExtraMs / (pending - 1)).coerceIn(minStepMs, maxStepMs)
        // 第一下：一个字，加上排不进 maxExtraMs 的积压。
        val later = minOf(pending - 1, (maxExtraMs / stepMs).toInt())
        var n = pending - later
        var end = shown.length
        while (n-- > 0) end = nextUnitEnd(text, end)
        shown = text.substring(0, end)
        emit(shown)
        if (shown != target) tick = schedule(stepMs, Runnable { synchronized(lock) { step() } })
    }

    /** 不再显示任何东西；返回最后要显示的目标文字。 */
    fun cancel(): String = synchronized(lock) {
        cancelled = true
        tick?.cancel(false); tick = null
        target
    }

    /** 现在屏幕上显示的文字。 */
    fun shownText(): String = synchronized(lock) { shown }

    private fun step() {
        tick = null
        if (cancelled || shown == target) return
        val next = nextUnitEnd(target, shown.length)
        shown = target.substring(0, next)
        emit(shown)
        if (shown != target) tick = schedule(stepMs, Runnable { synchronized(lock) { step() } })
    }

    constructor(scheduler: ScheduledExecutorService, emit: (String) -> Unit) :
        this({ delay, task -> scheduler.schedule(task, delay, TimeUnit.MILLISECONDS) }, emit)

    companion object {
        private fun commonPrefix(a: String, b: String): Int {
            var n = 0
            while (n < a.length && n < b.length && a[n] == b[n]) n++
            // 不停在代理对中间。
            if (n > 0 && n < b.length && Character.isLowSurrogate(b[n])) n--
            return n
        }

        private fun latin(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '\'' || c in '０'..'９'

        private fun isGap(c: Char) = !c.isLetterOrDigit()

        /** [from] 之后下一个字（连同紧跟的标点、空格）结束的位置。 */
        internal fun nextUnitEnd(text: String, from: Int): Int {
            var i = from
            // 前面挂着的标点空格（改写后退回的位置可能在它们前面）一起出。
            while (i < text.length && isGap(text[i])) i++
            if (i >= text.length) return text.length
            if (latin(text[i])) {
                // 小数、千分位（3.5、1,200）连着数字算一个。
                while (i < text.length && (latin(text[i]) ||
                    text[i] in ".,:" && i + 1 < text.length && text[i + 1].isDigit() && text[i - 1].isDigit())) i++
            }
            else i += Character.charCount(text.codePointAt(i))
            while (i < text.length && isGap(text[i]) && text[i] != ' ') i++
            return i
        }

        /** [from] 之后还有几个字要出。 */
        internal fun units(text: String, from: Int): Int {
            var n = 0; var i = from
            while (i < text.length) {
                val end = nextUnitEnd(text, i)
                if (end == i) break
                if ((i until end).any { !isGap(text[it]) }) n++
                i = end
            }
            return n
        }
    }
}
