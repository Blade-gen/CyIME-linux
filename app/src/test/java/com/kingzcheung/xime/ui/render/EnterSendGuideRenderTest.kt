package com.kingzcheung.xime.ui.render

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.settings.KeyTipsSettings
import com.kingzcheung.xime.ui.settings.LayoutDisplaySettingsContent
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnterSendGuideRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun safeDefaultTeachesShortcutAndOptInTeachesLongPress() {
        val context = rule.activity
        assertFalse(SettingsPreferences.isEnterSendsEnabled(context))
        rule.setContent { XimeTheme { LayoutDisplaySettingsContent(onBack = {}) } }
        rule.onNodeWithText("回车发送").performScrollTo().assertIsDisplayed()
        // 未启用输入法时底部有悬浮按钮，把开关滚到中间再点。
        rule.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) {
            it(0f, with(rule.density) { 240.dp.toPx() })
        }
        rule.onNodeWithText("回车换行，!@# + 回车发送").assertIsDisplayed()
        capture("enter-default")
        rule.onNodeWithText("回车发送").performClick()
        rule.onNodeWithText("应用支持时点按发送，长按换行").assertIsDisplayed()
        assertTrue(SettingsPreferences.isEnterSendsEnabled(context))
        capture("enter-send")
        rule.onNodeWithText("回车发送").performClick()
        assertFalse(SettingsPreferences.isEnterSendsEnabled(context))
    }

    @Test fun instructionsIncludeOneFingerGestureAndHostLimitation() {
        rule.setContent {
            XimeTheme(darkTheme = true) {
                Column(Modifier.background(MaterialTheme.colorScheme.background)
                    .verticalScroll(rememberScrollState()).padding(16.dp)) { KeyTipsSettings() }
            }
        }
        rule.onNodeWithText("有些应用会把换行显示为空格", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("从 !@# 拖到回车上松手", substring = true).assertIsDisplayed()
        capture("enter-tips")
    }

    private fun capture(name: String) {
        val dir = System.getenv("CYIME_RENDER_OUT") ?: return
        rule.runOnIdle {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
