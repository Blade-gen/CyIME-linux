package com.kingzcheung.xime.ui.keyboard

/** 固定键盘的快捷按钮与用户调出的留白共用一行，导航栏始终另算。 */
internal const val BOTTOM_BUTTON_ROW_DP = 44

/**
 * 键盘（连底部留白、导航条那一条）补足按钮高度后最多占屏幕高度的这么多，应用那边至少还留 45%；超过就不出这一排（「高度足够才出」）。
 * 手机默认键盘高度（35%）加三键导航条、竖屏时有；键盘调得很高、分屏、横屏时没有。
 */
internal const val BOTTOM_BUTTON_ROW_MAX_SCREEN_FRACTION = 0.55f

/**
 * 这一排这时占多高（dp）；不出时 0。窗口高度（服务）和键盘里画的那一行用同一个数。
 *
 * @param hasButtons 开关开着且里面有按钮（开关关着时 SettingsPreferences.getBottomButtons 是空的）。
 * @param available 固定键盘、不在手写全屏、实体键盘小条、语音收起、调节尺寸中。
 * @param keyboardTotalDp 键盘本身的高 + 已有留白 + 导航栏。
 */
internal fun bottomButtonRowDp(
    hasButtons: Boolean,
    available: Boolean,
    screenWidthDp: Int,
    screenHeightDp: Int,
    keyboardTotalDp: Int,
    bottomPaddingDp: Int = 0,
): Int {
    if (!hasButtons || !available) return 0
    // 横屏（手机横屏、平板横屏）不出：竖向本来就紧。
    if (screenHeightDp <= screenWidthDp) return 0
    val rowHeight = maxOf(BOTTOM_BUTTON_ROW_DP, bottomPaddingDp)
    val withRow = keyboardTotalDp + (rowHeight - bottomPaddingDp)
    return if (withRow <= screenHeightDp * BOTTOM_BUTTON_ROW_MAX_SCREEN_FRACTION) rowHeight else 0
}
