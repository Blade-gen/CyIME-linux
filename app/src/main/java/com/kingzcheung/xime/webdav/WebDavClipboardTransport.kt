package com.kingzcheung.xime.webdav

import android.content.Context
import com.kingzcheung.xime.plugin.core.api.ClipboardProfile
import com.kingzcheung.xime.plugin.core.api.ClipboardSyncPlugin
import com.kingzcheung.xime.plugin.core.model.PluginContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 内置 WebDAV 剪贴板同步：远端一个 `clipboard/current.json`，推送就是覆盖它，拉取带上次的 ETag，
 * 没变时服务器回 304 不下载。格式和以前的 WebDAV 同步插件、ximed 一样（snake_case）。
 * 拉多久一次走「剪贴板同步」里的自动拉取间隔（ClipboardSyncBridge）。
 */
class WebDavClipboardTransport(context: Context) : ClipboardSyncPlugin {
    private val appContext = context.applicationContext
    @Volatile private var lastEtag: String? = null
    /** 坚果云限流（503）后这段时间不再发请求，免得封得更久。 */
    @Volatile private var quietUntil = 0L

    override fun onLoad(context: PluginContext) {}
    override fun onUnload() { lastEtag = null }

    private fun client() = WebDavClient(WebDav.config(appContext))

    private fun throttled(): Boolean = android.os.SystemClock.elapsedRealtime() < quietUntil

    private fun noteStatus(status: Int) {
        if (status == 503) quietUntil = android.os.SystemClock.elapsedRealtime() + RATE_LIMIT_QUIET_MS
    }

    override suspend fun push(profile: ClipboardProfile): Boolean = withContext(Dispatchers.IO) {
        if (throttled() || !WebDav.isConfigured(appContext)) return@withContext false
        val response = client().put(CLIPBOARD_FILE, profileJson(profile).toByteArray(Charsets.UTF_8), "application/json; charset=utf-8")
        noteStatus(response.status)
        if (!response.ok) throw DavException(davStatusMessage(response.status), response.status)
        // 自己刚放上去的不再拉回来：记下新的 ETag（有的服务器 PUT 不回 ETag，下次拉到同一条由同步引擎按 hash 去重）。
        response.etag?.let { lastEtag = it }
        true
    }

    override suspend fun pull(): ClipboardProfile? = withContext(Dispatchers.IO) {
        if (throttled() || !WebDav.isConfigured(appContext)) return@withContext null
        val config = WebDav.config(appContext)
        val headers = lastEtag?.let { mapOf("If-None-Match" to it) } ?: emptyMap()
        val response = WebDavClient(config).request("GET", config.resolve(CLIPBOARD_FILE), headers = headers)
        noteStatus(response.status)
        when {
            response.status == 304 || response.status == 404 -> null
            !response.ok -> throw DavException(davStatusMessage(response.status), response.status)
            else -> {
                response.etag?.let { lastEtag = it }
                parseProfile(response.text)
            }
        }
    }

    override suspend fun testConnection(): String? = withContext(Dispatchers.IO) { client().test() }

    companion object {
        const val CLIPBOARD_FILE = "clipboard/current.json"
        private const val RATE_LIMIT_QUIET_MS = 10 * 60_000L
        /** 单条剪贴板最多同步这么多字节（以前的插件也是这个量级），再大的留在本机。 */
        const val MAX_TEXT_BYTES = 256 * 1024

        internal fun profileJson(profile: ClipboardProfile): String = JSONObject()
            .put("type", profile.type).put("hash", profile.hash).put("text", profile.text)
            .put("has_data", profile.hasData).put("data_name", profile.dataName ?: JSONObject.NULL)
            .put("size", profile.size).put("source", profile.source ?: JSONObject.NULL).toString()

        /** 远端文件 → profile；以前的纯文本文件按文字处理，空文件当没有。 */
        internal fun parseProfile(text: String): ClipboardProfile? {
            if (text.isBlank()) return null
            val json = runCatching { JSONObject(text) }.getOrNull()
            val body = json?.optString("text", null as String?) ?: return ClipboardProfile.fromText(text)
            if (json.optString("type", "text") != "text") return null
            // hash 以文字为准重算：别的客户端写错或没写 hash 时也能去重。
            return ClipboardProfile.fromText(body, json.optString("source").takeIf { it.isNotEmpty() && it != "null" })
        }
    }
}
