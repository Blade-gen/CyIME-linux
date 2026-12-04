package com.kingzcheung.xime.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 仅管理候选栏订阅。历史记录、同步和验证码计时由各自的服务继续处理。 */
internal class ClipboardBarObserver(
    private val scope: CoroutineScope,
    private val collect: suspend () -> Unit,
) {
    private var job: Job? = null

    // 主线程调用。输入框和输入法窗口可按任意顺序出现，同一输入框也可能反复重启。
    fun update(windowShown: Boolean, editorReady: Boolean) {
        if (!windowShown || !editorReady) return stop()
        if (job?.isActive != true) job = scope.launch { collect() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
