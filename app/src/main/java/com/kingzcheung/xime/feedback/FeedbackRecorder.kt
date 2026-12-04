package com.kingzcheung.xime.feedback

import android.os.FileObserver
import android.util.Log
import com.kingzcheung.xime.settings.IncognitoState
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.LinkedBlockingQueue

/**
 * 「问题反馈」的录日志：开着时 [com.kingzcheung.xime.util.FileLogger] 每一行（包括公开版平时不写的调试级）
 * 都交到这里，过 [LogRedactor] 后写进 files/feedback/live/<进程>.log。
 *
 * - 每个进程（主进程、语音 :asr 等）各写各的文件；开没开看 live/ACTIVE 这个文件，用 [FileObserver] 盯着，
 *   设置页一点开始，别的进程马上跟着录，不轮询、不多耗电。
 * - 手动录：一个文件，每个进程最多 [MANUAL_CAP] 字节、[MAX_MANUAL_MS]（2 小时）；到了写一行说明，后面的不记。
 * - 一直记着：每个进程两个文件轮着写（各 [RING_BYTES]），只留最近一段；开了 [MAX_ALWAYS_MS]（3 天）自动关。
 * - 无痕、密码框里调试级不记，只写一行说明（警告和错误照写，它们公开版一直在写）。
 *
 * 关着时只多一次布尔判断（[capturing]）。收尾、整理成一段「录下的日志」在主进程的 [Feedbacks] 里做。
 */
object FeedbackRecorder {
    const val MARKER = "ACTIVE"
    const val CRASH_PREFIX = "crash-"
    const val MAX_MANUAL_MS = 2 * 60 * 60 * 1000L
    const val MAX_ALWAYS_MS = 3 * 24 * 60 * 60 * 1000L
    private const val MANUAL_CAP = 8L * 1024 * 1024
    private const val RING_BYTES = 1L * 1024 * 1024
    private const val QUEUE_CAPACITY = 8192
    private const val TAG = "FeedbackRecorder"

    data class Live(val id: String, val mode: Recording.Mode, val startedAt: Long) {
        fun atLimit(now: Long, bytes: Long): Boolean = when (mode) {
            Recording.Mode.MANUAL -> bytes >= MANUAL_CAP || now - startedAt >= MAX_MANUAL_MS
            Recording.Mode.ALWAYS -> now - startedAt >= MAX_ALWAYS_MS
            Recording.Mode.CRASH -> true // 闪退快照不是可持续采样的录制。
        }

        fun toJson(): String = JSONObject().put("id", id).put("mode", mode.id).put("start", startedAt).toString()

        companion object {
            fun parse(text: String): Live? = runCatching {
                val o = JSONObject(text)
                val mode = Recording.Mode.of(o.optString("mode"))?.takeIf { it != Recording.Mode.CRASH } ?: return null
                Live(o.getString("id").takeIf { Recording.ID.matches(it) } ?: return null, mode, o.getLong("start"))
            }.getOrNull()
        }
    }

    /** 到上限仍保留本段供用户保存，但不再为它采样、脱敏或排队。新录制有独立 id。 */
    @Volatile private var cappedId: String? = null
    val capturing: Boolean get() = live?.let { it.id != cappedId } == true

    @Volatile var live: Live? = null
        private set

    /** 主进程的 [Feedbacks] 听：开始、结束、别的进程报了闪退。 */
    @Volatile var listener: ((event: String) -> Unit)? = null

    private var dir: File? = null
    /** 进程名后缀（主进程为空），也是 live/ 里文件名的一部分。 */
    var process: String = ""
        private set
    private var observer: FileObserver? = null
    private val queue = LinkedBlockingQueue<String>(QUEUE_CAPACITY)
    private val writeLock = Any()
    @Volatile private var writerStarted = false
    @Volatile private var sensitiveNoted = false
    @Volatile private var dropped = 0
    private val stampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    // 只在写线程（或持有 writeLock 时）用。
    private var out: BufferedWriter? = null
    private var outId: String? = null
    private var outBytes = 0L

    fun liveDir(filesDir: File): File = File(filesDir, "feedback/live")

    /** FileLogger.init 调用（每个进程一次）。 */
    fun init(filesDir: File, processSuffix: String) {
        if (dir != null) return
        val d = liveDir(filesDir).apply { mkdirs() }
        dir = d
        process = processSuffix.removePrefix("-")
        readMarker()
        @Suppress("DEPRECATION") // FileObserver(File) 要 API 29；这个构造在所有版本都能用。
        observer = object : FileObserver(d.path, CREATE or CLOSE_WRITE or MOVED_TO or DELETE or MOVED_FROM) {
            override fun onEvent(event: Int, path: String?) {
                when {
                    path == MARKER -> readMarker()
                    path != null && path.startsWith(CRASH_PREFIX) && (event and (CLOSE_WRITE or MOVED_TO)) != 0 ->
                        listener?.invoke("crash")
                }
            }
        }.also { it.startWatching() }
    }

    fun processName(): String = process.ifEmpty { "main" }

    fun logFile(d: File, proc: String, old: Boolean = false): File = File(d, if (old) "$proc.old.log" else "$proc.log")

