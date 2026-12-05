package com.kingzcheung.xime.service

internal data class CandidateForgetTarget(val index: Int, val text: String)

/** 展开页用原生全局序号。候选栏有变换时必须沿用来源映射，不能把注入项的显示位置当成引擎序号。 */
internal fun CandidateState.forgetTarget(index: Int, global: Boolean): CandidateForgetTarget? {
    if (engineRevision == 0L || isShowingRecentClipboard || showsCalculator) return null
    if (global) {
        val text = expandedCandidates.getOrNull(index)?.text?.takeIf { it.isNotEmpty() } ?: return null
        return CandidateForgetTarget(index, text)
    }
    val text = candidates.getOrNull(index)?.takeIf { it.isNotEmpty() } ?: return null
    val engineIndex = if (candidateActions.isEmpty()) index
        else candidateActions.getOrNull(index)?.engineIndex?.takeIf { it >= 0 } ?: return null
    return CandidateForgetTarget(engineIndex, text)
}
