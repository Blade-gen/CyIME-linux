package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.keyboard.ToolbarAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 设置预览只放行编辑面板及它上方的实际工具栏，按窗口坐标合并，适应缩放和拉高。 */
internal class ArrangePreviewBounds {
    private var toolbar: LayoutCoordinates? = null
    private var panel: LayoutCoordinates? = null

    fun positioned(coords: LayoutCoordinates, isToolbar: Boolean, report: (android.graphics.Rect) -> Unit) {
        if (isToolbar) toolbar = coords else panel = coords
        val body = panel?.takeIf { it.isAttached }?.boundsInWindow() ?: return
        val bar = toolbar?.takeIf { it.isAttached }?.boundsInWindow()
        val top = if (bar == null || bar.isEmpty) body.top else minOf(bar.top, body.top)
        report(android.graphics.Rect(body.left.toInt(), top.toInt(),
            kotlin.math.ceil(body.right).toInt(), kotlin.math.ceil(body.bottom).toInt()))
    }
}

internal val LocalArrangingToolbar = staticCompositionLocalOf { false }

/** 只改屏幕上可见的格子，保留其他布局专用按钮的槽位。 */
internal fun reorderVisibleToolbar(saved: List<String>, order: List<String>): List<String> {
    val visible = order.toSet()
    if (visible.size != order.size || saved.count { it in visible } != order.size) return saved
    val next = order.iterator()
    return saved.map { if (it in visible) next.next() else it }
}

/** 日常长按两秒后换位，排列页可直接横拖。放不下时仍保留横向浏览，长按后换位。 */
@Composable
internal fun ReorderableToolbar(
    actions: List<ToolbarAction>, accent: Color, onReorder: ((List<String>) -> Unit)?,
    modifier: Modifier = Modifier, content: @Composable (ToolbarAction) -> Unit,
) {
    val ids = actions.map { it.item.id }
    var order by remember { mutableStateOf(ids) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    val bounds = remember { mutableMapOf<String, Rect>() }
    val latestIds by rememberUpdatedState(ids)
    val save by rememberUpdatedState(onReorder)
    val scroll = rememberScrollState()
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val inlineEditor = LocalInlineQuickActionEditor.current
    // The inline editor already owns the draft order; render it in the same frame so
    // placement animations see the old and new slots as one change.
    val displayedOrder = if (inlineEditor?.active == true || dragged == null) ids else order
    LaunchedEffect(ids) { if (dragged == null) order = ids }
    fun moveToPointer() {
        val source = dragged ?: return
        // 按位置槽位换序，避免同一帧移动和松手用到尚未重排的旧 id 坐标而反向换回。
        val centers = order.mapNotNull { bounds[it]?.center?.x }.sorted()
        if (centers.size != order.size) return
        val from = order.indexOf(source)
        val to = centers.indices.minByOrNull { abs(centers[it] - pointer.x) } ?: return
        if (from >= 0 && to >= 0 && from != to) order = order.toMutableList().apply { add(to, removeAt(from)) }
    }
    LaunchedEffect(dragged) {
        while (dragged != null) {
            val delta = when { pointer.x < rowBounds.left + edge -> -8f; pointer.x > rowBounds.right - edge -> 8f; else -> 0f }
            if (delta != 0f) { scroll.scrollBy(delta); moveToPointer() }
            delay(30)
        }
    }
    LaunchedEffect(inlineEditor?.dragging) {
        while (inlineEditor?.dragging != null) {
            val point = inlineEditor.pointer
            val delta = if (point.y !in rowBounds.top..rowBounds.bottom) 0f else when {
                point.x < rowBounds.left + edge -> -8f
                point.x > rowBounds.right - edge -> 8f
                else -> 0f
            }
            if (delta != 0f && scroll.scrollBy(delta) != 0f) {
                withFrameNanos { }
                inlineEditor.refreshHover()
            }
            delay(30)
        }
    }
    val arranging = LocalArrangingToolbar.current
    val minSlotPx = with(LocalDensity.current) { 36.dp.roundToPx() }
    BoxWithConstraints(modifier.testTag("toolbar-order-row").onGloballyPositioned { rowBounds = it.boundsInRoot() }
        .pointerInput(onReorder != null, arranging, minSlotPx) {
            if (save != null) awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.isConsumed) return@awaitEachGesture
                var completed = false
                val direct = arranging && latestIds.size * minSlotPx <= size.width
                fun startDrag() {
                    if (ToolbarPressMenuGate.open) return
                    order = latestIds
                    pointer = rowBounds.topLeft + down.position
                    dragged = order.firstOrNull { bounds[it]?.contains(pointer) == true }
                    if (dragged != null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                val timer = if (direct) null else scope.launch {
                    delay(if (arranging) viewConfiguration.longPressTimeoutMillis else TOOLBAR_REORDER_HOLD_MS)
                    startDrag()
                }
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        if (direct && dragged == null && change.pressed) {
                            val travel = change.position - down.position
                            if (travel.getDistance() <= viewConfiguration.touchSlop) continue
                            // 纵向让给整条工具栏的面板拉高手势。
                            if (abs(travel.x) <= abs(travel.y)) break
                            startDrag()
                        }
                        if (dragged != null) {
                            change.consume()
                            pointer = rowBounds.topLeft + change.position
                            moveToPointer()
                            if (!change.pressed) { completed = true; break }
                        } else if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                    if (completed && order != latestIds) save?.invoke(order)
                    else if (!completed) order = latestIds
                } finally {
                    timer?.cancel()
                    dragged = null
                }
            }
        }) {
        // 每个图标占等宽一格，整格可点；放不下时按最小格宽横向滚动。
        // 不满时不用 horizontalScroll 且按 weight(1f) 均分，避免 dp→px 取整多出 1~2px 造成微幅横滑。
        val count = displayedOrder.size.coerceAtLeast(1)
        val needsScroll = count * minSlotPx > constraints.maxWidth
        val slotWidth = maxOf(maxWidth / count, 36.dp)
        Row(
            if (needsScroll) Modifier.horizontalScroll(scroll, enabled = inlineEditor?.dragging == null).widthIn(min = maxWidth)
            else Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            displayedOrder.forEach { id ->
                val action = actions.firstOrNull { it.item.id == id } ?: return@forEach
                key(id) {
                    Box((if (needsScroll) Modifier.width(36.dp) else Modifier.weight(1f)).testTag("toolbar-slot")
                        .onGloballyPositioned { bounds[id] = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat())) },
                        contentAlignment = Alignment.Center) {
                        content(action)
                        // 拖动外框沿按钮胶囊描边，与按下、开启时的底色同尺寸。
                        if (dragged == id) Box(Modifier.size(toolbarPillSize(slotWidth)).border(2.dp, accent, CircleShape)
                            .testTag("toolbar-drag-outline"))
                    }
                }
            }
        }
    }
}

/** 工具栏上不在「排列」时，按住这么久（不动）开始拖动排序。按钮的长按列表在这之前收起交还（[toolbarPressMenu]）。 */
internal const val TOOLBAR_REORDER_HOLD_MS = 2000L

/** 长按列表提前这么久收起，让排序的计时到点时列表已经关了。 */
internal const val TOOLBAR_MENU_HAND_OFF_MARGIN_MS = 150L
