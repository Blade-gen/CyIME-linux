package com.kingzcheung.xime.speech

import android.content.Context
import com.kingzcheung.xime.settings.InputLanguage
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock
import java.util.concurrent.Executor

class VoiceModelResidencyTest {
    private val queued = ArrayDeque<Runnable>()
    private val context: Context = mock<Context>().also { mocked ->
        org.mockito.Mockito.`when`(mocked.applicationContext).thenReturn(mocked)
    }

    @After fun reset() {
        VoiceModelResidency.probe = { _, _ -> false }
        VoiceModelResidency.worker = Executor { it.run() }
        VoiceModelResidency.refresh(context, InputLanguage.CHINESE)
        VoiceModelResidency.worker = null
    }

    @Test fun `asks again for the language the keyboard will record in, and coalesces bursts`() {
        val asked = mutableListOf<InputLanguage>()
        var resident = true
        VoiceModelResidency.worker = Executor { queued.addLast(it) }
        VoiceModelResidency.probe = { _, language -> asked += language; resident }
        VoiceModelResidency.refresh(context, InputLanguage.JAPANESE)
        VoiceModelResidency.changed()
        VoiceModelResidency.changed()
        assertEquals("three changes before the worker runs are one query", 1, queued.size)
        queued.removeFirst().run()
        assertEquals(listOf(InputLanguage.JAPANESE), asked)
        assertTrue(VoiceModelResidency.ready.value)
        resident = false
        VoiceModelResidency.changed()
        queued.removeFirst().run()
        assertFalse("unloaded: the icon goes back to normal", VoiceModelResidency.ready.value)
    }

    @Test fun `a change during a query queues one more, so the last change is never lost`() {
        var resident = false
        VoiceModelResidency.worker = Executor { queued.addLast(it) }
        VoiceModelResidency.probe = { _, _ ->
            if (!resident) { resident = true; VoiceModelResidency.changed() }
            resident
        }
        VoiceModelResidency.refresh(context, InputLanguage.CHINESE)
        queued.removeFirst().run()
        assertEquals(1, queued.size)
        queued.removeFirst().run()
        assertTrue(VoiceModelResidency.ready.value)
    }

    @Test fun `a failing query reads as not ready`() {
        VoiceModelResidency.worker = Executor { it.run() }
        VoiceModelResidency.probe = { _, _ -> error("binder died") }
        VoiceModelResidency.refresh(context, InputLanguage.CHINESE)
        assertFalse(VoiceModelResidency.ready.value)
    }
}
