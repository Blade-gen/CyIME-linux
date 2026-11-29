package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val PanelCategoryHeight = 32.dp
internal val PanelCategoryVerticalPadding = 4.dp

/** One content bar, like the clipboard filters: modes, scrollable categories, delete. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ExpressionPanelBar(
    textColor: Color, onDelete: () -> Unit,
    leadingTabs: @Composable RowScope.() -> Unit,
    onDeleteFace: (() -> Unit)? = null,
    /** 按下删除键那一刻：按键音和振动同 26 键删除键，按下就给，不等松手。 */
    onDeletePress: (() -> Unit)? = null,
    categories: @Composable RowScope.() -> Unit,
) {
    // 每次重组传进来的是新 lambda，按下监听不跟着重启。
    val deletePress by rememberUpdatedState(onDeletePress)
    Row(Modifier.fillMaxWidth().testTag("expression-controls").padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        leadingTabs()
        Box(Modifier.width(1.dp).height(16.dp).background(textColor.copy(alpha = .16f)))
        categories()
        Box(Modifier.size(PanelCategoryHeight).testTag("expression-delete").clip(RoundedCornerShape(8.dp))
            .background(textColor.copy(alpha = .12f))
            .then(if (onDeletePress == null) Modifier else Modifier.pointerInput(Unit) {
                // 只看按下、不消费，点按和长按照旧由下面的 combinedClickable 处理。
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    deletePress?.invoke()
                }
            })
            .combinedClickable(role = Role.Button, onClick = onDelete, onLongClick = onDeleteFace,
                onLongClickLabel = if (onDeleteFace != null) "删除整个颜文字" else null),
            contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Backspace, "删除", Modifier.size(20.dp), tint = textColor)
        }
    }
}

@Composable
internal fun ExpressionTab(label: String, chosen: Boolean, textColor: Color, accentColor: Color,
    modifier: Modifier = Modifier, description: String = label, onClick: () -> Unit) {
    Box(modifier.heightIn(min = PanelCategoryHeight).widthIn(min = 28.dp).clip(RoundedCornerShape(8.dp))
        .background(if (chosen) accentColor.copy(alpha = .22f) else Color.Transparent)
        .semantics { selected = chosen; contentDescription = description }
        .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 6.dp, vertical = PanelCategoryVerticalPadding),
        contentAlignment = Alignment.Center) {
        Text(label, color = textColor, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1)
    }
}

/** 分类条上的图标按钮（表情面板的搜索）：和分类签一样高、一样的圆角。 */
@Composable
internal fun ExpressionIconAction(icon: ImageVector, description: String, textColor: Color,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(PanelCategoryHeight).clip(RoundedCornerShape(8.dp))
        .semantics { contentDescription = description }
        .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), tint = textColor.copy(alpha = .8f))
    }
}

/** 表情、颜文字、符号面板“最近”为空时同一句式、同一颜色（主题字色的一半）。 */
@Composable
internal fun PanelEmptyHint(text: String, textColor: Color, modifier: Modifier = Modifier) {
    Box(modifier.testTag("panel-empty-hint"), contentAlignment = Alignment.Center) {
        Text(text, color = textColor.copy(alpha = .5f), fontSize = 14.sp)
    }
}
