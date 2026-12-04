package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.RimeCandidate
import com.kingzcheung.xime.rime.RimeProcessResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** #294：中文滑行除首选外再给几个编码的备选，插在首选之后；点一次按新编码选中所见文字。 */
class GlideAlternativesTest {
    private val engine = listOf(RimeCandidate("当", ""), RimeCandidate("党", ""), RimeCandidate("但", ""))

    private fun holder() = GlideAlternatives().apply {
        entry = GlideAlternatives.Entry("dh", 2, "double_pinyin_flypy", 7L,
            listOf(GlideAlternatives.Choice("但", "dj", 2), GlideAlternatives.Choice("等", "dg", 2)))
    }

    @Test fun alternativesFollowTheFirstCandidateAndSkipOnesAlreadyShown() {
        val result = holder().inject(null, "dh", engine, true, "double_pinyin_flypy", 7L)!!
        // 「但」已经在引擎候选里，不重复；「等」插在首选之后。
        assertEquals(listOf("当", "等", "党", "但"), result.candidates.map { it.text })
        assertEquals(listOf(0, -1, 1, 2), result.actions.map { it.engineIndex })
        assertEquals("dg", result.actions[1].glideInput)
    }

    @Test fun selectedPrefixInvalidatesTheWholeStrokeEvenIfRawInputDidNotChange() {
        for (prefix in listOf("我", "𠀀")) {
            val h = holder()
            h.inject(null, "dh", engine, true, "double_pinyin_flypy", 7L, "d'h")
            assertNull(h.inject(null, "dh", engine, true, "double_pinyin_flypy", 7L, prefix + "h"))
            assertNull(h.entry)
        }
    }

    @Test fun partialInputsOfTheSameStrokeKeepTheChoicesUntilTheStrokeIsTyped() {
        val holder = holder()
        // 这一笔还在逐键打（d），不作废。
        assertNull(holder.inject(null, "d", engine, true, "double_pinyin_flypy", 7L))
        assertEquals("dh", holder.entry?.input)
        holder.inject(null, "dh", engine, true, "double_pinyin_flypy", 7L)
        // 打完后接着打字，输入变了就不再给。
        assertNull(holder.inject(null, "dh'n", engine, true, "double_pinyin_flypy", 7L))
        assertNull(holder.entry)
    }

    @Test fun otherPagesSchemasAndEditorsGetNoChoices() {
        val base = CandidateTransformResult(engine, engine.indices.map(CandidateAction::engine))
        assertSame(base, holder().inject(base, "dh", engine, false, "double_pinyin_flypy", 7L))
        val switched = holder()
        assertSame(base, switched.inject(base, "dh", engine, true, "rime_ice", 7L))
        assertNull(switched.entry)
        assertSame(base, holder().inject(base, "dh", engine, true, "double_pinyin_flypy", 8L))
    }

    private fun GlideAlternatives.snapshot(first: String = "当"): CandidateState {
        val e = entry!!
        val shown = inject(null, e.input, listOf(RimeCandidate(first, "")), true, e.schema, e.session)!!
        return CandidateState(inputText = e.input, candidates = shown.candidates.map { it.text },
            candidateActions = shown.actions, engineRevision = 10L)
    }

    private fun page(input: String, vararg texts: String) = RimeProcessResult(true, "", input, input,
        texts.map { RimeCandidate(it, "") }.toTypedArray(), false, false, false, engineRevision = 11L)

    @Test fun oneTapSelectsTheDisplayedAlternativeOnTheNewPage() {
        // 平板实测：点第二项「感谢你」后，不能只把 ganxieni 换到首位就返回。
        val h = GlideAlternatives().apply {
            entry = GlideAlternatives.Entry("ganxiezhichi", 12, "rime_ice", 7L,
                listOf(GlideAlternatives.Choice("感谢你", "ganxieni", 8)))
        }
        val snapshot = h.snapshot("感谢支持")
        var calls = 0
        val result = h.select(snapshot, 1, "rime_ice", 7L, edit = { old, choice ->
            assertEquals("ganxiezhichi", old.input)
            assertEquals("ganxieni", choice.input)
            page(choice.input, "感谢你", "感谢")
        }, selectCandidate = { index, revision ->
            calls++
            assertEquals(0, index)
            assertEquals(11L, revision)
            page("").copy(committedText = "感谢你")
        }, refresh = { error("成功选词不应先刷新组合") })
        assertEquals("感谢你", result?.committedText)
        assertEquals(1, calls)
    }

    @Test fun thirdChoiceCanMoveOnTheNewPageAndLeaveAnUnselectedSuffix() {
        val h = holder()
        val before = h.entry!!
        h.entry = before.copy(input = "dh'ni", choices = before.choices.map { it.copy(input = it.input + "'ni") })
        val remaining = page("dg'ni", "你").copy(preeditText = "等ni")
        val result = h.select(h.snapshot(), 2, before.schema, 7L, edit = { _, choice ->
            assertEquals(2, choice.caret)
            assertEquals("dg'ni", choice.input)
            page(choice.input, "灯", "等", "登")
        }, selectCandidate = { index, revision ->
            assertEquals(1, index)
            assertEquals(11L, revision)
            remaining
        }, refresh = { error("不能把部分选词当成失败") })
        assertSame(remaining, result)
        assertEquals("", result?.committedText)
    }

    @Test fun changedOrRejectedChoicesNeverCommitTheNewFirstWord() {
        for (present in listOf(false, true)) {
            val h = holder()
            var refreshed = 0
            val result = h.select(h.snapshot(), 1, "double_pinyin_flypy", 7L,
                edit = { _, choice -> page(choice.input, if (present) "但" else "单") },
                selectCandidate = { _, _ -> check(present); null }, refresh = { refreshed++ })
            assertNull(result)
            assertEquals(1, refreshed)
            assertNull(h.entry)
        }
    }

    @Test fun staleOrMismatchedTapDoesNotEditTheComposition() {
        val h = holder()
        val original = h.snapshot()
        fun reject(snapshot: CandidateState, session: Long = 7L, schema: String = "double_pinyin_flypy") {
            assertNull(h.select(snapshot, 1, schema, session, { _, _ -> error("过期点击不能改码") },
                { _, _ -> error("过期点击不能选词") }, { error("过期点击不能刷新新输入框") }))
        }
        reject(original, session = 8L)
        reject(original, schema = "rime_ice")
        reject(original.copy(inputText = "dh'n"))
        reject(original.copy(candidates = listOf("当", "单", "等")))
        h.clear()
        reject(original)
    }

    @Test fun theStrokeIsInsertedAtTheCaretWithASeparator() {
        assertEquals("dh" to 2, GlideAlternatives.inserted("", 0, "dh"))
        assertEquals("nihc'dh" to 7, GlideAlternatives.inserted("nihc", 4, "dh"))
        assertEquals("ni'dh" to 5, GlideAlternatives.inserted("ni'", 3, "dh"))
    }
}
