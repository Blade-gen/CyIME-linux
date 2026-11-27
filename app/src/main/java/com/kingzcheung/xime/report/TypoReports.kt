package com.kingzcheung.xime.report

import android.content.Context
import androidx.annotation.WorkerThread
import com.kingzcheung.xime.handwriting.training.HandwritingContribution
import com.kingzcheung.xime.settings.IncognitoState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * 「打错的句子」：在输入法里一点就能把打错的句子交给作者，不用到群里 @ 人。
 *
 * - 「打不出来」：打字时点菜单「打错了」，记下正在打的键和候选（不用开开关）。
 * - 「删了重打」「首选不对」：打开「自动记下打错的句子」（默认关）后自动记，规则见 [TypoCapture]。
 * - 都只存在这台手机上（files/typo_reports.jsonl，最多 [MAX_KEPT] 条、[KEEP_DAYS] 天），
 *   在「打错的句子」页看过、勾选、点上传才发出去；上传完就从手机上删掉。
 * - 不记：无痕、密码框和不学习的输入框、剪贴板搜索、输入法自己的输入框、粘贴、语音、手写；
 *   像电话、卡号、验证码、邮箱、网址的句子（[TypoPrivacy]）。不记输入框前后文字、哪个应用、几点。
 * - 上传和贡献手写、贡献词库同一个接收端（魔搭），靠 `X-CyIME-Format` 区分；App 里不放任何密钥。
 *
 * 打字路径上只做内存里的配对；写盘在后台线程。
 */
object TypoReports {
    const val PREF_RECORDING = "typo_report_recording"
    const val BUTTON_ID = "typo_report"
    const val UPLOAD_URL = HandwritingContribution.UPLOAD_URL
    const val MAX_KEPT = 100
    const val KEEP_DAYS = 14
    const val MAX_UPLOAD = 100
    private const val MAX_UPLOAD_BYTES = 512L * 1024
    private const val FILE_NAME = "typo_reports.jsonl"
    private const val PREFS = "typo_report"

    const val CONSENT_TEXT = "会把勾选的这几条发给作者，只用来改进打字：打的字母或数字、出来的句子、想打的句子、" +
        "候选栏前几个、输入方式、哪一天、应用版本和一个随机编号。不发你在哪个应用里打的、前后文字和几点钟。"

    @Volatile private var appContext: Context? = null
    @Volatile private var recording = false
    private val io = Executors.newSingleThreadExecutor { Thread(it, "typo-reports").apply { isDaemon = true } }
    private val capture = TypoCapture(newId = ::newId, today = ::today)
    private val lock = Any()
    private var items: MutableList<TypoReport>? = null

