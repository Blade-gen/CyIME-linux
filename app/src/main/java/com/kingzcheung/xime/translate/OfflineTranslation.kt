package com.kingzcheung.xime.translate

import android.content.Context
import com.kingzcheung.xime.model.ModelDownloadState
import com.kingzcheung.xime.model.ModelManager
import com.kingzcheung.xime.plugin.core.lua.OfflineTranslateHostApi
import com.kingzcheung.xime.plugin.core.lua.OfflineTranslateListener
import com.kingzcheung.xime.plugin.core.lua.OfflineTranslateStatus
import com.kingzcheung.xime.util.FileLogger
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 离线翻译：Mozilla Firefox 翻译模型（Firefox Translations / Bergamot 项目训练，int8 量化），
 * 手机上用 slimt 引擎（libcytranslate.so）翻，不联网。每个方向一个模型，在「扩展 › 模型」下载。
 *
 * 模型条目在 BuiltinModelCatalog。中日互译用两个本机方向串联，共用已安装的中英模型。
 */
object OfflineTranslation {
    private const val TAG = "OfflineTranslation"

    /** 一个方向：语言代码、模型目录 id、文件名。zh-en 两边共用一个词表。 */
    internal data class Direction(
        val from: String, val to: String, val modelId: String,
        val model: String, val sourceVocabulary: String, val targetVocabulary: String, val shortlist: String,
    )

    internal val directions = listOf(
        Direction("zh", "en", "translate-zh-en", "model.zhen.intgemm.alphas.bin",
            "vocab.zhen.spm", "vocab.zhen.spm", "lex.50.50.zhen.s2t.bin"),
        Direction("en", "zh", "translate-en-zh", "model.enzh.intgemm.alphas.bin",
            "srcvocab.enzh.spm", "trgvocab.enzh.spm", "lex.50.50.enzh.s2t.bin"),
        Direction("en", "ja", "translate-en-ja", "model.enja.intgemm.alphas.bin",
            "srcvocab.enja.spm", "trgvocab.enja.spm", "lex.50.50.enja.s2t.bin"),
        Direction("ja", "en", "translate-ja-en", "model.jaen.intgemm.alphas.bin",
            "vocab.jaen.spm", "vocab.jaen.spm", "lex.50.50.jaen.s2t.bin"),
    )

    internal fun direction(from: String, to: String): Direction? =
        directions.firstOrNull { it.from == from.lowercase() && it.to == to.lowercase() }

    internal fun route(from: String, to: String): List<Direction>? {
        if (from.equals(to, ignoreCase = true)) return null
        direction(from, to)?.let { return listOf(it) }
        return listOf(direction(from, "en") ?: return null, direction("en", to) ?: return null)
    }

    internal fun runRoute(steps: List<Direction>, text: String, translate: (Direction, String) -> String): String =
        steps.fold(text) { input, step ->
            translate(step, input).also { check(it.isNotBlank()) { "离线翻译没有结果" } }
        }

    /** 用完不关会一直占着内存：最后一次翻译后这么久没再用就关掉引擎（模型文件映射一起释放）。 */
    private const val IDLE_CLOSE_MS = 60_000L

