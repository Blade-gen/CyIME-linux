package com.kingzcheung.xime.report

import androidx.annotation.WorkerThread
import com.kingzcheung.xime.handwriting.training.HandwritingContribution
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * 「打错的句子」「问题反馈」共用的上传：和贡献手写、词库、滑行同一个魔搭接收端，靠 `X-CyIME-Format` 区分。
 * App 里不放任何密钥；接收端回 `{"ok":true}` 才算传上了，否则抛异常（页面提示改用分享）。
 */
object ContribUpload {
    const val URL = HandwritingContribution.UPLOAD_URL
    const val MAX_BYTES = 2L * 1024 * 1024

    fun available(): Boolean = URL.isNotEmpty()

    /** 发一份 gzip 好的内容；返回接收端的回执。 */
    @WorkerThread
    fun post(gz: ByteArray, format: String, writer: String, appVersion: String): JSONObject {
        check(available()) { "还不能上传" }
        check(gz.size <= MAX_BYTES) { "太大了，请少选几段" }
        val request = Request.Builder().url(URL)
            .header("User-Agent", "CyIME/$appVersion")
            .header("X-CyIME-Writer", writer)
            .header("X-CyIME-Format", format)
            .post(gz.toRequestBody("application/gzip".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val receipt = runCatching { JSONObject(response.body.string()) }.getOrNull()
            if (!response.isSuccessful || receipt?.optBoolean("ok") != true || receipt.optInt("count", 0) < 1) {
                throw IllegalStateException(receipt?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "上传未获确认（${response.code}）")
            }
            return receipt
        }
    }

    fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
