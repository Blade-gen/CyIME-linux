package com.kingzcheung.xime.ui.keyboard

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform

/** 调节面板和键盘共用同一帧进度。只在两半接触时切一次真实布局。 */
internal class SplitJoinMotion {
    var active by mutableStateOf<SplitJoin?>(null)
}

internal val LocalSplitJoinMotion = staticCompositionLocalOf<SplitJoinMotion?> { null }

internal class SplitJoin(
    val from: ResizeRect,
    val to: ResizeRect,
    val gapBeforeDrag: Float?,
    leftEdge: Float,
    rightEdge: Float,
    private val initialVelocity: Float,
    val rows: List<Rect>,
) {
    private var progress by mutableFloatStateOf(0f)
    var joined by mutableStateOf(false)
        private set

    val travel get() = progress.coerceIn(0f, 1f)
    val offsetX get() = if (joined) 0f else (to.centerX - from.centerX) * travel
    // 合拢后整体轻压、回弹。不能再把键盘从中间切开，也不能让窄键盘冲出原来的边界。
    val width get() = if (joined) to.width * (1f + (1f - progress) * 0.12f)
        else from.width + (to.width - from.width) * travel

    // 例如 G 比 T 多伸进中缝半个键。两侧的公共透明区比每一排真正插入的空隙窄。
    // 用各排实际缝宽算伸缩，避免 T 在切回整键盘时突然横跳半个键。
    // 连续 move 时，测量表可能比上一帧组合出来的把手新。两边与各行必须来自同一次测量。
    private val measuredLeft = rows.maxOfOrNull { it.left } ?: 0f
    private val measuredRight = rows.minOfOrNull { it.right } ?: 0f
    private val measured = measuredRight > measuredLeft && measuredLeft > 0f && measuredRight < from.width
    val leftCut = if (measured) measuredLeft else leftEdge - from.left
    val rightCut = if (measured) measuredRight else rightEdge - from.left
    private val common = rightCut - leftCut
    private val gap = rows.minOfOrNull { it.width }?.takeIf { w ->
        measured && w > common + 1f && w < from.width && rows.all { it.width - w <= 1f }
    } ?: common
    val stretch get() = 1f + (to.width / (from.width - gap).coerceAtLeast(1f) - 1f) * travel
    val visibleLeft get() = from.centerX - width / 2f + leftCut * stretch
    val visibleRight get() = from.centerX + width / 2f - (from.width - rightCut) * stretch
    val seamOpen get() = visibleLeft < visibleRight
    // 公共区已闭合后，继续沿每排的空隙裁掉重叠部分。此时两半的裁切线映射到同一位置。
    val overlap get() = if (seamOpen || gap == common) 0f else
        ((visibleLeft - visibleRight) / (stretch * (gap - common))).coerceIn(0f, 1f)

    fun contact(close: () -> Unit) {
        if (joined) return
        joined = true
        close()
    }

    suspend fun animateJoin(close: () -> Unit) {
        animate(0f, 1f, initialVelocity = initialVelocity,
            animationSpec = spring(dampingRatio = 0.64f, stiffness = 480f, visibilityThreshold = 0.001f)) { p, _ ->
            progress = p
            if (p >= 1f) contact(close)
        }
        contact(close)
    }
}

// 放在卡片的 clip 图层外。裁切复用同一层，不复制位图、不逐帧测量按键。
internal fun Modifier.splitJoinCard(motion: SplitJoinMotion?): Modifier {
    if (motion == null) return this
    return drawWithContent {
        val join = motion.active
        if (join == null || size.width <= 2f) {
            drawContent()
            return@drawWithContent
        }
        val half = size.width / 2f
        val outer = join.width / 2f
        if (join.joined) {
            withTransform({ scale(outer / half, 1f, center) }) { this@drawWithContent.drawContent() }
            return@drawWithContent
        }
        val overlap = join.overlap
        for (side in -1..1 step 2) {
            val edge = if (side < 0) join.leftCut else join.rightCut
            withTransform({
                translate(side * (outer - half), 0f)
                scale(join.stretch, 1f, Offset(half + side * half, 0f))
            }) {
                val count = if (overlap > 0f) join.rows.size else 1
                var top = 0f
                for (i in 0 until count) {
                    val row = join.rows.getOrNull(i)
                    val cut = if (row == null) edge else
                        edge + ((if (side < 0) row.left else row.right) - edge) * overlap
                    val bottom = if (i == count - 1) size.height else join.rows[i + 1].top
                    clipRect(if (side < 0) 0f else cut, top, if (side < 0) cut else size.width, bottom) {
                        this@drawWithContent.drawContent()
                    }
                    top = bottom
                }
            }
        }
    }
}
