package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.kingzcheung.xime.settings.KeysConfigHelper

/**
 * 双拼编码打了单数个键（声母或零声母的第一键已经打了，正等韵母）。分隔符 ' 和空格不算键。
 * 「ing 放在 Shift 键上」开着时，这时左下角的 Shift 键换成 ing。
 */
internal fun awaitsDoublePinyinFinal(input: String): Boolean =
    input.count { it != '\'' && it != ' ' } % 2 == 1

/**
 * 统一辅助码在候选栏右侧是否显示「辅」按钮（方案 B，12-08/12-09：各布局统一在候选栏右侧进入，不占 Shift / 符 / 空格）：
 * - 已打开补码时必须显示（方便收起）；
 * - 正在中文组词且当前布局支持辅助码时：
 *   - 开了「笔画与声调辅助」→ 显示；
 *   - 仅用形码且当前方案与布局正走「双拼直接辅助」→ 隐藏（直接打形码即可，省出候选宽度）；
 *   - 其余情况（间接辅助，或全拼/九键等不走直接辅助的方案与布局）→ 显示。
 */
internal fun auxCodeChipShown(
    auxEnabled: Boolean,
    layoutSupports: Boolean,
    isAsciiMode: Boolean,
    isComposing: Boolean,
    inputText: String,
    auxCodeOpen: Boolean,
    strokeToneEnabled: Boolean = true,
    directAuxActive: Boolean = false,
): Boolean {
    if (!auxEnabled || !layoutSupports || isAsciiMode) return false
    if (auxCodeOpen) return true
    if (!isComposing || inputText.isEmpty()) return false
    return strokeToneEnabled || !directAuxActive
}

/**
 * 左下角那一格：[ingActive] 为真时是 ing 键（点按送分号，微软双拼的 ing）；否则是平常的 [shift]。
 * 状态在这里读，打字时只重组这一格，不重组整个键盘。
 */
@Composable
internal fun SemicolonShiftKey(
    ingActive: State<Boolean>?,
    onKeyPress: (String) -> Unit,
    onKeyPressDown: ((String) -> Unit)?,
    backgroundColor: Color,
    textColor: Color,
    modifier: Modifier,
    shadowEnabled: Boolean,
    shadowElevation: Dp,
    shadowShapeRadius: Dp,
    shift: @Composable () -> Unit,
) {
    if (ingActive?.value == true) {
        SwipeableKeyButton(
            text = "ing",
            onClick = { onKeyPress(";") },
            // Same press-down feedback (vibration, sound) as the letter keys; GitHub #180.
            onPress = { onKeyPressDown?.invoke(";") },
            backgroundColor = backgroundColor,
            textColor = textColor,
            modifier = modifier.fillMaxHeight().testTag("shift-key-ing"),
            shadowEnabled = shadowEnabled,
            shadowElevation = shadowElevation,
            shadowShapeRadius = shadowShapeRadius,
        )
    } else shift()
}

/**
 * 微软双拼的分号键：没在打字时点它按全角／半角设置出标点（ImeKeyRouter.semicolonPunctuation），
 * 全角时键面写「；」，和上屏的一样；打字中照旧是 ing。其他方案、英文键盘的分号键不变。
 */
@Composable
internal fun semicolonKeyLabel(key: String, isAsciiMode: Boolean, label: String): String =
    if (key == ";" && label == ";" && LocalKeyboardPunctuation.current?.full == true &&
        KeysConfigHelper.semicolonIsCode(isAsciiMode)) "；" else label
