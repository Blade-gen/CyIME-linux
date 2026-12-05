package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.MergedLetterInput
import com.kingzcheung.xime.settings.CustomKeyboardLayout
import com.kingzcheung.xime.settings.CustomKeyboardLayouts
import com.kingzcheung.xime.settings.DoublePinyinSchemes
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputScheme
import com.kingzcheung.xime.settings.LayoutKind

/** 自建 we 键的点按和左滑都送 w。只有左滑在本次同步按键回调中附带精确选择。 */
internal class CustomMergedSwipe private constructor(private val layoutId: String, private val pair: String) {
    fun matches(key: String, shifted: Boolean, state: InputUIState): Boolean {
        if (shifted || state.isAsciiMode || key.singleOrNull() != pair.first()) return false
        val profile = state.inputProfile
        val layout = CustomKeyboardLayouts.forSchema(state.currentSchemaId) ?: return false
        return profile.language == InputLanguage.CHINESE &&
            (profile.scheme == InputScheme.PINYIN || profile.scheme == InputScheme.DOUBLE_PINYIN ||
                DoublePinyinSchemes.isOnLayout(state.currentSchemaId)) &&
            profile.layout.kind == LayoutKind.MERGED && profile.layout.id == layoutId &&
            layout.id == layoutId && pair in layout.mergedGroups
    }

    /** 排队期间可能切换方案。只在实际送引擎之前取带标志的键码。 */
    fun exactKeyCode(key: String, shifted: Boolean, state: InputUIState): Int? =
        if (matches(key, shifted, state)) MergedLetterInput.exactLetterKeyCode(key[0]) else null

    companion object {
        // 不把手势写进文本，预编辑、直输和自带输入框仍收到原字母。异步任务只拿显式传入的选择。
        private val current = ThreadLocal<CustomMergedSwipe?>()

        fun dispatch(layout: CustomKeyboardLayout?, group: String?, letter: String, select: (String) -> Unit) {
            if (layout == null || group == null || group !in layout.mergedGroups ||
                group.length != 2 || letter.singleOrNull() != group.first()) return select(letter)
            val previous = current.get()
            current.set(CustomMergedSwipe(layout.id, group))
            try {
                select(letter)
            } finally {
                current.set(previous)
            }
        }

        fun take(): CustomMergedSwipe? = current.get()?.also { current.remove() }
    }
}
