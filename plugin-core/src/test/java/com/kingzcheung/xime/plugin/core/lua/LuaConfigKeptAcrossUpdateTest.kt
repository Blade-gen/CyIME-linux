package com.kingzcheung.xime.plugin.core.lua

import com.kingzcheung.xime.plugin.core.config.PluginConfigStore
import com.kingzcheung.xime.plugin.core.lua.http.HttpHostApi
import com.kingzcheung.xime.plugin.core.lua.http.HttpResponse
import com.kingzcheung.xime.plugin.core.lua.http.SseHostApi
import com.kingzcheung.xime.plugin.core.lua.http.SseHostListener
import com.kingzcheung.xime.plugin.core.model.PluginContext
import com.kingzcheung.xime.plugin.core.model.PluginInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.zip.ZipFile

/**
 * 12-01「每次更新，翻译的地址和模型都要重新填，API 密钥正常保留」。
 *
 * 插件配置是加密存的。更新后第一次启动，插件 onLoad 读设置表（getSettingsSchema），旧插件见接口地址、模型读出来是空
 * 就写默认值。值其实还在、只是这会儿解不开时（系统钥匙一时取不到），写进去的默认值就把用户填的盖掉了；密钥没有这一步，所以留着。
 *
 * 这里模拟从 1.15.108 升上来：store 里是 108 时填好的密钥、地址、模型，启动那一刻地址和模型读不出，过后恢复。
 * - 旧插件（108 带的翻译 0.5.2，原包）+ 旧宿主：复现被盖掉；
 * - 旧插件 + 新宿主（读不出的键不许插件改）：保留；
 * - 新插件 + 旧宿主（存着这个键就不补默认）：保留；
 * - 三个 AI 插件（翻译、AI 改写、AI 回复）都一样。
 * 测试里的密钥都是假的。
 */
class LuaConfigKeptAcrossUpdateTest {

    private var savedLocale: Locale = Locale.getDefault()
    @Before fun chineseInterface() { savedLocale = Locale.getDefault(); Locale.setDefault(Locale.SIMPLIFIED_CHINESE) }
    @After fun restoreLocale() { Locale.setDefault(savedLocale) }

    private val tempDirs = mutableListOf<File>()
    @After fun cleanUp() { tempDirs.forEach { it.deleteRecursively() } }

    /** 加密配置的样子：[down] 里的键存着值，但这会儿读不出（get 给 null）。[newHost] = 宿主会说出「读不出」。 */
    private class EncryptedStore(values: Map<String, String>, down: Set<String>, private val newHost: Boolean) : PluginConfigStore {
        val stored = HashMap(values)
        private val unreadable = down.toMutableSet()
        override fun get(key: String): String? = if (key in unreadable) null else stored[key]
        override fun set(key: String, value: String) { stored[key] = value; unreadable.remove(key) }
        override fun remove(key: String) { stored.remove(key); unreadable.remove(key) }
        override fun keys(): Set<String> = stored.keys.toSet()
        override fun isUnreadable(key: String): Boolean = newHost && key in unreadable && key in stored
        fun recover() = unreadable.clear()
    }

    private class RecordingSse : SseHostApi {
        val urls = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        override fun connect(url: String, headers: Map<String, String>, listener: SseHostListener,
                             timeoutMillis: Int?, method: String, body: ByteArray?): Int {
            urls += url
            bodies += body?.toString(Charsets.UTF_8).orEmpty()
            return urls.size - 1
        }
        override fun close(sessionId: Int) {}
        override fun lastError(): String? = null
    }

