package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.EnglishNextWords
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.settings.EnglishSuggestionToggles
import com.kingzcheung.xime.ui.settings.PredictionSwitches
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PredictionSwitchesRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun independentRowsShareTheEnglishInputChoices() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        KeyboardThemes.initFromConfig(app)
        SettingsPreferences.getPrefsPublic(app).edit().clear()
            .putBoolean(SettingsPreferences.KEY_SMART_PREDICTION_ENABLED, false).commit()
        val chinese = mutableStateOf(SettingsPreferences.isSmartPredictionEnabled(app))
        val englishPage = mutableStateOf(false)
        val dark = mutableStateOf(false)
        rule.setContent {
            XimeTheme(darkTheme = dark.value) {
                Surface {
                    Column(Modifier.padding(16.dp)) {
                        if (englishPage.value) EnglishSuggestionToggles()
                        else PredictionSwitches(chinese.value, loading = false) {
                            SettingsPreferences.setSmartPredictionEnabled(app, it)
                            chinese.value = it
                        }
                    }
                }
            }
        }
        val switches = rule.onAllNodes(isToggleable(), useUnmergedTree = true)
        fun verify(zh: Boolean, completion: Boolean, next: Boolean) {
            switches.assertCountEquals(3)
            listOf(zh, completion, next).forEachIndexed { index, on ->
                if (on) switches[index].assertIsOn() else switches[index].assertIsOff()
            }
            assertEquals(zh, SettingsPreferences.isSmartPredictionEnabled(app))
            assertEquals(completion, SettingsPreferences.isDirectWordCompletionEnabled(app))
            assertEquals(next, EnglishNextWords.isEnabled(app))
        }
        fun capture(name: String) {
            val output = System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotBlank() } ?: return
            val root = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { root.draw(android.graphics.Canvas(bitmap)) }
            File(output).mkdirs()
            File(output, "prediction-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        verify(false, false, false)
        rule.onNodeWithText("英文补全建议").performClick()
        verify(false, true, false)
        rule.onNodeWithText("英文下一词").performClick()
        verify(false, true, true)
        capture("english")
        rule.runOnIdle { englishPage.value = true }
        switches.assertCountEquals(2)
        switches[0].assertIsOn().performClick()
        switches[1].assertIsOn().performClick()
        rule.runOnIdle { englishPage.value = false; dark.value = true }
        rule.onNodeWithText("中文上屏联想").performClick()
        verify(true, false, false)
        capture("chinese")
    }
}
