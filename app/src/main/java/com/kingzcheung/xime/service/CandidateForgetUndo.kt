package com.kingzcheung.xime.service

import android.os.Handler
import android.os.Looper
import com.kingzcheung.xime.rime.RimeEngine
import java.io.File

/**
 * 长按删除候选后的「撤销」（12-07，他的目的：删错了马上能找回来，不用再去设置里翻）。
 *
 * 删掉以后键盘顶上一行「已忘记…  撤销」，[SHOW_MILLIS] 后或下一次按键、选字时收起；收起后快照作废。
 * 真正放回时引擎还要再核对一遍方案和编码没变（[RimeEngine.undoForget]），所以晚到的点击不会改错地方。
 */
internal class CandidateForgetUndo(private val service: XimeInputMethodService) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var pending: RimeEngine.ForgetSnapshot? = null
    private val expire = Runnable { dismiss() }

    /** 快照只留一份：下一次删除直接覆盖。 */
    val snapshotFile: File get() = File(service.cacheDir, "forget-undo/userdb.txt")

    /** 删掉成功、快照也留成了：显示这一行。 */
    fun offer(snapshot: RimeEngine.ForgetSnapshot, message: String) = onMain {
        main.removeCallbacks(expire)
        pending = snapshot
        service.uiState.value = service.uiState.value.copy(forgetUndoMessage = message)
        main.postDelayed(expire, SHOW_MILLIS)
    }

    /** 下一次按键、选字或到时间：收起，快照作废。没有在显示时什么都不做（每个键都会调）。 */
    fun dismiss() {
        if (pending == null && service.uiState.value.forgetUndoMessage == null) return
        pending = null
        onMain {
            main.removeCallbacks(expire)
            if (pending == null && service.uiState.value.forgetUndoMessage != null)
                service.uiState.value = service.uiState.value.copy(forgetUndoMessage = null)
        }
    }

    /** 点了「撤销」：拿走快照（只能用一次）并收起。 */
    fun take(): RimeEngine.ForgetSnapshot? = pending.also { dismiss() }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    companion object {
        /** 显示多久（12-07 清单里定的 3 秒）。 */
        const val SHOW_MILLIS = 3000L
    }
}
