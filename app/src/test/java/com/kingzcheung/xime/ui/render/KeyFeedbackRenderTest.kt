package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.KeyEffectPreferences
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.settings.KeyVisualEffectSettings
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.XimeTheme
import com.kingzcheung.xime.viewmodel.KeyEffectSettingsViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h960dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyFeedbackRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun presetsChangeOnlyVisualFeedbackAndPreviewRespondsToTouch() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val model = KeyEffectSettingsViewModel(app)
        val prefs = SettingsPreferences.getPrefsPublic(app)
        val original = model.uiState.value
        val idle = SettingsPreferences.getSttEngineIdleMinutes(app)
        val bubble = SettingsPreferences.shouldShowPressBubble(app)
        rule.setContent {
            XimeTheme(darkTheme = false) {
                val state by model.uiState.collectAsState()
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    KeyVisualEffectSettings(state.keyGlowEnabled, state.keyAnimationEnabled,
                        model::setKeyGlowEnabled, model::setKeyAnimationEnabled,
                        state.gapLight, model::setGapLightEnabled, model::setGapLight,
                        state.keyHighlightEnabled, model::setKeyHighlightEnabled, model::setVisualPreset)
                }
            }
        }
        val key = rule.onNodeWithText("A", useUnmergedTree = true)
        fun frame(name: String): Bitmap {
            rule.waitForIdle()
            val rect = key.fetchSemanticsNode().boundsInWindow
            val view = rule.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { view.draw(android.graphics.Canvas(image)) }
            System.getenv("CYIME_RENDER_OUT")?.let {
                File(it).mkdirs()
                File(it, "feedback-$name.png").outputStream().use { stream ->
                    image.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
            }
            return Bitmap.createBitmap(image, rect.center.x.toInt() - 42, rect.center.y.toInt() - 36, 84, 72)
        }
        model.setGapLightEnabled(true)
        for ((label, id) in listOf("关闭" to "off", "仅亮灭" to "simple", "炫光" to "glow")) {
            rule.onNodeWithText(label).performClick()
            rule.waitForIdle()
            val input = KeyboardInputPreferences.read(app)
            assertEquals(id != "off", input.keyHighlightEnabled)
            assertEquals(id == "glow", input.keyAnimationEnabled)
            assertEquals(id == "glow", input.keyGlowEnabled)
            assertFalse(input.gapLight.enabled)
            assertEquals(original.soundEnabled, model.uiState.value.soundEnabled)
            assertEquals(original.hapticMode, model.uiState.value.hapticMode)
            assertEquals(idle, SettingsPreferences.getSttEngineIdleMinutes(app))
            assertEquals(bubble, SettingsPreferences.shouldShowPressBubble(app))
            val before = frame("$id-before")
            key.performTouchInput { down(center) }
            val held = frame("$id-down")
            key.performTouchInput { up() }
            val after = frame("$id-up")
            assertEquals(id, id == "off", before.sameAs(held))
            assertTrue(id, before.sameAs(after))
        }
        rule.onNodeWithText("按下亮起").performClick()
        rule.waitForIdle()
        assertFalse(KeyEffectPreferences.highlightEnabled(prefs))
        assertTrue(KeyEffectPreferences.glowEnabled(prefs))
        assertTrue(KeyEffectPreferences.animationEnabled(prefs))
    }
}
