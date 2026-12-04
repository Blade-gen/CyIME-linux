package com.kingzcheung.xime.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.kingzcheung.xime.util.FileLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 只在弹出键盘和有输入时检查主线程。空闲时挂起等事件，不用定时器轮询。 */
internal class InputStallWatchdog(
    private val scope: CoroutineScope,
    private val post: (Runnable) -> Boolean,
    private val now: () -> Long,
    private val report: (Long) -> Unit,
) {
    constructor(scope: CoroutineScope, main: Handler, worker: () -> Thread?) : this(
        CoroutineScope(scope.coroutineContext + Dispatchers.Default), main::post, SystemClock::uptimeMillis,
        { elapsed ->
            fun stack(thread: Thread?) = thread?.stackTrace?.take(24)?.joinToString("\n") ?: "unavailable"
            FileLogger.w("InputLatency", "main_unresponsive_ms=$elapsed\nmain:\n${stack(Looper.getMainLooper().thread)}\ninput_worker:\n${stack(worker())}")
        }
    )

    private var job: Job? = null
    private var activity: Channel<Unit>? = null

    fun start() {
        if (job?.isActive == true) {
            onInput()
            return
        }
        val events = Channel<Unit>(Channel.CONFLATED)
        activity = events
        job = scope.launch {
            for (event in events) {
                val answered = CompletableDeferred<Unit>()
                val requested = now()
                if (!post(Runnable { answered.complete(Unit) })) break
                // 连打只保留一次后续检查，主线程阻塞时也只挂一个回调、记一次堆栈。
                delay(500)
                if (!answered.isCompleted) {
                    delay((1000L - (now() - requested)).coerceAtLeast(0L))
                    if (!answered.isCompleted) {
                        report(now() - requested)
                        answered.await()
                    }
                }
            }
        }
        onInput()
    }

    fun onInput() { activity?.trySend(Unit) }

    fun stop() {
        activity = null
        job?.cancel()
        job = null
    }
}
