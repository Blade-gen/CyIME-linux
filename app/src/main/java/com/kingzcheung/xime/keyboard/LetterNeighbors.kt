package com.kingzcheung.xime.keyboard

import kotlin.math.hypot

/** Measured keycaps, not a QWERTY table: reordered layouts and split gaps matter. */
data class LetterKeyRect(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * 键帽不是字母、方案按别的键码拼写的键盘（注音）：[code] 把键帽换成方案键码（不参与纠错的键给 null），
 * [encode] 把量好的键码位置编成交给引擎的邻键表。这些键不进 LetterGeometry.snapshot（滑行只认 26 个字母）。
 */
class SpellingKeyGeometry(val code: (String) -> Char?, val encode: (Map<Char, LetterKeyRect>) -> String)

fun encodeLetterNeighbors(keys: Map<Char, LetterKeyRect>): String =
    encodeKeyNeighbors(keys, ('a'..'z').toSet(), ";")

/**
 * [keys] 正好是 [expected] 这些键时，每个键按量出来的位置列出最近的几个（最多 6 个），条目用 [separator] 隔开；
 * 缺键或量出怪值时给空串（引擎不纠）。键码里有 ; 的键盘（注音大千 ㄤ）用换行分隔，见 librime 的 RefreshNeighbors。
 */
fun encodeKeyNeighbors(keys: Map<Char, LetterKeyRect>, expected: Set<Char>, separator: String): String {
    if (keys.keys != expected || keys.values.any {
        !it.x.isFinite() || !it.y.isFinite() || !it.width.isFinite() || !it.height.isFinite() || it.width <= 0f || it.height <= 0f
    }) return ""
    return keys.toSortedMap().entries.joinToString(separator) { (letter, a) ->
        val near = keys.entries.asSequence().filter { it.key != letter }.map { (other, b) ->
            val dx = ((b.x + b.width / 2) - (a.x + a.width / 2)) / ((a.width + b.width) / 2)
            val dy = ((b.y + b.height / 2) - (a.y + a.height / 2)) / ((a.height + b.height) / 2)
            other to hypot(dx, dy)
        }.filter { it.second in 0.01f..1.3f }.sortedWith(compareBy({ it.second }, { it.first })).take(6)
            .map { it.first }.joinToString("")
        "$letter:$near"
    }
}

/**
 * What the engine gets (Rime property cyime_neighbors): the layout with correction on, nothing with it off. With
 * [unreadableOnly] (双拼邻键纠错 off) the layout goes marked "~;", and librime's NearSearchCorrector then corrects only
 * where the typed letters start no spelling at all, so a slip into a pair that spells nothing still gives candidates
 * while every pair that reads stays as typed.
 */
fun letterNeighborsForEngine(encoded: String, correction: Boolean, unreadableOnly: Boolean): String = when {
    encoded.isEmpty() -> ""
    correction -> encoded
    unreadableOnly -> "~;$encoded"
    else -> ""
}

/**
 * 「邻键纠错」全拼、双拼共用（11-03）：关着时什么都不交。开着时全拼整串纠；双拼只纠拼不成字的两个键，
 * 「双拼邻键纠错」也开才整串纠。
 */
fun letterNeighborsForEngine(encoded: String, neighborCorrection: Boolean, doublePinyin: Boolean, doublePinyinCorrection: Boolean): String =
    letterNeighborsForEngine(encoded, correction = neighborCorrection && (!doublePinyin || doublePinyinCorrection),
        unreadableOnly = neighborCorrection && doublePinyin && !doublePinyinCorrection)
