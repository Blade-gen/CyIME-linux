package com.kingzcheung.xime.ui.settings

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.clipboard.CLIPBOARD_SHOW_IN_BAR_KEY
import com.kingzcheung.xime.clipboard.CLIPBOARD_LIST_LAYOUT_KEY
import com.kingzcheung.xime.clipboard.migrateClipboardDisplayPrefs
import com.kingzcheung.xime.ui.menubar.CLIPBOARD_CARD_TEXT_SIZE_KEY
import com.kingzcheung.xime.ui.menubar.CLIPBOARD_CLOSE_AFTER_PASTE_KEY
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 设置 › 剪贴板：剪贴板 ⋯ 菜单里的开关和面板设置在这一页，写的是面板读的同一个值。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "zh-rCN-w400dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipboardPanelSettingsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    // 剪贴板单例会带着上一个测试的旧库连接进来（Illegal connection pointer）：前后各清一次。
    @Before fun dropStaleClipboard() = com.kingzcheung.xime.clipboard.ClipboardTestReset.reset()
    @After fun dropClipboard() = com.kingzcheung.xime.clipboard.ClipboardTestReset.reset()

    private val prefs get() = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("clipboard_board", Context.MODE_PRIVATE)

    @Test fun everyClipboardSettingIsOnThePageAndWritesThePanelsValue() {
        prefs.edit().clear().commit()
        rule.setContent { XimeTheme(darkTheme = false) { ClipboardPanelSettingsContent(onBack = {}, onNavigateToGroups = {}) } }
        listOf("排列", "文字大小", "最近图片", "剪贴板分组", "上屏后自动关闭剪贴板", "候选栏显示刚复制的内容", "保存", "数量上限", "保留时间").forEach {
            rule.onNodeWithText(it).performScrollTo()
        }
        // 12-07 去掉的三个数字档位不再出现。
        listOf("卡片显示行数", "图片高度", "显示几张图片").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNodeWithTag("clipboard-live-preview").assertExists()
        rule.onNodeWithTag("clipboard-layout-choice:list").performScrollTo().performClick()
        rule.onNodeWithText("上屏后自动关闭剪贴板").performScrollTo().performClick()
        rule.onNodeWithText("候选栏显示刚复制的内容").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.getBoolean(CLIPBOARD_LIST_LAYOUT_KEY, false))
        assertFalse(prefs.getBoolean(CLIPBOARD_CLOSE_AFTER_PASTE_KEY, true))
        assertFalse(prefs.getBoolean(CLIPBOARD_SHOW_IN_BAR_KEY, true))
        System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotEmpty() }?.let { out ->
            rule.onNodeWithTag("clipboard-live-preview").performScrollTo()
            rule.waitForIdle()
            val root = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { root.draw(android.graphics.Canvas(bitmap)) }
            File(out).mkdirs()
            File(out, "clipboard-panel-settings.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** 12-07：旧的「1 行」换成列表（#300 要的一条一行），其余旧值删掉；文字大小留着。 */
    @Test fun oldDisplayChoicesAreCleanedUpOnce() {
        prefs.edit().clear().putInt("card_max_lines", 1).putString("image_height", "low").putInt("recent_image_count", 8)
            .putInt(CLIPBOARD_CARD_TEXT_SIZE_KEY, 130).commit()
        assertEquals(true, migrateClipboardDisplayPrefs(prefs))
        assertFalse(prefs.contains("card_max_lines") || prefs.contains("image_height") || prefs.contains("recent_image_count"))
        assertEquals(130, prefs.getInt(CLIPBOARD_CARD_TEXT_SIZE_KEY, 100))
        // 选过 8 行的人照旧平铺（行数自己算）。
        prefs.edit().clear().putInt("card_max_lines", 8).commit()
        assertEquals(false, migrateClipboardDisplayPrefs(prefs))
        // 没有旧值时就是存着的平铺/列表。
        prefs.edit().clear().putBoolean(CLIPBOARD_LIST_LAYOUT_KEY, true).commit()
        assertEquals(true, migrateClipboardDisplayPrefs(prefs))
    }

    /** 用户 11-15：验证码、敏感内容、导出导入从「剪贴板与同步」挪到这一页；同步是插件，这里只有跳过去的入口。 */
    @Test fun movedItemsAreHereAndSyncIsOneTapAway() {
        var syncOpened = 0
        rule.setContent {
            XimeTheme(darkTheme = false) {
                ClipboardPanelSettingsContent(onBack = {}, onNavigateToGroups = {}, onNavigateToSync = { syncOpened++ })
            }
        }
        listOf("新短信验证码自动复制", "记录密码等敏感内容", "导出剪贴板", "导入剪贴板").forEach {
            rule.onAllNodesWithText(it).onFirst().performScrollTo()
        }
        rule.onNodeWithText("剪贴板同步").performScrollTo().performClick()
        assertEquals(1, syncOpened)
    }
}
