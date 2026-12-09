package com.kingzcheung.xime.ui.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.kingzcheung.xime.speech.VoiceModelResidency

/** 语音图标就绪时的样子：[iconTint] 图标颜色；[dot] 不为 null 时在右上角画这个颜色的小圆点（绿色主题，见 [VoiceReadyColors]）。 */
internal data class VoiceReadyMark(val iconTint: Color, val dot: Color?)

/** 离线模型已在内存时语音图标怎么画；[accent] 是这块键盘的强调色（「开着」用的颜色），不知道时传 null。 */
internal fun voiceReadyMark(tint: Color, accent: Color?): VoiceReadyMark {
    val look = VoiceReadyColors.look(tint.toArgb(), accent?.toArgb())
    return if (look.dot) VoiceReadyMark(tint, tint) else VoiceReadyMark(Color(look.iconTint), null)
}

/** 现在按麦克风是否不用等模型加载（见 [VoiceModelResidency]）。 */
@Composable
internal fun voiceModelReady(): Boolean = VoiceModelResidency.ready.collectAsState().value

/** 读屏念的状态。 */
internal const val VOICE_READY_DESCRIPTION = "离线语音已就绪"

/** 图标右上角的小圆点：麦克风图形右上角本来是空的，点不压图形。[color] 为 null 时什么都不画。 */
internal fun Modifier.voiceReadyDot(color: Color?): Modifier = if (color == null) this else drawWithContent {
    drawContent()
    val radius = size.minDimension * 0.13f
    drawCircle(color, radius, Offset(size.width - radius, radius))
}
