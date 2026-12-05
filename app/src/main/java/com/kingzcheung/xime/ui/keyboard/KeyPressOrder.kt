package com.kingzcheung.xime.ui.keyboard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 几根手指交叠时，按键按按下的先后生效。
 *
 * 每个键各管各的手势，抬手时才出字。两只拇指打快了会交叠：按着 n 还没抬，又按了 i 并先抬起，以前出来的是 in；
 * 按着空格没抬就点了下一个字母，字母先进了正在打的拼音；按着删除没抬就点了下一个字母，删掉的是刚打的这个字母。
 * 现在一个键要生效时，比它早按下、还没结算的键先按点按生效，自己再生效。
 *
 * 只排按下的先后，不改每个键自己的判定：早按下的那个键已经不是点按（长按到点了、滑出方向了、拖走了）时不提前生效，
 * 照旧等它自己抬手。只在主线程（手势所在的线程）上用。
 */
internal object KeyPressOrder {
    /** 一次还没结算的按下。[settleNow] 让它现在就按点按生效；已经不是点按、或者已经生效过时什么都不做。 */
    class Press internal constructor(private val settleNow: () -> Unit) {
        internal var ended = false
        internal var swipeScope: CoroutineScope? = null
        internal var invalidated = false
            private set
        private var following: MutableList<() -> Unit>? = null
        private var timeout: Job? = null

        internal fun settle() {
            if (!ended && !invalidated) settleNow()
            releaseFollowing()
        }

        internal fun follow(owner: CoroutineScope, scope: CoroutineScope, tap: () -> Unit) {
            // 先按的手指一直悬着也不能无限等。超时照原来的顺序，让已经抬手的字母先出。
            if (following == null) {
                following = ArrayList(2)
                timeout = owner.launch {
                    delay(MAX_ROLLOVER_MS)
                    // 超时后不让同一根手指继续挡住后面的点按。
                    pending.remove(this@Press)
                    releaseFollowing()
                }
            }
            following?.add { if (scope.isActive) tap() }
        }

        internal fun releaseFollowing(discard: Boolean = false) {
            val taps = following ?: return
            following = null
            timeout?.cancel()
            timeout = null
            if (!discard) taps.forEach { it() }
        }

        internal fun discardRollover() {
            if (following != null) invalidated = true
            releaseFollowing(discard = true)
        }
    }

    private val pending = ArrayList<Press>(4)
    // 只等短暂交叠（两次 60 ms 的事件间隔加一帧），不跟随无障碍长按时长。
    private const val MAX_ROLLOVER_MS = 150L
    /** 开始了还没结束的按下有几个（出没出过字都算），只给按键落点统计用。 */
    private var held = 0

    /** 手指按下：排到最后。这次按下结束时（生效没生效都算）必须调 [end]。 */
    fun begin(settleNow: () -> Unit): Press {
        com.kingzcheung.xime.stats.TouchStats.pressBegan(held)
        held++
        return Press(settleNow).also { pending.add(it) }
    }

    /** 这次按下结束了：出队，之后不会再被结算。 */
    fun end(press: Press) {
        press.releaseFollowing(discard = true)
        if (!press.ended) held--
        press.ended = true
        pending.remove(press)
    }

    /** 两指交叠，先按的字母刚锁定方向、还可能是点按。只让后按且已抬起的字母等它判定。 */
    fun deferLetterTap(press: Press, scope: CoroutineScope, tap: () -> Unit): Boolean {
        if (pending.size != 2 || pending[1] !== press || SpaceCursorShift.ctrlHolder != null) return false
        val older = pending[0]
        val owner = older.swipeScope ?: return false
        if (older.invalidated) return false
        older.follow(owner, scope, tap)
        return true
    }

    fun flushDeferredTaps() {
        pending.firstOrNull()?.releaseFollowing()
    }

    fun discardDeferredTaps() {
        pending.forEach { it.discardRollover() }
    }

    /** [press] 要生效了：它自己出队，比它早按下的先结算（按按下的先后）。之后仍要调 [end]。 */
    fun settleOlderThan(press: Press) {
        val index = pending.indexOf(press)
        if (index < 0) return
        if (index == 0) { pending.removeAt(0); return }
        val older = ArrayList(pending.subList(0, index))
        pending.subList(0, index + 1).clear()
        older.forEach { it.settle() }
    }

    /** 不排队的键（回车、Shift）要生效了：还按着没结算的都先结算。 */
    fun settleAll() {
        if (pending.isEmpty()) return
        val all = ArrayList(pending)
        pending.clear()
        all.forEach { it.settle() }
    }

    /** 没有别的手指按着（出没出过字都算）。按下回调在这一下 [begin] 之前，问的是这一下以外的。 */
    val idle: Boolean get() = held == 0

    /** 还在排队的按下有几个（测试用）。 */
    internal val pendingCount: Int get() = pending.size
}
