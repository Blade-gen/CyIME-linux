package com.kingzcheung.xime.speech.caption

import org.junit.Assert.assertEquals
import org.junit.Test

/** One sentence is cut between voices only at real turns, never into a name per word (user 2026-12-07). */
class SpeakerSplitTest {
    private fun piece(who: Int, from: Long, to: Long, text: String) = CaptionSpeechSession.Piece(who, from, to, text)

    @Test fun wobbleInsideOneVoiceIsNoTurn() {
        // A, B for 0.5 s, A, B for 0.75 s, A: one voice with two wobbles.
        val runs = listOf(1 to 0L, 2 to 2_000L, 1 to 2_500L, 2 to 4_000L, 1 to 4_750L)
        assertEquals(listOf(1 to 0L), steadyRuns(runs, 7_000L))
    }

    @Test fun realTurnStays() {
        val runs = listOf(1 to 0L, 2 to 3_000L)
        assertEquals(runs, steadyRuns(runs, 6_000L))
    }

    @Test fun shortFirstStretchJoinsTheNextVoice() {
        val runs = listOf(2 to 0L, 1 to 600L, 3 to 4_000L)
        assertEquals(listOf(1 to 0L, 3 to 4_000L), steadyRuns(runs, 8_000L))
    }

    @Test fun shortPiecesJoinTheirNeighbour() {
        val pieces = listOf(piece(1, 0, 2_000, "我们明天"), piece(2, 2_000, 2_600, "八点"), piece(1, 2_600, 5_000, "在门口集合吧"))
        assertEquals(listOf(piece(1, 0, 5_000, "我们明天八点在门口集合吧")), mergeShortPieces(pieces))
    }

    @Test fun shortFirstPieceJoinsTheNext() {
        val pieces = listOf(piece(1, 0, 500, "好"), piece(2, 500, 4_000, "那就这么定了"))
        assertEquals(listOf(piece(2, 0, 4_000, "好那就这么定了")), mergeShortPieces(pieces))
    }

    @Test fun latinWordsKeepTheirSpace() {
        val pieces = listOf(piece(1, 0, 2_000, "see you at"), piece(2, 2_000, 2_400, "ten"))
        assertEquals("see you at ten", mergeShortPieces(pieces).single().text)
    }

    @Test fun twoRealTurnsStayApart() {
        val pieces = listOf(piece(1, 0, 3_000, "请问几点开门"), piece(2, 3_000, 6_000, "早上九点开门"))
        assertEquals(pieces, mergeShortPieces(pieces))
    }
}
