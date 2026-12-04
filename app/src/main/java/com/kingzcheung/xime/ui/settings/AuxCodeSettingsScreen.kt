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
    var auto by remember { mutableStateOf(prefs.getBoolean(AuxCodeController.AUTO_KEY, false)) }
    KeyboardSettingsScaffold("辅助码", back, preview = true, modifier = Modifier.testTag("aux-code-settings")) { modifier ->
        Column(modifier.settingsVerticalScroll().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("输入单字拼音后，按「辅」添加声调、起始笔画或形码，筛选匹配的候选字。" +
                "可为句中任意字添加辅助码，不影响整句输入。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 「Shift 键分词」开着时打开辅助码会让它失效：先锁住，写明是谁锁的；已经开着的照常能关。
            val lock = InputGestureLocks.lockFor(keyboardPrefs, InputGestureLock.Option.DOUBLE_PINYIN_AUX_CODE, true)
                ?.takeIf { !enabled }
            Column(Modifier.settingsSearchAnchor("辅助码")) {
                SettingsSection(title = "辅助码") {
                    SettingsToggleItem(Icons.TwoTone.FilterAlt, "辅助码",
                        "输入时，26 键和 14 键的 Shift 键、九键的左下角按键变为「辅」。九键和 14 键可按「辅」打开笔画与声调面板。",
                        checked = enabled, lockMessage = lock?.message, onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.ENABLED_KEY, on).apply()
                            enabled = on
                        })
                }
            }
            // 形码表（原「双拼方案 › 辅助码」，键名不变）：选了以后 26 键「辅」后打两个字母；全拼、双拼都能用。
            Column(Modifier.settingsSearchAnchor("形码")) {
                SettingsSection(title = "形码") {
                    DoublePinyinAuxCodeSetting(keyboardPrefs)
                    // 双拼自动识别（12-01，默认关）：不按「辅」，拼音后面直接打两个形码字母也认；第一候选读得完时不变。
                    SettingsToggleItem(Icons.TwoTone.AutoAwesome, "双拼自动识别",
                        "使用 26 键双拼时，可在拼音后直接输入两个形码字母，无需按「辅」。候选栏会增加匹配形码的候选字，响应可能稍慢。",
                        checked = auto,
                        lockMessage = if (!keyboardPrefs.doublePinyinAuxCode && !auto) "请先选择形码表" else null,
                        onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.AUTO_KEY, on).apply()
                            auto = on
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
                        "26 键已选形码表时，输入拼音后按「辅」，再输入两个形码字母。面板自动收起后可继续输入。",
                        "开启双拼自动识别后，可在拼音后直接输入两个形码字母，无需按「辅」。选词后，对应的形码会一并清除。",
                        "使用九键、14 键或未选择形码表的 26 键时，按「辅」选择笔画（横、竖、撇、点、折）或声调（1–4 声），再点「完成」。",
                        "实体键盘上，按 ` 后输入形码字母或声调数字 1–5。未选择形码表时，h、s、p、n、z 分别对应横、竖、撇、点、折。",
                        "辅助码显示在候选栏的拼音后，例如“辅 nz·ˇ”。按退格键时优先删除辅助码。",
                    ).forEach { line ->
                        Text("· $line", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
