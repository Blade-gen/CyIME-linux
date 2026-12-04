package com.kingzcheung.xime.data

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.PersistableBundle
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.settings.IncognitoState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PersonalKaomojiTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val clipboard get() = app.getSystemService(ClipboardManager::class.java)!!

    @Test fun previewReadsOnlyOneExplicitNonSensitiveTextAndNeverSavesIt() {
        val face = "(ʘ‿ʘ)ノ🌙"
        clipboard.setPrimaryClip(ClipData.newPlainText("", face))
        assertEquals(face, PersonalKaomoji.preview(app))
        assertTrue(PersonalKaomoji.get(app).isEmpty())
        try {
            IncognitoState.manual = true
            assertNull(PersonalKaomoji.preview(app))
            assertTrue(PersonalKaomoji.add(app, face).isEmpty())
        } finally {
            IncognitoState.manual = false
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("", face).apply {
            description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        })
        assertNull(PersonalKaomoji.preview(app))
        clipboard.setPrimaryClip(ClipData.newRawUri("", Uri.parse("content://unused/image")))
        assertNull(PersonalKaomoji.preview(app))
        clipboard.setPrimaryClip(ClipData.newPlainText("", face).apply { addItem(ClipData.Item(face)) })
        assertNull(PersonalKaomoji.preview(app))
        for (invalid in listOf("", "delete", "123456", "a\nb!", "?".repeat(65))) {
            clipboard.setPrimaryClip(ClipData.newPlainText("", invalid))
            assertNull(PersonalKaomoji.preview(app))
        }
        assertTrue(PersonalKaomoji.get(app).isEmpty())
    }

    @Test fun userEntriesAreIndependentOfRecentsAndBuiltIns() {
        val face = "(ʘ‿ʘ)ノ🌙"
        val builtin = KaomojiData.categories.first().faces.first()
        val key = RecentUsageStore.KEY_RECENT_KAOMOJI
        PersonalKaomoji.add(app, face)
        PersonalKaomoji.add(app, face)
        PersonalKaomoji.add(app, builtin)
        assertEquals(listOf(builtin, face), PersonalKaomoji.get(app))
        assertTrue(RecentUsageStore.get(app, key).isEmpty())
        RecentUsageStore.record(app, key, builtin)
        RecentUsageStore.record(app, key, face)
        PersonalKaomoji.remove(app, face)
        PersonalKaomoji.remove(app, builtin)
        assertEquals(listOf(builtin), RecentUsageStore.get(app, key))
        assertTrue(PersonalKaomoji.get(app).isEmpty())
    }
}
