package com.kingzcheung.xime.ui.keyboard

import kotlin.math.abs

/** 「键盘面板滑动光标」横着滑过这么远才开始移光标（dp）；键盘上和空格上同一个距离。 */
internal const val KEYBOARD_SWIPE_CURSOR_START_DP = 60f

/** 这一下算横着滑：横向位移超过竖向的 4 倍（斜着划、上下划角标不算）。 */
internal fun keyboardSwipeHorizontal(dx: Float, dy: Float): Boolean = abs(dx) > abs(dy) * 4f

/** 「键盘面板滑动光标」从按下处横着滑过 [startPx] 就开始移光标。 */
internal fun keyboardSwipeCursorStarts(dx: Float, dy: Float, startPx: Float): Boolean =
    keyboardSwipeHorizontal(dx, dy) && abs(dx) > startPx

/**
 * 「键盘面板滑动光标」跟哪根手指（用户 11-22：一指按住 Shift，另一指在键盘上滑，要能选中文字）。
 *
 * 以前只跟第一根按下的手指：按住 Shift 时第一根就是 Shift 那根，而 Shift 一按下就打开屏蔽标记，整次手势都不移光标。
 * 现在：按下时让键打开屏蔽标记的那根（Shift 自己、语言键）不跟；还没开始移光标时，新按下的手指接替跟踪；
 * 屏蔽标记早就开着（Shift 一直按着）时再按下的手指照常跟。已经在移光标时不换手指、不被后来按下的 Shift 打断，
 * 这样滑到一半再按住 Shift 也能从这里开始选中（同长按空格移光标）。
 */
internal class KeyboardSwipeFingers<Id : Any> {
    /** 现在跟着的手指；null 时这次触摸不移光标，等下一根按下的手指。 */
    var tracked: Id? = null
        private set
    private var suppressed = false

    /**
     * 每个触摸事件调一次（键先处理完这次事件，屏蔽标记已是最新的）。
     * [downs]：这次新按下的手指；[suppress]：屏蔽标记；[active]：跟着的手指已经在移光标。
     */
    fun onEvent(downs: List<Id>, suppress: Boolean, active: Boolean) {
        val rose = suppress && !suppressed
        suppressed = suppress
        if (active) return
        if (rose) {
            // 这次按下的手指落在 Shift、语言键上，或者别的手指的键这时才打开屏蔽（语言键按满出菜单）：
            // 同原来，没开始移的都停下，这次按下的也不跟。
            tracked = null
            return
        }
        downs.lastOrNull()?.let { tracked = it }
    }

    /** 跟着的手指抬起了，或被键接走了（事件已被消费）。 */
    fun release(id: Id) {
        if (tracked == id) tracked = null
    }
}
