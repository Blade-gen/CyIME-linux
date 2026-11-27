package com.kingzcheung.xime.ui.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/*
 * 鼠标右键（外接鼠标的用户，11-26）：右键 = 长按。按住鼠标等长按很别扭，右键是鼠标用户的习惯。
 * 只认真鼠标的右键；触摸、触控笔按钮不走这里。系统把右键设成「返回」时（三星等），应用收不到右键，
 * 那条路在 XimeInputMethodService 里处理（来自鼠标的返回不收键盘）。
 */

/** 这一下是鼠标右键按下。 */
internal fun PointerEvent.isMouseSecondaryPress(): Boolean =
    type == PointerEventType.Press && buttons.isSecondaryPressed && changes.any { it.type == PointerType.Mouse }

/**
 * 右键点一下就执行 [onSecondaryClick]（候选的长按卡片）。在 Initial 阶段吃掉这一下直到松开，
 * 下面的点按、长按都收不到，不会再选中这个候选。
 */
internal fun Modifier.secondaryClick(onSecondaryClick: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (!event.isMouseSecondaryPress()) continue
            event.changes.forEach { it.consume() }
            onSecondaryClick()
            while (true) {
                val next = awaitPointerEvent(PointerEventPass.Initial)
                next.changes.forEach { it.consume() }
                if (next.changes.none { it.pressed }) break
            }
        }
    }
}
