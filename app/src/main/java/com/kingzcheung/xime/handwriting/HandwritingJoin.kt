package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment

/**
 * 停顿后接着写同一个字（中文）：写得慢、写到一半停一下（超过停顿时间），前半个字已经先认了、清了板，
 * 后半个字成了新的一批，以前就变成两个部件字（庐→广尸、痹→疒田）。
 *
 * 这里把候选队列末尾那个还没上屏的字（上一批的最后一段）和这一批的第一段合起来再认一次：
 * 合起来像一个字（分数够），而且这一段压在前一个字原处、不是往右写了下一个字（或者合起来非常像一个字），
 * 就当作同一个字，替换掉队列末尾那个。
 *
 * 12-07 评测（训练后才来的 324 人；一半人调阈值，另一半人验证）：
 * 常用字首选 73.7→76.1%（改对 35、改错 0），生僻字 62.9→66.0%（改对 21、改错 0），两字词 33.0→34.0%（改对 23、改错 8）。
 */
internal object HandwritingJoin {
    /** 合起来的首选分数至少这么高才合。 */
    const val MIN_SCORE = 0.2f

    /** 合起来的首选分数到这么高，不看位置也合。 */
    const val SURE_SCORE = 0.5f

    /** 这一段左右范围至少有这么多落在上一个字的左右范围里，才算压在原处。 */
    const val OVERLAP_RATIO = 0.3f

    /**
     * @param tail 候选队列末尾的段（上一批最后一个字），没有或不是中文结果时为 null
     * @param points 这一批的全部笔画
     * @param segments 这一批的识别结果（段的起止相对 [points]）
     * @param predict 认一个字（和段识别同一个函数：同语言、同字表过滤）
     * @return 末段带上自己的笔画；能合时第一段换成合起来的结果并标上 [Segment.joins]
     */
    fun join(
        tail: Segment?,
        points: List<List<Pair<Float, Float>>>,
        segments: List<Segment>,
        maxStrokes: Int,
        predict: (List<List<Pair<Float, Float>>>) -> List<HandwritingCandidate>,
    ): List<Segment> {
        if (segments.isEmpty()) return segments
        fun inkOf(s: Segment) = points.subList(s.startStroke.coerceIn(0, points.size), (s.startStroke + s.strokeCount).coerceIn(0, points.size))
        val withInk = segments.dropLast(1) + segments.last().let { it.copy(ink = inkOf(it)) }
        if (tail == null || tail.ink.isEmpty() || tail.replacesPending) return withInk
        val first = segments.first()
        val firstInk = inkOf(first)
        val ink = tail.ink + firstInk
        if (firstInk.isEmpty() || ink.size > maxStrokes) return withInk
        val merged = predict(ink)
        val score = merged.firstOrNull()?.score ?: return withInk
        if (score < MIN_SCORE) return withInk
        if (score < SURE_SCORE && !overlaps(tail.ink, firstInk)) return withInk
        val joined = first.copy(
            candidates = merged,
            wholeCandidates = emptyList(),
            ink = if (segments.size == 1) ink else emptyList(),
            joins = tail,
            separate = first.candidates,
        )
        if (segments.size == 1) return listOf(joined)
        // 末段的整字备选只覆盖这一批的笔画，合并后替换范围对不上了，不给
        val rest = withInk.drop(1)
        return listOf(joined) + rest.dropLast(1) + rest.last().copy(wholeCandidates = emptyList())
    }

    /** [ink] 的左右范围有 [OVERLAP_RATIO] 以上落在 [previous] 的左右范围里。 */
    internal fun overlaps(previous: List<List<Pair<Float, Float>>>, ink: List<List<Pair<Float, Float>>>): Boolean {
        val (pl, pr) = xRange(previous) ?: return false
        val (l, r) = xRange(ink) ?: return false
        val inter = (minOf(pr, r) - maxOf(pl, l)).coerceAtLeast(0f)
        return inter >= OVERLAP_RATIO * (r - l).coerceAtLeast(1e-6f)
    }

    private fun xRange(ink: List<List<Pair<Float, Float>>>): Pair<Float, Float>? {
        val xs = ink.flatten().map { it.first }
        return if (xs.isEmpty()) null else xs.min() to xs.max()
    }
}
