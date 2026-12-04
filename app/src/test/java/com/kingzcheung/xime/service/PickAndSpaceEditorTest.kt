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
class PickAndSpaceEditorTest {
    private fun nextKey(previous: Long): Long {
        if (previous != 0L) {
            val deadline = previous + 50_000_000L
            val sleep = deadline - System.nanoTime() - 18_000_000L
            if (sleep > 0) LockSupport.parkNanos(sleep)
            while (System.nanoTime() < deadline) Thread.yield()
        }
        return System.nanoTime()
    }

    @Test fun chooseThankAfterThaThenAddManualSpaceAndSeeYou() = runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SettingsPreferences.getPrefsPublic(app).edit()
            .putBoolean(EnglishNextWords.PREF_KEY, true)
            .putBoolean(EnglishAutoSpace.PREF_KEY, false).commit()
        val editor = EditText(app)
        editor.setText("I ")
        editor.setSelection(2)
        val connection = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
        val manager = PredictionManager(app, this, {})
        var state = CandidateState()
        var last = 0L
        for (letter in "tha") {
            last = nextKey(last)
            state = requireNotNull(commitEnglishLetter(state, letter.toString(), false, { true }) {
                connection.commitText(it, 1)
            })
            state = state.copy(associationCandidates = manager.getEnglishAssociations(state.pendingEnglishText, 20))
        }

        val index = (0..state.associationCandidates.size).first { associationWordAt(state, it) == "thank" }
        val selection = SelectedEnglishCompletion()
        val caret = SelectedEnglishCompletion.caret(connection)
        assertEquals(5, caret)
        assertTrue(commitAssociationSelection(state, index, { false }, connection::commitEnglishCompletion))
        selection.arm("tha", "thank", 10L, caret, false)
        assertEquals("I thank", editor.text.toString())

        val pick = requireNotNull(selection.take("space", false))
        assertTrue(connection.commitText(" ", 1))
        assertTrue(selection.onSpaceCommitted(pick))
        assertTrue(selection.isCurrent(pick))
        assertTrue(pick.matchesSpace(10L, SelectedEnglishCompletion.caret(connection),
            connection.getTextBeforeCursor(6, 0).toString()))
        assertEquals("I thank ", editor.text.toString())
        assertEquals("you", EnglishNextWords.predict(app, pick.word).first())
        assertNull(selection.take("space", false))
    }
}
