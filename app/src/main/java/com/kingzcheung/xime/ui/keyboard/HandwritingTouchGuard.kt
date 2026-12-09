package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * 写字时碰到候选栏、画板旁边的键不算按（群友 12-07：「手写太粗糙」「非常容易误触选字」）。
 *
 * 原因：候选栏紧贴画板（半屏手写在画板上面，全屏手写在画板下面），删除键和两个标点键紧贴画板右边。
 * 字顶上的点（宀、亠、冫）、底下的点（灬）、右边的点常常落到这些地方：
 * - 落在候选栏上 = 选了上一个字的候选，还把正在写的这个字整个清掉；
 * - 落在标点、空格键上 = 把写了一半的字马上认出来上屏，再加一个标点；落在删除键上 = 整个字没了。
 *
 * 规则：
 * - 有手指正在画板上写（第二根手指、手掌碰到）时，候选栏和这些键一律不算；
 * - 刚抬笔、板上还有没认完的笔迹时，候选栏按下在抬笔后 [CANDIDATE_MS] 内、键松手在抬笔后 [KEY_MS] 内不算。
 *   数字来自 396 人 23367 条贡献样本：汉字笔画之间的间隔 95.8% 短于 300 ms；
 *   短笔画（点，24dp 以内）从上一笔抬起到这一点抬起 94.3% 短于 400 ms。
 * - 过了这个时间，或者笔迹已经认完、板上空了，候选栏和按键照常。删除键的上滑清空、下滑撤回是手势，不拦。
 */
internal class HandwritingTouchGuard(private val clock: () -> Long) {
    private var writing = false
    private var inkOnPad = false
    private var liftedAt = Long.MIN_VALUE / 2

    fun strokeStarted() {
        writing = true
        inkOnPad = true
        current = this
    }

    fun strokeEnded(hasInk: Boolean) {
        writing = false
        inkOnPad = hasInk
        liftedAt = clock()
    }

    /** 笔迹被清掉、认完收走、擦光：板上空了就不再拦。 */
    fun inkChanged(hasInk: Boolean) {
        if (!hasInk) {
            writing = false
            inkOnPad = false
        }
    }

    fun blocks(windowMs: Long, now: Long = clock()): Boolean =
        writing || (inkOnPad && now - liftedAt in 0 until windowMs)

    fun blocksKey(action: String): Boolean = action !in GESTURES && blocks(KEY_MS)

    companion object {
        const val CANDIDATE_MS = 300L
        const val KEY_MS = 400L
        /** 删除键上滑、下滑：要划一段才出来，不会是写字时的点。 */
        private val GESTURES = setOf("clear_all", "undo_clear")

        /** 最近落笔的那一块（手写板或键盘上手写）；候选栏按下时问它。 */
        @Volatile var current: HandwritingTouchGuard? = null

        fun blocksCandidatesAt(uptimeMillis: Long): Boolean = current?.blocks(CANDIDATE_MS, uptimeMillis) == true
    }
}

/**
 * 候选栏外面包一层：按下那一刻 [HandwritingTouchGuard] 说在写字，这一下（直到抬起）整个吃掉，候选、空隙、滑动都收不到。
 * 只在手写板、键盘上手写开着时挂上；用 Initial 阶段，先于候选自己的点按。
 */
internal fun Modifier.handwritingCandidateGuard(enabled: Boolean): Modifier = if (!enabled) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!HandwritingTouchGuard.blocksCandidatesAt(down.uptimeMillis)) return@awaitEachGesture
        down.consume()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) break
        }
    }
}
