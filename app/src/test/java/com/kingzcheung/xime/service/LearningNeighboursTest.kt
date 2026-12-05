package com.kingzcheung.xime.service

import org.junit.Assert.assertEquals
import org.junit.Test

class LearningNeighboursTest {
    private val history = LearningHistory()

    private fun commit(context: String, text: String): Pair<String, String> {
        history.contextUpdated()
        val (preceding, previous) = history.accept(context, text)
        return preceding to previous
    }

    @Test fun twoWordsMustBothBeTrustedAndMatchTheCurrentField() {
        fun pair(context: String, text: String): String {
            history.contextUpdated()
            return history.accept(context, text).wordContext
        }
        assertEquals("", pair("宿主公司", "公司"))
        assertEquals("", pair("宿主公司明天", "明天"))
        assertEquals("公司明天", pair("宿主公司明天开会", "开会"))
        assertEquals("", pair("今天开会讨论", "讨论"))
        history.contextUpdated()
        assertEquals("", pair("开会讨论工作", "工作"))
        assertEquals("", pair("工作，", "，"))
        assertEquals("", pair("工作，明天", "明天"))
        assertEquals("", pair("工作，明天出发", "出发"))
        history.clear()
        assertEquals("", pair("明天出发回家", "回家"))
    }

    @Test fun consecutiveSingleCharactersAccumulateOnlyTheirOwnTrustedTail() {
        assertEquals("" to "", commit("宿主智", "智"))
        assertEquals("智" to "智", commit("宿主智能", "能"))
        assertEquals("智能" to "能", commit("宿主智能联", "联"))
        assertEquals("能联" to "联", commit("宿主智能联想", "想"))
    }

    @Test fun aLongCommitDoesNotRequireKeepingTheEntireSentence() {
        val long = "我们明天开会讨论".repeat(10)
        assertEquals("" to "", commit(long.takeLast(25), long))
        assertEquals("讨论" to "", commit((long + "无线调试").takeLast(25), "无线调试"))
        assertEquals("调试" to "无线调试", commit("讨论无线调试方案", "方案"))
    }

    @Test fun unpairedDisplayChangesAndClearsBreakEvenIdenticalSuffixes() {
        commit("明天", "明天")
        history.contextUpdated() // 粘贴或移动光标，没有对应的学习动作
        assertEquals("" to "", commit("原文也有明天开会", "开会"))
        history.clear()
        assertEquals("" to "", commit("新输入框开会讨论", "讨论"))
        assertEquals("讨论" to "讨论", commit("讨论细节", "细节"))
    }

    @Test fun aChangedOrStaleHostCannotSupplyPrecedingText() {
        commit("明天", "明天")
        assertEquals("" to "", commit("今天开会", "开会"))
        assertEquals("" to "", commit("今天开会", "讨论"))
        assertEquals("" to "", commit("今天开会", ""))
    }
}