    private val _list = MutableStateFlow<List<TypoReport>>(emptyList())
    /** 页面看的列表，新的在前。 */
    val list: StateFlow<List<TypoReport>> = _list

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext ?: context
        appContext = app
        recording = prefs(app).getBoolean(PREF_RECORDING, false)
        io.execute { ensureLoaded() }
    }

    fun isRecording(context: Context): Boolean = prefs(context).getBoolean(PREF_RECORDING, false)

    /** 打开时把「打错了」放进键盘菜单（只放一次，用户挪走、删掉的不再放回）。 */
    fun setRecording(context: Context, on: Boolean) {
        init(context)
        recording = on
        prefs(context).edit().putBoolean(PREF_RECORDING, on).apply()
        if (on) com.kingzcheung.xime.settings.SettingsPreferences.placeNewPluginButtons(context, listOf(BUTTON_ID))
        else synchronized(lock) { capture.ended() }
    }

    /** 输入法服务问：这一下要不要跟踪（引擎据此决定记不记打完键时的候选）。 */
    fun tracking(): Boolean = recording && appContext != null && !IncognitoState.active

    /** 一段文字上屏（输入法服务在 TypingStats 记完后调用；粘贴、语音、手写、密码框不调）。 */
    fun onCommitted(commit: TypoCapture.Commit) {
        if (!tracking()) return
        val done = synchronized(lock) { capture.committed(commit) }
        keep(done)
    }

    /** 刚上屏的一段被整段删掉（RejectedCommit 认出来的）。 */
    fun onWholeDeleted(word: String) {
        if (!tracking()) return
        keep(synchronized(lock) { capture.wholeDeleted(word, now()) })
    }

    /** 换输入框、收起键盘。 */
    fun onEditorEnded() {
        if (appContext == null) return
        keep(synchronized(lock) { capture.ended() })
    }

    /**
     * 菜单「打错了」：正在打时记下这串键和候选（「打不出来」）。返回记下没有。
     * 不看开关：这是用户自己点的。无痕、密码框照样不记。
     */
    fun onStuck(keys: String, shown: List<String>, method: String, methodName: String): Boolean {
        if (appContext == null || IncognitoState.active || keys.isEmpty()) return false
        val report = capture.stuck(keys, TypoPrivacy.cleanShown(shown), method, methodName) ?: return false
        return keep(listOf(report)) > 0
    }

    /** 页面打开前：结算停手太久的那条。 */
    fun refresh(context: Context) {
        init(context)
        keep(synchronized(lock) { capture.tick(now()) })
        io.execute { ensureLoaded(); publish() }
    }

    fun update(report: TypoReport) = edit { list ->
        val at = list.indexOfFirst { it.id == report.id }
        if (at >= 0 && TypoPrivacy.allowed(report)) list[at] = report
    }

    fun remove(ids: Set<String>) = edit { list -> list.removeAll { it.id in ids } }

    fun consented(context: Context): Boolean = prefs(context).getBoolean("consent", false)

    fun setConsented(context: Context) { prefs(context).edit().putBoolean("consent", true).apply() }

    /** 本机随机生成的编号，只用来数「几个人报了同一句」。和手写、词库的编号分开。 */
    fun writerId(context: Context): String {
        prefs(context).getString("writer", null)?.let { return it }
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        prefs(context).edit().putString("writer", id).apply()
        return id
    }

    fun uploadAvailable(): Boolean = UPLOAD_URL.isNotEmpty()

    /** 要上传或分享的内容：一行一条 JSON。 */
    fun encode(context: Context, reports: List<TypoReport>, appVersion: String): String {
        val writer = writerId(context)
        return reports.take(MAX_UPLOAD).joinToString("\n", postfix = "\n") { it.toUploadJson(writer, appVersion) }
    }

    /** 上传选中的几条，成功后从手机上删掉。在 IO 线程调用；接收端回 ok 才算成功，否则抛异常（页面提示改用分享）。 */
    @WorkerThread
    fun upload(context: Context, reports: List<TypoReport>, appVersion: String) {
        check(uploadAvailable()) { "还不能上传" }
        check(consented(context)) { "还没同意" }
        val body = gzip(encode(context, reports, appVersion).toByteArray(Charsets.UTF_8))
        check(body.size <= MAX_UPLOAD_BYTES) { "太多了，请分几次传" }
        val request = Request.Builder().url(UPLOAD_URL)
            .header("User-Agent", "CyIME/$appVersion")
            .header("X-CyIME-Writer", writerId(context))
            .header("X-CyIME-Format", "${TypoReport.FORMAT}/${TypoReport.VERSION}")
            .post(body.toRequestBody("application/gzip".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val receipt = runCatching { JSONObject(response.body.string()) }.getOrNull()
            if (!response.isSuccessful || receipt?.optBoolean("ok") != true || receipt.optInt("count", 0) < 1) {
                throw IllegalStateException(receipt?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "上传未获确认（${response.code}）")
            }
        }
        remove(reports.map { it.id }.toSet())
    }

    /** 上传不了时分享成文件（发给作者或群里）；只留最新一份。 */
    fun writeShareFile(context: Context, reports: List<TypoReport>, appVersion: String): File {
        val dir = File(context.filesDir, "typo_report_share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val date = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
        return File(dir, "cyime_typo_report_${writerId(context)}_$date.jsonl").apply {
            writeText(encode(context, reports, appVersion), Charsets.UTF_8)
        }
    }

    // ---- 存取 ----

    private fun keep(found: List<TypoReport>): Int {
        val ok = found.filter(TypoPrivacy::allowed).map { it.copy(shown = TypoPrivacy.cleanShown(it.shown)) }
        if (ok.isEmpty()) return 0
        edit { list -> list.addAll(0, ok) }
        return ok.size
    }

    private fun edit(change: (MutableList<TypoReport>) -> Unit) {
        io.execute {
            val list = ensureLoaded()
            synchronized(lock) {
                change(list)
                prune(list)
            }
            save(list)
            publish()
        }
    }

    private fun prune(list: MutableList<TypoReport>) {
        val oldest = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(System.currentTimeMillis() - KEEP_DAYS * 86_400_000L))
        list.removeAll { it.day < oldest }
        // 同一句只留一条（新的在前）。
        val seen = HashSet<String>()
        list.removeAll { !seen.add(it.kind.id + "\t" + it.keys + "\t" + it.wrong + "\t" + it.right) }
        while (list.size > MAX_KEPT) list.removeAt(list.lastIndex)
    }

    private fun ensureLoaded(): MutableList<TypoReport> {
        items?.let { return it }
        val loaded = runCatching {
            file()?.takeIf { it.isFile }?.readLines(Charsets.UTF_8)?.mapNotNull { line ->
                runCatching { TypoReport.fromJson(JSONObject(line)) }.getOrNull()
            }
        }.getOrNull().orEmpty().toMutableList()
        items = loaded
        publish()
        return loaded
    }

    private fun publish() {
        _list.value = synchronized(lock) { items?.toList().orEmpty() }
    }

    private fun save(list: List<TypoReport>) {
        val target = file() ?: return
        val text = synchronized(lock) { list.joinToString("") { it.toJson().toString() + "\n" } }
        runCatching {
            if (list.isEmpty()) { target.delete(); return }
            // 先写临时文件再改名，写到一半断电也不会坏。
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
    }

    private fun file(): File? = appContext?.filesDir?.let { File(it, FILE_NAME) }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun now() = android.os.SystemClock.elapsedRealtime()

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }
}
