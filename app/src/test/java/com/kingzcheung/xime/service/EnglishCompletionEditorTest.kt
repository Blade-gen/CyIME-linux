package com.kingzcheung.xime.service

import android.app.Application
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 34], application = Application::class)
class EnglishCompletionEditorTest {
    private val editor = EditText(ApplicationProvider.getApplicationContext())

    /** This editor publishes selection changes only when the outermost batch ends. */
    private open inner class DeferredSelection : InputConnectionWrapper(editor.onCreateInputConnection(EditorInfo()), false) {
        private var depth = 0
        private var pending: Pair<Int, Int>? = null

        override fun beginBatchEdit(): Boolean {
            depth++
            return super.beginBatchEdit()
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            if (depth == 0) return super.setSelection(start, end)
            pending = start to end
            return true
        }

        override fun endBatchEdit(): Boolean {
            if (--depth == 0) {
                pending?.let { (start, end) -> super.setSelection(start, end) }
                pending = null
            }
            return super.endBatchEdit()
        }
    }

    @Test fun capitalizedPickReplacesOnlyTheLastPrefixWhenSelectionIsDeferred() {
        val before = "前面有 android，后面是 "
        val state = CandidateState(pendingEnglishText = "and", associationCandidates = listOf("and", "Android", "AndroidStudio"))
        val host = TrackedInputConnection(DeferredSelection())
        for ((index, suffix) in listOf(2 to "", 3 to " ")) {
            editor.setText("${before}and后")
            editor.setSelection(before.length + 3)
            val accepted = commitAssociationSelection(state, index, { error("must replace") }, host::commitEnglishCompletion, suffix)
            val expected = before + state.associationCandidates[index - 1] + suffix
            assertEquals("${expected}后", editor.text.toString())
            assertTrue(accepted)
            assertEquals(expected.length, editor.selectionStart)
            assertEquals(expected.length, editor.selectionEnd)
            host.commitText("x", 1)
            assertEquals("${expected}x后", editor.text.toString())
        }
    }

    @Test @Config(sdk = [34])
    fun emptySurroundingWindowDoesNotHideSelectionReportedByExtractedText() {
        editor.setText("前and后")
        editor.setSelection(4)
        val host = object : DeferredSelection() {
            override fun getSelectedText(flags: Int): CharSequence? = null
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? =
                if (beforeLength == 0 && afterLength == 0) SurroundingText("", 0, 0, 4)
                else super.getSurroundingText(beforeLength, afterLength, flags)
        }
        assertTrue(host.commitEnglishCompletion("and", "Android"))
        assertEquals("前Android后", editor.text.toString())
    }

    @Test fun anotherOccurrenceSelectedAtBatchEndIsNotOurPrefix() {
        editor.setText("and and")
        editor.setSelection(7)
        val host = object : DeferredSelection() {
            override fun endBatchEdit() = super.endBatchEdit().also { editor.setSelection(0, 3) }
        }
        assertFalse(host.commitEnglishCompletion("and", "Android"))
        assertEquals("and and", editor.text.toString())
        assertEquals(0, editor.selectionStart)
        assertEquals(3, editor.selectionEnd)
    }

    @Test fun rejectedWriteAfterDeferredSelectionRestoresCaret() {
        editor.setText("前and后")
        editor.setSelection(4)
        val host = object : DeferredSelection() {
            override fun commitText(text: CharSequence?, newCursorPosition: Int) = false
        }
        assertFalse(host.commitEnglishCompletion("and", "Android"))
        assertEquals("前and后", editor.text.toString())
        assertEquals(4, editor.selectionStart)
        assertEquals(4, editor.selectionEnd)
    }

    @Test fun completionWorksWhenEditorReportsSuccessWithoutDeletingThePrefix() {
        val host = object : InputConnectionWrapper(editor.onCreateInputConnection(EditorInfo()), false) {
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = true
        }
        editor.setText("a")
        editor.setSelection(1)
        host.beginBatchEdit()
        host.deleteSurroundingText(1, 0)
        host.commitText("and", 1)
        host.endBatchEdit()
        assertEquals("aand", editor.text.toString())

        for ((prefix, choice) in listOf("a" to "and", "t" to "the", "An" to "And ")) {
            editor.setText("前${prefix}后")
            editor.setSelection(1 + prefix.length)
            assertTrue(host.commitEnglishCompletion(prefix, choice))
            assertEquals("前${choice}后", editor.text.toString())
            assertEquals(1 + choice.length, editor.selectionEnd)
            host.commitText("x", 1)
            assertEquals("前${choice}x后", editor.text.toString())
        }
    }

    @Test fun spellingCorrectionsRequireTheEditorToSelectTheOriginalWord() {
        editor.setText("前dont后")
        editor.setSelection(5)
        val host = editor.onCreateInputConnection(EditorInfo())!!
        val ignoresSelection = object : InputConnectionWrapper(host, false) {
            override fun setSelection(start: Int, end: Int) = true
        }
        assertFalse(ignoresSelection.commitEnglishCompletion("dont", "don't"))
        assertEquals("前dont后", editor.text.toString())
        assertTrue(host.commitEnglishCompletion("dont", "don't"))
        assertEquals("前don't后", editor.text.toString())
        assertEquals(6, editor.selectionEnd)
    }

    @Test fun choosingAMixedPhraseReplacesOnlyItsTypedShortcut() {
        editor.setText("前Ok2后")
        editor.setSelection(4)
        val host = editor.onCreateInputConnection(EditorInfo())!!
        assertTrue(host.commitEnglishCompletion("Ok2", "项目A2"))
        assertEquals("前项目A2后", editor.text.toString())
    }

    @Test fun autoSpaceOnOriginalWordRequiresThePrefixAtTheCurrentCaret() {
        val host = editor.onCreateInputConnection(EditorInfo())!!
        val state = CandidateState(pendingEnglishText = "a", associationCandidates = listOf("and"))
        fun pick() = commitAssociationSelection(state, 0, { host.commitText(it, 1) },
            host::commitEnglishCompletion, suffix = " ")
        editor.setText("前a后")
        editor.setSelection(0)
        assertFalse(pick())
        editor.setSelection(1, 2)
        assertFalse(pick())
        assertEquals("前a后", editor.text.toString())
        editor.setSelection(2)
        assertTrue(pick())
        assertEquals("前a 后", editor.text.toString())
        assertEquals(3, editor.selectionEnd)
    }

    @Test fun movedCaretSelectionAndRejectedWritePreserveTheDraft() {
        editor.setText("at")
        val attempts = mutableListOf<String>()
        val connection = TrackedInputConnection(object : InputConnectionWrapper(editor.onCreateInputConnection(EditorInfo()), false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                attempts += text.toString()
                return false
            }
        })
        editor.setSelection(2)
        connection.memory.started(2, 2, true)
        assertEquals("t", connection.getTextBeforeCursor(1, 0).toString())
        assertFalse(connection.commitEnglishCompletion("t", "the"))
        assertEquals("at", editor.text.toString())
        assertEquals(2, editor.selectionEnd)

        editor.setSelection(1)
        assertFalse(connection.commitEnglishCompletion("t", "the"))
        editor.setSelection(1, 2)
        assertFalse(connection.commitEnglishCompletion("a", "and"))
        assertEquals(listOf("he"), attempts)
        assertEquals("at", editor.text.toString())
        assertEquals(1, editor.selectionStart)
        assertEquals(2, editor.selectionEnd)
    }
}
