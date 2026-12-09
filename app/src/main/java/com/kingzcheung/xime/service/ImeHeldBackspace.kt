package com.kingzcheung.xime.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 按住删除连删的那一次触摸（12-07，他的目的：按久了删多了不用重打）。
 *
 * 连删开始前（[start]，排在第一下连删前面）记下光标前的字，松手时（[finish]，排在最后一下连删后面）
 * 按输入框里实际少了的那段认作这次删掉的字。之后在删除键上下滑（和左右滑删字、上滑清空同一个撤回手势）放回原处，
 * 光标回到连删前的位置。和 [ImeDistanceBackspace] 一样：只放回同一个框、之后没被改过的才放；
 * 打着拼音时开始的连删不记（删的是编码）；密码框不读不记；删得比记下的 512 个字还多就不留撤回。
 * 两个任务都走输入队列，和连删的每一下按原顺序执行。
 */
internal class ImeHeldBackspace(private val service: XimeInputMethodService, private val editor: Long) : DeleteUndo {
    private val initial = service.uiState.value
    // 焦点在键盘自己的输入框（新增固定等）时记那个框，和删除键删的是同一个框。
    private val ic = service.editorConnection()
    private val internal = initial.inputTarget.isInternal
    private var document: DistanceBackspace? = null

    private fun current() = ic != null && service.editorConnection() === ic &&
        service.uiState.value.let { it.inputSessionId == editor && it.inputTarget == initial.inputTarget }

    private fun idle(): Boolean {
        val cs = service.candidateState.value
        return !cs.isComposing && cs.inputText.isEmpty() && cs.preeditText.isEmpty() && service.t9PartialSegments.isEmpty()
    }

    fun start() {
        if (ic == null || (!internal && service.isSecretEditor())) return
        service.keyRouter.postRimeJob("held-backspace-start") {
            if (service.rimeEngine.compositionActiveForDeletion() != false) return@postRimeJob
            withContext(Dispatchers.Main) {
                if (current() && idle()) document = DistanceBackspace.open(ic, forward = false)
            }
        }
    }

    fun finish() {
        if (ic == null || (!internal && service.isSecretEditor())) return
        service.keyRouter.postRimeJob("held-backspace-finish") {
            withContext(Dispatchers.Main) {
                val text = document ?: return@withContext
                if (!current() || !idle() || !text.adoptRemoved()) { document = null; return@withContext }
                // 比之前的左右滑删字、上滑清空都新：撤回先放回这次连删的。
                service.lastSwipeDelete = this@ImeHeldBackspace
            }
        }
    }

    override fun undo(): Boolean {
        val text = document ?: return false
        if (!current() || !idle() || !text.hasRemoved || !text.move(0)) return false
        document = null
        // 键盘自己的输入框不进联想上下文（和在里面上屏一样）。
        if (!internal) {
            service.predictionManager.invalidatePendingPredictions()
            service.predictionManager.replaceCommittedText(text.remainingContext)
        }
        return true
    }
}
