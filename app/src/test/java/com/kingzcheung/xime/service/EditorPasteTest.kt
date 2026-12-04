package com.kingzcheung.xime.service

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.*

/** 用户 11-30：粘贴必须在任何应用、任何输入框都能用。应用能粘上的照旧交给应用，粘不上的输入法自己上屏。 */
class EditorPasteTest {
    @Test fun emptySelectionIsDistinctFromReversedOrUnavailableSelection() {
        val ic = mock<InputConnection>()
        val selection = ExtractedText()
        whenever(ic.getExtractedText(any(), any())).thenReturn(selection)
        for ((start, end) in listOf(0 to 0, 7 to 7, 1 to 4, 4 to 1, -1 to -1)) {
            selection.selectionStart = start
            selection.selectionEnd = end
            assertEquals(start >= 0 && start == end, ic.hasEmptySelection())
        }
        selection.selectionStart = 0
        selection.selectionEnd = 0
        whenever(ic.getSelectedText(0)).thenReturn("实际选中的内容")
        assertFalse(ic.hasEmptySelection())
        whenever(ic.getExtractedText(any(), any())).thenReturn(null).thenThrow(IllegalStateException())
        assertFalse(ic.hasEmptySelection())
        assertFalse(ic.hasEmptySelection())
    }

    private var clip: String? = "剪贴板文字"
    private val committed = mutableListOf<String>()
    private val scheduled = mutableListOf<Runnable>()
    private val logs = mutableListOf<String>()
    private var current = true
    private val paste = EditorPaste(
        readClipboardText = { clip },
        commit = { committed += it },
        schedule = { _, check -> scheduled += check },
        unschedule = { scheduled -= it },
        log = { logs += it },
    )

    /** 一个假输入框：[onPaste] 决定应用收到粘贴后做什么，[accepts] 决定它回不回 true。 */
    private class Field(var text: String, var caret: Int = text.length) {
        var accepts = true
        var readable = true
        var onPaste: (Field) -> Unit = { it.insert("剪贴板文字") }
        fun insert(s: String) { text = text.substring(0, caret) + s + text.substring(caret); caret += s.length }
        val ic: InputConnection = mock {
            on { performContextMenuAction(any()) } doAnswer { if (accepts) onPaste(this@Field); accepts }
            on { getExtractedText(any(), any()) } doAnswer {
                if (!readable) null else ExtractedText().also { e ->
                    e.text = text; e.startOffset = 0; e.selectionStart = caret; e.selectionEnd = caret
                }
            }
        }
    }

    private fun runChecks() = scheduled.toList().also { scheduled.clear() }.forEach { it.run() }

    @Test fun `field that pastes by itself is left alone`() {
        val field = Field("你好")
        assertTrue(paste.paste(field.ic, plain = false) { current })
        verify(field.ic).performContextMenuAction(android.R.id.paste)
        runChecks()
        assertEquals("你好剪贴板文字", field.text)
        assertTrue(committed.isEmpty())
        assertTrue(logs.isEmpty())
    }

    @Test fun `plain paste asks for paste as plain text first`() {
        val field = Field("你好")
        paste.paste(field.ic, plain = true) { current }
        verify(field.ic).performContextMenuAction(android.R.id.pasteAsPlainText)
        runChecks()
        assertTrue(committed.isEmpty())
    }

    @Test fun `field that refuses paste gets the clipboard text at once`() {
        // 自己画的输入框、游戏：BaseInputConnection 默认不接粘贴。
        val field = Field("你好").apply { accepts = false }
        assertTrue(paste.paste(field.ic, plain = false) { current })
        assertEquals(listOf("剪贴板文字"), committed)
        assertTrue(scheduled.isEmpty())
    }

    @Test fun `field that accepts but pastes nothing gets the clipboard text after the wait`() {
        // 应用被关了剪贴板权限：TextView 读到空剪贴板什么都不做，照样回 true。
        val field = Field("你好").apply { onPaste = {} }
        assertTrue(paste.paste(field.ic, plain = false) { current })
        assertTrue(committed.isEmpty())
        runChecks()
        assertEquals(listOf("剪贴板文字"), committed)
        assertTrue(logs.single().contains("unchanged"))
    }

    @Test fun `slow host that pastes before the check is not pasted twice`() {
        // WebView：粘贴要绕一趟网页进程，回 true 时字还没变，核对时已经粘上。
        val field = Field("你好").apply { onPaste = {} }
        paste.paste(field.ic, plain = false) { current }
        field.insert("剪贴板文字")
        runChecks()
        assertTrue(committed.isEmpty())
    }

    @Test fun `no fallback after switching fields or starting to type`() {
        val field = Field("你好").apply { onPaste = {} }
        paste.paste(field.ic, plain = false) { current }
        current = false
        runChecks()
        assertTrue(committed.isEmpty())
    }

    @Test fun `typing during the wait counts as changed`() {
        val field = Field("你好").apply { onPaste = {} }
        paste.paste(field.ic, plain = false) { current }
        field.insert("啊")
        runChecks()
        assertTrue(committed.isEmpty())
    }

    @Test fun `unreadable field that accepts paste is trusted`() {
        // 读不出输入框就核对不了：交给应用，免得粘两遍。
        val field = Field("你好").apply { readable = false; onPaste = {} }
        val ic = field.ic
        whenever(ic.getTextBeforeCursor(any(), any())).thenReturn(null)
        assertTrue(paste.paste(ic, plain = false) { current })
        assertTrue(scheduled.isEmpty())
        assertTrue(committed.isEmpty())
    }

    @Test fun `field read only around the caret is still checked`() {
        val field = Field("你好").apply { readable = false; onPaste = {} }
        whenever(field.ic.getTextBeforeCursor(any(), any())).thenAnswer { field.text.substring(0, field.caret) }
        whenever(field.ic.getTextAfterCursor(any(), any())).thenAnswer { field.text.substring(field.caret) }
        paste.paste(field.ic, plain = false) { current }
        runChecks()
        assertEquals(listOf("剪贴板文字"), committed)
    }

    @Test fun `image or empty clipboard is left to the host`() {
        clip = null
        val pasting = Field("你好")
        assertTrue(paste.paste(pasting.ic, plain = false) { current })
        assertTrue(scheduled.isEmpty())
        val refusing = Field("你好").apply { accepts = false }
        assertFalse(paste.paste(refusing.ic, plain = false) { current })
        assertTrue(committed.isEmpty())
    }

    @Test fun `a second paste during the wait finishes the first check first`() {
        val field = Field("你好").apply { onPaste = {} }
        paste.paste(field.ic, plain = false) { current }
        paste.paste(field.ic, plain = false) { current }
        // 第一次的核对已经跑完（补了一次）；第二次在等。
        assertEquals(1, committed.size)
        assertEquals(1, scheduled.size)
    }
}
