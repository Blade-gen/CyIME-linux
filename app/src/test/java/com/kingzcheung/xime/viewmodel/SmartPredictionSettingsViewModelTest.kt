package com.kingzcheung.xime.viewmodel

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.association.AssociationManager
import com.kingzcheung.xime.association.NgramFusionEngine
import com.kingzcheung.xime.association.PersonalContinuation
import com.kingzcheung.xime.association.PersonalLearningData
import com.kingzcheung.xime.association.UserNgramCache
import com.kingzcheung.xime.settings.SettingsPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SmartPredictionSettingsViewModelTest {
    @Test fun txtImportPersists() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SettingsPreferences.setSmartPredictionEnabled(app, false)
        AssociationManager.release()
        val previous = PersonalContinuation("下周", "出差", 3)
        runBlocking {
            AssociationManager.importLearningData(app, PersonalLearningData(continuations = listOf(previous)), merge = false)
        }
        val page = SmartPredictionSettingsViewModel(app)
        val source = File(app.cacheDir, "personal.txt").apply { writeText("明天开会。明天开会") }
        // 即使从「替换」入口选到普通文本，也不能抹掉用户已有的搭配。
        page.importLearningData(Uri.fromFile(source), merge = false)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (page.uiState.value.toastMessage == null && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val state = page.uiState.value
        assertTrue(state.toString(), state.learningStatus.contains("文字文件只新增"))
        assertEquals(2, state.profileSize)
        assertTrue(!AssociationManager.isInitialized())

        // 从磁盘重读，避免只验证导入过程里的临时内存。
        val engine = NgramFusionEngine(app, UserNgramCache(app))
        runBlocking { assertTrue(engine.initialize()) }
        assertEquals(setOf(previous, PersonalContinuation("明天", "开会", 2)),
            engine.learningData().continuations.toSet())
        assertEquals("开会", engine.fuseCandidates("明天", afterWholeWord = true).first().text)
    }
}
