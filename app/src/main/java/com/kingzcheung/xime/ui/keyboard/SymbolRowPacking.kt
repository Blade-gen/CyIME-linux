package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.service.PairedSymbols

/**
 * 把一页符号按实际列数排成行，成对键（「“”」）和紧跟它的单个开头、结尾（「“」「”」）三格不拆到两排
 * （他 12-07 手机 7 列时 “” 跑到第一排末尾，和 “ ” 分开了）。
 * 一组放不进这一排剩下的格子时，从后面不远处挑单个符号补满这一排，这一组从下一排开头排起；
 * 其余顺序不变，一个符号都不少。没有成对键的页和 chunked(columns) 一样；少于 3 列时不分组。
 */
internal fun packSymbolRows(symbols: List<String>, columns: Int): List<List<String>> {
    val cols = columns.coerceAtLeast(1)
    // 大分类有几百个符号、没有成对键：直接按列切，不做分组。
    if (cols < 3 || symbols.none { PairedSymbols.wholePairCaret(it) != null }) return symbols.chunked(cols)
    val units = ArrayList<List<String>>()
    var i = 0
    while (i < symbols.size) {
        val s = symbols[i]
        val halves = if (PairedSymbols.wholePairCaret(s) != null && s.length == 2)
            listOf(s.substring(0, 1), s.substring(1)) else null
        if (halves != null && i + 2 < symbols.size && symbols.subList(i + 1, i + 3) == halves) {
            units += symbols.subList(i, i + 3)
            i += 3
        } else {
            units += listOf(s)
            i++
        }
    }
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    while (units.isNotEmpty()) {
        val unit = units.first()
        if (row.size + unit.size <= cols) {
            row.addAll(unit)
            units.removeAt(0)
            continue
        }
        // 这一组放不下：往后最多看两排远，拿单个符号把这一排补满。
        var space = cols - row.size
        var j = 1
        while (space > 0 && j < units.size && j <= 2 * cols) {
            if (units[j].size == 1) {
                row.addAll(units.removeAt(j))
                space--
            } else {
                j++
            }
        }
        rows += row
        row = ArrayList()
    }
    if (row.isNotEmpty()) rows += row
    return rows
}
