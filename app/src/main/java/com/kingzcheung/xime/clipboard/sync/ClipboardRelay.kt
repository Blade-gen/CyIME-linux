package com.kingzcheung.xime.clipboard.sync

import com.kingzcheung.xime.plugin.core.api.ClipboardProfile
import org.json.JSONException
import org.json.JSONObject
import org.w3c.dom.Element
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory

// 跨网络剪贴板中转 v1（和 Windows 的 protocol/clipboard-relay-v1.md 同一个格式，用户 11-26 选定只经自己的网盘 WebDAV）。
// 每台设备只写自己那一个加密文件 CyIME-Sync/<组>/clip/<设备>.cyr，读别人的；网盘只看到密文。
// 局域网直连照旧优先，这是同一条内容的第二条路，两条都到时按序号（ClipboardClock）只写一次。

/** 中转里的一条（.cyr 解开后的明文）。 */
data class RelayItem(
    val stamp: Long,
    val text: String,
    val hash: String,
    val size: Long,
    val source: String?,
    val version: Int = 1,
    val type: String = "text",
) {
    val valid: Boolean get() = version == 1 && stamp > 0 && type == "text" && size <= MAX_TEXT_BYTES &&
        size == text.toByteArray(Charsets.UTF_8).size.toLong() && hash == ClipboardProfile.sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun toJson(): ByteArray = JSONObject().put("v", version).put("stamp", stamp).put("type", type).put("text", text)
        .put("hash", hash).put("size", size).put("source", source ?: JSONObject.NULL).toString().toByteArray(Charsets.UTF_8)

    companion object {
        const val MAX_TEXT_BYTES = 64 * 1024

        fun fromText(text: String, stamp: Long, source: String): RelayItem {
            val bytes = text.toByteArray(Charsets.UTF_8)
            return RelayItem(stamp, text, ClipboardProfile.sha256Hex(bytes), bytes.size.toLong(), source)
        }

        fun fromJson(bytes: ByteArray): RelayItem? = try {
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            RelayItem(json.getLong("stamp"), json.getString("text"), json.getString("hash"), json.getLong("size"),
                json.optString("source").takeIf { !json.isNull("source") && it.isNotEmpty() }, json.getInt("v"), json.getString("type"))
        } catch (_: JSONException) { null }
    }
}

/** .cyr 文件：「CYR1」+ 12 字节 nonce + AES-256-GCM 密文 + 16 字节 tag；和组、设备绑定，改名或换组都解不开。 */
object RelayEnvelope {
    private val MAGIC = "CYR1".toByteArray(Charsets.US_ASCII)
    const val KEY_SIZE = 32
    const val NONCE_SIZE = 12
    const val TAG_SIZE = 16
    /** 文件上限按最坏情况：64 KiB 的字全被转义（控制字符 \u0000 是 6 倍，Windows 写 emoji 是 3 倍）也放得下。 */
    const val MAX_FILE_BYTES = 512 * 1024
    private val random = SecureRandom()

    private fun associated(groupId: String, deviceId: String) = "CYR1\n$groupId\n$deviceId".toByteArray(Charsets.UTF_8)

    fun seal(key: ByteArray, groupId: String, deviceId: String, item: RelayItem): ByteArray {
        require(key.size == KEY_SIZE) { "relay key must be 32 bytes" }
        val plain = item.toJson()
        if (plain.size > MAX_FILE_BYTES - MAGIC.size - NONCE_SIZE - TAG_SIZE) { plain.fill(0); throw IllegalArgumentException("加密文件超过 512 KiB，未同步。") }
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, nonce))
        cipher.updateAAD(associated(groupId, deviceId))
        val sealed = cipher.doFinal(plain) // 密文后面接着 tag，和 Windows 的布局一样
        plain.fill(0)
        return MAGIC + nonce + sealed
    }

    /** 解开的条目；不是中转文件、被改过、别的组或别的设备、格式不对时为 null。 */
    fun open(key: ByteArray, groupId: String, deviceId: String, file: ByteArray): RelayItem? {
        if (key.size != KEY_SIZE || file.size < MAGIC.size + NONCE_SIZE + TAG_SIZE || file.size > MAX_FILE_BYTES ||
            !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
                GCMParameterSpec(TAG_SIZE * 8, file, MAGIC.size, NONCE_SIZE))
            cipher.updateAAD(associated(groupId, deviceId))
            cipher.doFinal(file, MAGIC.size + NONCE_SIZE, file.size - MAGIC.size - NONCE_SIZE)
        } catch (_: AEADBadTagException) { return null }
        catch (_: java.security.GeneralSecurityException) { return null }
        return try { RelayItem.fromJson(plain)?.takeIf { it.valid } } finally { plain.fill(0) }
    }
}

/** 同步码：cyime://relay?v=1&g=<组>&k=<密钥 base64url>&u=<WebDAV 地址>。它就是钥匙。 */
class RelayCode(val groupId: String, val key: ByteArray, val url: String) {
    override fun toString(): String =
        "cyime://relay?v=1&g=$groupId&k=${Base64.getUrlEncoder().withoutPadding().encodeToString(key)}&u=${escape(url)}"

