package com.kingzcheung.xime.rime

/** Uppercase is an internal ambiguous-key token; lowercase always means one exact letter. */
internal object MergedLetterInput {
    /** 自建布局左滑：只送给 JNI 的标记，入 Rime 前剥掉。点按、Shift 和 14 键都不使用。 */
    fun exactLetterKeyCode(letter: Char): Int {
        require(letter in 'a'..'z')
        return letter.code or 0x40000000
    }

    val groups = setOf("qw", "er", "ty", "ui", "op", "as", "df", "gh", "jk", "zx", "cv", "bn")

    fun tapValue(group: String, configuredValue: String, enabled: Boolean, shifted: Boolean): String =
        if (enabled && !shifted && group in groups && configuredValue == group.take(1)) group
        else if (shifted) configuredValue.uppercase() else configuredValue

    fun isGroup(value: String, enabled: Boolean): Boolean = enabled && value in groups

    /** One untouched pair, or its explicitly chosen lowercase letter. No suffix or confirmed text is rewritten. */
    fun singleKeyGroup(input: String, caret: Int?, confirmed: Int): String? {
        val key = input.singleOrNull() ?: return null
        if (caret != 1 || confirmed != 0) return null
        return groups.firstOrNull { key == it.first().uppercaseChar() || key in it }
    }
}
