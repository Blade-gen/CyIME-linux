package com.kingzcheung.xime.rime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditedPairsTest {
    private val reading = "wo xi huan bao mao de shao nian".split(' ')
    private fun pairs() = EditedPairs.of("我喜欢饱满的少年", "我喜欢抱猫的少年", 3, 5, reading)!!

    @Test fun offersBothEdgesAndTheSpanButNotTheRestOfTheSentence() {
        assertEquals(listOf("欢抱猫\thuan bao mao\t1", "抱猫的\tbao mao de\t1", "抱猫\tbao mao\t1"), pairs().rows)
        assertEquals(listOf("明天\tming tian\t1"),
            EditedPairs.of("今天见", "明天见", 0, 1, listOf("ming","tian","jian"))!!.rows)
    }

    // 12-07: changing 在 to 仔 in 靓在吗 learned 仔吗, and zaima then gave 仔吗 before 在吗. Only words are learned.
    @Test fun learnsOnlyWords() {
        val edit = EditedPairs.of("你是隔壁靓在吗", "你是隔壁靓仔吗", 5, 6, "ni shi ge bi liang zai ma".split(' '))!!
        assertEquals(listOf("靓仔\tliang zai\t1", "仔吗\tzai ma\t1"), edit.rows)
        val dictionary = setOf("靓仔", "抱猫", "隔壁")
        assertEquals(listOf("靓仔\tliang zai\t1"), edit.words(dictionary::contains)!!.rows)
        assertEquals("你是隔壁靓仔吗", edit.words(dictionary::contains)!!.sentence)
        assertEquals(listOf("抱猫\tbao mao\t1"), pairs().words(dictionary::contains)!!.rows)
        assertNull(edit.words { false })
    }

    @Test fun rejectsWrongSpansReadingsAndUnchangedSelections() {
        assertNull(EditedPairs.of("今天见", "明天见", 1, 2, listOf("ming","tian","jian")))
        assertNull(EditedPairs.of("今天见", "明天见", 0, 1, listOf("ming","tian")))
        assertNull(EditedPairs.of("今天见", "今天见", 0, 1, listOf("jin","tian","jian")))
        assertNull(EditedPairs.of("今天", "明天", 0, 1, listOf("ming","tian")))
    }

    @Test fun fullDeletionUndoesOnlyTheCurrentLearningOnce() {
        val tracker = RejectedCommit()
        val p = pairs().words { it == "抱猫" }!!
        tracker.committed(p.sentence, true)
        tracker.rememberPairs(p)
        assertEquals(p.sentence, tracker.beforeClear(p.sentence))
        assertEquals("\n抱猫\t1", tracker.takePairUndo(p.sentence))
        assertEquals("", tracker.takePairUndo(p.sentence))
        tracker.committed(p.sentence, false)
        tracker.rememberPairs(p)
        assertEquals("", tracker.takePairUndo(p.sentence))
    }
}