    companion object {
        /** 和 .NET Uri.EscapeDataString 一样：只留 RFC 3986 的不保留字符，空格写成 %20（不是 +）。 */
        internal fun escape(text: String): String = buildString {
            for (b in text.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xff
                if (c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code || c == '-'.code ||
                    c == '.'.code || c == '_'.code || c == '~'.code) append(c.toChar()) else append('%').append("%02X".format(c))
            }
        }

        private fun unescape(text: String): String {
            val out = java.io.ByteArrayOutputStream()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '%' && i + 2 < text.length) {
                    val v = text.substring(i + 1, i + 3).toIntOrNull(16)
                    if (v != null) { out.write(v); i += 3; continue }
                }
                out.write(c.toString().toByteArray(Charsets.UTF_8)); i++
            }
            return out.toString("UTF-8")
        }

        /** 不是同步码、版本不对或不完整时抛 [IllegalArgumentException]，消息可以直接给用户看。 */
        fun parse(text: String): RelayCode {
            val trimmed = text.trim()
            if (!trimmed.startsWith("cyime://relay?")) throw IllegalArgumentException("这不是 CyIME 的同步码。")
            val query = trimmed.substringAfter('?').split('&').mapNotNull { part ->
                part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to unescape(it[1]) }
            }.groupBy({ it.first }, { it.second }).mapValues { it.value.first() }
            if (query["v"] != "1") throw IllegalArgumentException("同步码版本不支持，请把两边都更新到最新版。")
            val group = runCatching { UUID.fromString(query["g"]).toString() }.getOrNull()
                ?.takeIf { it.equals(query["g"], ignoreCase = true) } ?: throw IllegalArgumentException("同步码不完整。")
            val key = runCatching { Base64.getUrlDecoder().decode(query["k"].orEmpty().trimEnd('=')) }.getOrNull()
            if (key == null || key.size != RelayEnvelope.KEY_SIZE) throw IllegalArgumentException("同步码不完整。")
            return RelayCode(group, key, query["u"].orEmpty())
        }
    }
}

/** PROPFIND 列出的一个文件。[version] 是 ETag（没有就用修改时间 + 长度），变了才下载。 */
data class RelayEntry(val deviceId: String, val version: String, val length: Long)

/** 中转要用的几个 WebDAV 操作。 */
interface RelayStore {
    /** 逐级建 CyIME-Sync/<组>/clip/；已存在不算错。 */
    suspend fun ensureFolder()
    suspend fun put(deviceId: String, file: ByteArray)
    /** 文件夹还没有时是空列表。 */
    suspend fun list(): List<RelayEntry>
    /** 没有或超过大小上限时为 null。 */
    suspend fun get(deviceId: String): ByteArray?
}

/** 网盘读写失败。[message] 可以直接给用户看；[status] 是 HTTP 状态码（连不上时为 0）。 */
class RelayFailure(message: String, val status: Int = 0, cause: Throwable? = null) : Exception(message, cause)

/** PROPFIND 回答里的 .cyr 文件（名字不是设备 UUID 的忽略）；解析不了时为空。 */
fun parseRelayList(xml: String): List<RelayEntry> {
    val document = try {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            isExpandEntityReferences = false
        }.newDocumentBuilder().parse(xml.byteInputStream(Charsets.UTF_8))
    } catch (_: Exception) { return emptyList() }
    fun Element.child(name: String): String? {
        val nodes = getElementsByTagNameNS("DAV:", name)
        return if (nodes.length > 0) nodes.item(0).textContent?.trim() else null
    }
    val responses = document.getElementsByTagNameNS("DAV:", "response")
    val list = ArrayList<RelayEntry>()
    for (i in 0 until responses.length) {
        val response = responses.item(i) as? Element ?: continue
        val href = runCatching { java.net.URLDecoder.decode(response.child("href").orEmpty().replace("+", "%2B"), "UTF-8") }
            .getOrNull()?.trimEnd('/') ?: continue
        val name = href.substringAfterLast('/')
        if (!name.endsWith(".cyr", ignoreCase = true)) continue
        val device = runCatching { UUID.fromString(name.dropLast(4)).toString() }.getOrNull() ?: continue
        if (!device.equals(name.dropLast(4), ignoreCase = true)) continue
        val etag = response.child("getetag").orEmpty()
        val modified = response.child("getlastmodified").orEmpty()
        val length = response.child("getcontentlength")?.toLongOrNull() ?: 0L
        list += RelayEntry(device, etag.ifEmpty { "$modified/$length" }, length)
    }
    return list
}

/**
 * 一轮中转：本机最新一条比上次传的新就上传；再读别的设备变了的文件，返回比见过的都新的那一条。
 * 调用方把它写进剪贴板，并且不能再上传（它带着发出那台的序号）。[seen] 从上次保存的值接着用。
 */
class RelaySync(
    private val store: RelayStore,
    private val key: ByteArray,
    private val groupId: String,
    private val deviceId: String,
    seen: Long = 0,
) {
    private val versions = HashMap<String, String>()
    private var uploaded = 0L
    private var ready = false

    /** 上传或收到过的最大序号。 */
    @Volatile var seen: Long = seen
        private set

    suspend fun upload(item: RelayItem) {
        if (!item.valid || item.stamp <= uploaded || item.stamp <= seen) return
        if (!ready) { store.ensureFolder(); ready = true }
        store.put(deviceId, RelayEnvelope.seal(key, groupId, deviceId, item))
        uploaded = item.stamp
        seen = maxOf(seen, item.stamp)
    }

    suspend fun poll(): RelayItem? {
        var newest: RelayItem? = null
        for (entry in store.list()) {
            if (entry.deviceId.equals(deviceId, ignoreCase = true) || entry.length > RelayEnvelope.MAX_FILE_BYTES) continue
            if (versions[entry.deviceId] == entry.version) continue
            val file = store.get(entry.deviceId)
            versions[entry.deviceId] = entry.version
            if (file == null) continue
            val item = RelayEnvelope.open(key, groupId, entry.deviceId, file) ?: continue
            if (item.stamp > seen && (newest == null || item.stamp > newest.stamp)) newest = item
        }
        newest?.let { seen = it.stamp }
        return newest
    }
}
