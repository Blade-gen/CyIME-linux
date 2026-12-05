package com.kingzcheung.xime.service

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/** Ctrl+回车补发回车键时，比较执行「发送」前后输入框的样子（见 ImeKeyRouter.sendWithFallback）。只在内存里比，不记文字。 */
internal object CtrlEnterSend {
    /** 应用发出后清空输入框：QQ、TIM、微信 0.5 秒内都已清空（11-04 试验，0.5 秒时量的）。 */
    const val SETTLE_MS = 500L
    private const val MAX = 4096

    /** 普通多行框也可能是聊天框。先在笔记里看到过提示，仍可在明确的发送框里看到一次。 */
    fun messageField(options: Int, type: Int): Boolean =
        options and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_SEND ||
            type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE ||
            type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE

    /** 不为判断宿主如何显示换行而读取正文。 */
    fun canTeachSend(options: Int, type: Int): Boolean {
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> Unit
            else -> return false
        }
        return when (options and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEND -> true
            EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_UNSPECIFIED -> EnterKeyAction.isMultiLineText(type)
            else -> false
        }
    }

    data class Snapshot(val beforeCursor: String, val afterCursor: String) {
        val isEmpty: Boolean get() = beforeCursor.isEmpty() && afterCursor.isEmpty()
    }

    enum class Outcome {
        /** 和执行前一模一样：应用没理。 */
        UNCHANGED,
        /** 只在光标前多了一个换行：应用把回车键当换行。 */
        NEWLINE_ADDED,
        /** 有些单行框把换行显示为空格。无法排除用户刚按了空格，不能擅自删除或重发。 */
        SPACE_ADDED,
        /** 别的变化（清空 = 发出去了，或者用户接着打了字）：不再动。 */
        CHANGED,
    }

    fun snapshot(ic: InputConnection): Snapshot? {
        val before = ic.getTextBeforeCursor(MAX, 0) ?: return null
        val after = ic.getTextAfterCursor(MAX, 0) ?: return null
        return Snapshot(before.toString(), after.toString())
    }

    fun outcome(before: Snapshot, now: Snapshot?): Outcome = when {
        now == null -> Outcome.CHANGED
        now == before -> Outcome.UNCHANGED
        now.afterCursor != before.afterCursor -> Outcome.CHANGED
        now.beforeCursor == before.beforeCursor.takeLast(MAX - 1) + "\n" -> Outcome.NEWLINE_ADDED
        now.beforeCursor == before.beforeCursor.takeLast(MAX - 1) + " " -> Outcome.SPACE_ADDED
        else -> Outcome.CHANGED
    }
}
