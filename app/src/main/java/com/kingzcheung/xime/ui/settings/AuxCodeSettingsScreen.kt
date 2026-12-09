package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.AutoAwesome
import androidx.compose.material.icons.twotone.Dialpad
import androidx.compose.material.icons.twotone.FilterAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.service.AuxCodeController
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.ui.keyboard.InputGestureLock
import com.kingzcheung.xime.ui.keyboard.InputGestureLocks

/**
 * 语言与方案 › 辅助码（用户 11-30「统一归类，别东一块西一块」，12-01 进 1.16）：声调、笔画、形码三种辅助码放一页。
 * 安卓和 Windows 同名同序。已有的形码表设置（double_pinyin_aux_code）键名不改，新开关默认关。
 *
 * 辅助码 = 打完一个字的拼音再补一点这个字的信息，只筛候选、不改拼音；句子里任何一个字后面都能补，整句照样出。
 * 整套形码方案（小鹤音形、五笔、仓颉、笔画）不算辅助码，留在「方案」。
 */
@Composable
internal fun AuxCodeSettingsContent(back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { SettingsPreferences.getPrefsPublic(context) }
    val keyboardPrefs = com.kingzcheung.xime.ui.keyboard.rememberKeyboardInputPreferences()
    var enabled by remember { mutableStateOf(prefs.getBoolean(AuxCodeController.ENABLED_KEY, false)) }
    var toneDigits by remember { mutableStateOf(prefs.getBoolean(AuxCodeController.TONE_DIGITS_KEY, false)) }
    var direct by remember { mutableStateOf(prefs.getBoolean(AuxCodeController.AUTO_KEY, false)) }
    KeyboardSettingsScaffold("辅助码", back, preview = true, modifier = Modifier.testTag("aux-code-settings")) { modifier ->
        Column(modifier.settingsVerticalScroll().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("打拼音时可补形码、笔画或声调筛字；需要手动补码时，候选栏右侧会出现「辅」。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 形码（主功能优先，原「双拼方案 › 辅助码」，键名不变）：全拼、双拼都能用。
            Column(Modifier.settingsSearchAnchor("形码")) {
                SettingsSection(title = "形码") {
                    DoublePinyinAuxCodeSetting(keyboardPrefs)
                    // 沿用旧版“双拼自动识别”的选择，升级不改变输入习惯；未选形码表但开启笔画辅助时直接用 hspnz 五笔画。
                    SettingsToggleItem(Icons.TwoTone.AutoAwesome, "双拼直接辅助",
                        when {
                            !direct -> "间接辅助 · 点候选栏右侧「辅」再补码"
                            keyboardPrefs.doublePinyinAuxCode -> "直接辅助 · 拼音后直接接形码（仅开此项时隐藏「辅」键）"
                            else -> "直接辅助 · 拼音后直接接五笔画 hspnz"
                        },
                        checked = direct,
                        lockMessage = if (!keyboardPrefs.doublePinyinAuxCode && !enabled && !direct) "请先选择形码表或开启笔画与声调辅助" else null,
                        onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.AUTO_KEY, on).apply()
                            direct = on
                        })
                }
            }
            Column(Modifier.settingsSearchAnchor("辅助码")) {
                SettingsSection(title = "笔画与声调") {
                    SettingsToggleItem(Icons.TwoTone.FilterAlt, "笔画与声调辅助",
                        "打拼音时候选栏右侧显示「辅」，点按补笔画或声调",
                        checked = enabled, onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.ENABLED_KEY, on).apply()
                            enabled = on
                        })
                }
            }
            Column(Modifier.settingsSearchAnchor("数字键直接打声调")) {
                SettingsSection(title = "实体键盘") {
                    SettingsToggleItem(Icons.TwoTone.Dialpad, "数字键直接打声调",
                        "输入拼音后，按 1–5 添加声调（5 为轻声）。数字键不再用于选词，请使用空格键和方向键。" +
                            "关闭后，需先按 ` 再按 1–5",
                        checked = toneDigits, onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.TONE_DIGITS_KEY, on).apply()
                            toneDigits = on
                        })
                }
            }
            SettingsSection(title = "使用方法") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "小鹤双拼配小鹤形码打「对」，直接辅助输入 dvy，间接辅助输入 dv、点候选栏「辅」、再输入 y。",
                        "直接辅助支持自带双拼的 26 键、14 键和自建合并键。输入完整的双拼词时，优先保留原词；未开「笔画与声调辅助」时自动隐藏候选栏「辅」键。",
                        "导入方案使用自己的辅助码和设置，不受这个开关影响。",
                        "全拼、九键、14 键或未选择形码表的 26 键开启后，打拼音时候选栏右侧会出现「辅」；点「辅」选择笔画（横、竖、撇、点、折）或声调（1–4 声），再点「完成」。",
                        "实体键盘上，按 ` 后输入形码字母或声调数字 1–5。未选择形码表时，h、s、p、n、z 分别对应横、竖、撇、点、折。",
                        "按「辅」补的码显示在拼音后，例如“辅 nz·ˇ”。退格优先删除补码。",
                    ).forEach { line ->
                        Text("· $line", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
