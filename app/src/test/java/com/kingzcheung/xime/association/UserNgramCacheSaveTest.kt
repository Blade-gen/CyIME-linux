package com.kingzcheung.xime.association

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UserNgramCacheSaveTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val file get() = File(app.filesDir, "user_ngram_cache.json")

    @Before fun clean() { file.delete() }

    private fun waitFor(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (condition()) return true; Thread.sleep(20) }
        return condition()
    }

    @Test fun typingDoesNotRewriteTheFileAfterEveryPause() {
        val cache = UserNgramCache(app)
        runBlocking { cache.initialize() }
        cache.saveDelayMs = 60_000L
        cache.recordInput("你好世界")
        Thread.sleep(800) // the old code wrote 500 ms after each commit
        cache.recordInput("你好")
        Thread.sleep(800)
        assertFalse(file.exists())
    }

    @Test fun hidingTheKeyboardSavesAtOnce() {
        val cache = UserNgramCache(app)
        runBlocking { cache.initialize() }
        cache.saveDelayMs = 60_000L
        cache.recordInput("你好世界")
        cache.flush()
        assertTrue(waitFor(3_000) { file.exists() })
        val saved = PersonalLearningData.decode(file.readText(), storedLocally = true)
        assertTrue(saved.bigrams.any { it.tokens == listOf("你", "好") })
    }

    @Test fun typingStillSavesWithinTheDelayWhileTheKeyboardStaysOpen() {
        val cache = UserNgramCache(app)
        runBlocking { cache.initialize() }
        cache.saveDelayMs = 200L
        cache.recordInput("你好世界")
        cache.recordInput("世界")
        assertTrue(waitFor(3_000) { file.exists() })
        assertEquals(2, PersonalLearningData.decode(file.readText(), storedLocally = true)
            .bigrams.single { it.tokens == listOf("世", "界") }.count)
    }

    @Test fun wordsCommittedOneByOneLearnHowTheyJoin() {
        val cache = UserNgramCache(app)
        runBlocking { cache.initialize() }
        cache.saveDelayMs = 60_000L
        cache.recordInput("我们")
        cache.recordInput("明天", preceding = "我们", previousCommit = "我们")
        cache.recordInput("开会", preceding = "我们明天", previousCommit = "明天")
        val data = cache.snapshot()
        // 词和词之间的字接续记上了，上文自己的组合（我们）只在它上屏时记过一次。
        assertEquals(1, data.bigrams.single { it.tokens == listOf("天", "开") }.count)
        assertEquals(1, data.trigrams.single { it.tokens == listOf("明", "天", "开") }.count)
        assertEquals(1, data.bigrams.single { it.tokens == listOf("我", "们") }.count)
        // 整词接续：打完「明天」联想出「开会」。
        assertEquals(listOf("开会"), cache.phraseCandidates("后天我们明天").words.map { it.first })
        assertEquals(setOf(PersonalContinuation("我们", "明天", 1), PersonalContinuation("明天", "开会", 1)), data.phrases.toSet())
        cache.flush()
        assertTrue(waitFor(3_000) { file.exists() })
        val saved = PersonalLearningData.decode(file.readText(), storedLocally = true)
        assertEquals(data.phrases.toSet(), saved.phrases.toSet())
        val reloaded = UserNgramCache(app)
        runBlocking { reloaded.initialize() }
        assertEquals(listOf("开会"), reloaded.phraseCandidates("明天").words.map { it.first })
    }

    @Test fun nothingLearnedMeansNothingWrittenOnHide() {
        val cache = UserNgramCache(app)
        runBlocking { cache.initialize() }
        cache.flush()
        Thread.sleep(300)
        assertFalse(file.exists())
    }

    @Config(sdk = [29], application = Application::class)
    @Test fun aPhraseLearnedDuringCompactionSurvivesTheNextSaveAndReopen() = runBlocking<Unit> {
        val cache = UserNgramCache(app).apply { saveDelayMs = 600_000L }
        cache.initialize()
        cache.importData(PersonalLearningData(bigrams = listOf(
            LearnedSequence(listOf("明", "天"), PersonalLearningData.MAX_COUNT)
        )))
        cache.recordInput("明天")
        cache.save { snapshot ->
            cache.recordInput("开会", preceding = "明天", previousCommit = "明天")
            snapshot.boundedForStorage().also { assertNotSame(snapshot, it) }
        }
        assertEquals(listOf("开会"), cache.phraseCandidates("明天").words.map { it.first })
        cache.save()
        val reopened = UserNgramCache(app)
        reopened.initialize()
        assertEquals(listOf(PersonalContinuation("明天", "开会", 1)), reopened.snapshot().phrases)
        assertTrue(reopened.snapshot().bigrams.all { it.count <= PersonalLearningData.MAX_COUNT })
    }

    @Config(sdk = [29], application = Application::class)
    @Test fun clearingDuringCompactionCannotRestoreTheOldObservations() = runBlocking<Unit> {
        val cache = UserNgramCache(app)
        cache.initialize()
        cache.importData(PersonalLearningData(bigrams = listOf(
            LearnedSequence(listOf("明", "天"), PersonalLearningData.MAX_COUNT)
        )))
        cache.recordInput("明天")
        lateinit var clearing: kotlinx.coroutines.Job
        cache.save { snapshot ->
            clearing = cache.clearAndSave()
            snapshot.boundedForStorage().also { assertNotSame(snapshot, it) }
        }
        clearing.join()
        assertFalse(clearing.isCancelled)
        val reopened = UserNgramCache(app)
        reopened.initialize()
        assertEquals(PersonalLearningData(), reopened.snapshot())
    }

    @Test fun failedMainFileMoveKeepsOldProfile() = runBlocking {
        val cache = UserNgramCache(app)
        cache.initialize()
        val old = PersonalLearningData(continuations = listOf(PersonalContinuation("下周", "出差", 3)))
        val next = PersonalLearningData(continuations = listOf(PersonalContinuation("明天", "开会", 2)))
        cache.importData(old)
        // 用非空目录挡住最后一次替换，模拟语料文件已落盘、主文件写入失败。
        val saved = File(app.filesDir, "previous.json")
        assertTrue(file.renameTo(saved))
        assertTrue(file.mkdir())
        val blocker = File(file, "block").apply { writeText("busy") }
        try {
            val error = runCatching { cache.importData(next) }.exceptionOrNull()
            assertTrue(error.toString(), error is java.io.IOException)
            assertEquals(old, cache.snapshot())
        } finally {
            assertTrue(blocker.delete())
            assertTrue(file.delete())
            assertTrue(saved.renameTo(file))
        }
        val reopened = UserNgramCache(app)
        reopened.initialize()
        assertEquals(old, reopened.snapshot())
        cache.importData(next)
        val retried = UserNgramCache(app)
        retried.initialize()
        assertEquals(next, retried.snapshot())
    }

    @Test fun referenceIsWrittenInTheSameEncodeAsBefore() {
        val data = PersonalLearningData(bigrams = listOf(LearnedSequence(listOf("你", "好"), 3)), recentInputs = listOf("你"))
        val ref = "a".repeat(64)
        val before = JSONObject(data.encode()).put("profileReference", ref)
        // Android 的 org.json 没有 similar()：转成 Map/List 比内容。
        assertEquals(plain(before), plain(JSONObject(data.encode(ref))))
        assertFalse(JSONObject(data.encode()).has("profileReference"))
    }
    private fun plain(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { plain(value.get(it)) }
        is org.json.JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
        else -> value
    }
}
