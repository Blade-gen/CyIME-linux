package com.kingzcheung.xime.service

import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.InputConnection

/**
 * 编辑面板长按段尾打 Tab、长按段首打 Shift+Tab（11-30）。发的是和实体键盘一样的 Tab 键：
 * 多行文本框插入制表符，单行框、网页表单跳到下一格（Shift+Tab 上一格），代码编辑器缩进/反缩进，终端补全。
 */
internal object EditorTabKey {
    const val TAB = "tab"
    const val SHIFT_TAB = "shift_tab"

    /** 编辑动作是不是 Tab：是的话返回要不要带 Shift，不是返回 null。 */
    fun backwardFor(action: String): Boolean? = when (action) {
        TAB -> false
        SHIFT_TAB -> true
        else -> null
    }

    fun send(connection: InputConnection, backward: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        val meta = if (backward) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        val down = connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, meta))
        val up = connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB, 0, meta))
        return down || up
    }
}
