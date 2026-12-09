package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RimeYamlCheckTest {
    @Test fun twoTopLevelPatchBlocksAreReportedWithTheirLines() {
        // #844：一段加个人短语翻译器、一段改拼写规则，各写了一个 patch:。
        val text = "patch:\n  \"engine/translators/@before 0\": table_translator@custom_phrase\n" +
            "# 双拼切换\npatch:\n  speller/algebra: []\n"
        val problem = RimeYamlCheck.problem(text)
        assertNotNull(problem)
        assertTrue(problem!!, problem.startsWith("第 4 行的「patch」重复了：第 1 行已经有一个"))
    }

    @Test fun oneMergedPatchIsFine() {
        assertNull(RimeYamlCheck.problem("patch:\n  \"engine/translators/@before 0\": table_translator@custom_phrase\n  speller/algebra: []\n"))
        assertNull(RimeYamlCheck.problem("﻿patch: {}\n"))
        assertNull(RimeYamlCheck.problem(""))
    }

    @Test fun brokenIndentationNamesTheLine() {
        val problem = RimeYamlCheck.problem("patch:\n  a: 1\n b: 2\n")
        assertNotNull(problem)
        assertEquals("第 3 行附近", problem!!.substringBefore("格式"))
    }
}
