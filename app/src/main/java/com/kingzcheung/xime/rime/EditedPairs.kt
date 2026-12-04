package com.kingzcheung.xime.rime

/** A changed span with its actual left and right neighbours. No inference from displayed pinyin. */
internal data class EditedPairs(val sentence: String, val rows: List<String>) {
    companion object {
        fun of(before: String, after: String, start: Int, end: Int, readings: List<String>): EditedPairs? {
            if (start !in before.indices || end !in start + 1..before.length || before == after ||
                after.length != readings.size || after.any { !Character.isIdeographic(it.code) } ||
                readings.any { it.isEmpty() || it.any { c -> c !in 'a'..'z' } }) return null
            val stop = after.length - (before.length - end)
            if (stop - start !in 1..6 || !after.startsWith(before.take(start)) || !after.endsWith(before.drop(end))) return null
            val ranges = listOf(maxOf(0, start - 1) until stop, start until minOf(after.length, stop + 1))
            val rows = ranges.filter { it.count() > stop - start && it.count() < after.length }.map {
                after.substring(it) + "\t" + readings.slice(it).joinToString(" ") + "\t1"
            }.distinct()
            return if (rows.isEmpty()) null else EditedPairs(after, rows)
        }
    }
}
