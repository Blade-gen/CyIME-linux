package com.kingzcheung.xime.settings

/**
 * 设置页「固定的词」按输入方式分组（1.16）。只改显示：固定照旧按编码生效。
 * 1.16 起长按固定会记下当时的方案；以前的固定没有方案，按编码的样子归类，不猜具体是哪个方案。
 */
object PinGroups {
    const val PHRASES = "我的短语"
    /** 和 [ChineseSchemas.displayName] 给九键、14 键的名字一样，旧固定和新固定落在同一组。 */
    const val T9 = "中文九键"
    const val KEY14 = "中文14键"
    const val LETTERS_OLD = "字母键盘（旧）"

    /** 筛选：全部、当前方案，其余是组名。 */
    const val FILTER_ALL = ""
    const val FILTER_CURRENT = "\u0000current"

    /** 引擎里的一条固定。[schema] 空＝旧固定或从设置页按编码固定的。 */
    data class Pin(val code: String, val word: String, val place: Int, val schema: String = "")

    /** 列表的一行。我的短语在每个键盘下各有一条固定，合成一行，取消时一起取消。 */
    data class Row(val word: String, val codes: List<String>, val place: Int, val group: String, val pins: List<Pin>)

    fun legacyGroup(code: String): String = when {
        code.isNotEmpty() && code.all { it in '0'..'9' } -> T9
        code.any { it in 'A'..'Z' } -> KEY14
        else -> LETTERS_OLD
    }

    fun groupOf(pin: Pin, name: (String) -> String): String =
        if (pin.schema.isEmpty()) legacyGroup(pin.code) else name(pin.schema)

    /**
     * [phraseCodes]：短语的词 → 它在各键盘下打出的编码。没记方案、词和编码对得上短语的，算短语带出来的固定。
     * 顺序：我的短语在前，「字母键盘（旧）」在最后，其余按组名；组内按编码、位置。
     */
    fun rows(pins: List<Pin>, phraseCodes: Map<String, Set<String>>, name: (String) -> String): List<Row> {
        val (fromPhrase, own) = pins.partition { it.schema.isEmpty() && phraseCodes[it.word]?.contains(it.code) == true }
        val phraseRows = fromPhrase.groupBy { it.word to it.place }.map { (key, group) ->
            Row(key.first, group.map { it.code }.distinct().sorted(), key.second, PHRASES, group)
        }
        val ownRows = own.map { Row(it.word, listOf(it.code), it.place, groupOf(it, name), listOf(it)) }
        return (phraseRows + ownRows).sortedWith(compareBy<Row>(
            { if (it.group == PHRASES) 0 else if (it.group == LETTERS_OLD) 2 else 1 }, { it.group },
            { it.codes.first() }, { it.place }))
    }

    /** 筛选条上的组，按列表里出现的顺序。 */
    fun groups(rows: List<Row>): List<String> = rows.map { it.group }.distinct()

    fun filter(rows: List<Row>, filter: String, currentGroup: String, query: String): List<Row> = rows.filter { row ->
        val inGroup = when (filter) {
            FILTER_ALL -> true
            FILTER_CURRENT -> row.group == currentGroup
            else -> row.group == filter
        }
        inGroup && (query.isEmpty() || row.word.contains(query) || row.codes.any { it.contains(query, ignoreCase = true) })
    }

    /** 行下面的灰字：「编码 dfa · 小鹤双拼 · 排第一」，短语是「我的短语 · 编码 a / b · 第 2 位」。 */
    fun detail(row: Row): String {
        val place = if (row.place == 0) "排第一" else "第 ${row.place} 位"
        val codes = "编码 " + row.codes.joinToString(" / ")
        return if (row.group == PHRASES) "$PHRASES · $codes · $place" else "$codes · ${row.group} · $place"
    }
}
