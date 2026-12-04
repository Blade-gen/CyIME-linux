package com.kingzcheung.xime.ui.render

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.data.PersonalKaomoji
import com.kingzcheung.xime.ui.keyboard.ExpressionTab
import com.kingzcheung.xime.ui.keyboard.KaomojiKeyboard
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h300dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalKaomojiRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun addConfirmReopenPickAndRemove() {
        val face = "(ʘ‿ʘ)ノ☆"
        val output = mutableListOf<String>()
        val shown = mutableStateOf(true)
        val dark = mutableStateOf(false)
        val context = rule.activity
        context.getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(ClipData.newPlainText("", face))
        rule.setContent {
            val text = if (dark.value) Color.White else Color.Black
            val accent = if (dark.value) Color(0xFF66D9E0) else Color(0xFF00777F)
            MaterialTheme {
                Box(Modifier.requiredSize(360.dp, 256.dp).background(if (dark.value) Color(0xFF24252C) else Color.White)) {
                    if (shown.value) KaomojiKeyboard(output::add, textColor = text, accentColor = accent,
                        leadingTabs = {
                            ExpressionTab("Emoji", false, text, accent) {}
                            ExpressionTab("颜文字", true, text, accent) {}
                        })
                }
            }
        }
        fun click(tag: String) = rule.onNodeWithTag(tag).assertIsDisplayed().performClick()
        rule.onNodeWithTag("kaomoji-category:0").assertIsSelected()
        click("kaomoji-personal")
        click("kaomoji-add")
        rule.onNodeWithTag("kaomoji-preview").assertTextEquals(face)
        capture("preview")
        click("kaomoji-cancel")
        assertTrue(PersonalKaomoji.get(context).isEmpty())
        click("kaomoji-add")
        click("kaomoji-confirm")
        rule.onNodeWithTag("kaomoji:$face").assertIsDisplayed()
        capture("light")
        rule.runOnIdle { shown.value = false }
        rule.runOnIdle { dark.value = true; shown.value = true }
        rule.onNodeWithTag("kaomoji-personal").assertIsSelected()
        capture("dark")
        click("kaomoji:$face")
        assertEquals(listOf(face), output)
        click("kaomoji-recent")
        rule.onNodeWithTag("kaomoji:$face").assertIsDisplayed()
        rule.onNodeWithTag("kaomoji-pages").performTouchInput { swipeLeft() }
        rule.onNodeWithTag("kaomoji-category:0").assertIsSelected()
        click("kaomoji-personal")
        click("kaomoji-remove:$face")
        click("kaomoji-cancel")
        click("kaomoji-remove:$face")
        click("kaomoji-confirm")
        rule.onNodeWithTag("kaomoji:$face").assertDoesNotExist()
        assertTrue(PersonalKaomoji.get(context).isEmpty())
        assertEquals(listOf(face), output)
    }

    private fun capture(name: String) {
        val dir = System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotBlank() } ?: return
        val root = rule.activity.window.decorView
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(Canvas(image)) }
        File(dir).mkdirs()
        File(dir, "kaomoji-personal-$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
