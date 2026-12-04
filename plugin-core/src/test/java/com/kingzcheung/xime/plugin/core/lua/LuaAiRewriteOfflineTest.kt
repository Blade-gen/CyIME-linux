package com.kingzcheung.xime.plugin.core.lua

import com.kingzcheung.xime.plugin.core.config.PluginConfigStore
import com.kingzcheung.xime.plugin.core.config.UiNodeType
import com.kingzcheung.xime.plugin.core.lua.http.HttpHostApi
import com.kingzcheung.xime.plugin.core.lua.http.HttpResponse
import com.kingzcheung.xime.plugin.core.model.PluginContext
import com.kingzcheung.xime.plugin.core.model.PluginInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.concurrent.thread

/**
 * 12-01「剪贴板里长按翻译，为什么提示我要填 API，本地翻译不行吗，优先用本地」。
 *
 * 剪贴板长按「翻译」打开 AI 改写、自动点「翻译」（startAction mode:translate）。AI 改写 0.6.2 起「翻译」先用
 * 本地离线模型（host.translate.runWait，中英互译），本地不行再用接口；没填 API 也能翻。真实 Lua 运行时 + 假宿主。
 */
class LuaAiRewriteOfflineTest {

    private class Store : PluginConfigStore {
        val map = HashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun set(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    /** 离线翻译：结果在另一条线程上交回（和真的翻译线程一样）；[silent] = 被顶掉，永远不回。 */
    private class FakeOffline(var state: String = OfflineTranslateHostApi.STATE_READY) : OfflineTranslateHostApi {
        val requests = mutableListOf<Pair<String, String>>()
        var silent = false
        override fun status(from: String, to: String) =
            OfflineTranslateStatus(state, if (state == OfflineTranslateHostApi.STATE_DOWNLOADING) 40 else -1, 52)
        override fun download(from: String, to: String): String? = null
        override fun translate(text: String, from: String, to: String, listener: OfflineTranslateListener): Int {
            requests += text to "$from-$to"
            if (!silent) thread { listener.onDone(if (from == "zh") "Hello, see you tomorrow." else "你好，明天见。") }
            return requests.size - 1
        }
        override fun cancel(id: Int) {}
    }

    private class CountingHttp : HttpHostApi {
        var calls = 0
        override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMillis: Int?): HttpResponse {
            calls++
            return HttpResponse(status = 200, body = """{"choices":[{"message":{"content":"Hi, see you tomorrow."}}]}""".toByteArray())
        }
        override fun lastError(): String? = null
    }

    private fun setup(key: String?, offline: FakeOffline?, config: Map<String, String> = emptyMap()): Triple<LuaToolPluginAdapter, CountingHttp, Store> {
        val dir = File("../plugins/ai-rewrite")
        val store = Store()
        key?.let { store.set("apiKey", it) }
        config.forEach { (k, v) -> store.set(k, v) }
        val http = CountingHttp()
        val runtime = LuaScriptRuntime("com.kingzcheung.xime.plugin.ai_rewrite", dir, "main.lua", store,
            httpHostApi = http, offlineTranslateHostApi = offline)
        assertTrue("main.lua 应能加载", runtime.load())
        val adapter = LuaToolPluginAdapter(runtime, PluginContext(
            application = android.app.Application(),
            pluginInfo = PluginInfo(id = "com.kingzcheung.xime.plugin.ai_rewrite", name = "AI 改写", description = "测试",
                iconResId = 0, versionCode = 1, versionName = "0.6.2", path = File(dir, "main.lua").absolutePath, type = "tool"),
            configStore = store,
        ))
        return Triple(adapter, http, store)
    }

    /** 和剪贴板长按「翻译」一样：带原文打开面板，自动点「翻译」。 */
    private fun clipboardTranslate(adapter: LuaToolPluginAdapter, text: String) = run {
        adapter.getPanelState(text)
        adapter.onPanelAction("mode:translate")
        adapter.getPanelState("")
    }

    private fun texts(state: com.kingzcheung.xime.plugin.core.api.ToolPanelState) =
        state.ui.orEmpty().filter { it.type == UiNodeType.TEXT }.map { it.value.orEmpty() }

    @Test
    fun `没填 API：中文用本地译成英文，不发请求`() {
        val offline = FakeOffline()
        val (adapter, http, _) = setup(key = null, offline = offline)
        val state = clipboardTranslate(adapter, "你好，明天见")
        assertEquals("Hello, see you tomorrow.", state.items.single().text)
        assertEquals(listOf("你好，明天见" to "zh-en"), offline.requests)
        assertEquals(0, http.calls)
        // 只放「翻译」，其他改写要 API
        val buttons = state.ui.orEmpty().filter { it.type == UiNodeType.BUTTON }.map { it.key }
        assertEquals(listOf("mode:translate", "host:settings"), buttons)
    }

