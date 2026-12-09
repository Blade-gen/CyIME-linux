package com.kingzcheung.xime.handwriting

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 外部手写识别插件（12-07 他定：自研模型是主线，谷歌 ML Kit 只做成单独安装、默认关的插件）。
 *
 * 插件是另一个安装包（不在本程序里，本程序不链接任何谷歌库），提供一个 Service（[ACTION]），
 * 本程序用 Messenger 把这一段笔迹发过去，拿回候选字符串。只认和本程序同一个签名的插件。
 * 插件出错、没下好模型、超时都返回 null，调用方退回内置识别。
 *
 * 协议（Bundle）：请求 [MSG_RECOGNIZE]，键 lang（BCP-47，如 zh-Hani-CN / ja / en-US）、
 * counts（IntArray，每笔点数）、xs、ys（FloatArray）、ts（LongArray，毫秒）、width、height（Float，可为 0）、
 * pre（String，光标前已上屏的文字，可空）。回复 [MSG_RESULT]，键 cands（String 数组，从好到差）或 error（String）。
 */
object ExternalHandwriting {
    const val ACTION = "com.cyletix.cyime.action.HANDWRITING_RECOGNIZER"
    const val MSG_RECOGNIZE = 1
    const val MSG_RESULT = 2
    /** 一次识别最多等这么久，超过就用内置识别（插件第一次加载模型约几百毫秒）。 */
    const val TIMEOUT_MS = 1500L
    /** 和上一批还没上屏的笔迹合起来重认时，最多带这么多笔。 */
    const val MAX_JOINED_STROKES = 60

    /** 中文 / 日语 / 英文 对应的插件语言标签。 */
    fun languageTag(language: com.kingzcheung.xime.settings.InputLanguage): String? = when (language) {
        com.kingzcheung.xime.settings.InputLanguage.CHINESE -> "zh-Hani-CN"
        com.kingzcheung.xime.settings.InputLanguage.JAPANESE -> "ja"
        com.kingzcheung.xime.settings.InputLanguage.ENGLISH -> "en-US"
        else -> null
    }

    /** 装了、且和本程序同一个签名的插件服务；没有为 null。 */
    fun find(context: Context): ComponentName? {
        val pm = context.packageManager
        val services = try {
            pm.queryIntentServices(Intent(ACTION), 0)
        } catch (_: Exception) {
            return null
        }
        return services.asSequence().mapNotNull { it.serviceInfo }
            .firstOrNull { pm.checkSignatures(context.packageName, it.packageName) == PackageManager.SIGNATURE_MATCH }
            ?.let { ComponentName(it.packageName, it.name) }
    }

    private val lock = Mutex()
    @Volatile private var service: Messenger? = null
    @Volatile private var bound: ComponentName? = null
    private var connection: ServiceConnection? = null
    private val replies by lazy { HandlerThread("external-handwriting").apply { start() } }

    private suspend fun connect(context: Context): Messenger? {
        val target = find(context) ?: return null
        service?.takeIf { bound == target && it.binder.isBinderAlive }?.let { return it }
        val ready = CompletableDeferred<Messenger?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val messenger = Messenger(binder)
                service = messenger
                ready.complete(messenger)
            }
            override fun onServiceDisconnected(name: ComponentName) { service = null }
            override fun onBindingDied(name: ComponentName) { service = null; ready.complete(null) }
            override fun onNullBinding(name: ComponentName) { ready.complete(null) }
        }
        val app = context.applicationContext
        connection?.let { old -> try { app.unbindService(old) } catch (_: Exception) { } }
        connection = conn
        bound = target
        val ok = try {
            app.bindService(Intent(ACTION).setComponent(target), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) {
            false
        }
        if (!ok) return null
        return withTimeoutOrNull(TIMEOUT_MS) { ready.await() }
    }

    /**
     * 认一段笔迹（可以是几个字）。返回候选（从好到差），出任何问题返回 null。
     */
    suspend fun recognize(
        context: Context,
        strokes: List<List<StrokePoint>>,
        languageTag: String,
        width: Float = 0f,
        height: Float = 0f,
        preContext: String = "",
    ): List<String>? = lock.withLock {
        if (strokes.isEmpty()) return@withLock null
        val messenger = connect(context) ?: return@withLock null
        val points = strokes.sumOf { it.size }
        val xs = FloatArray(points)
        val ys = FloatArray(points)
        val ts = LongArray(points)
        var k = 0
        for (stroke in strokes) for (p in stroke) { xs[k] = p.x; ys[k] = p.y; ts[k] = p.timeMs; k++ }
        val data = Bundle().apply {
            putString("lang", languageTag)
            putIntArray("counts", strokes.map { it.size }.toIntArray())
            putFloatArray("xs", xs)
            putFloatArray("ys", ys)
            putLongArray("ts", ts)
            putFloat("width", width)
            putFloat("height", height)
            putString("pre", preContext.takeLast(20))
        }
        val answer = CompletableDeferred<List<String>?>()
        val reply = Messenger(Handler(replies.looper) { msg ->
            if (msg.what == MSG_RESULT) {
                answer.complete(msg.data?.getStringArray("cands")?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() })
            }
            true
        })
        val request = Message.obtain(null, MSG_RECOGNIZE).apply { this.data = data; replyTo = reply }
        try {
            messenger.send(request)
        } catch (_: Exception) {
            service = null
            return@withLock null
        }
        withTimeoutOrNull(TIMEOUT_MS) { answer.await() }
    }

    /**
     * 插件的结果做成一段：整批笔迹一个段，候选是插件给的整串（可以是几个字）。
     * 队列末尾还没上屏的也是插件结果时，把它的笔迹和这批合起来重认、替换掉它
     * （写到一半停顿、后半个字另成一批时也能认成一个字；连着写的几个字也一起认）。
     */
    suspend fun segments(
        context: Context,
        strokes: List<List<StrokePoint>>,
        languageTag: String,
        tail: Segment?,
    ): List<Segment>? {
        val previous = if (tail != null && tail.external) tail.externalInk else emptyList()
        val joined = if (previous.isNotEmpty() && previous.size + strokes.size <= MAX_JOINED_STROKES) previous + strokes else strokes
        val cands = recognize(context, joined, languageTag) ?: return null
        val candidates = cands.mapIndexed { i, text -> HandwritingCandidate(text, 0.9f / (i + 1)) }
        return listOf(Segment(0, strokes.size, candidates,
            joins = if (joined !== strokes) tail else null,
            external = true, externalInk = joined))
    }
}
