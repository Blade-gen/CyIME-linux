package com.kingzcheung.xime.service

import android.app.Application
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.settings.SettingsPreferences
import java.util.concurrent.locks.LockSupport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class SpellingPickTest {
    private fun nextKey(previous: Long): Long {
        if (previous != 0L) {
            val deadline = previous + 50_000_000L
            val sleep = deadline - System.nanoTime() - 18_000_000L
            if (sleep > 0) LockSupport.parkNanos(sleep)
            while (System.nanoTime() < deadline) Thread.yield()
        }
        return System.nanoTime()
    }

    @Test fun suggestionKeepsSpellingUntilTapThenOffersNextWord() = runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SettingsPreferences.getPrefsPublic(app).edit()
            .putBoolean(com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_KEY, true)
            .putBoolean(EnglishNextWords.PREF_KEY, true)
            .putBoolean(EnglishAutoSpace.PREF_KEY, false).commit()
        val editor = EditText(app)
        editor.setText("I ")
        editor.setSelection(2)
        val connection = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
        val manager = PredictionManager(app, this, {})
        var state = CandidateState()
        var last = 0L
        for (letter in "teh") {
            last = nextKey(last)
            state = requireNotNull(commitEnglishLetter(state, letter.toString(), false, { true }) {
                connection.commitText(it, 1)
            })
            state = state.copy(associationCandidates = manager.getEnglishAssociations(state.pendingEnglishText, 20))
        }

        assertEquals("I teh", editor.text.toString())
        val index = (0..state.associationCandidates.size).first { associationWordAt(state, it) == "the" }
        val selection = SelectedEnglishCompletion()
        val caret = SelectedEnglishCompletion.caret(connection)
        assertEquals(5, caret)
        assertTrue(commitAssociationSelection(state, index, { false }, connection::commitEnglishCompletion))
        selection.arm("teh", "the", 10L, caret, false, spellingSuggestions = true)
        assertEquals("I the", editor.text.toString())

        val pick = requireNotNull(selection.take("space", false))
        assertTrue(connection.commitText(" ", 1))
        assertTrue(selection.onSpaceCommitted(pick))
        assertTrue(selection.isCurrent(pick))
        assertTrue(pick.matchesSpace(10L, SelectedEnglishCompletion.caret(connection),
            connection.getTextBeforeCursor(4, 0).toString()))
        assertEquals("I the ", editor.text.toString())
        assertEquals("the", pick.word)
        assertTrue(EnglishNextWords.predict(app, pick.word).isNotEmpty())
        assertNull(selection.take("space", false))
        selection.arm("teh", "the", 10L, 5, false, spellingSuggestions = false)
        assertNull(selection.take("space", false))
        selection.arm("teh", "the", 10L, 5, true, spellingSuggestions = true)
        assertTrue(requireNotNull(selection.take("space", false)).isShortcut { listOf("the") })
    }
}