    /** 读 ACTIVE：开始、换了一次录制、或结束。 */
    fun readMarker() {
        val d = dir ?: return
        val now = System.currentTimeMillis()
        val next = runCatching { File(d, MARKER).takeIf { it.isFile }?.readText() }.getOrNull()?.let(Live::parse)
        val was = live
        live = next
        if (next != null && !writerStarted) startWriter()
        if (next != null && next.id != was?.id) {
            enqueue(stamp(now) + " I/$TAG: 开始记录（${next.mode.label}） 进程=${processName()}\n")
        }
        if (next?.id != was?.id) listener?.invoke(if (next == null) "stopped" else "started")
    }

    /** FileLogger 每一行都调（只在 [capturing] 时）。 */
    fun offer(level: Char, tag: String, message: String) {
        if (!capturing) return
        val verbose = level == 'V' || level == 'D' || level == 'I'
        if (verbose && IncognitoState.active) {
            if (!sensitiveNoted) {
                sensitiveNoted = true
                enqueue(stamp(System.currentTimeMillis()) + " I/$TAG: （无痕或密码框：这一段的调试日志不记）\n")
            }
            return
        }
        if (verbose) sensitiveNoted = false
        val body = runCatching { LogRedactor.line(level, message) }.getOrElse { "（这一行没能处理，略过）" }
        enqueue(stamp(System.currentTimeMillis()) + " $level/${LogRedactor.foreignText(tag)}: $body\n")
    }

    /** 主进程写一行说明（开始、结束、存下），不过调试级判断。 */
    fun note(message: String) {
        if (live != null) enqueue(stamp(System.currentTimeMillis()) + " I/$TAG: $message\n")
    }

    private fun enqueue(line: String) {
        if (!queue.offer(line)) dropped++
    }

    private fun stamp(ms: Long): String = stampFormat.format(
        LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), java.time.ZoneId.systemDefault())
    )

    private fun startWriter() = synchronized(this) {
        if (writerStarted) return
        writerStarted = true
        Thread({ writerLoop() }, "feedback-recorder").apply { isDaemon = true }.start()
    }

    private fun writerLoop() {
        val batch = ArrayList<String>(128)
        while (true) {
            try {
                batch.clear()
                batch.add(queue.take())
                queue.drainTo(batch, 127)
                synchronized(writeLock) { write(batch) }
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                Log.e(TAG, "write failed", e)
            }
        }
    }

    /** 闪退处理器用：把队列里的同步写完。 */
    fun flushNow() {
        if (live == null && queue.isEmpty()) return
        runCatching {
            val batch = ArrayList<String>(queue.size)
            queue.drainTo(batch)
            synchronized(writeLock) { write(batch); out?.flush() }
        }
    }

    /**
     * 闪退处理器用：一直记着时留个记号（live/crash-时间-进程），主进程看到后存下这一段（[Feedbacks]）。
     * 只写一行原因：类名和第一行位置，不带异常的说明文字。
     */
    fun noteCrash(thread: String, throwable: Throwable) {
        val l = live ?: return
        val d = dir ?: return
        runCatching {
            val at = throwable.stackTrace.firstOrNull()?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" }.orEmpty()
            val what = "闪退 ${throwable.javaClass.simpleName} $at（进程 ${processName()}，线程 ${LogRedactor.foreignText(thread)}）"
            if (l.mode == Recording.Mode.ALWAYS) {
                File(d, "$CRASH_PREFIX${System.currentTimeMillis()}-${processName()}").writeText(what)
            }
        }
    }

    private fun write(batch: List<String>) {
        val l = live
        val d = dir ?: return
        if (l == null) {
            // 已结束：剩下的写完、关掉文件。
            if (batch.isNotEmpty()) out?.let { w -> batch.forEach { w.write(it) } }
            out?.flush(); out?.close(); out = null; outId = null
            return
        }
        if (outId != l.id || out == null) open(d, l)
        val w = out ?: return
        val now = System.currentTimeMillis()
        if (cappedId == l.id) return
        if (l.atLimit(now, outBytes)) {
            cappedId = l.id
            if (l.mode == Recording.Mode.MANUAL) {
                w.write(stamp(now) + " I/$TAG: 已经记满（2 小时或 8 MB），后面的不记了，回「问题反馈」点结束\n")
                w.flush()
            }
            return
        }
        if (dropped > 0) { w.write(stamp(now) + " W/$TAG: 太快了，丢了 $dropped 行\n"); dropped = 0 }
        for (line in batch) { w.write(line); outBytes += line.length }
        w.flush()
        if (l.mode == Recording.Mode.ALWAYS && outBytes > RING_BYTES) rotate(d, l)
    }

    private fun open(d: File, l: Live) {
        out?.runCatching { close() }
        val f = logFile(d, processName())
        out = BufferedWriter(OutputStreamWriter(FileOutputStream(f, true), Charsets.UTF_8))
        outId = l.id
        outBytes = f.length()
    }

    private fun rotate(d: File, l: Live) {
        out?.runCatching { close() }
        out = null
        val cur = logFile(d, processName())
        val old = logFile(d, processName(), old = true)
        old.delete()
        cur.renameTo(old)
        open(d, l)
    }
}
