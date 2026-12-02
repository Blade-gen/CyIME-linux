package com.kingzcheung.xime.association

import android.app.Application
import androidx.test.core.app.ApplicationProvider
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
}
