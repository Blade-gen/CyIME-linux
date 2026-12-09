package com.kingzcheung.xime.ui.keyboard

import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.twotone.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.ui.theme.LocalKeyboardPalette
import kotlin.math.roundToInt

/** 单手键盘停靠到宿主窗口的哪一侧。 */
enum class OneHandedSide { LEFT, RIGHT }

/**
 * 固定键盘缩窄停靠到一侧时，另一侧空白区域的用途：
 * - [NONE]：全宽、居中、或空侧太窄放不下侧边按钮；
 * - [SIDE_CONTROLS]：空侧不够大到当宿主操作区，放置 Gboard 式竖排快捷按钮（换边、恢复全宽、调节尺寸）；
 * - [HOST_PASSTHROUGH]：空侧够宽（≥ [ONE_HANDED_HOST_ZONE_MIN_DP]），留给宿主应用点击和滚动，不放按钮栏。
 */
enum class OneHandedEmptySideMode { NONE, SIDE_CONTROLS, HOST_PASSTHROUGH }

internal const val ONE_HANDED_MIN_SIDE_RAIL_DP = 40f
internal const val ONE_HANDED_HOST_ZONE_MIN_DP = 200f
internal const val ONE_HANDED_DOCK_TOLERANCE_DP = 12f

internal data class OneHandedSideState(
    val mode: OneHandedEmptySideMode,
    val dockedSide: OneHandedSide?,
    val railLeftDp: Float,
    val railWidthDp: Float,
)

internal data class OneHandedTarget(
    val widthDp: Int,
    val offsetXDp: Int,
    val dockedSide: OneHandedSide,
    val mode: OneHandedEmptySideMode,
)

/**
 * 按当前固定键盘卡片与宿主的相对几何，判断空侧是否应显示单手按钮或作为宿主透传区。
 */
internal fun resolveOneHandedSideState(
    hostWidthDp: Float,
    cardLeftDp: Float,
    cardRightDp: Float,
    leftCutoutDp: Float = 0f,
    rightCutoutDp: Float = 0f,
    fold: KeyboardFold? = null,
): OneHandedSideState {
    if (!hostWidthDp.isFinite() || hostWidthDp <= 0f) {
        return OneHandedSideState(OneHandedEmptySideMode.NONE, null, 0f, 0f)
    }
    val leftEdge = leftCutoutDp.coerceAtLeast(0f)
    val rightEdge = rightCutoutDp.coerceAtLeast(0f)
    val leftSpace = (cardLeftDp - leftEdge).coerceAtLeast(0f)
    val rightSpace = (hostWidthDp - cardRightDp - rightEdge).coerceAtLeast(0f)

    if (rightSpace <= ONE_HANDED_DOCK_TOLERANCE_DP &&
        leftSpace >= ONE_HANDED_MIN_SIDE_RAIL_DP &&
        leftSpace > rightSpace + ONE_HANDED_DOCK_TOLERANCE_DP
    ) {
        val hingeSeparatesHost = fold != null && fold.vertical &&
            cardLeftDp >= fold.right - 4f &&
            (fold.left - leftEdge) >= ONE_HANDED_HOST_ZONE_MIN_DP
        val mode = if (hingeSeparatesHost || leftSpace >= ONE_HANDED_HOST_ZONE_MIN_DP) {
            OneHandedEmptySideMode.HOST_PASSTHROUGH
        } else {
            OneHandedEmptySideMode.SIDE_CONTROLS
        }
        return OneHandedSideState(mode, OneHandedSide.RIGHT, leftEdge, leftSpace)
    }

    if (leftSpace <= ONE_HANDED_DOCK_TOLERANCE_DP &&
        rightSpace >= ONE_HANDED_MIN_SIDE_RAIL_DP &&
        rightSpace > leftSpace + ONE_HANDED_DOCK_TOLERANCE_DP
    ) {
        val hingeSeparatesHost = fold != null && fold.vertical &&
            cardRightDp <= fold.left + 4f &&
            (hostWidthDp - rightEdge - fold.right) >= ONE_HANDED_HOST_ZONE_MIN_DP
        val mode = if (hingeSeparatesHost || rightSpace >= ONE_HANDED_HOST_ZONE_MIN_DP) {
            OneHandedEmptySideMode.HOST_PASSTHROUGH
        } else {
            OneHandedEmptySideMode.SIDE_CONTROLS
        }
        return OneHandedSideState(mode, OneHandedSide.LEFT, cardRightDp, rightSpace)
    }

    return OneHandedSideState(OneHandedEmptySideMode.NONE, null, 0f, 0f)
}

