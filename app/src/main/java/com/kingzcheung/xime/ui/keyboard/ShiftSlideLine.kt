package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Pointer, target cells and both halves of the line share the floating card's axes. */
internal class KeyDragSpace {
    var card: LayoutCoordinates? = null
    fun point(node: LayoutCoordinates, local: Offset = Offset.Zero): Offset =
        card?.takeIf { it.isAttached }?.localPositionOf(node, local) ?: node.localToRoot(local)
    fun bounds(node: LayoutCoordinates) =
        card?.takeIf { it.isAttached }?.localBoundingBoxOf(node) ?: node.boundsInRoot()
    /** 这一刻现量、不被外层裁掉的位置（同 [LiveBounds]），和 [point] 同一套坐标。 */
    fun liveBounds(node: LayoutCoordinates): Rect =
        card?.takeIf { it.isAttached }?.localBoundingBoxOf(node, clipBounds = false)
            ?: node.findRootCoordinates().localBoundingBoxOf(node, clipBounds = false)
}

/**
 * 键区的布局节点，由键盘自己 remember（不随方案、中英切换换新）。
 * [ShiftSlideTargets] 跟着方案和中英切换换新，新的那份只有等键区下一次布局回调才拿到位置；
 * 切换时键区没挪动就没有回调，位置一直是 Rect.Zero：Shift/Ctrl 拖线以 (0,0) 为原点画到键盘外面看不见，
 * 拖到字母上也认不出（用户 12-07「Ctrl 键拖动的线又没了」，11-08 f5958e4e5 起拖线原点改读这份）。
 * 有了它，新的那份直接现量键区位置。
 */
internal class KeyboardArea {
    private var node: LayoutCoordinates? = null
    private var space: KeyDragSpace? = null
    fun track(node: LayoutCoordinates, space: KeyDragSpace) {
        this.node = node
        this.space = space
    }
    /** 键区现在的位置；还没摆上或已拆下时 null。 */
    fun bounds(): Rect? {
        val n = node?.takeIf { it.isAttached } ?: return null
        return (space ?: return null).liveBounds(n)
    }
}

internal val LocalKeyDragSpace = staticCompositionLocalOf { KeyDragSpace() }

/** Pointer state is read only while drawing; no animation clock or pointer handler. */
@Composable
internal fun ShiftSlideLine(targets: ShiftSlideTargets, rootOrigin: () -> Offset, color: Color, modifier: Modifier) {
    Canvas(modifier.testTag("shift-slide-line")) {
        targets.drag?.let { drag ->
            val origin = rootOrigin()
            clipRect {
                drawLine(color, drag.origin - origin, drag.pointer - origin,
                    strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

/** 九键 0 键拖到候选时键盘里那段拖线；候选栏那段由候选栏自己画（[CandidateDropTargets.dragLine]）。 */
@Composable
internal fun CandidateDragLine(targets: CandidateDropTargets, rootOrigin: () -> Offset, color: Color, modifier: Modifier) {
    Canvas(modifier.testTag("candidate-drag-line")) {
        targets.dragLine?.let { (from, to) ->
            val origin = rootOrigin()
            clipRect {
                drawLine(color, from - origin, to - origin, strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}
