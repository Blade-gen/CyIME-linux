package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.service.InputUIState
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.LayoutKind
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class T9EnglishHeightRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun languageSwitchKeepsTheSameKeyboardFrameWithAndWithoutDigits() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        KeysConfigHelper.loadConfig(app)
        KeysConfigHelper.setActiveKeyboardSchema("t9_pinyin")
        assertEquals(LayoutKind.T9, InputUIState(currentSchemaId = "t9_pinyin", isAsciiMode = true).nativeKeyboardLayout())
        KeyboardThemes.reload(app)
        AppFonts.initialize(app)
        val vm = spy(KeyboardViewModel(app))
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {})
        val t9 = mock<T9InputController> {
            on { leftPanelState } doReturn T9InputController.LeftPanelState.IDLE
            on { firstOptions } doReturn emptyList()
        }
        doReturn(t9).whenever(vm).bindT9Controller(callbacks)
        vm.dispatch(KeyboardDispatchAction.InputSessionStarted(false, "t9_pinyin"))
        var ascii by mutableStateOf(false)
        SettingsPreferences.setNumberRowEnabled(app, false)
        rule.setContent {
            val state = InputUIState(currentSchemaId = "t9_pinyin", isAsciiMode = ascii)
            val frame = protectKeyboardSize(360, 360, 280, 0, KeyboardAspectLimits.forLayout(state.inputProfile.layout.kind),
                letterDefaults = letterKeyboardDefaults(state.inputProfile, 800, ascii),
                keepT9Height = ascii && state.nativeKeyboardLayout() == LayoutKind.T9)
            KeyboardView(vm, KeyboardUiState(currentSchemaId = state.currentSchemaId, isAsciiMode = ascii,
                keyboardHeightDp = frame.height, themeId = "soft_blue"), callbacks,
                Modifier.requiredSize(frame.width.dp, frame.height.dp).testTag("switch-frame"),
                inputSessionManagedByHost = true)
        }
        for ((name, english, numberRow) in listOf(Triple("t9", false, false), Triple("english", true, false),
            Triple("english-digits", true, true), Triple("t9-return", false, true))) {
            rule.runOnIdle {
                ascii = english
                SettingsPreferences.setNumberRowEnabled(app, numberRow)
                vm.dispatch(KeyboardDispatchAction.AsciiModeChanged(english, "t9_pinyin"))
            }
            rule.waitForIdle()
            val frame = rule.onNodeWithTag("switch-frame", true).fetchSemanticsNode().boundsInWindow
            assertEquals(name, 280f, frame.height, 1f)
            val key = if (english) "qwerty-delete-key" else "t9-delete-key"
            rule.onNodeWithTag(key, true).assertExists()
            // KeyboardView reads persisted preferences and installs its own composition local.
            val row = rule.onNodeWithTag("number-row", true)
            if (english && numberRow) row.assertExists() else row.assertDoesNotExist()
            System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotBlank() }?.let { out ->
                val image = Bitmap.createBitmap(frame.width.toInt(), frame.height.toInt(), Bitmap.Config.ARGB_8888)
                rule.runOnIdle {
                    rule.activity.window.decorView.draw(android.graphics.Canvas(image).apply { translate(-frame.left, -frame.top) })
                }
                File(out).mkdirs()
                File(out, "switch-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