/**
 * 按当前可用窗口宽高、安全边距与铰链计算单手停靠的目标宽度和偏移；
 * 连紧凑单手布局都放不下时返回 null，交由调用方回退全宽键盘。
 */
internal fun computeOneHandedTarget(
    availableWidthDp: Int,
    preferredSide: OneHandedSide,
    leftCutoutDp: Float = 0f,
    rightCutoutDp: Float = 0f,
    fold: KeyboardFold? = null,
): OneHandedTarget? {
    if (availableWidthDp <= 0) return null
    val minW = keyboardWidthBounds(availableWidthDp).first
    val leftEdge = leftCutoutDp.coerceAtLeast(0f)
    val rightEdge = rightCutoutDp.coerceAtLeast(0f)
    val usableWidth = (availableWidthDp - leftEdge - rightEdge).coerceAtLeast(1f)

    val panels = if (fold != null && fold.vertical) {
        FoldKeyboardGeometry.splitPanels(fold, leftEdge, availableWidthDp - rightEdge)
    } else null

    if (panels != null) {
        val panelW = if (preferredSide == OneHandedSide.LEFT) panels.first else panels.second
        val otherPanelW = if (preferredSide == OneHandedSide.LEFT) panels.second else panels.first
        if (panelW >= minW.coerceAtMost(260) && otherPanelW >= ONE_HANDED_MIN_SIDE_RAIL_DP) {
            val panelInt = panelW.roundToInt().coerceAtMost(availableWidthDp)
            val targetW = panelInt.coerceIn(minW.coerceAtMost(panelInt), availableWidthDp)
            val travel = ((availableWidthDp - targetW) / 2f).roundToInt().coerceAtLeast(0)
            val offsetX = if (preferredSide == OneHandedSide.RIGHT) travel else -travel
            val mode = if (otherPanelW >= ONE_HANDED_HOST_ZONE_MIN_DP) {
                OneHandedEmptySideMode.HOST_PASSTHROUGH
            } else {
                OneHandedEmptySideMode.SIDE_CONTROLS
            }
            return OneHandedTarget(targetW, offsetX, preferredSide, mode)
        }
    }

    if (usableWidth - minW < ONE_HANDED_MIN_SIDE_RAIL_DP) return null

    val targetW: Int
    val mode: OneHandedEmptySideMode
    if (usableWidth >= minW + ONE_HANDED_HOST_ZONE_MIN_DP) {
        val maxDockW = (usableWidth - ONE_HANDED_HOST_ZONE_MIN_DP).roundToInt().coerceAtLeast(minW)
        targetW = ((usableWidth * 0.48f / 10f).roundToInt() * 10).coerceIn(minW, minOf(480, maxDockW))
        mode = OneHandedEmptySideMode.HOST_PASSTHROUGH
    } else {
        val desiredSide = (usableWidth * 0.18f).coerceIn(52f, 80f)
        val maxCompactW = (usableWidth - ONE_HANDED_MIN_SIDE_RAIL_DP).roundToInt().coerceAtLeast(minW)
        targetW = (usableWidth - desiredSide).roundToInt().coerceIn(minW, maxCompactW)
        mode = OneHandedEmptySideMode.SIDE_CONTROLS
    }
    val travel = ((availableWidthDp - targetW) / 2f).roundToInt().coerceAtLeast(0)
    val offsetX = if (preferredSide == OneHandedSide.RIGHT) travel else -travel
    return OneHandedTarget(targetW, offsetX, preferredSide, mode)
}

/** 镜像切换左右停靠偏移，返回新的 `(offsetXDp, newDockedSide)`。 */
internal fun mirroredOneHandedOffsetX(
    availableWidthDp: Int,
    cardWidthDp: Int,
    currentOffsetX: Int,
): Pair<Int, OneHandedSide> {
    val travel = ((availableWidthDp - cardWidthDp) / 2f).roundToInt().coerceAtLeast(0)
    return if (currentOffsetX >= 0) {
        -travel to OneHandedSide.LEFT
    } else {
        travel to OneHandedSide.RIGHT
    }
}