    private object NoHttp : HttpHostApi {
        override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMillis: Int?) =
            HttpResponse(status = 500, body = ByteArray(0))
        override fun lastError(): String? = null
    }

    private val userValues = mapOf(
        "apiKey" to "sk-test-not-a-real-key",
        "baseUrl" to "https://api.deepseek.com/v1",
        "model" to "deepseek-chat",
    )

    /** 108 带的插件原包（store/plugins/packages 里的 xipk）解到临时目录。 */
    private fun shippedPackage(name: String): File {
        val xipk = File("../store/plugins/packages/$name.xipk")
        assertTrue("应有原包: ${xipk.absolutePath}", xipk.isFile)
        val dir = Files.createTempDirectory("xipk-$name").toFile().also { tempDirs += it }
        ZipFile(xipk).use { zip ->
            zip.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
                val out = File(dir, entry.name).canonicalFile
                check(out.path.startsWith(dir.canonicalPath + File.separator))
                out.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
            }
        }
        return dir
    }

    private fun startUp(id: String, dir: File, store: PluginConfigStore, sse: SseHostApi? = null): LuaToolPluginAdapter {
        val runtime = LuaScriptRuntime(id, dir, "main.lua", store, httpHostApi = NoHttp, sseHostApi = sse)
        assertTrue("main.lua 应能加载", runtime.load())
        val adapter = LuaToolPluginAdapter(runtime, PluginContext(
            application = android.app.Application(),
            pluginInfo = PluginInfo(id = id, name = id, description = "测试", iconResId = 0, versionCode = 1,
                versionName = "0", path = File(dir, "main.lua").absolutePath, type = "tool"),
            configStore = store,
        ))
        // 和 LuaPluginAdapter.onLoad 最后一步一样：启动时读一次设置表
        adapter.getSettingsSchema()
        return adapter
    }

    private fun updateWithFlakyRead(id: String, dir: File, newHost: Boolean): EncryptedStore {
        val store = EncryptedStore(userValues, down = setOf("baseUrl", "model"), newHost = newHost)
        startUp(id, dir, store)
        store.recover()
        return store
    }

    private val translateId = "com.kingzcheung.xime.plugin.translate"

    @Test
    fun `复现：108 的翻译插件、旧宿主，启动时读不出就被默认值盖掉`() {
        val store = updateWithFlakyRead(translateId, shippedPackage("translate-0.5.2"), newHost = false)
        assertEquals("https://api.openai.com/v1", store.get("baseUrl"))
        assertEquals("gpt-4o-mini", store.get("model"))
        assertEquals("密钥没人写，所以留着", "sk-test-not-a-real-key", store.get("apiKey"))
    }

    @Test
    fun `108 的翻译插件、新宿主：地址和模型保留`() {
        val store = updateWithFlakyRead(translateId, shippedPackage("translate-0.5.2"), newHost = true)
        assertEquals(userValues, store.stored)
    }

    @Test
    fun `新翻译插件、旧宿主：地址和模型保留，翻译发到用户填的接口和模型`() {
        val store = EncryptedStore(userValues, down = setOf("baseUrl", "model"), newHost = false)
        val sse = RecordingSse()
        val adapter = startUp(translateId, File("../plugins/translate"), store, sse)
        store.recover()
        assertEquals(userValues, store.stored)
        adapter.onPanelInput("你好，明天见")
        adapter.onPanelAction("generate")
        assertEquals("https://api.deepseek.com/v1/chat/completions", sse.urls.single())
        assertTrue(sse.bodies.single().contains("\"deepseek-chat\""))
    }

    @Test
    fun `新翻译插件、新宿主：地址和模型保留`() {
        val store = updateWithFlakyRead(translateId, File("../plugins/translate"), newHost = true)
        assertEquals(userValues, store.stored)
    }

    @Test
    fun `AI 改写和 AI 回复：新插件、旧宿主都保留，提示词列表也不被盖`() {
        val rewrite = EncryptedStore(userValues + ("prompts" to "[{\"name\":\"我的\",\"prompt\":\"自己写的\"}]"),
            down = setOf("baseUrl", "model", "prompts"), newHost = false)
        startUp("com.kingzcheung.xime.plugin.ai_rewrite", File("../plugins/ai-rewrite"), rewrite)
        rewrite.recover()
        assertEquals("https://api.deepseek.com/v1", rewrite.get("baseUrl"))
        assertEquals("deepseek-chat", rewrite.get("model"))
        assertEquals("[{\"name\":\"我的\",\"prompt\":\"自己写的\"}]", rewrite.get("prompts"))

        val reply = updateWithFlakyRead("com.kingzcheung.xime.plugin.ai_reply", File("../plugins/ai-reply"), newHost = false)
        assertEquals(userValues, reply.stored)
    }

    @Test
    fun `AI 改写和 AI 回复：108 的插件、新宿主都保留`() {
        for ((id, name) in listOf("com.kingzcheung.xime.plugin.ai_rewrite" to "ai-rewrite-0.6.0", "com.kingzcheung.xime.plugin.ai_reply" to "ai-reply-0.9.0")) {
            val store = updateWithFlakyRead(id, shippedPackage(name), newHost = true)
            assertEquals(name, "https://api.deepseek.com/v1", store.get("baseUrl"))
            assertEquals(name, "deepseek-chat", store.get("model"))
        }
    }

    @Test
    fun `没填过还是补默认值；填了空也补（和以前一样）`() {
        val fresh = EncryptedStore(emptyMap(), down = emptySet(), newHost = true)
        startUp(translateId, File("../plugins/translate"), fresh)
        assertEquals("https://api.openai.com/v1", fresh.get("baseUrl"))
        assertEquals("gpt-4o-mini", fresh.get("model"))

        val blank = EncryptedStore(mapOf("baseUrl" to " ", "model" to ""), down = emptySet(), newHost = true)
        startUp(translateId, File("../plugins/translate"), blank)
        assertEquals("https://api.openai.com/v1", blank.get("baseUrl"))
        assertEquals("gpt-4o-mini", blank.get("model"))
    }
}
