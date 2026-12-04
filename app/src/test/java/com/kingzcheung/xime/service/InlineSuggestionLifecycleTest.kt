package com.kingzcheung.xime.service

import android.app.Application
import android.util.Size
import android.view.inputmethod.InlineSuggestion
import android.widget.inline.InlineContentView
import androidx.test.core.app.ApplicationProvider
import java.util.function.Consumer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InlineSuggestionLifecycleTest {
    @Test fun dismissedSuggestionCannotAttachAfterEmailSuffixesTakeOver() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val suggestion = mock<InlineSuggestion>()
        val callback = argumentCaptor<Consumer<InlineContentView>>()
        val manager = InlineSuggestionManager(context)
        try {
            repeat(2) { InlineSuggestionViews.inflate(suggestion, context, Size(200, 44)) }
            verify(suggestion).inflate(eq(context), any(), any(), callback.capture())
            assertTrue(InlineSuggestionViews.views.containsKey(suggestion))
            manager.clear()
            callback.firstValue.accept(mock<InlineContentView>())
            assertFalse(InlineSuggestionViews.views.containsKey(suggestion))
        } finally {
            manager.clear()
        }
    }
}
