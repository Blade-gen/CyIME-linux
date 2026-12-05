package com.kingzcheung.xime.association

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.service.PredictionManager
import com.kingzcheung.xime.settings.IncognitoState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 群友 12-02「记不住词组的组合」：一个词一个词上屏打的「明天」「开会」，下次打完「明天」联想里要有整词「开会」，排在单字「开」前面。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NgramFusionPhraseTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun clean() { File(app.filesDir, "user_ngram_cache.json").delete() }

    private fun engine(): Pair<NgramFusionEngine, UserNgramCache> {
        val cache = UserNgramCache(app).apply { saveDelayMs = 600_000L }
        val engine = NgramFusionEngine(app, cache)
        assertTrue(runBlocking { engine.initialize() })
        return engine to cache
    }

    private fun typeWordByWord(cache: UserNgramCache, vararg words: String) {
        var context = ""
        var previous = ""
        for (word in words) {
            cache.recordInput(word, context, previous)
            context += word
            previous = word
        }
    }

    @Test fun aCombinationTypedTwiceLeadsTheAssociationAsAWholeWord() {
        val (engine, cache) = engine()
        assertNotEquals("开会", engine.fuseCandidates("明天", afterWholeWord = true).firstOrNull()?.text)
        typeWordByWord(cache, "明天", "开会")
        val once = engine.fuseCandidates("明天", afterWholeWord = true).map { it.text }
        assertTrue(once.indexOf("开会") in 0..4)
        typeWordByWord(cache, "明天", "开会")
        val twice = engine.fuseCandidates("明天", afterWholeWord = true).map { it.text }
        assertEquals("开会", twice.first())
        // 同一次打字记下的「天→开」不再让单字「开」排在整词前面。
        assertTrue("开" !in twice || twice.indexOf("开") > twice.indexOf("开会"))
    }

    @Test fun typedTogetherLearnsWholeWordsAndKeepsThemAcrossRestart() {
        val (engine, cache) = engine()
        fun observe(stage: String, model: NgramFusionEngine): Float {
            val row = model.fuseCandidates("智能", afterWholeWord = true)
            val rank = row.indexOfFirst { it.text == "联想" } + 1
            println("智能→联想 $stage rank=$rank row=" + row.take(12).joinToString { "${it.text}=${it.score}" })
            assertTrue("$stage 未在常规联想栏召回", rank in 1..10)
            return row[rank - 1].score
        }
        val cold = observe("新装", engine)
        assertTrue(engine.fuseCandidates("智能", true).take(3).any { it.text == "联想" })
        assertTrue(cache.snapshot().phrases.isEmpty())
        engine.recordUserInput("智能联想")
        val once = observe("整段一次", engine)
        assertTrue(once > cold)
        assertTrue(engine.fuseCandidates("智能", true).take(2).any { it.text == "联想" })
        repeat(3) { engine.recordUserInput("智能联想") }
        val learned = observe("整段四次", engine)
        assertTrue(learned > once)
        assertEquals("联想", engine.fuseCandidates("智能", true).first().text)
        assertEquals(listOf(PersonalContinuation("智能", "联想", 4)), cache.snapshot().phrases)
        assertFalse(engine.fuseCandidates("智能", true).any { it.text == "联" })
        // 同一批不依赖特例的搭配。一次上屏也要得到和分两次选词一样的观察次数。
        for ((left, right) in listOf("明天" to "开会", "配置" to "文件", "无线" to "调试", "离线" to "翻译")) {
            engine.recordUserInput(left + right)
            typeWordByWord(cache, left, right)
            assertTrue("$left → $right", PersonalContinuation(left, right, 2) in cache.snapshot().phrases)
        }
        runBlocking { engine.saveCache() }
        val (restored, _) = this.engine()
        assertEquals(learned, observe("重新加载", restored), 1e-6f)
        assertEquals("联想", restored.fuseCandidates("智能", true).first().text)
    }

    @Test fun evaluateNonProductPairsWithSeparateAndWholeCommits() {
        // 固定生活、工作和专业用语，不把漏掉的词写进产品表。分别统计学到和真正排进前三。
        val pairs = listOf(
            "航班延误", "快递柜子", "物流信息", "宿舍门禁", "高铁换乘", "订单退款",
            "预约挂号", "过敏反应", "牙齿矫正", "空调滤芯", "物业缴费", "地铁入口",
            "合同到期", "绩效考核", "报销流程", "项目进度", "财务审批", "会议纪要",
            "梯度下降", "缓存失效", "显存不足", "数据迁移", "模型蒸馏", "机械抓取",
        )
        for (separate in listOf(false, true)) {
            val (engine, cache) = engine()
            for (pair in pairs) {
                val left = pair.take(2)
                val right = pair.drop(2)
                fun rank() = engine.fuseCandidates(left, true).indexOfFirst { it.text == right } + 1
                val cold = rank()
                repeat(4) {
                    if (separate) typeWordByWord(cache, left, right) else engine.recordUserInput(pair)
                }
                val learned = cache.snapshot().phrases.singleOrNull { it.context == left && it.text == right }?.count ?: 0
                val after = rank()
                println("PAIR $separate $left $right $cold $learned $after")
                if (separate) assertEquals(pair, 4, learned)
                if (learned > 0) {
                    assertEquals(pair, 4, learned)
                    assertTrue(pair, after > 0)
                }
            }
        }
    }

    @Test fun olderCharacterOnlyDataCanSuggestAWordWithoutRecordingAnInference() {
        val (engine, cache) = engine()
        fun score() = engine.fuseCandidates("智能", true).firstOrNull { it.text == "联想" }?.score ?: 0f
        val prior = score()
        repeat(2) {
            engine.recordUserInput("智能@联想")
            engine.recordUserInput("智能🔑联想")
        }
        assertEquals(prior, score(), 1e-6f)
        assertTrue(cache.snapshot().trigrams.isEmpty())
        assertFalse("" in cache.snapshot().recentInputs)
        cache.recordInput("智能联想") // 旧格式：只有二元和三元记录
        assertEquals(prior, score(), 1e-6f)
        cache.recordInput("智能联想")
        val before = cache.snapshot()
        assertTrue(before.phrases.isEmpty())
        assertEquals(prior + NgramFusionEngine.USER_WEIGHT * .5f / NgramFusionEngine.USER_CONFIDENCE_EVENTS,
            score(), 1e-6f)
        assertEquals(before, cache.snapshot())
        // 真实选过同首字的其他词，不能把它的观察也算到推断的「联想」上。
        typeWordByWord(cache, "智能", "联动")
        assertEquals(prior, score(), 1e-6f)
    }

    @Test fun independentTrigramsNeverTakeTheFirstCharactersEntireScore() {
        val (engine, cache) = engine()
        fun scores() = engine.fuseCandidates("智能", true).associate { it.text to it.score }
        val before = scores()
        // 两组三元计数完全吻合，实际从未在同一句里接过「智能联想」。
        repeat(20) {
            cache.recordInput("智能联")
            cache.recordInput("我能联想")
        }
        val after = scores()
        val gain = after.getValue("联想") - before.getValue("联想")
        assertTrue(gain > 0f && gain < NgramFusionEngine.USER_WEIGHT / NgramFusionEngine.USER_CONFIDENCE_EVENTS)
        assertTrue(after.getValue("联") >= .75f * NgramFusionEngine.USER_WEIGHT)
        assertTrue(cache.snapshot().phrases.isEmpty())
    }

    @Test fun sameLastWordUsesBothTrustedCommitsAfterReload() = runBlocking<Unit> {
        assertTrue(AssociationManager.initialize(app))
        AssociationManager.importLearningData(app, PersonalLearningData(), merge = false)
        try {
            val manager = PredictionManager(app, this, {})
            fun type(vararg words: String) {
                manager.clearCommittedText()
                for (word in words) {
                    manager.appendCommittedText(word)
                    manager.recordInput(word)
                }
            }
            repeat(8) { type("公司", "明天", "开会") }
            repeat(2) { type("学校", "明天", "放假") }
            manager.clearCommittedText()
            manager.committedToEditor("公司", "昨天公司")
            manager.recordInput("公司")
            manager.committedToEditor("明天", "昨天公司明天")
            manager.recordInput("明天")
            manager.committedToEditor("出发", "今天公司明天出发")
            manager.recordInput("出发")
            val learned = AssociationManager.learningData(app).phrases
            assertFalse(learned.any { it.text == "出发" })
            assertTrue(PersonalContinuation("明天", "开会", 8) in learned)
            assertTrue(PersonalContinuation("学校明天", "放假", 2) in learned)
            AssociationManager.saveUserData()
            val restored = NgramFusionEngine(app, UserNgramCache(app))
            assertTrue(restored.initialize())
            for ((context, expected) in listOf("我们公司明天" to "开会", "我们学校明天" to "放假", "明天" to "开会")) {
                val row = restored.fuseCandidates(context, afterWholeWord = true).take(10).map { it.text }
                println("$context → $row")
                assertEquals("$context → $row", expected, row.firstOrNull())
            }
        } finally {
            AssociationManager.saveUserData()
            AssociationManager.release()
        }
    }

    @Test fun firstCommitsWhileTheTableIsColdKeepTheirOriginalWordBoundary() = runBlocking<Unit> {
        AssociationManager.importLearningData(app, PersonalLearningData(), merge = false)
        AssociationManager.release()
        try {
            kotlinx.coroutines.coroutineScope {
                val manager = PredictionManager(app, this, {})
                manager.appendCommittedText("智能")
                manager.recordInput("智能")
                manager.appendCommittedText("联想")
                manager.recordInput("联想")
                manager.clearCommittedText()
            }
            assertEquals(listOf(PersonalContinuation("智能", "联想", 1)), AssociationManager.learningData(app).phrases)
        } finally {
            AssociationManager.saveUserData()
            AssociationManager.release()
        }
    }

    @Test fun aNewFieldWithTheSameEndingDoesNotInheritThePreviousFieldsWord() = runBlocking<Unit> {
        assertTrue(AssociationManager.initialize(app))
        AssociationManager.importLearningData(app, PersonalLearningData(), merge = false)
        try {
            val manager = PredictionManager(app, this, {})
            manager.appendCommittedText("明天")
            manager.recordInput("明天")
            manager.clearCommittedText()
            // 新框里本来就写着「明天」，宿主在上屏后返回完整的光标前内容。
            manager.replaceCommittedText("明天开会")
            manager.recordInput("开会")
            assertTrue(AssociationManager.learningData(app).trigrams.isEmpty())
            manager.appendCommittedText("讨论")
            manager.recordInput("讨论")
            assertEquals(listOf(PersonalContinuation("开会", "讨论", 1)), AssociationManager.learningData(app).phrases)
        } finally {
            AssociationManager.saveUserData()
            AssociationManager.release()
        }
    }

    @Test fun privatePastedAndDeletedContextNeverEntersLearnedNgrams() = runBlocking<Unit> {
        assertTrue(AssociationManager.initialize(app))
        AssociationManager.importLearningData(app, PersonalLearningData(), merge = false)
        val manual = IncognitoState.manual
        try {
            val manager = PredictionManager(app, this, {})
            fun type(text: String) {
                manager.appendCommittedText(text)
                manager.recordInput(text)
            }
            IncognitoState.manual = true
            type("私密")
            IncognitoState.manual = false
            type("开会")
            manager.replaceCommittedText("开会粘贴") // 粘贴只更新显示上文
            type("明天")
            manager.deleteLastChar()
            type("智")
            type("能")
            type("联")
            type("想")
            val data = AssociationManager.learningData(app)
            assertEquals(setOf("开会", "明天", "智能", "能联", "联想"),
                data.bigrams.map { it.tokens.joinToString("") }.toSet())
            assertEquals(setOf("智能联", "能联想"), data.trigrams.map { it.tokens.joinToString("") }.toSet())
            assertTrue(data.phrases.isEmpty())
            assertEquals("开会明天智能联想", data.recentInputs.joinToString(""))
        } finally {
            IncognitoState.manual = manual
            AssociationManager.saveUserData()
            AssociationManager.release()
        }
    }
}
