package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.handwriting.HandwritingCandidate
import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import kotlin.math.ln

/** Every candidate represents all unconfirmed writing; selection commits it in one operation. */
internal class HandwritingCandidateQueue(
    /** 两字词表（见 [com.kingzcheung.xime.handwriting.HandwritingWords]）；不给就不按词调顺序。 */
    private val isWord: (String) -> Boolean = { false },
    /**
     * 过一遍词组模型（见 [com.kingzcheung.xime.handwriting.HandwritingSentenceRank]）：给前文，返回排序器；
     * 没装词组模型、不是中文时返回空，照旧只看笔迹（和上面的两字词表）。
     */
    private val sentenceRank: (left: String?) -> com.kingzcheung.xime.handwriting.HandwritingSentenceRank? = { null },
    /** 光标前已上屏的字。每轮手写（队列从空开始）读一次，这一轮的候选都按它排。 */
    private val leftContext: () -> String? = { null },
) {
    private val pending = ArrayDeque<Segment>()
    private var rank: com.kingzcheung.xime.handwriting.HandwritingSentenceRank? = null
    private var rankReady = false
    private fun ranker(): com.kingzcheung.xime.handwriting.HandwritingSentenceRank? {
        if (!rankReady) {
            rank = runCatching { sentenceRank(runCatching { leftContext() }.getOrNull()) }.getOrNull()
            rankReady = true
        }
        return rank
    }
    /** 新一轮手写：下次排序时重新读前文。 */
    private fun newRound() { rank = null; rankReady = false }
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

    /** 队列末尾那个还没上屏的字：下一批笔画可能是它的后半（见 [com.kingzcheung.xime.handwriting.HandwritingJoin]）。 */
    fun tail(): Segment? = pending.lastOrNull()

    /** 合成一个字的段：末尾还是它要替换的那段才替换；否则（已上屏、删掉了）退回它自己的候选。 */
    private fun joined(options: List<Segment>): Pair<Boolean, List<Segment>> {
        val first = options.firstOrNull()?.takeIf { it.joins != null } ?: return false to options
        if (pending.isNotEmpty() && first.joins === pending.last()) return true to options
        val own = first.separate.filter { it.char.isNotBlank() }.distinctBy { it.char }.take(10)
        val fallback = if (own.isEmpty()) options.drop(1) else listOf(first.copy(candidates = own, joins = null, separate = emptyList())) + options.drop(1)
        return false to fallback
    }

    fun append(segments: List<Segment>) {
        if (stale) return
        previewPhrases = null
        val (replace, options) = joined(segments.options())
        if (replace) pending.removeLast()
        options.forEach(pending::addLast)
        rebuild()
    }

    /** 写的过程中显示的候选；[segments] 为空时撤掉预览，回到已认好的候选。不改动已认好的部分。 */
    fun preview(segments: List<Segment>) {
        if (stale) return
        val (replace, options) = joined(segments.options())
        previewPhrases = if (options.isEmpty()) null else phrasesOf((if (replace) pending.toList().dropLast(1) else pending.toList()) + options)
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
        // 插件给的是整串（它自己带词的知识），不再按词表调
        val phrases = if (segments.any { it.external }) beam.map { it.first }
            else ranker()?.rank(beam)
                ?: com.kingzcheung.xime.handwriting.HandwritingWords.preferWord(beam.map { it.first }, isWord)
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
    fun deleteLast() {
        previewPhrases = null
        if (pending.isNotEmpty()) pending.removeLast()
        if (pending.isEmpty()) newRound()
        rebuild()
    }
    fun clear() { pending.clear(); phrases = emptyList(); previewPhrases = null; newRound() }
    fun confirmAll(): String = candidates.firstOrNull().orEmpty().also { clear() }
}
