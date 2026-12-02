package com.kingzcheung.xime.service

import org.junit.Assert.assertEquals
import org.junit.Test

class LearningNeighboursTest {
    @Test fun precedingTextIsTheContextBeforeThisCommit() {
        assertEquals("我们明天" to "明天", learningNeighbours("我们明天开会", "开会", "明天"))
    }

    @Test fun previousCommitOnlyCountsWhenItIsRightBeforeThisCommit() {
        // 中间挪过光标或删过字：上一个词不在紧挨着的上文末尾，不接。
        assertEquals("今天" to "", learningNeighbours("今天开会", "开会", "明天"))
        // 换了输入框（上下文清空后只剩这次上屏）。
        assertEquals("" to "", learningNeighbours("开会", "开会", "明天"))
    }

    @Test fun noPrecedingTextWhenTheContextDoesNotEndWithThisCommit() {
        // 宿主没回最新文字、或这次上屏长过上下文：不知道紧挨着的是什么，不连着学。
        assertEquals("" to "", learningNeighbours("我们明天", "开会", "明天"))
        assertEquals("" to "", learningNeighbours("我们明天", "", "明天"))
    }
}
