package com.kingzcheung.xime.plugin

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.kingzcheung.xime.plugin.core.config.PluginConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.verify

class PluginConfigStoreImplTest {

    /** 可逆 fake：`enc:` 前缀模拟加密值，无前缀视为历史明文。 */
    private class FakeCipher : ValueCipher {
        override fun encrypt(plain: String): String = "enc:" + plain
        override fun decrypt(stored: String): String? =
            if (stored.startsWith("enc:")) stored.removePrefix("enc:") else stored
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private val stored = HashMap<String, String>()
    private val cipher = FakeCipher()
    private lateinit var store: PluginConfigStore

    @Before
    fun setUp() {
        prefs = mock(SharedPreferences::class.java)
        editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString(org.mockito.kotlin.any(), org.mockito.kotlin.any())).thenAnswer {
            stored[it.getArgument(0)] = it.getArgument(1)
            editor
        }
        `when`(editor.remove(org.mockito.kotlin.any())).thenAnswer {
            stored.remove(it.getArgument(0))
            editor
        }
        `when`(editor.apply()).then {}
        `when`(prefs.getString(org.mockito.kotlin.any(), org.mockito.kotlin.anyOrNull())).thenAnswer {
            stored[it.getArgument(0)]
        }
        `when`(prefs.all).thenReturn(stored)
        val app = mock(Application::class.java)
        `when`(app.getSharedPreferences(org.mockito.kotlin.any(), org.mockito.kotlin.any())).thenReturn(prefs)
        store = PluginConfigStoreImpl(app, "com.test.plugin", cipher)
    }

    @Test
    fun `set stores encrypted value`() {
        store.set("apiKey", "secret-123")

        assertEquals("enc:secret-123", stored["apiKey"])
    }

    @Test
    fun `get decrypts encrypted value`() {
        stored["apiKey"] = "enc:secret-123"

        assertEquals("secret-123", store.get("apiKey"))
    }

    @Test
    fun `get returns legacy plaintext as-is`() {
        stored["apiKey"] = "secret-123"

        assertEquals("secret-123", store.get("apiKey"))
    }

    @Test
    fun `get returns null when key missing`() {
        assertNull(store.get("missing"))
    }

    @Test
    fun `remove deletes key`() {
        stored["apiKey"] = "enc:secret-123"

        store.remove("apiKey")

        verify(editor).remove("apiKey")
        assertNull(stored["apiKey"])
    }

    @Test
    fun `keys delegates to prefs`() {
        stored["a"] = "enc:1"
        stored["b"] = "enc:2"

        assertEquals(setOf("a", "b"), store.keys())
    }

    // ---- 12-01 更新后翻译的接口地址和模型被默认值盖掉：读不出 ≠ 没填 ----

    /** `enc:` 值：[down] 里的键这会儿解不开（系统钥匙取不到），`bad:` 是别的手机的钥匙加密的。 */
    private class FlakyCipher(val down: MutableSet<String>) : ValueCipher {
        override fun encrypt(plain: String): String = "enc:" + plain
        override fun decrypt(stored: String): String? = (read(stored) as? ValueCipher.Read.Value)?.text
        override fun read(stored: String): ValueCipher.Read = when {
            stored.startsWith("bad:") -> ValueCipher.Read.Broken
            stored.removePrefix("enc:") in down -> ValueCipher.Read.Unavailable(IllegalStateException("busy"))
            else -> ValueCipher.Read.Value(stored.removePrefix("enc:"))
        }
    }

    private fun flakyStore(down: MutableSet<String>): PluginConfigStore {
        val app = mock(Application::class.java)
        `when`(app.getSharedPreferences(org.mockito.kotlin.any(), org.mockito.kotlin.any())).thenReturn(prefs)
        return PluginConfigStoreImpl(app, "com.test.plugin", FlakyCipher(down))
    }

    @Test
    fun `value that cannot be read right now is reported unreadable and kept`() {
        stored["baseUrl"] = "enc:https://api.deepseek.com/v1"
        val down = mutableSetOf("https://api.deepseek.com/v1")
        val flaky = flakyStore(down)

        assertNull(flaky.get("baseUrl"))
        assertTrue(flaky.isUnreadable("baseUrl"))
        assertEquals("enc:https://api.deepseek.com/v1", stored["baseUrl"])

        down.clear()
        assertFalse(flaky.isUnreadable("baseUrl"))
        assertEquals("https://api.deepseek.com/v1", flaky.get("baseUrl"))
    }

    @Test
    fun `value from another device's key is not unreadable, so it can be replaced`() {
        stored["model"] = "bad:xxxx"
        val flaky = flakyStore(mutableSetOf())

        assertNull(flaky.get("model"))
        assertFalse(flaky.isUnreadable("model"))
    }

    @Test
    fun `missing or readable keys are not unreadable`() {
        stored["model"] = "enc:deepseek-chat"
        assertFalse(store.isUnreadable("model"))
        assertFalse(store.isUnreadable("missing"))
    }
}
