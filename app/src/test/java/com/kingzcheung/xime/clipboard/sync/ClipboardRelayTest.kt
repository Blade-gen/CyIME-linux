package com.kingzcheung.xime.clipboard.sync

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.MessageDigest
import java.util.UUID

/** 网盘中转 v1：格式和 Windows 端一致，两台设备在一个内存里的 WebDAV 文件夹里互传；不连网、不碰真剪贴板。 */
class ClipboardRelayTest {
    private val key = ByteArray(32) { it.toByte() }
    private val group = UUID.randomUUID().toString()
    private val pc = UUID.randomUUID().toString()
    private val phone = UUID.randomUUID().toString()

    /** 内存里的 WebDAV 文件夹（按设备存文件，ETag 是内容摘要）。 */
    private class MemoryStore : RelayStore {
        val files = LinkedHashMap<String, ByteArray>()
        var gets = 0
        var puts = 0
        var folders = 0
        override suspend fun ensureFolder() { folders++ }
        override suspend fun put(deviceId: String, file: ByteArray) { files[deviceId] = file; puts++ }
        override suspend fun list() = files.map { (device, data) ->
            RelayEntry(device, MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }.take(12), data.size.toLong())
        }
        override suspend fun get(deviceId: String): ByteArray? { gets++; return files[deviceId] }
    }

    @Test fun `envelope opens only with the same key, group, device and bytes`() {
        val item = RelayItem.fromText("跨网络同步 😀\n第二行", 1000, "电脑")
        val file = RelayEnvelope.seal(key, group, pc, item)
        assertEquals(item, RelayEnvelope.open(key, group, pc, file))
        assertFalse("网盘看不到明文", String(file, Charsets.UTF_8).contains("跨网络"))
        assertEquals("CYR1", String(file, 0, 4, Charsets.US_ASCII))
        assertNull(RelayEnvelope.open(ByteArray(32) { 7 }, group, pc, file))
        assertNull(RelayEnvelope.open(key, UUID.randomUUID().toString(), pc, file))
        assertNull("改名成别的设备也解不开", RelayEnvelope.open(key, group, phone, file))
        val changed = file.clone().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
        assertNull(RelayEnvelope.open(key, group, pc, changed))
        assertNull(RelayEnvelope.open(key, group, pc, file.copyOf(20)))
        assertFalse("每个文件的 nonce 不同",
            RelayEnvelope.seal(key, group, pc, item).copyOfRange(4, 16).contentEquals(file.copyOfRange(4, 16)))
        assertFalse("超过 64 KiB 不发", RelayItem.fromText("字".repeat(30000), 1, "x").valid)
        // 合法的 64 KiB 文字，不管 JSON 里怎么转义，都放得进文件上限、解得开。
        for (text in listOf("字".repeat(21845), "a".repeat(65536), "😀".repeat(16384), "\u0000".repeat(65536))) {
            val large = RelayItem.fromText(text, 1001, "手机")
            val sealed = RelayEnvelope.seal(key, group, pc, large)
            assertTrue(sealed.size <= RelayEnvelope.MAX_FILE_BYTES)
            assertEquals(large, RelayEnvelope.open(key, group, pc, sealed))
        }
    }

    @Test fun `a file sealed by the Windows side opens here`() {
        // Windows 端 RelayEnvelope.Seal 用 key=00..1f、下面的组和设备、明文 {"v":1,"stamp":1700000000000,…} 生成（System.Text.Json 把中文转成 \\u 转义）。
        val item = RelayEnvelope.open(key, WINDOWS_GROUP, WINDOWS_DEVICE, hex(WINDOWS_FILE))
        assertNotNull(item)
        assertEquals("电脑复制的 😀", item!!.text)
        assertEquals(1700000000000, item.stamp)
        assertEquals("DESKTOP", item.source)
    }

    @Test fun `two devices sync through one folder`() = runBlocking {
        val store = MemoryStore()
        val mine = RelaySync(store, key, group, pc)
        val theirs = RelaySync(store, key, group, phone)
        assertNull("空文件夹什么也没有", theirs.poll())
        mine.upload(RelayItem.fromText("电脑复制的", 2000, "电脑"))
        assertEquals(setOf(pc), store.files.keys)
        assertNull("不读回自己的文件", mine.poll())
        val got = theirs.poll()
        assertEquals("电脑复制的", got?.text)
        assertEquals(2000L, got?.stamp)
        val gets = store.gets
        assertNull(theirs.poll())
        assertEquals("没变的文件不再下载", gets, store.gets)
        val puts = store.puts
        theirs.upload(got!!)
        assertEquals("收到的不再上传", puts, store.puts)
        theirs.upload(RelayItem.fromText("手机复制的", 3000, "手机"))
        assertEquals("手机复制的", mine.poll()?.text)
        theirs.upload(RelayItem.fromText("更新的", 4000, "手机"))
        assertEquals("更新的", mine.poll()?.text)
        store.files[phone] = RelayEnvelope.seal(key, group, phone, RelayItem.fromText("旧的", 3500, "手机"))
        assertNull("旧的晚到不覆盖新的", mine.poll())
        store.files[UUID.randomUUID().toString()] = "not a relay file".toByteArray()
        assertNull("解不开的文件跳过", mine.poll())
        assertEquals("每台设备只建一次文件夹", 2, store.folders)
        // 进程重启后接着上次保存的序号：网盘上已经见过的旧条目不再写进剪贴板。
        assertNull(RelaySync(store, key, group, pc, seen = mine.seen).poll())
    }

    @Test fun `sync code round trips and matches the Windows form`() {
        val code = RelayCode(group, key, "https://dav.jianguoyun.com/dav/我的 文件夹/")
        val text = code.toString()
        assertTrue(text.contains("u=https%3A%2F%2Fdav.jianguoyun.com%2Fdav%2F%E6%88%91%E7%9A%84%20%E6%96%87%E4%BB%B6%E5%A4%B9%2F"))
        val parsed = RelayCode.parse(text)
        assertEquals(group, parsed.groupId)
        assertArrayEquals(key, parsed.key)
        assertEquals(code.url, parsed.url)
        // Windows 端 RelayCode.ToString 的写法（Uri.EscapeDataString、base64url 不带 =）。
        val windows = RelayCode.parse("cyime://relay?v=1&g=$WINDOWS_GROUP&k=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8&u=https%3A%2F%2Fdav.jianguoyun.com%2Fdav%2F")
        assertArrayEquals(key, windows.key)
        assertEquals("https://dav.jianguoyun.com/dav/", windows.url)
        for (bad in listOf("https://example.com", "cyime://pair?v=2", text.replace("v=1", "v=2"), text.replace("&k=", "&k=AA"),
            text.replace("g=$group", "g=nope"))) {
            try { RelayCode.parse(bad); fail("bad sync code accepted: $bad") } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun `propfind answers are read, odd ones give nothing`() {
        val xml = """<?xml version="1.0" encoding="utf-8"?><D:multistatus xmlns:D="DAV:">
            <D:response><D:href>/dav/%E6%88%91/CyIME-Sync/$group/clip/</D:href></D:response>
            <D:response><D:href>/dav/%E6%88%91/CyIME-Sync/$group/clip/$pc.cyr</D:href><D:propstat><D:prop>
              <D:getetag>"abc"</D:getetag><D:getcontentlength>120</D:getcontentlength></D:prop></D:propstat></D:response>
            <D:response><D:href>/dav/%E6%88%91/CyIME-Sync/$group/clip/$phone.cyr</D:href><D:propstat><D:prop>
              <D:getlastmodified>Wed, 26 Nov 2026 10:00:00 GMT</D:getlastmodified><D:getcontentlength>99</D:getcontentlength></D:prop></D:propstat></D:response>
            <D:response><D:href>/dav/%E6%88%91/CyIME-Sync/$group/clip/notes.txt</D:href></D:response>
            </D:multistatus>"""
        val list = parseRelayList(xml)
        assertEquals(listOf(pc, phone), list.map { it.deviceId })
        assertEquals("\"abc\"", list[0].version)
        assertEquals("Wed, 26 Nov 2026 10:00:00 GMT/99", list[1].version)
        assertEquals(emptyList<RelayEntry>(), parseRelayList("<oops"))
        assertEquals(emptyList<RelayEntry>(), parseRelayList("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>"))
    }

    @Test fun `webdav calls go to the group folder with basic auth`() = runBlocking {
        val seen = ArrayList<String>()
        var status = 201
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            seen += "${request.method} ${request.url.encodedPath} ${request.header("Depth").orEmpty()}".trim()
            assertEquals(okhttp3.Credentials.basic("me", "密码", Charsets.UTF_8), request.header("Authorization"))
            val body = when (request.method) {
                "PROPFIND" -> "<D:multistatus xmlns:D=\"DAV:\"/>"
                "GET" -> "CYR1"
                else -> ""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (request.method == "MKCOL") 405 else status)
                .message("x").body(body.toResponseBody("application/xml".toMediaType())).build()
        }).build()
        val store = WebDavRelayStore("https://dav.example.com/dav/我的 文件夹", group, "me", "密码", client)
        store.ensureFolder()
        store.put(pc, byteArrayOf(1, 2, 3))
        assertEquals(emptyList<RelayEntry>(), store.list())
        assertArrayEquals("CYR1".toByteArray(), store.get(phone))
        val base = "/dav/%E6%88%91%E7%9A%84%20%E6%96%87%E4%BB%B6%E5%A4%B9/CyIME-Sync"
        assertEquals(listOf("MKCOL $base/", "MKCOL $base/$group/", "MKCOL $base/$group/clip/",
            "PUT $base/$group/clip/$pc.cyr", "PROPFIND $base/$group/clip/ 1", "GET $base/$group/clip/$phone.cyr"), seen)
        status = 401
        try { store.list(); fail("wrong password must fail") } catch (e: RelayFailure) {
            assertEquals(401, e.status); assertTrue(e.message!!.contains("密码"))
        }
        try { WebDavRelayStore("http://dav.example.com/", group, "me", "x"); fail("plain http refused") } catch (_: IllegalArgumentException) {}
        Unit
    }

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private companion object {
        const val WINDOWS_GROUP = "6f1c1a52-3b7e-4c51-9d0a-2f5e8b9c0d11"
        const val WINDOWS_DEVICE = "0b6d9a1e-55c4-4e0f-8a2b-7c3d1e9f4a20"
        const val WINDOWS_FILE = "43595231D20219B70DBAC086E10A077BC6329528492D7F6B57C568323773CA56718EF7F6D3D6F27733C5B000905F83A63D07709EDF56C48294ED34A9AEED942945CAA9CAD8E05B7F0E693A3B7F6F5CD0836EEA98F7B62E64635EF13238D0F86582107EBCBABF4AB9B65A1FC7657F8E9DDABDF8710B20CC52494F22AA238F5564A2E5FB95CF95CA8D40136002B0132F43815DB86C99B705872F1DD15CB5C97AEEC5C73FA719E3C7AC73F20CEFC22AE665CB387A2C331A2CDDE14B96F36F7EC1B43BEB36EF881CA94E98738425666B762548997A8CAD7E2CEAFB52DCB379760B9EDDA0FFAF9D00DF74DC29FBE6409D82E5E2DD35E6"
    }
}
