package com.kingzcheung.xime.settings

/**
 * 自建 we 键点按仍送 w（可读 w 或 e）。左滑的 w 只在查 prism 时用另一个字符，
 * 不改输入串、字母表或用户词典。先从原拼写派生精确码，再合并，否则 e 也会得到 w 的精确码。
 */
internal class MergedLetterSpelling(groups: List<String>, reserved: String) {
    // 不用大小写、分号、分词符、辅码键或双拼简拼临时标记 #。一个布局至多有 13 个双字母键。
    private val pairs = groups.filter { it.length == 2 }.map { it.first() }
        .zip("!%+,-.:<=>?@^~_".filterNot { it in reserved }.toList())

    /** speller/cyime_exact_letters 每两个 ASCII 字符一组，供原生查表读取。 */
    val aliases = pairs.joinToString("") { (letter, alias) -> "$letter$alias" }

    fun derives(positions: IntRange): List<String> = positions.flatMap { position ->
        pairs.map { (letter, alias) -> "derive/^(.{$position})$letter(.*)$/\$1$alias\$2/" }
    }

    companion object {
        // 导入方案可能把标点用作编码。不要把它们重复分给精确码。
        private val keySets = Regex("(?m)^[ \\t]*(?:alphabet|initials|delimiter):[ \\t]*([^\\r\\n]*)")
        fun reservedKeys(source: String): String = keySets.findAll(source)
            .joinToString("") { it.groupValues[1].substringBefore(" #") }
    }
}
