package com.kingzcheung.xime.contacts

import com.kingzcheung.xime.service.CandidateAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactCandidatesTest {
    private val ouyang = ContactIndex.Entry("欧阳小明")
    private fun rows(vararg texts: String) = CandidateRows(texts.toList(), texts.map { "" }, emptyList())

    @Test fun nameGoesRightAfterTheFirstCandidate() {
        val out = ContactCandidates.merge(rows("欧阳晓明", "欧阳", "偶"), ContactCandidates.items(listOf(ouyang)))
        assertEquals(listOf("欧阳晓明", "欧阳小明", "欧阳", "偶"), out.texts)
        assertEquals(listOf("", "", "", ""), out.comments)
        assertEquals(CandidateAction.engine(0), out.actions[0])
        assertTrue(out.actions[1].isPrivate && out.actions[1].commitText == "欧阳小明")
        // 原来的引擎候选保留各自的引擎位置，点了照常学习。
        assertEquals(CandidateAction.engine(1), out.actions[2])
        assertEquals(listOf(0, -1, 1, 2), out.origin)
    }

    @Test fun nameTheEngineAlreadyOffersStaysInPlaceButNoLongerLearns() {
        val out = ContactCandidates.merge(rows("欧阳小明", "欧阳晓明"), ContactCandidates.items(listOf(ouyang)))
        assertEquals(listOf("欧阳小明", "欧阳晓明"), out.texts)
        assertEquals(CandidateAction.contact("欧阳小明"), out.actions[0])
        assertFalse(out.actions[1].isPrivate)
    }

    @Test fun emptyBarAndNoItems() {
        val out = ContactCandidates.merge(rows(), ContactCandidates.items(listOf(ouyang)))
        assertEquals(listOf("欧阳小明"), out.texts)
        val same = rows("你好")
        assertSame(same, ContactCandidates.merge(same, emptyList()))
    }

    @Test fun pluginActionsAreKept() {
        val base = CandidateRows(listOf("甲", "乙"), listOf("", "插件"), listOf(CandidateAction.engine(0), CandidateAction.plugin("乙")))
        val out = ContactCandidates.merge(base, ContactCandidates.items(listOf(ouyang)))
        assertEquals(listOf(CandidateAction.engine(0), CandidateAction.contact("欧阳小明"), CandidateAction.plugin("乙")), out.actions)
        assertEquals(listOf("", "", "插件"), out.comments)
    }
}
