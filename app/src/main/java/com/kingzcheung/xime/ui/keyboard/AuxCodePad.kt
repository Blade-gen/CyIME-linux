package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.service.AuxCodeController

/**
 * 辅助码的笔画 + 声调小键盘（九键、14 键、没选形码表的 26 键按「辅」后盖在键区上）。
 * 给刚打完拼音的那个字补开头几笔、声调，候选马上跟着筛；点「完成」或再按「辅」收起，接着打下一个字。
 *
 *   一  丨  丿  ⌫
 *   丶  乛  轻  取消
 *   ˉ1 ˊ2 ˇ3 ˋ4
 *   完成（整行）
 */
@Composable
internal fun AuxCodePad(
    onKeyPress: (String) -> Unit,
    onKeyPressDown: ((String) -> Unit)?,
    keyBackgroundColor: Color,
    keyTextColor: Color,
    specialKeyBackgroundColor: Color,
    specialKeyTextColor: Color,
    panelColor: Color,
    modifier: Modifier = Modifier,
) {
    val gap = 4.dp
    @Composable
    fun RowScope.Key(label: String, key: String, special: Boolean = false, weight: Float = 1f, description: String = label) {
        KeyButton(
            text = label,
            fontSize = 20.sp,
            onClick = { onKeyPress(key) },
            onPress = { onKeyPressDown?.invoke(key) },
            backgroundColor = if (special) specialKeyBackgroundColor else keyBackgroundColor,
            textColor = if (special) specialKeyTextColor else keyTextColor,
            modifier = Modifier.weight(weight).testTag("aux-pad:$key").semantics { contentDescription = description },
        )
    }
    Column(
        modifier = modifier.fillMaxSize().background(panelColor).padding(gap).testTag("aux-code-pad"),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Key("一", "${AuxCodeController.PAD_PREFIX}h", description = "横")
            Key("丨", "${AuxCodeController.PAD_PREFIX}s", description = "竖")
            Key("丿", "${AuxCodeController.PAD_PREFIX}p", description = "撇")
            Key("⌫", AuxCodeController.BACK, special = true, description = "退一个辅助码")
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Key("丶", "${AuxCodeController.PAD_PREFIX}n", description = "点")
            Key("乛", "${AuxCodeController.PAD_PREFIX}z", description = "折")
            Key("轻", "${AuxCodeController.PAD_PREFIX}5", description = "轻声")
            Key("取消", AuxCodeController.CANCEL, special = true, description = "去掉这个字的辅助码")
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Key("ˉ 1声", "${AuxCodeController.PAD_PREFIX}1", description = "第一声")
            Key("ˊ 2声", "${AuxCodeController.PAD_PREFIX}2", description = "第二声")
            Key("ˇ 3声", "${AuxCodeController.PAD_PREFIX}3", description = "第三声")
            Key("ˋ 4声", "${AuxCodeController.PAD_PREFIX}4", description = "第四声")
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Key("完成", AuxCodeController.DONE, special = true, description = "辅助码打完，接着打拼音")
        }
    }
}
