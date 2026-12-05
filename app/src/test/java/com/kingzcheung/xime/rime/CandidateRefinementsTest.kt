package com.kingzcheung.xime.rime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateRefinementsTest {
    private val refinements = CandidateRefinements()

    @Test fun onlyRecordedRefinementsCanBridgeRevisions() {
        assertNull(refinements.resolve(4, 5))
        refinements.record(4, 5)
        assertEquals(5L, refinements.resolve(4, 5))
        assertNull(refinements.resolve(5, 5))
        assertNull(refinements.resolve(0, 5))
        assertNull(refinements.resolve(3, 5))
    }

    @Test fun t9AndOmissionCanBothFinishBeforeTheFirstMenuIsDrawn() {
        refinements.record(4, 5)
        refinements.record(5, 6)
        assertEquals(6L, refinements.resolve(4, 6))
        assertEquals(6L, refinements.resolve(5, 6))
    }

    @Test fun anotherKeyOrSessionBreaksTheChainEvenIfTheCodeLooksIdentical() {
        refinements.record(4, 5)
        assertNull(refinements.resolve(4, 6))
        refinements.record(6, 7)
        assertNull(refinements.resolve(4, 7))
        assertNull(refinements.resolve(5, 7))
        assertEquals(7L, refinements.resolve(6, 7))
    }

    @Test fun aSkippedRevisionCannotBeClaimedAsARefinement() {
        refinements.record(4, 5)
        refinements.record(5, 7)
        assertNull(refinements.resolve(4, 7))
        assertNull(refinements.resolve(5, 7))
        assertNull(refinements.resolve(6, 7))
    }
}
