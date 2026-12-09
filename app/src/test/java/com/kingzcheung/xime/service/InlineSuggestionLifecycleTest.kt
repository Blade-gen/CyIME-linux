package com.kingzcheung.xime.service

import android.app.Application
import android.util.Size
import android.view.inputmethod.InlineSuggestion
import android.widget.inline.InlineContentView
import androidx.test.core.app.ApplicationProvider
import java.util.function.Consumer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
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
            assertTrue(InlineSuggestionViews.contains(suggestion))
            manager.clear()
            callback.firstValue.accept(mock<InlineContentView>())
            assertFalse(InlineSuggestionViews.contains(suggestion))
        } finally {
            manager.clear()
        }
    }

    /** Android 14+ 上 InlineSuggestion.inflate() 会改变实例 hashCode()（#834/#920）；缓存与查找仍须命中同一实例。 */
    @Test fun hashMutatingSuggestionDuringInflateStillAttachesAndReleasesCleanly() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        var currentHash = 101
        var capturedCallback: Consumer<InlineContentView>? = null
        var inflateCalls = 0
        val suggestion = Mockito.mock(InlineSuggestion::class.java) { invocation ->
            when (invocation.method.name) {
                "hashCode" -> currentHash
                "equals" -> invocation.arguments.firstOrNull() === invocation.mock
                "inflate" -> {
                    inflateCalls++
                    // 模拟平台在 inflate 内部写入回调字段导致 hashCode 突变
                    currentHash = 999_888
                    @Suppress("UNCHECKED_CAST")
                    capturedCallback = invocation.arguments[3] as Consumer<InlineContentView>
                    null
                }
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }
        val manager = InlineSuggestionManager(context)
        try {
            InlineSuggestionViews.inflate(suggestion, context, Size(200, 44))
            assertEquals(1, inflateCalls)
            assertTrue(InlineSuggestionViews.contains(suggestion))
            assertNotNull(capturedCallback)

            // 哈希已变，重复 inflate 仍应命中同一身份缓存而不二次调用平台 inflate
            InlineSuggestionViews.inflate(suggestion, context, Size(200, 44))
            assertEquals(1, inflateCalls)

            val contentView = mock<InlineContentView>()
            capturedCallback!!.accept(contentView)
            assertSame(contentView, InlineSuggestionViews[suggestion])

            InlineSuggestionViews.retain(listOf(suggestion))
            assertSame(contentView, InlineSuggestionViews[suggestion])

            InlineSuggestionViews.retain(emptyList())
            assertFalse(InlineSuggestionViews.contains(suggestion))
        } finally {
            manager.clear()
        }
    }
}
