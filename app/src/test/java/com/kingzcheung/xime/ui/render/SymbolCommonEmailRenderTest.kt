package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.ui.keyboard.SymbolKeyboardLayout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 符号面板「常用」页补了 ℃ 等两排、新加「@」邮箱后缀页（用户 11-25）。
 * 点邮箱后缀原样上屏；设了 CYIME_RENDER_OUT 时另外出两页的图看排版。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SymbolCommonEmailRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun commonPageHasCelsiusAndEmailPageCommitsWholeSuffix() {
        com.kingzcheung.xime.ui.keyboard.AppFonts.initialize(rule.activity)
        val commits = mutableListOf<String>()
        rule.setContent {
            MaterialTheme {
                SymbolKeyboardLayout(onSelect = { commits += "select:$it" }, onSelectExact = { commits += it },
                    onBack = {}, onNumber = {},
                    backgroundColor = Color(0xFFE9EBEF), textColor = Color.Black, accentColor = Color(0xFF3D7BFF),
                    keyBgColor = Color.White, modifier = Modifier.size(400.dp, 280.dp))
            }
        }
        val out = System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotEmpty() }?.let { File(it).apply { mkdirs() } }
        fun shot(name: String) {
            out ?: return
            val root = rule.activity.window.decorView
            val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { root.draw(android.graphics.Canvas(full)) }
            File(out, "$name.png").outputStream().use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.onNodeWithTag("symbol-grid:common").performScrollToNode(hasTestTag("symbol-key:℃"))
        shot("symbol-common")
        rule.onNodeWithTag("symbol-category:emailSuffixes", useUnmergedTree = true).performScrollTo().performClick()
        rule.waitForIdle()
        shot("symbol-email")
        rule.onNodeWithTag("symbol-key:@outlook.com", useUnmergedTree = true).performClick()
        assertEquals(listOf("@outlook.com"), commits)
    }
}
