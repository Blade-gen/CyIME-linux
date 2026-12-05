package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.RimeCandidate

/** Only ordinary composing rows can follow a background refinement. */
private fun CandidateState.engineRow(index: Int, global: Boolean): RimeCandidate? {
    if (!isComposing || inputText.isEmpty() || isShowingRecentClipboard || showsCalculator ||
        pendingEnglishText.isNotEmpty()) return null
    if (global) return expandedCandidates.getOrNull(index)
    if (hasPrevPage) return null
    val action = candidateActions.getOrNull(index)
    if (action != null && (action.isPluginCandidate || action.isPrivate || action.glideInput != null)) return null
    return RimeCandidate(candidates.getOrNull(index) ?: return null, candidateComments.getOrNull(index).orEmpty())
}

private inline fun IntRange.uniqueRow(target: RimeCandidate, row: (Int) -> RimeCandidate?): Int? =
    singleOrNull { i -> row(i)?.let { it.text == target.text && it.comment == target.comment } == true }

/** The rendered list was replaced before ACTION_UP or before the queued selection ran.
 * Keep deletion, pinning and other delayed actions on the stricter snapshot check. */
internal fun CandidateState.updatedTapIndex(
    current: CandidateState, index: Int, global: Boolean, refinedRevision: Long?
): Int? {
    val target = engineRow(index, global) ?: return null
    if (engineRevision == current.engineRevision) {
        return index.takeIf { stillOffers(current, index, if (global) target else null) &&
            current.engineRow(index, global) != null }
    }
    if (refinedRevision != current.engineRevision || inputText != current.inputText) return null
    val indices = if (global) current.expandedCandidates.indices else current.candidates.indices
    return indices.uniqueRow(target) { current.engineRow(it, global) }
}

/** The worker can already have a new menu while the UI still shows the old one.
 * Only inspect a bounded window on this rare path. Never drain get_commit or guess an index. */
internal inline fun CandidateState.refinedTapGlobalIndex(
    index: Int, global: Boolean, read: (offset: Int, count: Int) -> List<RimeCandidate>?
): Int? {
    val target = engineRow(index, global) ?: return null
    val oldIndex = if (global) index else candidateActions.getOrNull(index)?.engineIndex ?: index
    val offset = (oldIndex - 8).coerceAtLeast(0)
    val rows = read(offset, 16) ?: return null
    return rows.indices.uniqueRow(target) { rows[it] }?.plus(offset)
}