    @Test
    fun `没填 API：英文用本地译成中文`() {
        val offline = FakeOffline()
        val (adapter, _, _) = setup(key = null, offline = offline)
        assertEquals("你好，明天见。", clipboardTranslate(adapter, "Hello, see you tomorrow.").items.single().text)
        assertEquals("en-zh", offline.requests.single().second)
    }

    @Test
    fun `填了 API 也先用本地，本地翻出来就不发请求`() {
        val (adapter, http, _) = setup(key = "test-key", offline = FakeOffline())
        assertEquals("Hello, see you tomorrow.", clipboardTranslate(adapter, "你好，明天见").items.single().text)
        assertEquals(0, http.calls)
    }

    @Test
    fun `本地模型没下载：没 API 时说去哪下载；有 API 就用接口`() {
        val (noKey, noKeyHttp, _) = setup(key = null, offline = FakeOffline(OfflineTranslateHostApi.STATE_MISSING))
        val state = clipboardTranslate(noKey, "你好，明天见")
        assertTrue(state.items.isEmpty())
        assertTrue(texts(state).any { it.contains("先下载模型") && it.contains("52 MB") })
        assertEquals(0, noKeyHttp.calls)

        val (withKey, http, _) = setup(key = "test-key", offline = FakeOffline(OfflineTranslateHostApi.STATE_MISSING))
        assertEquals("Hi, see you tomorrow.", clipboardTranslate(withKey, "你好，明天见").items.single().text)
        assertEquals(1, http.calls)
    }

    @Test
    fun `指定译成日文和粘贴日语都先走本地，不发 API`() {
        val offline = FakeOffline()
        val (toJa, http, _) = setup(key = "test-key", offline = offline, config = mapOf("targetLang" to "日文"))
        clipboardTranslate(toJa, "你好")
        assertEquals("zh-ja", offline.requests.single().second)
        assertEquals(0, http.calls)
        val (fromJa, http2, _) = setup(key = null, offline = offline)
        clipboardTranslate(fromJa, "明日会いましょう。")
        assertEquals("ja-zh", offline.requests.last().second)
        assertEquals(0, http2.calls)
    }

    @Test
    fun `中日模型未装时提示实际需要的两个模型`() {
        val offline = FakeOffline(OfflineTranslateHostApi.STATE_MISSING)
        val (toJa, _, _) = setup(key = null, offline = offline, config = mapOf("targetLang" to "日语"))
        assertTrue(texts(clipboardTranslate(toJa, "你好")).any { it.contains("中译英、英译日") })
        val (fromJa, _, _) = setup(key = null, offline = offline)
        assertTrue(texts(clipboardTranslate(fromJa, "おはよう")).any { it.contains("日译英、英译中") })
    }

    @Test
    fun `译成韩文本地翻不了：没 API 时说清楚，有 API 用接口`() {
        val (noKey, _, _) = setup(key = null, offline = FakeOffline(), config = mapOf("targetLang" to "韩文"))
        assertTrue(texts(clipboardTranslate(noKey, "你好")).any { it.contains("其他语言") })

        val offline = FakeOffline()
        val (withKey, http, _) = setup(key = "test-key", offline = offline, config = mapOf("targetLang" to "韩文"))
        clipboardTranslate(withKey, "你好")
        assertTrue(offline.requests.isEmpty())
        assertEquals(1, http.calls)
    }

    @Test
    fun `本地一直没结果（被别的一句顶掉）：runWait 到点就返回，不卡住`() {
        val offline = FakeOffline().apply { silent = true }
        val dir = java.nio.file.Files.createTempDirectory("runwait").toFile()
        try {
            File(dir, "main.lua").writeText(
                "local p = {}\nfunction p.wait() local r, e = host.translate.runWait('你好', 'zh', 'en', 1000) return e end\nreturn p\n")
            val runtime = LuaScriptRuntime("t", dir, "main.lua", Store(), offlineTranslateHostApi = offline)
            assertTrue(runtime.load())
            val started = System.nanoTime()
            assertEquals("离线翻译超时", runtime.callChecked("wait").tojstring())
            assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `旧宿主没有 runWait、没填 API：照旧先填接口`() {
        val (adapter, http, _) = setup(key = null, offline = null)
        val state = clipboardTranslate(adapter, "你好，明天见")
        assertTrue(state.items.isEmpty())
        assertTrue(state.ui.orEmpty().any { it.type == UiNodeType.SECTION && it.label == "先填接口" })
        assertEquals(0, http.calls)
    }
}
