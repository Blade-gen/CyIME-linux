package com.kingzcheung.xime.glide

import com.kingzcheung.xime.speech.WordLanguageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滑行按前文、习惯重排（11-20）。词组模型里「很高兴」是一个词：前文「我很」后面该出 高兴，
 * 只拿前文最后一个词「很」去查 很→高兴 和 很→高中 是一样的（这就是之前九键按前文没效果的原因）。
 */
class GlideRankingTest {
    /** 词表按顺序给 id；二元只认 [pairs]，其余 -12；三元退回二元。 */
    private class FakeLm(private val unigrams: Map<String, Double>, private val pairs: Map<Pair<String, String>, Double>) : WordLanguageModel {
        private val names = unigrams.keys.toList()
        private val ids = names.withIndex().associate { it.value to it.index }
        override fun id(text: String) = ids[text] ?: -1
        override fun unigram(id: Int) = if (id < 0) -20.0 else unigrams.getValue(names[id])
        override fun bigram(history: Int, word: Int) =
            if (history < 0 || word < 0) -15.0 else pairs[names[history] to names[word]] ?: -12.0
        override fun trigram(history2: Int, history: Int, word: Int) = bigram(history, word)
    }

    private val lm = FakeLm(
        mapOf("我" to -5.0, "很" to -7.0, "高兴" to -10.0, "高中" to -10.0, "很高兴" to -9.0, "上" to -7.0),
        mapOf(("我" to "很高兴") to -6.0, ("我" to "很") to -8.0, ("上" to "高中") to -4.0))
    private val words = mapOf("4269464" to listOf("高兴"), "42694664" to listOf("高中"))
    private val wordsOf: (String) -> List<String> = { words[it].orEmpty() }
    /** 同一条线：高中 词频稍高，代价低 0.05。 */
    private val candidates = listOf(GlideCandidate("42694664", 1.00f), GlideCandidate("4269464", 1.05f))

    @Test fun wordsAcrossTheBoundaryCount() {
        val scorer = GlideContextScorer(lm, "今天我很")
        assertEquals("我很", scorer.tail.takeLast(2))
        // 我 / 很高兴：比 我 / 很 / 高中 高出许多。
        assertTrue(scorer.score("高兴") > scorer.score("高中") + 5)
        assertEquals(listOf("4269464", "42694664"), GlideRanking.rerank(candidates, wordsOf, scorer).map { it.word })
    }

    @Test fun noContextNoHabitNoChange() {
        assertSame(candidates, GlideRanking.rerank(candidates, wordsOf, null))
        assertSame(candidates, GlideRanking.rerank(candidates, wordsOf, GlideContextScorer(lm, null)))
        assertSame(candidates, GlideRanking.rerank(candidates, wordsOf, GlideContextScorer(lm, "")))
        // 前文末尾是标点：当句首，不按前文排。
        assertSame(candidates, GlideRanking.rerank(candidates, wordsOf, GlideContextScorer(lm, "我很。")))
        // 点过的就是首选、点过的词不在这几个里：顺序不变。
        val order = candidates.map { it.word }
        assertEquals(order, GlideRanking.rerank(candidates, wordsOf, null, preferred = "高中").map { it.word })
        assertSame(candidates, GlideRanking.rerank(candidates, wordsOf, null, preferred = "不在这条线上"))
    }

    @Test fun habitWinsWithoutContextButYieldsToStrongContext() {
        assertEquals("4269464", GlideRanking.rerank(candidates, wordsOf, null, preferred = "高兴").first().word)
        // 「上」后面 高中 比 高兴 搭得多：前文压过习惯。
        assertEquals("42694664", GlideRanking.rerank(candidates, wordsOf, GlideContextScorer(lm, "上"), preferred = "高兴").first().word)
    }

    @Test fun shapeStillDominates() {
        // 形状差得远（代价高 0.5）：前文再搭也顶不上来，加成最多 WEIGHT × MAX_GAP。
        val far = listOf(GlideCandidate("42694664", 1.00f), GlideCandidate("4269464", 1.5f))
        assertEquals("42694664", GlideRanking.rerank(far, wordsOf, GlideContextScorer(lm, "我很")).first().word)
        assertTrue(GlideRanking.WEIGHT * GlideRanking.MAX_GAP < 0.5)
    }

    @Test fun t9ContextRerankKeepsSameShapeFreedomButCapsDifferentPathOverride() {
        // 同线词（高兴 4269464 vs 高中 42694664）：收窄 diffShapeMaxGap 后仍照常按上下文重排。
        assertEquals(
            listOf("4269464", "42694664"),
            GlideRanking.rerank(candidates, wordsOf, GlideContextScorer(lm, "我很"),
                diffShapeMaxGap = GlideScoringProfile.T9.diffShapeMaxGap).map { it.word },
        )
        // 异线词（不同形状）：几何明显更好的首选（领先 0.06）在九键下绝不被强上下文跨路径反杀。
        val diffPath = listOf(
            GlideCandidate("94646364", 0.20f, shape = 0.12f),
            GlideCandidate("94643664", 0.26f, shape = 0.18f),
        )
        val diffWords: (String) -> List<String> = { code ->
            when (code) { "94646364" -> listOf("高中"); "94643664" -> listOf("高兴"); else -> emptyList() }
        }
        assertEquals(
            "94646364",
            GlideRanking.rerank(diffPath, diffWords, GlideContextScorer(lm, "我很"),
                diffShapeMaxGap = GlideScoringProfile.T9.diffShapeMaxGap).first().word,
        )
    }

    @Test fun tailIsTheTrailingHanText() {
        assertEquals("今天我很", GlideContextScorer.tailOf("abc今天我很"))
        assertEquals("", GlideContextScorer.tailOf("我很 "))
        assertEquals(GlideContextScorer.TAIL, GlideContextScorer.tailOf("一二三四五六七八九十").length)
    }
}
