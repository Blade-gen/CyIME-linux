package com.kingzcheung.xime.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.kingzcheung.xime.util.FileLogger
import com.kingzcheung.xime.settings.InputLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 离线语音识别服务客户端，绑定 [AsrInferenceService]（:asr 独立进程）。
 */
class AsrInferenceClient(
    context: Context,
    /**
     * 语音模型可能装进内存或卸掉了（:asr 通知、连上、断开时都调）；在 binder 或主线程上调，别在里面阻塞。
     * 键盘语音图标据此重新查一次（用户 12-07）。
     */
    private val onResidencyChanged: (() -> Unit)? = null,
) {
    private val context = context.applicationContext

    companion object {
        private const val TAG = "AsrInferenceClient"
        private const val START_FAILURE_WAIT_MS = 500
    }

    interface AsrCallback {
        fun onPartialResult(text: String)
        fun onFinalResult(text: String)
        fun onError(message: String)
    }

    @Volatile private var service: IInferenceAsrService? = null
    @Volatile private var sessionFailure: String? = null
    /** 上一次 [startAsr] 没起来的原因（给用户看的话，见 SpeechStartProblems）；起来了或被新会话顶掉时是 null。 */
    @Volatile var startProblem: String? = null
        private set
    private var binding: Binding? = null

    private val callbackGeneration = java.util.concurrent.atomic.AtomicLong()
    private data class Session(val generation: Long, val callback: IInferenceAsrCallback)
    @Volatile private var session: Session? = null
    /** 正在 [stopAsr] 里等结果的那一次会话；[abandonStop] 只取消它。 */
    @Volatile private var stopping: Session? = null

    private val residencyStub = object : IAsrResidencyCallback.Stub() {
        override fun onResidencyChanged() = residencyChanged()
    }

    private fun residencyChanged() { try { onResidencyChanged?.invoke() } catch (_: Exception) { } }

    private fun callbackStub(callback: AsrCallback, token: Long) = object : IInferenceAsrCallback.Stub() {
        override fun onPartialResult(text: String) { if (token == callbackGeneration.get()) callback.onPartialResult(text) }
        override fun onFinalResult(text: String) { if (token == callbackGeneration.get()) callback.onFinalResult(text) }
        override fun onError(message: String) {
            if (token == callbackGeneration.get()) {
                sessionFailure = message
                callback.onError(message)
            }
        }
    }

    private inner class Binding : ServiceConnection {
        var ready = CompletableDeferred<Boolean>()
        /** 连上过又断了（语音进程被系统收回），正在等系统把它重新拉起来。 */
        @Volatile var lost = false

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            synchronized(this@AsrInferenceClient) {
                if (binding !== this) return
                service = IInferenceAsrService.Stub.asInterface(binder)
                lost = false
                ready.complete(true)
            }
            // oneway：登记不等 :asr 回话。服务刚被重新拉起时模型肯定不在内存，也让键盘重查一次。
            if (onResidencyChanged != null) try { service?.setResidencyCallback(residencyStub) } catch (_: Exception) { }
            residencyChanged()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            synchronized(this@AsrInferenceClient) {
                if (binding !== this) return
                service = null
                lost = true
                // Android keeps this registration and reconnects it when the service returns.
                if (ready.isCompleted) ready = CompletableDeferred()
            }
            FileLogger.w(TAG, "AsrInferenceService disconnected")
            residencyChanged()
        }

        override fun onBindingDied(name: ComponentName) {
            discard(this)
            FileLogger.w(TAG, "AsrInferenceService binding died")
        }

        override fun onNullBinding(name: ComponentName) {
            discard(this)
            FileLogger.w(TAG, "AsrInferenceService returned a null binding")
        }
    }

    private fun discard(old: Binding) {
        synchronized(this) {
            if (binding !== old) return
            binding = null
            service = null
            old.ready.complete(false)
            try { context.unbindService(old) } catch (_: IllegalArgumentException) {}
        }
        // 解绑后 :asr 随之结束，模型不在了。
        residencyChanged()
    }

    suspend fun ensureBound(): Boolean {
        if (service != null) return true
        val (attempt, ready) = withContext(Dispatchers.Main.immediate) {
            synchronized(this@AsrInferenceClient) {
                // 语音进程被收回后，系统按原来的绑定把它拉起来；有的系统（#336 小米 K30 Pro，MIUI / Android 12）后台不让
                // 拉，这次点麦克风就一直等不到，开一次设置页（应用到了前台）才连上。点麦克风时还在等就丢掉旧绑定、重新绑定。
                binding?.takeIf { it.lost }?.let { stale ->
                    FileLogger.w(TAG, "AsrInferenceService still gone after a disconnect: binding again")
                    discard(stale)
                }
                val active = binding ?: Binding().also {
                    binding = it
                    try {
                        if (!context.bindService(Intent(context, AsrInferenceService::class.java), it, Context.BIND_AUTO_CREATE))
                            discard(it)
                    } catch (error: Exception) {
                        discard(it)
                        throw error
                    }
                }
                active to active.ready
            }
        }
        val connected = withTimeoutOrNull(5_000L) { ready.await() }
        return synchronized(this) {
            if (connected == null && binding === attempt && attempt.ready === ready && service == null)
                discard(attempt)
            binding === attempt && service != null
        }
    }

    @Synchronized fun unbind() {
        callbackGeneration.incrementAndGet()
        session = null
        binding?.let(::discard)
    }

    private fun requireService(): IInferenceAsrService {
        return service ?: throw IllegalStateException("AsrInferenceService not bound")
    }

    suspend fun startAsr(modelId: String, callback: AsrCallback, language: InputLanguage? = null): Boolean = withContext(Dispatchers.IO) {
        val token = callbackGeneration.incrementAndGet()
        startProblem = null
        try {
            if (!ensureBound()) {
                startProblem = com.kingzcheung.xime.speech.SpeechStartProblems.SERVICE_UNAVAILABLE
                return@withContext false
            }
            if (callbackGeneration.get() != token) return@withContext false
            sessionFailure = null
            val active = Session(token, callbackStub(callback, token))
            session = active
            val remote = requireService()
            val ready = if (language == null) remote.startAsr(modelId, active.callback)
            else remote.startAsrForLanguage(modelId, language.id, active.callback)
            if (callbackGeneration.get() != token) {
                remote.cancelAsr(active.callback.asBinder())
                false
            } else {
                if (!ready) startProblem = awaitStartFailure(token) ?: com.kingzcheung.xime.speech.SpeechStartProblems.UNKNOWN
                ready
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (e: Exception) {
            FileLogger.e(TAG, "startAsr failed", e)
            callbackGeneration.compareAndSet(token, token + 1)
            // 语音进程在加载模型时没了（内存不够被收回、模型文件坏了崩掉）：调用这头只看到连接断了。
            startProblem = if (e is android.os.DeadObjectException) com.kingzcheung.xime.speech.SpeechStartProblems.PROCESS_DIED
                else com.kingzcheung.xime.speech.SpeechStartProblems.UNKNOWN
            false
        }
    }

    /**
     * 服务那头先发 onError（单向回调）再返回 false，回调可能比返回值晚到：稍等一下拿到它说的原因，
     * 免得只能报「启动失败」。
     */
    private suspend fun awaitStartFailure(token: Long): String? {
        repeat(START_FAILURE_WAIT_MS / 10) {
            sessionFailure?.let { return it }
            if (callbackGeneration.get() != token) return null
            kotlinx.coroutines.delay(10)
        }
        return sessionFailure
    }

    fun pushAsrAudio(audioData: ByteArray) {
        sessionFailure?.let { throw IllegalStateException(it) }
        val active = checkNotNull(session) { "语音会话尚未启动" }
        check(active.generation == callbackGeneration.get()) { "语音会话已结束" }
        try {
            requireService().pushAsrAudio(active.callback.asBinder(), audioData)
        } catch (error: Exception) {
            // Propagate to the capture owner's failure path, which releases AudioRecord.
            // Silently dropping PCM leaves a live microphone with no recognizer.
            throw IllegalStateException("语音服务已断开，请重新开始录音", error)
        }
    }

    suspend fun stopAsr(): String = withContext(Dispatchers.IO) {
        val token = callbackGeneration.get()
        val active = session
        stopping = active
        try {
            sessionFailure?.let { throw IllegalStateException(it) }
            active?.let { requireService().stopAsr(it.callback.asBinder()) } ?: ""
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (error: Exception) {
            throw IllegalStateException("语音识别未能完成，请重新录音", error)
        } finally {
            stopping = null
            callbackGeneration.compareAndSet(token, token + 1)
        }
    }

    /**
     * 让正在 [stopAsr] 里等结果的那一次不再做整段重识别，尽快返回（:asr 按停顿定稿的文字照旧返回）。
     * 服务按回调认会话：来晚了、那一次已经结束或新会话已经开始时，什么都不会被取消。
     */
    fun abandonStop() {
        val active = stopping ?: return
        try { requireService().cancelAsr(active.callback.asBinder()) } catch (_: Exception) {}
    }

    fun cancelAsr() {
        val active = session
        callbackGeneration.incrementAndGet()
        try {
            active?.let { requireService().cancelAsr(it.callback.asBinder()) }
        } catch (_: Exception) {}
    }

    suspend fun releaseAsr() {
        val active = session
        callbackGeneration.incrementAndGet()
        try {
            active?.let { requireService().releaseAsr(it.callback.asBinder()) }
        } catch (_: Exception) {}
    }

    /** 同步"保持引擎常驻"设置到 :asr 进程（服务端据此决定是否空闲自动释放模型）。 */
    suspend fun setKeepModelAlive(keepAlive: Boolean) {
        try {
            val service = requireService()
            service.setKeepModelAlive(keepAlive)
            // 同一次同步带上内存阶梯，服务端按两级分别计时释放。
            service.setIdleLadder(
                com.kingzcheung.xime.settings.SettingsPreferences.getSttRefinerIdleMinutes(context) * 60,
                if (keepAlive) 0 else com.kingzcheung.xime.settings.SettingsPreferences.getSttEngineIdleMinutes(context) * 60)
        } catch (_: Exception) {}
    }

    /** 键盘收起时告诉 :asr；没绑定（没用过语音）就不绑，免得为此拉起进程。oneway，不阻塞主线程。 */
    fun keyboardHidden() {
        val connected = service ?: return
        try { connected.onKeyboardHidden() } catch (_: Exception) {}
    }

    /** 立刻卸掉空闲的语音模型（设置 › 存储空间 的「释放」）；正在说话、字幕开着或连不上时返回 false。 */
    suspend fun releaseIdleModelsNow(): Boolean = withContext(Dispatchers.IO) {
        if (!ensureBound()) return@withContext false
        try { requireService().releaseIdleModelsNow() } catch (_: Exception) { false }
    }

    /** 语音进程现在占多少内存（PSS，kB）；连不上或读不到为 null。 */
    suspend fun memoryKb(): Long? = withContext(Dispatchers.IO) {
        if (!ensureBound()) return@withContext null
        try { requireService().memoryKb().takeIf { it > 0 } } catch (_: Exception) { null }
    }

    /** 已连上 :asr（不等于模型在内存）。 */
    val isConnected: Boolean get() = service != null

    /**
     * 按这些设置按麦克风时，要用的模型是否已在 :asr 内存里。只问已连上的服务：没连上说明没用过语音或已解绑，
     * 模型一定不在，绝不为了这一问拉起语音进程。在后台线程调（同步 binder 调用）。
     */
    fun isDictationResident(modelId: String, language: InputLanguage, wholeSentence: Boolean, finalizerId: String): Boolean {
        val connected = service ?: return false
        return try { connected.isDictationResident(modelId, language.id, wholeSentence, finalizerId) } catch (_: Exception) { false }
    }

    /** 同步“保存语音调优录音”设置；服务端只在开启时写入应用自己的目录。 */
    suspend fun setSaveTuningAudio(enabled: Boolean) {
        try {
            requireService().setSaveTuningAudio(enabled)
        } catch (_: Exception) {}
    }

    /** 同步“整句定稿”设置；下一次录音开始时生效。 */
    suspend fun setWholeSentenceFinal(enabled: Boolean) {
        try {
            requireService().setWholeSentenceFinal(enabled)
        } catch (_: Exception) {}
    }

    /** 同步「整句定稿用哪个模型」；下一次录音开始时生效。 */
    suspend fun setWholeSentenceFinalizer(modelId: String) {
        try {
            requireService().setWholeSentenceFinalizer(modelId)
        } catch (_: Exception) {}
    }
}
