package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 横向能滑的一排（符号面板分类栏等）：哪一头还有没露出来的内容，哪一头就渐隐，提示还能往那边滑
 * （他 12-07：「中 英」后面还有东西看不出来）。滑到头的那一边不淡。
 * 放在 horizontalScroll 前面，按看得见的那一段画；只淡这一层自己的内容，外面的底色不受影响。
 */
internal fun Modifier.horizontalEdgeFade(state: ScrollState, width: Dp = 24.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = width.toPx().coerceAtMost(size.width / 4f)
            if (fade <= 0f) return@drawWithContent
            if (state.canScrollBackward) drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade),
                size = Size(fade, size.height), blendMode = BlendMode.DstIn,
            )
            if (state.canScrollForward) drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent),
                    startX = size.width - fade, endX = size.width),
                topLeft = Offset(size.width - fade, 0f), size = Size(fade, size.height), blendMode = BlendMode.DstIn,
            )
        }
