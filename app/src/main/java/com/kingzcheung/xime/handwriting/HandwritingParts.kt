package com.kingzcheung.xime.handwriting

import android.content.Context
import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment

/** 只为已被切成两段的中文整字补候选。查表不改变模型分数、分段或自动上屏。 */
internal object HandwritingParts {
    @Volatile private var cached: Map<String, String>? = null

    fun suggest(context: Context, segments: List<Segment>): List<Segment> {
        if (segments.size != 2 || segments.last().wholeCandidates.isEmpty()) return segments
        val table = cached ?: synchronized(this) {
            cached ?: try {
                context.assets.open("handwriting/hanzi_parts.tsv").bufferedReader().useLines(::parse)
            } catch (_: java.io.IOException) {
                emptyMap()
            }.also { cached = it }
        }
        return suggest(table, segments)
    }

    internal fun parse(lines: Sequence<String>): Map<String, String> =
        lines.associate { it.substringBeforeLast('\t') to it.substringAfterLast('\t') }

    internal fun suggest(table: Map<String, String>, segments: List<Segment>): List<Segment> {
        if (segments.size != 2 || segments.last().wholeCandidates.isEmpty()) return segments
        val (a, b) = segments
        if (a.candidates.isEmpty() || b.candidates.isEmpty()) return segments
        val whole = b.wholeCandidates
        val extra = mutableListOf<HandwritingCandidate>()
        // 至少一段是首选。另一段允许落在后面，如偏旁「火」独立识别时可能排第五。
        fun consider(left: HandwritingCandidate, right: HandwritingCandidate) {
            val key = "${left.char}${right.char}\t${a.strokeCount}\t${b.strokeCount}"
            val ch = table[key] ?: return
            if (whole.none { it.char == ch } && extra.none { it.char == ch }) extra += HandwritingCandidate(ch, 0f)
        }
        for (i in 0 until maxOf(a.candidates.size, b.candidates.size)) {
            if (extra.size >= 2) break
            a.candidates.getOrNull(i)?.let { consider(it, b.candidates.first()) }
            if (i > 0 && extra.size < 2) b.candidates.getOrNull(i)?.let { consider(a.candidates.first(), it) }
        }
        if (extra.isEmpty()) return segments
        return listOf(a, b.copy(wholeCandidates = whole.take(4) + extra + whole.drop(4)))
    }
}
