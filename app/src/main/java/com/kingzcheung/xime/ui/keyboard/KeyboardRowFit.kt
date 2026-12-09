package com.kingzcheung.xime.ui.keyboard

import kotlin.math.roundToInt

/**
 * 键盘行高跟着键面上有没有角标走（他 12-07，代替原来的「行距可调」，不加设置项）：
 * 现在的默认高度是按带上下角标的键排的；角标和双拼键位提示都关着时，键帽里只有一个字母，
 * 没调过高度的竖屏键盘把按键那几行收矮，比例参照微信键盘。角标一打开就回到现在的高度。
 *
 * 只改「没调过」时的默认高度：拖过边框、存过高度的照用户的；横屏默认高度本来就卡在下限附近（键帽约 5mm），不收。
 * 候选栏/工具栏那一条不收，只收下面的按键行；所有布局共用一个高度，切布局不跳。
 */
internal object KeyboardRowFit {
    /**
     * 没有角标时按键行的高度占现在默认按键行高度的比例。
     * 来源：微信输入法 26 键（无角标）竖屏按键区高 ÷ CyIME 默认按键区高，同一台设备、同一显示大小下截图量；
     * 量法和结果写在 /mnt/project-files/decided-1207/README.md。量到之前先用 0.88（键帽高宽比约 1.43 → 1.25）。
     */
    const val NO_HINT_ROW_FACTOR = 0.88f

    /** 收矮后也不低于这个高度（dp，含候选栏），和默认高度的下限一致。 */
    const val MIN_DEFAULT_HEIGHT_DP = FLOATING_RESIZE_MIN_HEIGHT_DP

    /**
     * 竖屏没调过时的键盘高度（含候选栏）：[base] 是现在按屏高算出的默认高度。
     * 有角标照旧；没有角标时候选栏那一条不变，下面的按键行乘 [NO_HINT_ROW_FACTOR]。
     */
    fun defaultPortraitHeight(base: Int, hintsShown: Boolean, barDp: Float = CANDIDATE_BAR_BASE_HEIGHT_DP): Int {
        if (hintsShown || base <= barDp) return base
        val fitted = (barDp + (base - barDp) * NO_HINT_ROW_FACTOR).roundToInt()
        return maxOf(fitted, minOf(base, MIN_DEFAULT_HEIGHT_DP))
    }
}
