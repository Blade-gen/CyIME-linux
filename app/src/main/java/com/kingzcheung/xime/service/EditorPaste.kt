package com.kingzcheung.xime.service

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** 空选区发复制或剪切，有的宿主会把空串写进剪贴板。读不到选区时仍由宿主处理。 */
internal fun InputConnection.hasEmptySelection(): Boolean = runCatching {
    val selection = getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 1 }, 0) ?: return@runCatching false
    selection.selectionStart >= 0 && selection.selectionStart == selection.selectionEnd &&
        getSelectedText(0).isNullOrEmpty()
}.getOrDefault(false)

/**
 * 粘贴（编辑面板「粘贴」「粘贴纯文本」、按住 !@# 的 Ctrl+V、九键 Ctrl+9、手势粘贴）：在任何应用、任何输入框都要粘得上
 * （用户 11-30「必须能在任何场景粘贴 任何 app」）。
 *
 * 1. 先让输入框自己粘贴（performContextMenuAction）。能粘上的输入框和以前完全一样：带格式的文字、应用自己的粘贴处理都不变。
 * 2. 输入框不接粘贴（返回 false，自己画的输入框、游戏、一部分跨平台框架）：输入法读剪贴板，直接上屏文字。
 * 3. 输入框接了却没粘上（返回 true，字和光标都没变）：等 [CHECK_MS] 再读一次输入框，还是原样就由输入法上屏。
 *    常见原因：系统给应用单独关了「读取剪贴板」权限（11-29 群友：应用没有剪贴板权限时滑动 V 粘不上），
 *    TextView 读到空剪贴板什么都不做，但照样回 true。输入法是默认输入法，系统允许它读剪贴板。
 *
 * 不补的情况：剪贴板里没有文字（图片走图片粘贴那条路）；输入框读不出来（无法核对，交给应用，免得粘两遍）；
 * 等待期间换了输入框、打了字、开始打拼音。
 * 只在主线程调用。日志只记结果，不记文字。
 */
internal class EditorPaste(
    private val readClipboardText: () -> String?,
    /** 输入法自己上屏剪贴板文字（和终端里粘贴同一条路：收起剪贴板胶囊、不出联想）。 */
    private val commit: (String) -> Unit,
    private val schedule: (Long, Runnable) -> Unit,
    private val unschedule: (Runnable) -> Unit,
    private val log: (String) -> Unit = {},
) {
    /** 粘贴前后输入框的样子：字和选区都一样就是没粘上。 */
    internal data class Snapshot(val offset: Int, val text: String, val start: Int, val end: Int)

    private inner class Check(
        val connection: InputConnection,
        val clip: String,
        val before: Snapshot,
        val stillCurrent: () -> Boolean,
    ) : Runnable {
        override fun run() {
            if (pending !== this) return
            pending = null
            if (!stillCurrent()) return
            val after = read(connection)
            when {
                after == null -> log("menu=true unreadable after")
                after != before -> Unit // 应用自己粘上了（或用户已经接着改了），什么都不做。
                else -> {
                    commit(clip)
                    log("menu=true unchanged after ${CHECK_MS}ms, committed ${clip.length} chars")
                }
            }
        }
    }

    private var pending: Check? = null

    /**
     * 粘贴一次。[stillCurrent] 在补上屏前再确认一次还是同一个输入框、没在打拼音。
     * 返回 true：已经粘上（应用接了，或输入法上屏了）；false：剪贴板里没有文字、应用也不接。
     */
    fun paste(connection: InputConnection, plain: Boolean, stillCurrent: () -> Boolean): Boolean {
        flush()
        val clip = runCatching { readClipboardText() }.getOrNull()?.takeIf { it.isNotEmpty() }
        val before = if (clip != null) read(connection) else null
        val menu = if (plain) android.R.id.pasteAsPlainText else android.R.id.paste
        val accepted = runCatching { connection.performContextMenuAction(menu) }.getOrDefault(false)
        if (!accepted) {
            if (clip == null) {
                log("menu=false clipboard=empty")
                return false
            }
            commit(clip)
            log("menu=false committed ${clip.length} chars")
            return true
        }
        if (clip == null || before == null) {
            if (clip != null) log("menu=true unreadable before")
            return true
        }
        val check = Check(connection, clip, before, stillCurrent)
        pending = check
        schedule(CHECK_MS, check)
        return true
    }

    /** 上一次粘贴还在等核对时又点了粘贴：先把上一次核对完，再粘这一次，两次都不丢。 */
    private fun flush() {
        val waiting = pending ?: return
        unschedule(waiting)
        waiting.run()
    }

    private fun read(connection: InputConnection): Snapshot? = runCatching {
        connection.getExtractedText(ExtractedTextRequest(), 0)?.let { e ->
            e.text?.let { Snapshot(e.startOffset, it.toString(), e.selectionStart, e.selectionEnd) }
        } ?: run {
            // 读不出整段（部分自己画的输入框）：用光标前后的字核对，光标前的字一定会因为粘贴而变。
            val before = connection.getTextBeforeCursor(SURROUNDING, 0) ?: return@run null
            val after = connection.getTextAfterCursor(SURROUNDING, 0) ?: return@run null
            Snapshot(-1, "$before\u0000$after", before.length, before.length)
        }
    }.getOrNull()

    companion object {
        /**
         * 应用自己粘贴：普通输入框在同一次调用里就粘完，WebView 要绕一趟网页进程，一般几十毫秒。
         * 等太短会和应用的粘贴叠成两遍，等太长在粘不上的框里看得出停顿；只在粘不上的框里才等这一下。
         */
        const val CHECK_MS = 400L
        private const val SURROUNDING = 256
    }
}