    /** 一个线程按先后翻；同一时间只开一个方向的引擎。 */
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "offline-translate").apply { isDaemon = true } }
    private var engineDirection: Direction? = null
    private var engineHandle = 0L
    private var idleClose: ScheduledFuture<*>? = null

    /** 只在 [worker] 线程上调用。 */
    private fun engineFor(context: Context, direction: Direction): Long {
        if (engineHandle != 0L && engineDirection == direction) return engineHandle
        closeEngine()
        val dir = ModelManager.getModelStorageDir(context, direction.modelId) ?: error("模型目录不存在")
        fun path(name: String) = File(dir, name).absolutePath
        val started = System.nanoTime()
        engineHandle = OfflineTranslatorNative.nativeCreate(path(direction.model), path(direction.sourceVocabulary),
            path(direction.targetVocabulary), path(direction.shortlist))
        engineDirection = direction
        FileLogger.i(TAG, "加载 ${direction.modelId}：${(System.nanoTime() - started) / 1_000_000} ms")
        return engineHandle
    }

    private fun closeEngine() {
        if (engineHandle != 0L) OfflineTranslatorNative.nativeDestroy(engineHandle)
        engineHandle = 0L
        engineDirection = null
    }

    fun status(context: Context, from: String, to: String): OfflineTranslateStatus {
        val steps = route(from, to) ?: return OfflineTranslateStatus(OfflineTranslateHostApi.STATE_UNSUPPORTED)
        if (!OfflineTranslatorNative.load())
            return OfflineTranslateStatus(OfflineTranslateHostApi.STATE_UNSUPPORTED, reason = unsupportedReason(context))
        val states = ModelManager.downloadStates.value
        return routeStatus(steps.map { step ->
            val model = ModelManager.getModel(step.modelId) ?: return OfflineTranslateStatus(OfflineTranslateHostApi.STATE_UNSUPPORTED)
            val bytes = model.files.sumOf { it.sizeBytes }
            val downloading = states[model.id] as? ModelDownloadState.Downloading
            Part(bytes, ModelManager.isModelDownloaded(context, model), downloading?.progress)
        })
    }

    internal data class Part(val bytes: Long, val installed: Boolean, val progress: Float?)

    internal fun routeStatus(parts: List<Part>): OfflineTranslateStatus {
        val pending = parts.filterNot { it.installed }
        fun size(items: List<Part>) = ((items.sumOf { it.bytes } + 512 * 1024) / (1024 * 1024)).toInt()
        if (pending.isEmpty()) return OfflineTranslateStatus(OfflineTranslateHostApi.STATE_READY, sizeMb = size(parts))
        // A failed or unstarted step must remain retryable while another step is downloading.
        val missing = pending.filter { it.progress == null }
        if (missing.isNotEmpty()) return OfflineTranslateStatus(OfflineTranslateHostApi.STATE_MISSING, sizeMb = size(missing))
        val done = parts.sumOf { part ->
            if (part.installed) part.bytes else (part.bytes * part.progress!!.coerceIn(0f, 1f)).toLong()
        }
        return OfflineTranslateStatus(OfflineTranslateHostApi.STATE_DOWNLOADING,
            (100L * done / parts.sumOf { it.bytes }.coerceAtLeast(1L)).toInt().coerceIn(0, 100), size(pending))
    }

    /**
     * 引擎加载不了的具体原因（11-26 用户截图只写「这台手机用不了离线翻译」，看不出为什么）。
     * 引擎只有 64 位（arm64-v8a、x86_64），107 的两个安装包里都有，所以多半是 32 位或系统加载报错。
     */
    internal fun unsupportedReason(context: Context): String {
        val supports64 = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        val is64 = android.os.Process.is64Bit()
        val dir = context.applicationInfo.nativeLibraryDir
        val present = dir != null && File(dir, "libcytranslate.so").isFile
        return offlineTranslateUnsupportedReason(supports64, is64, present, OfflineTranslatorNative.loadError)
    }

    fun download(context: Context, from: String, to: String): String? {
        val steps = route(from, to) ?: return "不支持此语言组合的离线翻译"
        if (!OfflineTranslatorNative.load()) return "用不了离线翻译：${unsupportedReason(context)}"
        val models = steps.map { ModelManager.getModel(it.modelId) ?: return "不支持此语言组合的离线翻译" }
        for (model in models) {
            if (!ModelManager.isModelDownloaded(context, model)) ModelManager.downloadModelInBackground(context, model)
        }
        return null
    }

    private val nextId = AtomicInteger(0)
    @Volatile private var newestId = -1
    /** 插件只会取消自己最新的那一句（旧的已经被新的一句顶掉），记一个就够。 */
    @Volatile private var cancelledId = -1

    fun translate(context: Context, text: String, from: String, to: String, listener: OfflineTranslateListener): Int {
        val steps = route(from, to)
        val failure = when {
            steps == null -> "不支持此语言组合的离线翻译"
            !OfflineTranslatorNative.load() -> "用不了离线翻译：${unsupportedReason(context)}"
            steps.any { !ModelManager.isModelDownloaded(context, it.modelId) } -> "离线翻译模型还没下载"
            else -> null
        }
        if (failure != null) {
            listener.onError(failure)
            return -1
        }
        val id = nextId.getAndIncrement()
        newestId = id
        val app = context.applicationContext
        worker.execute {
            // 翻译栏只要最后一句：排队时又来了新的一句，这句不翻了
            if (id != newestId || id == cancelledId) return@execute
            idleClose?.cancel(false)
            val result = runCatching {
                runRoute(steps!!, text) { step, input ->
                    check(id == newestId && id != cancelledId) { "翻译已取消" }
                    OfflineTranslatorNative.nativeTranslate(engineFor(app, step), input)
                }
            }
            idleClose = worker.schedule({ closeEngine() }, IDLE_CLOSE_MS, TimeUnit.MILLISECONDS)
            if (id != newestId || id == cancelledId) return@execute
            result.onSuccess { listener.onDone(it) }.onFailure { error ->
                FileLogger.w(TAG, "离线翻译失败", error)
                // 引擎出错就整个关掉，下次重开（模型文件被删、被换掉时）
                closeEngine()
                listener.onError("离线翻译出错：${error.message ?: error.javaClass.simpleName}")
            }
        }
        return id
    }

    fun cancel(id: Int) {
        if (id >= 0) cancelledId = id
    }
}

/** Lua `host.translate`（manifest `offline_translate: true` 的插件才拿得到）。 */
class OfflineTranslateHostApiImpl(context: Context) : OfflineTranslateHostApi {
    private val app = context.applicationContext
    override fun status(from: String, to: String) = OfflineTranslation.status(app, from, to)
    override fun download(from: String, to: String) = OfflineTranslation.download(app, from, to)
    override fun translate(text: String, from: String, to: String, listener: OfflineTranslateListener) =
        OfflineTranslation.translate(app, text, from, to, listener)
    override fun cancel(id: Int) = OfflineTranslation.cancel(id)
}
