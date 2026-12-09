package com.kingzcheung.xime.ui.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.speech.VoiceTextCorrectionApi
import com.kingzcheung.xime.ui.settings.OnlineTextCorrectionSection
import com.kingzcheung.xime.ui.settings.searchSettings
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "zh-rCN-w360dp-h920dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpeechOnlineCorrectionRenderTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun onlineTextCorrectionSectionRendersFullRowSwitchTimeoutTiersAndConfig() {
        val ctx = rule.activity
        SettingsPreferences.setSttUseLocal(ctx, true)
        VoiceTextCorrectionApi.save(
            ctx,
            VoiceTextCorrectionApi.Config("https://api.deepseek.com/v1", "sk-render-key-919", "deepseek-chat"),
        )
        SettingsPreferences.setSttOnlineCorrection(ctx, true)
        SettingsPreferences.setSttOnlineCorrectionTimeoutMs(ctx, 600)

        rule.setContent {
            XimeTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OnlineTextCorrectionSection(useLocal = true)
                }
            }
        }

        rule.onNodeWithText("在线文本校正").assertIsDisplayed()
        rule.onNodeWithText("本地识别后在线校正").assertIsDisplayed()
        rule.onNodeWithText("校正等待上限").assertIsDisplayed()
        rule.onNodeWithTag("speech-correction-timeout:200").assertIsDisplayed().assertIsEnabled()
        rule.onNodeWithTag("speech-correction-timeout:600").assertIsDisplayed().assertIsEnabled()
        rule.onNodeWithTag("speech-correction-timeout:1000").assertIsDisplayed().assertIsEnabled()
        rule.onNodeWithText("DeepSeek").assertIsDisplayed()
        rule.onNodeWithTag("speech-correction-api-test").assertIsDisplayed().assertIsEnabled()

        // Expand endpoint details so screenshot verifies URL + Key + Model layout as well
        rule.onNodeWithText("修改校正接口配置").performClick()
        rule.onNodeWithTag("speech-correction-api-url").assertIsDisplayed()
        rule.onNodeWithTag("speech-correction-api-model").assertIsDisplayed()

        // Verify settings search finds both new rows directly
        assertTrue(searchSettings("在线校正").any { it.title == "本地识别后在线校正" })
        assertEquals("校正等待上限", searchSettings("校正等待上限").first().title)

        System.getenv("CYIME_RENDER_OUT")?.let { outDir ->
            File(outDir).mkdirs()
            rule.runOnIdle {
                val view = rule.activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                File(outDir, "online-text-correction.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
    }
}
