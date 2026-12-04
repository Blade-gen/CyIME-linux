package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.*
import com.kingzcheung.xime.ui.keyboard.EditKeyboardLayout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 11-30 他定：编辑面板长按段尾打 Tab、长按段首打 Shift+Tab，键上有一眼看懂的动画；点按照旧是段尾、段首。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w440dp-h760dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorTabKeyTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun tappingParagraphEdgesAgainReachesTheDocumentEdges() {
        val editor = EditText(rule.activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val service = mock<XimeInputMethodService> {
            on { uiState } doReturn mutableStateOf(InputUIState(toolPanelInputFocused = true))
            on { currentInputConnection } doReturn editor.onCreateInputConnection(EditorInfo())
        }
        val controller = ImeSchemaController(service)
        val text = "开头\n" + "跨过自动折行".repeat(60) + "\n最后一段"
        try {
            ToolPanelEditTextHolder.editText = editor
            rule.setContent {
                Column {
                    AndroidView({ editor }, Modifier.fillMaxWidth().height(120.dp))
                    EditKeyboardLayout(onAction = controller::handleToolbarEditingAction, onBack = {},
                        backgroundColor = Color.DarkGray, textColor = Color.White, accentColor = Color.Cyan,
                        keyBgColor = Color.Gray, modifier = Modifier.fillMaxWidth().height(240.dp))
                }
            }
            rule.runOnIdle {
                editor.requestFocus()
                editor.setText(text)
            }
            for (toEnd in listOf(false, true)) {
                rule.runOnIdle { editor.setSelection(150) }
                val key = rule.onNodeWithContentDescription(if (toEnd) "段尾" else "段首")
                assertTrue(key.fetchSemanticsNode().config[SemanticsActions.OnClick].label.orEmpty().contains("全文"))
                key.performTouchInput { click() }
                rule.runOnIdle { assertEquals(if (toEnd) text.lastIndexOf('\n') else 3, editor.selectionStart) }
                key.performTouchInput { click() }
                rule.runOnIdle {
                    assertEquals(if (toEnd) text.length else 0, editor.selectionStart)
                    assertEquals(editor.selectionStart, editor.selectionEnd)
                    assertEquals(text, editor.text.toString())
                }
            }
            System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotBlank() }?.let { out ->
                val root = rule.activity.window.decorView
                val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                rule.runOnIdle { root.draw(Canvas(image)) }
                File(out).mkdirs()
                File(out, "editor-document-end.png").outputStream().use {
                    image.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        } finally { ToolPanelEditTextHolder.editText = null }
    }

    @Test fun holdingParagraphEndTypesTabWithVisibleFeedbackAndTapStillMoves() {
        val editor = EditText(rule.activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val service = mock<XimeInputMethodService> {
            on { uiState } doReturn mutableStateOf(InputUIState(toolPanelInputFocused = true))
            on { currentInputConnection } doReturn editor.onCreateInputConnection(EditorInfo())
        }
        val controller = ImeSchemaController(service)
        val actions = mutableListOf<String>()
        try {
            ToolPanelEditTextHolder.editText = editor
            rule.setContent {
                Column {
                    AndroidView({ editor }, Modifier.fillMaxWidth().height(60.dp))
                    EditKeyboardLayout(onAction = { actions.add(it); controller.handleToolbarEditingAction(it) }, onBack = {},
                        backgroundColor = Color.DarkGray, textColor = Color.White, accentColor = Color.Cyan, keyBgColor = Color.Gray,
                        modifier = Modifier.fillMaxWidth().height(240.dp))
                }
            }
            rule.runOnIdle {
                editor.requestFocus()
                editor.setText("ab")
                editor.setSelection(1)
            }
            rule.onNodeWithTag("editor-tab-feedback", useUnmergedTree = true).assertDoesNotExist()
            rule.mainClock.autoAdvance = false
            rule.onNodeWithContentDescription("段尾").performTouchInput { longClick() }
            rule.mainClock.advanceTimeBy(100)
            // 动画在手指还按着、刚打出 Tab 时就出来：→| 和「Tab」。
            rule.onNodeWithTag("editor-tab-feedback", useUnmergedTree = true).assertExists()
            rule.onNodeWithText("Tab", useUnmergedTree = true).assertExists()
            rule.mainClock.advanceTimeBy(1500)
            rule.mainClock.autoAdvance = true
            rule.onNodeWithTag("editor-tab-feedback", useUnmergedTree = true).assertDoesNotExist()
            rule.runOnIdle {
                assertEquals(listOf("tab"), actions)
                assertEquals("a\tb", editor.text.toString())
            }
            rule.onNodeWithContentDescription("段尾").performTouchInput { click() }
            rule.runOnIdle { assertEquals(listOf("tab", "end"), actions) }
            rule.onNodeWithContentDescription("段首").performTouchInput { longClick() }
            rule.runOnIdle { assertEquals(listOf("tab", "end", "shift_tab"), actions) }
        } finally { ToolPanelEditTextHolder.editText = null }
    }

    @Test fun selectionModeKeepsParagraphKeysAsSelection() {
        val actions = mutableListOf<String>()
        rule.setContent {
            EditKeyboardLayout(onAction = { actions.add(it) }, onBack = {},
                backgroundColor = Color.DarkGray, textColor = Color.White, accentColor = Color.Cyan, keyBgColor = Color.Gray,
                modifier = Modifier.fillMaxWidth().height(240.dp))
        }
        rule.onNodeWithContentDescription("选择").performTouchInput { click() }
        rule.onNodeWithContentDescription("段尾").performTouchInput { longClick() }
        rule.runOnIdle {
            assertFalse(actions.toString(), "tab" in actions)
            assertTrue(actions.toString(), "select_paragraph_end" in actions)
        }
    }

    @Test fun tabKeysAreRealKeyEventsWithShiftForBackward() {
        val connection = mock<InputConnection> { on { sendKeyEvent(any()) } doReturn true }
        assertTrue(EditorTabKey.send(connection, backward = false))
        assertTrue(EditorTabKey.send(connection, backward = true))
        val events = argumentCaptor<KeyEvent>()
        verify(connection, times(4)).sendKeyEvent(events.capture())
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP, KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP),
            events.allValues.map { it.action })
        assertTrue(events.allValues.all { it.keyCode == KeyEvent.KEYCODE_TAB })
        assertEquals(listOf(false, false, true, true), events.allValues.map { it.isShiftPressed })
        assertEquals(false, EditorTabKey.backwardFor("tab"))
        assertEquals(true, EditorTabKey.backwardFor("shift_tab"))
        assertNull(EditorTabKey.backwardFor("end"))
    }
}
