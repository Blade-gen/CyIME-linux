package com.kingzcheung.xime.service

import android.app.Application
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.association.AssociationService
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputProfiles
import com.kingzcheung.xime.settings.PersonalDictManager
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class EnglishDirectOptionsIntegrationTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun enable(spell: Boolean, capital: Boolean) {
        SettingsPreferences.getPrefsPublic(app).edit()
            .putBoolean(KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_KEY, spell)
            .putBoolean(KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY, capital).commit()
    }

    @Test fun correctionsAndShortcutsHaveIndependentSwitches() = runBlocking<Unit> {
        val file = PersonalDictManager.getCustomPhraseFile(app)
        file.parentFile!!.mkdirs()
        file.writeText("版本Alpha2\tteh\t9\n")
        val manager = PredictionManager(app, this, {})
        SettingsPreferences.setDirectWordCompletionEnabled(app, false)
        EnglishPhrases.setEnabled(app, true)
        for (spelling in listOf(true, false)) {
            enable(spelling, true)
            val words = manager.getDirectWordSuggestions("teh", true)
            assertEquals("版本Alpha2", words.first())
            assertEquals(spelling, "the" in words)
            assertFalse("hello" in manager.getDirectWordSuggestions("hel", true))
            assertEquals(listOf("I"), manager.getDirectWordSuggestions("i", true))
            assertTrue(manager.getDirectWordSuggestions("i", false).isEmpty())
        }
        enable(true, false)
        EnglishPhrases.setEnabled(app, false)
        assertTrue(manager.getDirectWordSuggestions("i", true).isEmpty())
        assertEquals("The", manager.getDirectWordSuggestions("Teh", true).first())
        SettingsPreferences.setDirectWordCompletionEnabled(app, true)
        assertTrue("hello" in manager.getDirectWordSuggestions("hel", true, 20))
        assertFalse("the" in AssociationService.getEnglishKeyboardWords(app, "teh", 10, englishOptions = false))
        val malay = PredictionManager(app, this, {}, completionLanguage = { InputLanguage.MALAY })
        assertFalse("the" in malay.getDirectWordSuggestions("teh", true))
    }

    @Test fun typedCandidateClickAndShortcutKeepTheirDisplayedIndices() = runBlocking<Unit> {
        val file = PersonalDictManager.getCustomPhraseFile(app)
        file.parentFile!!.mkdirs()
        file.writeText("我的Alpha2\ti\t9\n")
        EnglishPhrases.setEnabled(app, true)
        SettingsPreferences.setDirectWordCompletionEnabled(app, false)
        enable(false, true)
        val manager = PredictionManager(app, this, {})
        for ((index, expected) in listOf(0 to "I", 1 to "我的Alpha2")) {
            val editor = EditText(app)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            val typed = requireNotNull(commitEnglishLetter(CandidateState(), "i", false, { true }, completionOn = false) {
                ic.commitText(it, 1)
            })
            val words = manager.getDirectWordSuggestions("i", true)
            val state = typed.withEnglishWords(words, ic.hasStandaloneEnglishI())
            assertEquals(expected, associationWordAt(state, index))
            assertTrue(commitAssociationSelection(state, index, { false }, ic::commitEnglishCompletion))
            assertEquals(expected, editor.text.toString())
        }
        val state = CandidateState(pendingEnglishText = "i").withEnglishWords(listOf("idea"), false)
        assertEquals("i", associationWordAt(state, 0))
        assertEquals("idea", associationWordAt(state, 1))
    }

    @Test fun realEditorSpaceReturnsExactlyTheWordUsedByTheNextWordGuard() {
        for ((before, enabled, expected) in listOf(Triple("i", true, "I"),
                Triple("i", false, "i"), Triple("taxi", true, "taxi"), Triple("a.i", true, "a.i"))) {
            val editor = EditText(app)
            editor.setText(before)
            editor.setSelection(before.length)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            val word = commitDirectEnglishSpace("i", enabled, ic) { ic.commitText(" ", 1) }
            assertEquals(expected + " ", editor.text.toString())
            assertEquals(if (expected == "I") "I" else "i", word)
            assertEquals(word + " ", ic.getTextBeforeCursor(word.length + 1, 0).toString())
            if (expected == "I") assertTrue(EnglishNextWords.predict(app, word).isNotEmpty())
        }
    }

    @Test fun pinyinWordModeUrlPasswordAndInternalFieldsKeepTheirInputUnmodified() {
        val chinese = InputProfiles.current("rime_ice")
        fun allowed(ascii: Boolean, profile: com.kingzcheung.xime.settings.InputProfile = chinese, type: Int = InputType.TYPE_CLASS_TEXT,
            secret: Boolean = false, internal: Boolean = false) = englishDirectOptionsAllowed(ascii, profile, secret,
                EditorFieldPolicy.fromInputType(type).scoped, internal)
        assertFalse(allowed(false))
        assertTrue(allowed(true))
        assertFalse(allowed(true, secret = true))
        assertFalse(allowed(true, internal = true))
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_PASSWORD)) assertFalse(allowed(true, type = InputType.TYPE_CLASS_TEXT or variation))
        assertFalse(allowed(false, chinese.copy(language = InputLanguage.ENGLISH, scheme = com.kingzcheung.xime.settings.InputScheme.WORDS)))
        assertFalse(allowed(false, chinese.copy(language = InputLanguage.MALAY, scheme = com.kingzcheung.xime.settings.InputScheme.DIRECT)))
    }
}
