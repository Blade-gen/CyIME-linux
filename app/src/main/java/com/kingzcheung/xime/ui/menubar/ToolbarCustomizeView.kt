package com.kingzcheung.xime.ui.menubar

import com.kingzcheung.xime.ui.keyboard.clipboardPanelCollapseGesture
import com.kingzcheung.xime.ui.keyboard.clipboardPanelExpandGesture
import com.kingzcheung.xime.ui.keyboard.keyboardPanelBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.keyboard.QuickActionLayout
import com.kingzcheung.xime.keyboard.ToolbarBlanks
import com.kingzcheung.xime.keyboard.ToolbarButton
import com.kingzcheung.xime.keyboard.ToolbarButtonItem
import com.kingzcheung.xime.ui.keyboard.ToolbarButtonIcon

/**
 * 工具栏与菜单的统一排列：一个列表，长按拖动即可在“工具栏 / 菜单 / 不使用”之间移动和排序。
 * 分隔条不可拖动；“设置”被拖到“不使用”时自动回到菜单末尾，保证始终能进入设置。
 * 面板能像剪贴板一样拉高（同一个 ClipboardPanelExpansion，见 clipboardPanelCanExpand）。
 */
@Composable
fun ToolbarCustomizeView(
    toolbarButtons: List<String>,
    menuButtons: List<String> = emptyList(),
    /** 键盘下方那排按钮；[bottomRowEnabled] 为 false 时没有这一区。 */
    bottomButtons: List<String> = emptyList(),
    bottomRowEnabled: Boolean = false,
    pluginButtons: List<ToolbarButtonItem.Plugin> = emptyList(),
    keyTextColor: Color,
    backgroundColor: Color,
    accentColor: Color,
    keyBgColor: Color,
    onUpdateQuickActions: ((QuickActionLayout) -> Unit)?,
    onDismiss: () -> Unit,
    bottomPaddingDp: Int = 0,
    modifier: Modifier = Modifier,
    /** 当前键盘工具栏／菜单里会出现的入口；其他键盘专用的不列出，保存时保留原位（见 [QuickActionLayout.restoreHidden]）。 */
    isShown: (String) -> Boolean = { true },
    /** 开关现在开没开：按状态换图标的（全角/半角、简繁、深色模式）照键盘上当前的样子画。 */
    isActive: (String) -> Boolean = { false },
) {
    val allButtons = ToolbarButton.CUSTOMIZABLE.map { ToolbarButtonItem.Builtin(it) } +
        ToolbarBlanks.ALL_IDS.map { ToolbarButtonItem.Blank(it) } + pluginButtons
    val itemById = allButtons.associateBy { it.id }
    val saved = QuickActionLayout.normalize(toolbarButtons.filter { it in itemById }, menuButtons.filter { it in itemById },
        if (bottomRowEnabled) bottomButtons.filter { it in itemById } else emptyList())
    val hidden = allButtons.map { it.id }.filterNot { it == QuickActionLayout.PINNED || isShown(it) }.toSet()
    val layout = QuickActionLayout(saved.toolbar - hidden, saved.menu - hidden, saved.bottom - hidden)
    // 空位：已经放出去的照列，「不使用」里只列一个；拖出去保存后下一个顶上来（rememberDragOrder 跟着新列表换）。
    val pool = ToolbarBlanks.keepOneFree(allButtons.map { it.id }.filterNot { it in hidden },
        saved.toolbar + saved.menu + saved.bottom)
    val dragOrder = rememberDragOrder(layout.editorOrder(pool, withBottom = bottomRowEnabled)) { order ->
        onUpdateQuickActions?.invoke(QuickActionLayout.restoreHidden(QuickActionLayout.fromEditorOrder(order), saved, hidden))
    }
    val order = dragOrder.order
    val menuEnd = order.indexOf(QuickActionLayout.BOTTOM_DIVIDER).takeIf { it >= 0 } ?: order.indexOf(QuickActionLayout.UNUSED_DIVIDER)
    val menuCount = (menuEnd - order.indexOf(QuickActionLayout.MENU_DIVIDER) - 1).coerceAtLeast(0)
    val rowColor = lerp(keyBgColor, keyTextColor, .04f)

    Column(modifier.fillMaxWidth().keyboardPanelBackground(backgroundColor).padding(bottom = bottomPaddingDp.dp)) {
        // 和剪贴板一样：按住标题栏往上拉把面板拉高，多露出几行；列表在最上面时往下拉收回。
        Row(Modifier.fillMaxWidth().clipboardPanelExpandGesture().height(50.dp).padding(horizontal = 12.dp)
            .testTag("quick-actions-header"), verticalAlignment = Alignment.CenterVertically) {
            Text(if (bottomRowEnabled) "工具栏、菜单与底部按钮排序" else "工具栏与菜单排序", color = keyTextColor, fontSize = 16.sp,
                modifier = Modifier.weight(1f))
            Box(Modifier.size(32.dp).clip(CircleShape).background(lerp(keyBgColor, accentColor, .25f))
                .clickable(onClick = onDismiss).testTag("quick-actions-done"), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = "完成", tint = keyTextColor, modifier = Modifier.size(22.dp))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("quick-actions-list")
            .clipboardPanelCollapseGesture(dragOrder.dragging == null) { !dragOrder.list.canScrollBackward },
            state = dragOrder.list,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item(key = "#toolbar") {
                SectionHeader("工具栏", "长按并拖动按钮可调整顺序，拖过分隔线可更改显示区域。添加“空位”可调整按钮间距。", keyTextColor)
            }
            items(order, key = { it }) { id ->
                when (id) {
                    QuickActionLayout.MENU_DIVIDER -> Box(dragOrderItem(dragOrder, id, enabled = false)) {
                        SectionHeader("菜单", if (menuCount > 8) "共 $menuCount 项，超过 8 项会分页" else "打开工具栏右侧的菜单后显示",
                            keyTextColor)
                    }
                    QuickActionLayout.BOTTOM_DIVIDER -> Box(dragOrderItem(dragOrder, id, enabled = false)) {
                        SectionHeader("键盘底部按钮", "可添加“空位”调整间距。开启底部留白滑动移光标后，在按钮间的空白处滑动即可。横屏、悬浮或高度不足时，按钮移至菜单。",
                            keyTextColor)
                    }
                    QuickActionLayout.UNUSED_DIVIDER -> Box(dragOrderItem(dragOrder, id, enabled = false)) {
                        SectionHeader("不使用", if (bottomRowEnabled) "请在工具栏、菜单或键盘底部按钮中保留“设置”"
                            else "请在工具栏或菜单中保留“设置”", keyTextColor)
                    }
                    else -> {
                        val item = itemById[id] ?: return@items
                        val dragging = dragOrder.dragging == id
                        Row(Modifier.fillMaxWidth().then(dragOrderItem(dragOrder, id))
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (dragging) lerp(rowColor, accentColor, .2f) else rowColor)
                            .border(if (dragging) 2.dp else 0.dp, if (dragging) accentColor else Color.Transparent, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("quick-action:$id"),
                            verticalAlignment = Alignment.CenterVertically) {
                            ToolbarButtonIcon(item = item, tint = keyTextColor.copy(alpha = .8f), modifier = Modifier.size(22.dp), active = isActive(id))
                            Spacer(Modifier.width(12.dp))
                            Text(item.label, color = keyTextColor, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.DragIndicator, contentDescription = "长按拖动${item.label}",
                                tint = keyTextColor.copy(alpha = .45f), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, hint: String, textColor: Color) {
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp, bottom = 2.dp)) {
        Text(title, color = textColor, fontSize = 14.sp)
        Text(hint, color = textColor.copy(alpha = .6f), fontSize = 12.sp)
    }
}
