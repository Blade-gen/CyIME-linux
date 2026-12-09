package com.kingzcheung.xime.rime

/**
 * A changed span with its actual left and right neighbours. No inference from displayed pinyin.
 *
 * [rows] are what the edit could teach: the span with its left neighbour, with its right neighbour, and the span itself
 * when it has two characters or more. Only the ones that are words go into the user dictionary ([words]): a learned
 * row is a user word, which comes first whenever its reading is typed alone. Changing 在 to 仔 in 靓在吗 learned 仔吗,
 * and zaima then gave 仔吗 before 在吗 (2026-12-07, a group member's screenshot).
 */
internal data class EditedPairs(val sentence: String, val rows: List<String>) {
    /** The rows whose text [isWord] accepts (the current schema's dictionary has it), or null when none is. */
    fun words(isWord: (String) -> Boolean): EditedPairs? =
        rows.filter { isWord(it.substringBefore('\t')) }.takeIf { it.isNotEmpty() }?.let { copy(rows = it) }

    companion object {
        fun of(before: String, after: String, start: Int, end: Int, readings: List<String>): EditedPairs? {
            if (start !in before.indices || end !in start + 1..before.length || before == after ||
                after.length != readings.size || after.any { !Character.isIdeographic(it.code) } ||
                readings.any { it.isEmpty() || it.any { c -> c !in 'a'..'z' } }) return null
            val stop = after.length - (before.length - end)
            if (stop - start !in 1..6 || !after.startsWith(before.take(start)) || !after.endsWith(before.drop(end))) return null
            val withNeighbours = listOf(maxOf(0, start - 1) until stop, start until minOf(after.length, stop + 1))
                .filter { it.count() > stop - start }
            val span = (start until stop).takeIf { it.count() >= 2 }
            val rows = (withNeighbours + listOfNotNull(span)).filter { it.count() < after.length }.map {
                after.substring(it) + "\t" + readings.slice(it).joinToString(" ") + "\t1"
            }.distinct()
            return if (rows.isEmpty()) null else EditedPairs(after, rows)
        }
    }
}
