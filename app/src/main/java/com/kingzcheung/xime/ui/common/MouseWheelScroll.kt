package com.kingzcheung.xime.ui.common

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/*
 * 鼠标滚轮（GitHub #103）：普通滚轮只发竖向滚动，横向的分页和卡片行收不到，外接鼠标滚了没反应。
 * 竖向滚动当成横向用（往下 = 往后），触控板横滑时横向分量更大，按横向算。到头了不吃掉事件，
 * 外面的竖向列表（设置页）照常滚；不循环。触摸拖动不经过这里。
 * 候选栏、联想栏和符号 / 表情 / 颜文字的分类栏也接在这里（外接鼠标的用户，11-26）。
 */

private fun wheelStep(delta: Offset): Float = if (abs(delta.x) > abs(delta.y)) delta.x else delta.y

/** 横向分页：滚一格翻一页。 */
internal fun Modifier.wheelPages(state: PagerState): Modifier = pointerInput(state) {
    coroutineScope {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull() ?: continue
                if (change.isConsumed) continue
                val step = wheelStep(change.scrollDelta)
                if (step == 0f) continue
                val target = state.currentPage + if (step > 0f) 1 else -1
                if (target !in 0 until state.pageCount) continue
                change.consume()
                if (!state.isScrollInProgress) launch { state.animateScrollToPage(target) }
            }
        }
    }
}

/** 横向卡片行：滚一格移 64dp。 */
internal fun Modifier.wheelScroll(state: ScrollableState): Modifier = pointerInput(state) {
    val distance = 64.dp.toPx()
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val change = event.changes.firstOrNull() ?: continue
            if (change.isConsumed) continue
            val step = wheelStep(change.scrollDelta)
            if (step == 0f) continue
            if (state.dispatchRawDelta(step * distance) != 0f) change.consume()
        }
    }
}

/**
 * 滚一格走一步（实体键盘浮条的候选翻页）：[onStep] 收到 +1（往下 = 下一页）或 -1。
 * 触控板一次发好几个小滚动，攒满一格才走一步；[onStep] 为 null 时不吃事件。
 */
internal fun Modifier.wheelSteps(onStep: ((Int) -> Unit)?): Modifier = if (onStep == null) this else pointerInput(onStep) {
    var pending = 0f
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val change = event.changes.firstOrNull() ?: continue
            if (change.isConsumed) continue
            val step = wheelStep(change.scrollDelta)
            if (step == 0f) continue
            change.consume()
            if (pending != 0f && (pending > 0f) != (step > 0f)) pending = 0f
            pending += step
            while (abs(pending) >= 1f) {
                val direction = if (pending > 0f) 1 else -1
                pending -= direction
                onStep(direction)
            }
        }
    }
}
