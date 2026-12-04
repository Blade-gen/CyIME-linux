package com.kingzcheung.xime.rime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditedPairsTest {
    private val reading = "wo xi huan bao mao de shao nian".split(' ')
    private fun pairs() = EditedPairs.of("我喜欢饱满的少年", "我喜欢抱猫的少年", 3, 5, reading)!!

    @Test fun learnsBothEdgesButNotTheRestOfTheSentence() {
        assertEquals(listOf("欢抱猫\thuan bao mao\t1", "抱猫的\tbao mao de\t1"), pairs().rows)
        assertEquals(listOf("明天\tming tian\t1"),
            EditedPairs.of("今天见", "明天见", 0, 1, listOf("ming","tian","jian"))!!.rows)
    }

    @Test fun rejectsWrongSpansReadingsAndUnchangedSelections() {
        assertNull(EditedPairs.of("今天见", "明天见", 1, 2, listOf("ming","tian","jian")))
        assertNull(EditedPairs.of("今天见", "明天见", 0, 1, listOf("ming","tian")))
        assertNull(EditedPairs.of("今天见", "今天见", 0, 1, listOf("jin","tian","jian")))
        assertNull(EditedPairs.of("今天", "明天", 0, 1, listOf("ming","tian")))
    }

    @Test fun fullDeletionUndoesOnlyTheCurrentLearningOnce() {
        val tracker = RejectedCommit()
        val p = pairs()
        tracker.committed(p.sentence, true)
        tracker.rememberPairs(p)
        assertEquals(p.sentence, tracker.beforeClear(p.sentence))
        assertEquals("\n欢抱猫\t1\n抱猫的\t1", tracker.takePairUndo(p.sentence))
        assertEquals("", tracker.takePairUndo(p.sentence))
        tracker.committed(p.sentence, false)
        tracker.rememberPairs(p)
        assertEquals("", tracker.takePairUndo(p.sentence))
    }
}
