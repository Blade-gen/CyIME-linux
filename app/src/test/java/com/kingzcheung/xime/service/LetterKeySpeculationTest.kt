package com.kingzcheung.xime.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterKeySpeculationTest {
    @Test fun firstLetterOfAWordIsComputedAtPressTooWithItsContextCheckedAtRelease() {
        // 12-08 起首键也先算：上文按下时读一遍送进引擎，抬手时再读一遍核对（RimeEngine.processQueuedLetterKeyAndGetResult）。
        assertTrue(CandidateState().canSpeculateLetterKey())
        assertTrue(CandidateState(associationCandidates = listOf("今天")).canSpeculateLetterKey())
        // 有拼音或候选却没有编码：界面和引擎对不上的时刻，不先算。
        assertFalse(CandidateState(preeditText = "ni", candidates = listOf("你")).canSpeculateLetterKey())
        assertFalse(CandidateState(candidates = listOf("你")).canSpeculateLetterKey())
    }

    @Test fun continuingACompositionCanStillReusePressTimeWork() {
        val active = CandidateState(inputText = "n", isComposing = true, candidates = listOf("你"))
        assertTrue(active.canSpeculateLetterKey())
        assertTrue(active.copy(inputText = "QE").canSpeculateLetterKey())
        assertFalse(active.copy(inputText = "U26").canSpeculateLetterKey())
        assertFalse(active.copy(pendingEnglishText = "word").canSpeculateLetterKey())
        assertFalse(active.copy(hasPrevPage = true).canSpeculateLetterKey())
        assertFalse(active.copy(candidateFocus = CandidateFocus.at(0, active)).canSpeculateLetterKey())
    }
}
