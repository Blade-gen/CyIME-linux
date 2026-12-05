package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.RimeCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateForgetTest {
    private val state = CandidateState(
        engineRevision = 9L, inputText = "3364", isComposing = true,
        candidates = listOf("葑", "等", "风"), associationCandidates = listOf("封"),
        expandedCandidates = listOf(RimeCandidate("等", "deng"), RimeCandidate("葑", "feng")),
    )

    @Test fun unchangedPageAndExpandedGridUseTheirOwnPositions() {
        assertEquals(CandidateForgetTarget(0, "葑"), state.forgetTarget(0, global = false))
        assertEquals(CandidateForgetTarget(0, "等"), state.forgetTarget(0, global = true))
        assertNull(state.forgetTarget(2, global = true))
        assertNull(state.forgetTarget(-1, global = false))
    }

    @Test fun transformedPageUsesOnlyKnownEngineRowsEvenWhenInjectedTextMatches() {
        for (injected in listOf(CandidateAction.plugin("葑"), CandidateAction.contact("葑"), CandidateAction.glide("葑", "3364"))) {
            val transformed = state.copy(candidateActions = listOf(injected, CandidateAction.engine(0)))
            assertNull(transformed.forgetTarget(0, global = false))
            assertEquals(CandidateForgetTarget(0, "等"), transformed.forgetTarget(1, global = false))
            assertNull(transformed.forgetTarget(2, global = false))
            assertEquals(CandidateForgetTarget(1, "葑"), transformed.forgetTarget(1, global = true))
        }
    }

    @Test fun missingRevisionAndNonEngineSourcesNeverSelectAnUnderlyingWord() {
        for (invalid in listOf(state.copy(engineRevision = 0), state.copy(isShowingRecentClipboard = true),
            state.copy(calculatorCandidates = state.candidates), state.copy(candidates = emptyList(), expandedCandidates = emptyList()))) {
            assertNull(invalid.forgetTarget(0, global = false))
            assertNull(invalid.forgetTarget(0, global = true))
        }
    }
}
