package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.kingzcheung.xime.ui.keyboard.ToolbarAlignment
import com.kingzcheung.xime.ui.keyboard.rememberToolbarAlignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Edit
import androidx.compose.material.icons.twotone.Lock
import androidx.compose.material3.MaterialTheme
import com.kingzcheung.xime.ui.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.keyboard.KeyboardPanelLaunch
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.rememberFloatingGeometryLocked
import com.kingzcheung.xime.ui.keyboard.rememberInlineQuickActionEditing

internal fun keyboardPanelTitle(panel: KeyboardPanelLaunch.Panel) = when (panel) {
    KeyboardPanelLaunch.Panel.RESIZE -> "键盘尺寸与位置"
    KeyboardPanelLaunch.Panel.ARRANGE -> "工具栏与菜单排列"
}

@Composable
internal fun KeyboardPanelSettingsContent(panel: KeyboardPanelLaunch.Panel, onBack: () -> Unit) {
    KeyboardSettingsScaffold(keyboardPanelTitle(panel), onBack, preview = true, editPanel = panel) { modifier ->
        if (panel == KeyboardPanelLaunch.Panel.RESIZE) {
            val context = LocalContext.current
            SettingsToggleItem(Icons.TwoTone.Lock, "锁定悬浮键盘位置和大小",
                "锁定后不能移动或缩放，长按底部横条解锁",
                checked = rememberFloatingGeometryLocked(),
                onCheckedChange = { SettingsPreferences.setFloatingGeometryLocked(context, it) })
        }
        if (panel == KeyboardPanelLaunch.Panel.ARRANGE) {
            val context = LocalContext.current
            SettingsToggleItem(Icons.TwoTone.Edit, "在菜单里直接编辑",
                "在展开的菜单里直接调整按钮顺序和显示",
                checked = rememberInlineQuickActionEditing(),
                onCheckedChange = { SettingsPreferences.setInlineQuickActionEditing(context, it) })
            ToolbarAlignmentChoice()
        }
        Text(
            when (panel) {
                KeyboardPanelLaunch.Panel.RESIZE -> "点「调整尺寸」后拖动边框，调好点「确认」。"
                KeyboardPanelLaunch.Panel.ARRANGE -> "点「编辑排列」后拖动按钮，点勾号保存。"
            },
            modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 工具栏按钮不满一行时怎么放：均分（默认）、靠左、居中、靠右。分体键盘和按钮多到要横滑时照旧均分。 */
@Composable
private fun ToolbarAlignmentChoice() {
    val context = LocalContext.current
    val current = rememberToolbarAlignment()
    SettingsSection(title = "按钮少时的位置", content = {
        Column(Modifier.settingsSearchAnchor("工具栏按钮位置").fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().choiceCardRowHeight(72.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolbarAlignment.entries.forEach { choice ->
                    IllustratedChoiceCard(choice.label, current == choice,
                        onClick = { SettingsPreferences.setToolbarAlignment(context, choice.value) },
                        modifier = Modifier.weight(1f), tag = "toolbar-alignment:${choice.name}") {
                        ToolbarAlignmentIllustration(choice)
                    }
                }
            }
            Text(when (current) {
                ToolbarAlignment.SPREAD -> "按钮铺满整行。"
                ToolbarAlignment.START -> "按钮不满一行时靠左，多到要滑动时照旧。"
                ToolbarAlignment.CENTER -> "按钮不满一行时居中，多到要滑动时照旧。"
                ToolbarAlignment.END -> "按钮不满一行时靠右，多到要滑动时照旧。"
            },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    })
}

@Composable
private fun ToolbarAlignmentIllustration(choice: ToolbarAlignment) {
    val bar = MaterialTheme.colorScheme.surfaceVariant
    val pill = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    Row(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(4.dp)).background(bar).padding(horizontal = 3.dp),
        horizontalArrangement = if (choice == ToolbarAlignment.SPREAD) Arrangement.SpaceEvenly
            else Arrangement.spacedBy(2.dp, when (choice) {
                ToolbarAlignment.START -> androidx.compose.ui.Alignment.Start
                ToolbarAlignment.END -> androidx.compose.ui.Alignment.End
                else -> androidx.compose.ui.Alignment.CenterHorizontally
            }),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        repeat(3) { Box(Modifier.width(8.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(pill)) }
    }
}
