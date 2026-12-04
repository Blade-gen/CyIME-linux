package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.service.CandidateState
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardView
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HandwritingAssociationRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun confirmedHandwritingShowsSelectableAssociationsInHalfAndFullScreen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val vm = spy(KeyboardViewModel(app))
        vm.enterTemporaryHandwriting()
        val selected = mutableListOf<Int>()
        val candidates = mutableStateOf(CandidateState())
        val state = mutableStateOf(KeyboardUiState(currentSchemaId = "t9_pinyin"))
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {},
            onAssociationSelect = { selected += it })
        doReturn(mock<T9InputController>()).whenever(vm).bindT9Controller(callbacks)
        rule.setContent { MaterialTheme {
            KeyboardView(vm, state.value, callbacks, Modifier.width(400.dp).height(340.dp),
                candidateState = candidates, inputSessionManagedByHost = true)
        } }
        rule.onNodeWithText("世界").assertDoesNotExist()
        rule.runOnIdle { candidates.value = CandidateState(associationCandidates = listOf("世界", "朋友")) }
        render("handwriting-association-half")
        rule.onNodeWithText("世界").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf(0), selected) }
        render("handwriting-association-half")
        rule.runOnIdle { state.value = state.value.copy(handwritingExpanded = true) }
        rule.onNodeWithText("朋友").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf(0, 1), selected) }
        render("handwriting-association-full")
        rule.runOnIdle { state.value = state.value.copy(isAsciiMode = true) }
        rule.onNodeWithText("世界").assertDoesNotExist()
        rule.runOnIdle { state.value = state.value.copy(isAsciiMode = false) }
        rule.onNodeWithText("世界").assertIsDisplayed()
        rule.runOnIdle { candidates.value = CandidateState() }
        rule.onNodeWithText("世界").assertDoesNotExist()
    }

    private fun render(name: String) {
        val out = System.getenv("CYIME_RENDER_OUT") ?: return
        rule.waitForIdle()
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(android.graphics.Canvas(bitmap)) }
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
