package com.kingzcheung.xime.model

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026-12-02：安装包自带的整句模型（轻量版是小档）只放进没有模型或还是上次自带那份的 rime/。 */
class BundledSentenceModelTest {
    @get:Rule val temporary = TemporaryFolder()
    private val names = setOf("t9_ngram.lm")
    private fun entry(size: Long) = "0000\t$size\trime_models/t9_ngram.lm\tt9_ngram.lm\n"

    @Test fun installsWhenThereIsNoModel() {
        val runtime = temporary.newFolder()
        assertFalse(keepsOtherModelFile(runtime, "", "t9_ngram.lm", names))
    }

    @Test fun keepsAModelThePackageDidNotPutThere() {
        val runtime = temporary.newFolder()
        File(runtime, "t9_ngram.lm").writeText("a big model of the user's own")
        assertTrue(keepsOtherModelFile(runtime, "", "t9_ngram.lm", names))
        // 上次自带的是小模型，现在 rime/ 里是别的大小（用户换过）：也留着。
        assertTrue(keepsOtherModelFile(runtime, entry(5), "t9_ngram.lm", names))
    }

    @Test fun replacesTheCopyThePackageInstalledLastTime() {
        val runtime = temporary.newFolder()
        File(runtime, "t9_ngram.lm").writeText("small")
        assertFalse(keepsOtherModelFile(runtime, entry(5), "t9_ngram.lm", names))
    }

    @Test fun otherBundledFilesAreNotModels() {
        val runtime = temporary.newFolder()
        File(runtime, "rime_ice.schema.yaml").writeText("user edit")
        assertFalse(keepsOtherModelFile(runtime, "", "rime_ice.schema.yaml", names))
    }
}