private fun sideContrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return if (la > lb) la / lb else lb / la
}

private fun readableSideTint(container: Color, preferred: Color): Color {
    if (sideContrast(container, preferred) >= 3.5f) return preferred
    return if (sideContrast(container, Color.Black) >= sideContrast(container, Color.White)) {
        Color.Black
    } else {
        Color.White
    }
}

/**
 * Gboard 样式的空侧单手竖排按钮：换边（←/→）、恢复全宽（⤢）、调节尺寸（Tune）。
 */
@Composable
internal fun OneHandedSideRail(
    sideState: OneHandedSideState,
    sidesFilled: Boolean,
    onSwitchSide: () -> Unit,
    onExpand: () -> Unit,
    onResize: () -> Unit,
    onHapticFeedback: (() -> Unit)? = null,
    onBoundsPositioned: (List<AndroidRect>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyboardPalette.current
    val baseFn = palette?.function ?: MaterialTheme.colorScheme.surfaceVariant
    val baseText = palette?.functionText ?: MaterialTheme.colorScheme.onSurfaceVariant
    val borderBase = palette?.text ?: MaterialTheme.colorScheme.onSurface

    val containerColor = if (sidesFilled) {
        baseFn.copy(alpha = 0.62f)
    } else {
        baseFn.copy(alpha = 0.92f)
    }
    val iconTint = readableSideTint(containerColor.copy(alpha = 1f), baseText.copy(alpha = 1f))
    val borderColor = borderBase.copy(alpha = if (sidesFilled) 0.12f else 0.16f)

    val buttonSizeDp = (sideState.railWidthDp - 10f).coerceIn(32f, 44f)
    val buttonSize = buttonSizeDp.dp
    val iconSize = (buttonSizeDp * 0.52f).dp
    val gap = if (sideState.railWidthDp >= 56f) 14.dp else 10.dp

    val switchIcon = if (sideState.dockedSide == OneHandedSide.RIGHT) {
        Icons.AutoMirrored.Filled.ArrowBack
    } else {
        Icons.AutoMirrored.Filled.ArrowForward
    }
    val switchDescription = if (sideState.dockedSide == OneHandedSide.RIGHT) {
        "切换到左手单手"
    } else {
        "切换到右手单手"
    }

    val currentOnBounds by rememberUpdatedState(onBoundsPositioned)
    val buttonRects = remember { arrayOfNulls<AndroidRect>(3) }

    fun reportSlot(index: Int, rect: AndroidRect) {
        if (buttonRects[index] != rect) {
            buttonRects[index] = rect
            currentOnBounds(buttonRects.filterNotNull())
        }
    }

    DisposableEffect(Unit) {
        onDispose { currentOnBounds(emptyList()) }
    }

    @Composable
    fun RailButton(
        index: Int,
        tag: String,
        description: String,
        icon: ImageVector,
        onClick: () -> Unit,
    ) {
        Box(
            modifier = Modifier
                .size(buttonSize)
                .clip(CircleShape)
                .background(containerColor, CircleShape)
                .border(0.75.dp, borderColor, CircleShape)
                .testTag(tag)
                .semantics { contentDescription = description }
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    reportSlot(
                        index,
                        AndroidRect(
                            b.left.roundToInt(),
                            b.top.roundToInt(),
                            b.right.roundToInt(),
                            b.bottom.roundToInt(),
                        ),
                    )
                }
                .clickable {
                    onHapticFeedback?.invoke()
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }

    Column(
        modifier = modifier
            .absoluteOffset(x = sideState.railLeftDp.dp)
            .width(sideState.railWidthDp.dp)
            .fillMaxHeight()
            .testTag("one-handed-side-rail"),
        verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RailButton(
            index = 0,
            tag = "one-handed-switch-side",
            description = switchDescription,
            icon = switchIcon,
            onClick = onSwitchSide,
        )
        RailButton(
            index = 1,
            tag = "one-handed-expand",
            description = "恢复全宽",
            icon = Icons.Filled.OpenInFull,
            onClick = onExpand,
        )
        RailButton(
            index = 2,
            tag = "one-handed-resize",
            description = "键盘调节",
            icon = Icons.TwoTone.Tune,
            onClick = onResize,
        )
    }
}
