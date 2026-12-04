package com.kingzcheung.xime.service

/**
 * 只在主线程、探针打开时使用。一次系统分发能让多个按键结算，但每次按下都有自己的起点。
 * 同一根手指抬起后 Android 可以立即复用 pointerId，所以用本次按下的对象标识核对。
 */
internal class KeyTouchTiming {
    class Press(val pointer: Int, val down: Long)
    class Sample(val trigger: String, val event: Long, val received: Long, val down: Long)

    private val fingers = mutableMapOf<Int, Press>()
    private var changed: Press? = null
    private var up = false
    private var event = 0L
    private var received = 0L
    private var tap: Press? = null
    private var inTap = false
    private var claimed = false

    fun reset() {
        fingers.clear()
        endDispatch()
    }

    fun begin(pointer: Int, up: Boolean, event: Long, received: Long, canceled: Boolean = false) {
        endDispatch()
        this.event = event
        this.received = received
        this.up = up
        changed = if (up) fingers.remove(pointer)?.takeUnless { canceled }
            else Press(pointer, event).also { fingers[pointer] = it }
    }

    fun endDispatch() {
        changed = null
        claimed = false
    }

    /** Compose 的指针编号与 Android 编号不同，按下分发当场绑定，不用坐标或键值。 */
    fun pressAt(uptimeMillis: Long): Press? =
        changed?.takeIf { !up && it.down / 1_000_000 == uptimeMillis }

    fun duringTap(press: Press?, action: () -> Unit) {
        val previous = tap
        val nested = inTap
        tap = press
        inTap = true
        try { action() } finally {
            tap = previous
            inTap = nested
        }
    }

    fun sample(): Sample? {
        val edge = changed ?: return null
        val origin = if (inTap) tap ?: return null else edge
        val trigger = when {
            origin === edge -> {
                if (claimed) return null
                claimed = true
                if (up) "up" else "down"
            }
            fingers[origin.pointer] !== origin -> return null
            up -> "early"
            else -> "handover"
        }
        return Sample(trigger, event, received, origin.down)
    }
}
