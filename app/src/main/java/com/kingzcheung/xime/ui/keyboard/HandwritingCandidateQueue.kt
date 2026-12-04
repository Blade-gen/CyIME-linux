package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.handwriting.HandwritingCandidate
import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import kotlin.math.ln

/** Every candidate represents all unconfirmed writing; selection commits it in one operation. */
internal class HandwritingCandidateQueue {
    private val pending = ArrayDeque<Segment>()
    private data class Whole(val from: Int, val end: Int, val choices: List<HandwritingCandidate>)
    private var phrases: List<String> = emptyList()
    /** 边写边识别时正在写的那段笔迹的预览：已认好的字 + 这段的结果；停顿后的正式结果到了就撤掉。 */
    private var previewPhrases: List<String>? = null
    /** 点了预览候选：笔迹已上屏，停顿那次识别如果抢在清板前回来也不要。下一笔开始新字时恢复。 */
    private var stale = false
    val candidates: List<String> get() = previewPhrases ?: phrases
    val size: Int get() = pending.size

    private fun List<Segment>.options() = mapNotNull { segment ->
        val choices = segment.candidates.filter { it.char.isNotBlank() }.distinctBy { it.char }.take(10)
        if (choices.isEmpty()) null else segment.copy(candidates = choices)
    }

    fun append(segments: List<Segment>) {
        if (stale) return
        previewPhrases = null
        segments.options().forEach(pending::addLast)
        rebuild()
    }

    /** 写的过程中显示的候选；[segments] 为空时撤掉预览，回到已认好的候选。不改动已认好的部分。 */
    fun preview(segments: List<Segment>) {
        if (stale) return
        val options = segments.options()
        previewPhrases = if (options.isEmpty()) null else phrasesOf(pending + options)
    }

    /** 新的一个字开始写。 */
    fun newInk() { stale = false }

    private fun rebuild() { phrases = phrasesOf(pending) }

    private fun phrasesOf(segments: List<Segment>): List<String> {
        if (segments.isEmpty()) return emptyList()
        var beam = listOf("" to 0.0)
        val wholes = mutableListOf<Whole>()
        var batchStart = 0
        for (segment in segments) {
            // 每次识别都从第 0 笔开始。记录首选的文本边界，避免把前一批笔迹也替换掉。
            if (segment.startStroke == 0) batchStart = beam.first().first.length
            beam = beam.flatMap { (prefix, score) ->
                segment.candidates.map { candidate ->
                    val probability = candidate.score.takeIf { it.isFinite() }?.coerceIn(0.000001f, 1f) ?: 0.000001f
                    (prefix + candidate.char) to (score + ln(probability.toDouble()))
                }
            }.sortedByDescending { it.second }.distinctBy { it.first }.take(20)
            if (segment.wholeCandidates.isNotEmpty()) {
                wholes += Whole(batchStart, beam.first().first.length, segment.wholeCandidates)
            }
        }
        val phrases = beam.map { it.first }
        if (wholes.isEmpty()) return phrases
        // 保留连写前三名，另给最近的整字备选留位置。每个候选仍是一次提交的完整文本。
        val alternatives = wholes.asReversed().asSequence().flatMap { whole ->
            whole.choices.asSequence().filter { it.char.isNotBlank() }.map {
                phrases.first().replaceRange(whole.from, whole.end, it.char)
            }
        }.distinct().take(8).toList()
        return (phrases.take(3) + alternatives + phrases.drop(3)).distinct().take(20)
    }

    fun select(index: Int): String? = candidates.getOrNull(index)?.also { if (previewPhrases != null) stale = true; clear() }
    fun deleteLast() { previewPhrases = null; if (pending.isNotEmpty()) pending.removeLast(); rebuild() }
    fun clear() { pending.clear(); phrases = emptyList(); previewPhrases = null }
    fun confirmAll(): String = candidates.firstOrNull().orEmpty().also { clear() }
}
