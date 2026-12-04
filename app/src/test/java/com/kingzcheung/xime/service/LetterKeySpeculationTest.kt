package com.kingzcheung.xime.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterKeySpeculationTest {
    @Test fun firstLetterWaitsForContextEvenIfSuggestionsAreVisible() {
        assertFalse(CandidateState().canSpeculateLetterKey())
        assertFalse(CandidateState(associationCandidates = listOf("今天")).canSpeculateLetterKey())
        assertFalse(CandidateState(preeditText = "ni", candidates = listOf("你")).canSpeculateLetterKey())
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
