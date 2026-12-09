package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.PreparationProgress
import com.kingzcheung.xime.util.FileLogger

/**
 * 键盘一直停在「正在加载词库」时的最后一招（12-07 群友：更新后一直在加载，等了大半天，重启手机才好）。
 * 原生编译、引擎卡住时没法在进程里打断，只有重开进程；重启手机做的就是这件事。系统发现输入法进程没了会马上重新拉起，
 * librime 按校验和判断，已经编好的词库一般不重编，学习记录在 userdb 里，不受影响。
 */
internal object ImeRestart {
    private const val TAG = "ImeRestart"
    private const val THREADS = 8
    private const val FRAMES = 16

    /** 卡住时写进日志：停在准备的哪一步、正在干活的线程在执行哪几行，下次有人发日志就能看出真正卡在哪。 */
    fun logStall(seconds: Long) {
        PreparationProgress.logStall(seconds)
        val threads = runCatching {
            Thread.getAllStackTraces().entries
                .filter { (_, stack) -> stack.any { it.className.startsWith("com.kingzcheung.") } }
                .take(THREADS)
                .joinToString("\n") { (thread, stack) ->
                    "${thread.name} ${thread.state}\n    at " + stack.take(FRAMES).joinToString("\n    at ")
                }
        }.getOrDefault("")
        FileLogger.w(TAG, "Keyboard behind the loading panel without progress for ${seconds}s\n$threads")
    }

    /** 用户在加载页点了「重新启动输入法」。 */
    fun restart() {
        FileLogger.w(TAG, "User restarted the input method from the loading panel")
        FileLogger.flushNow()
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
