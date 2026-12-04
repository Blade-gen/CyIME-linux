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
class CapitalIEditTest {
    @Test fun spacesUppercaseOnlyIndependentPronouns() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        for ((before, after, eligible) in listOf(
            Triple("i", "", true), Triple("What should i", " do?", true), Triple("（i", "）", true),
            Triple("taxi", "", false), Triple("my_i", "", false), Triple("A.i", "", false),
            Triple("help@i", "", false), Triple("i", "Phone", false), Triple("i", "'ll", false)
        )) {
            val editor = EditText(app)
            editor.setText(before + after)
            editor.setSelection(before.length)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            assertEquals(before + "|" + after, eligible, ic.capitalizeStandaloneEnglishI())
            assertTrue(ic.commitText(" ", 1))
            assertEquals((if (eligible) before.dropLast(1) + "I" else before) + " " + after, editor.text.toString())
        }
    }
}
