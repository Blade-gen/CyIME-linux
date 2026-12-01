package com.kingzcheung.xime.ui.keyboard

/**
 * 键盘下方那排按钮（用户 12-01，照他发的别家键盘截图：字母区下面、导航条上面一排截图、常用语、编辑、剪贴板）。
 *
 * - 开关「键盘下方加一排按钮」默认关；放什么、什么顺序在「工具栏与菜单排列」里拖（和工具栏、菜单同一组按钮，同一个只在一处）。
 * - 键盘整体加高这一行（和「整行」拼音一样），按键不变矮；这一排画在卡片里、按键下面，底部留白、导航条那一条的算法不动。
 * - 只在竖屏、固定键盘、屏幕够高时出现（[bottomButtonRowDp]）；显示不出来时这几个按钮放进菜单，不会找不到。
 */
internal const val BOTTOM_BUTTON_ROW_DP = 44

/**
 * 键盘（连底部留白、导航条那一条）加上这一排最多占屏幕高度的这么多，应用那边至少还留 45%；超过就不出这一排（「高度足够才出」）。
 * 手机默认键盘高度（35%）加三键导航条、竖屏时有；键盘调得很高、分屏、横屏时没有。
 */
internal const val BOTTOM_BUTTON_ROW_MAX_SCREEN_FRACTION = 0.55f

/**
 * 这一排这时占多高（dp）；不出时 0。窗口高度（服务）和键盘里画的那一行用同一个数。
 *
 * @param hasButtons 开关开着且里面有按钮（开关关着时 SettingsPreferences.getBottomButtons 是空的）。
 * @param available 固定键盘、不在手写全屏、实体键盘小条、语音收起、调节尺寸中。
 * @param keyboardTotalDp 键盘本身的高 + 底部留白 + 导航条那一条（不含这一排）。
 */
internal fun bottomButtonRowDp(
    hasButtons: Boolean,
    available: Boolean,
    screenWidthDp: Int,
    screenHeightDp: Int,
    keyboardTotalDp: Int,
): Int {
    if (!hasButtons || !available) return 0
    // 横屏（手机横屏、平板横屏）不出：竖向本来就紧。
    if (screenHeightDp <= screenWidthDp) return 0
    val withRow = keyboardTotalDp + BOTTOM_BUTTON_ROW_DP
    return if (withRow <= screenHeightDp * BOTTOM_BUTTON_ROW_MAX_SCREEN_FRACTION) BOTTOM_BUTTON_ROW_DP else 0
}
