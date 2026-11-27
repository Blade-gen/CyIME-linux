package com.kingzcheung.xime.ui.keyboard

/**
 * 横着的整条浮窗（竖着贴边时是高）有多长：拖动把手、展开键盘、语言键之外放 [auxiliaryCount] 个按钮。
 * 表情、剪贴板两个时 232（原来的长度），每多一个（语音、手写）加 40，少一个减 48。纯函数，电脑上能测。
 */
internal fun hardwareToolbarFullLengthDp(auxiliaryCount: Int): Int =
    if (auxiliaryCount <= 2) 136 + 48 * auxiliaryCount.coerceAtLeast(0) else 232 + 40 * (auxiliaryCount - 2)
