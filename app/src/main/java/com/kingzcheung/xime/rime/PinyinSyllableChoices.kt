package com.kingzcheung.xime.rime

/** A real edge in the active schema's prism, in original input-byte coordinates. */
data class PinyinSyllableOption(
    val syllableId: Int,
    val pinyin: String,
    val start: Int,
    val end: Int,
    val selected: Boolean = false,
)

/** A choice belongs to one engine revision and editor session, never just a label. */
data class PinyinSyllableChoices(
    val inputSessionId: Long,
    val schemaId: String,
    val engineRevision: Long,
    val inputText: String,
    val protectedLength: Int,
    val protectedText: String,
    val options: List<PinyinSyllableOption>,
    /** A single merged key offers exact letters before there is a complete syllable. */
    val letterGroup: String? = null,
    /** Syllables already chosen in a row; [options] then belong to the next syllable (or the last one). */
    val chosen: Int = 0,
) {
    val labels: List<String> get() = letterGroup?.map { it.toString() } ?: options.map { it.pinyin }
    val selectedIndex: Int get() = letterGroup?.indexOf(inputText) ?: options.indexOfFirst { it.selected }

    internal fun matches(schema: String, revision: Long, input: String,
        confirmedLength: Int, confirmedText: String): Boolean =
        schemaId == schema && engineRevision == revision && inputText == input &&
            protectedLength == confirmedLength && protectedText == confirmedText
}

/** Reject malformed native records instead of exposing a non-actionable reading. */
internal fun parsePinyinSyllableOptions(records: Array<String>, input: String,
    protectedLength: Int): List<PinyinSyllableOption> = records.mapNotNull { record ->
    val parts = record.split('\t')
    if (parts.size != 5) return@mapNotNull null
    val id = parts[0].toIntOrNull() ?: return@mapNotNull null
    val start = parts[2].toIntOrNull() ?: return@mapNotNull null
    val end = parts[3].toIntOrNull() ?: return@mapNotNull null
    if (id < 0 || parts[1].isEmpty() || parts[1].any { it !in 'a'..'z' && it != 'ü' } ||
        start < 0 || start < protectedLength || end <= start || end > input.length ||
        input.substring(start, end).any { it.code > 127 } || parts[4] !in setOf("0", "1")) return@mapNotNull null
    PinyinSyllableOption(id, parts[1], start, end, parts[4] == "1")
}.distinctBy { Triple(it.syllableId, it.start, it.end) }.oneLabelEach()

/**
 * 左栏一个读音只出一格（12-06 群友 wengu 开着邻键纠错：weng 打满四个键一条、wen 纠成 weng 又一条，左栏两个 weng）。
 * 留排在前面的那条（原生已按候选用到的读音、占的键多少排好），选中的那条优先，位置不变。
 */
private fun List<PinyinSyllableOption>.oneLabelEach(): List<PinyinSyllableOption> {
    val kept = LinkedHashMap<String, PinyinSyllableOption>()
    for (option in this) {
        val first = kept[option.pinyin]
        if (first == null || option.selected && !first.selected) kept[option.pinyin] = option
    }
    return kept.values.toList()
}
