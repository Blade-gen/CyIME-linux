package com.kingzcheung.xime.rime

import com.kingzcheung.xime.util.PreeditMergeHelper

/** T9 模式下 UI 展示状态：包含展示文本、候选列表和 composing 标志 */
data class T9DisplayState(
    val displayText: String,
    val displayCandidates: List<String>,
    val displayComments: List<String>,
    val isComposing: Boolean,
)

/**
 * 编码必须来自当前输入。未完成拼音可能暂时只返回数字，保留它也不能借上一帧：
 * 482644 与 4826442 是不同按键状态，不能都显示上一帧的 guang g。
 */
@Suppress("UNUSED_PARAMETER")
internal fun t9RawPreedit(
    enginePreedit: String,
    input: String,
    previousPreedit: String,
    previousComposing: Boolean,
    sameComposition: Boolean,
): String = when {
    input.isEmpty() -> ""
    enginePreedit.isNotEmpty() -> enginePreedit
    else -> input
}

/**
 * 构建 T9 模式下的 UI 展示状态。
 *
 * 三种情形：
 * 1. 无 partial commit：使用 preedit（t9_filter 转换后的拼音字母编码）；
 *    preedit 缺失时保留当前原始编码，不隐藏按键，也不借旧帧；
 * 2. RightCommit 展示态（有 partial + preedit 为空）：
 *    displayText=partialTexts 拼接，候选列表=最近一次已提交文本
 * 3. 常规：mergePartialCommitText 合并
 */
fun buildT9DisplayState(
    partialTexts: List<String>,
    preeditText: String,
    inputText: String,
    candidates: List<String>,
    comments: List<String>,
): T9DisplayState {
    if (partialTexts.isEmpty()) {
        return T9DisplayState(
            displayText = if (inputText.isEmpty()) "" else preeditText.ifEmpty { inputText },
            displayCandidates = candidates,
            displayComments = comments,
            isComposing = inputText.isNotEmpty(),
        )
    }
    // RightCommit 展示态：preedit 为空（composition 已清除），input 可能为残留值
    if (preeditText.isEmpty()) {
        val last = partialTexts.last()
        return T9DisplayState(
            displayText = partialTexts.joinToString(""),
            displayCandidates = listOf(last),
            displayComments = comments.firstOrNull()?.let { listOf(it) } ?: emptyList(),
            isComposing = true,
        )
    }
    return T9DisplayState(
        displayText = PreeditMergeHelper.mergePartialCommitText(partialTexts, preeditText),
        displayCandidates = candidates,
        displayComments = comments,
        isComposing = inputText.isNotEmpty() || partialTexts.isNotEmpty(),
    )
}

/**
 * 解析 RIME 原始候选词列表中与用户选中候选词对应的 index。
 *
 * UI 候选词列表经过 filterCandidatesBySelectionHistory 过滤/重排序后，index 可能与
 * RIME 原始候选词 index 不对应。通过候选词文本查找 RIME 原始候选词的真实 index。
 *
 * @param uiIndex 原始 fallback index
 * @param selectedCandidate 用户选中的候选词文本
 * @param rawCandidates RIME 原始候选词列表（字符串文本）
 * @return 原始候选词列表中匹配的 index，未找到则返回 [uiIndex]
 */
fun resolveRimeCandidateIndex(
    uiIndex: Int,
    selectedCandidate: String?,
    rawCandidates: List<String>,
): Int {
    if (selectedCandidate == null) return uiIndex
    val rawIndex = rawCandidates.indexOf(selectedCandidate)
    return if (rawIndex >= 0) rawIndex else uiIndex
}
