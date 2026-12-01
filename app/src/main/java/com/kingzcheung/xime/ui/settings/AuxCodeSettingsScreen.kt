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
            Text("打完一个字的拼音，按「辅」再补这个字的声调、开头几笔或形码，候选只留对得上的。" +
                "句子里任何一个字后面都能补，整句照样出。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 「Shift 键分词」开着时打开辅助码会让它失效：先锁住，写明是谁锁的；已经开着的照常能关。
            val lock = InputGestureLocks.lockFor(keyboardPrefs, InputGestureLock.Option.DOUBLE_PINYIN_AUX_CODE, true)
                ?.takeIf { !enabled }
            Column(Modifier.settingsSearchAnchor("辅助码")) {
                SettingsSection(title = "辅助码") {
                    SettingsToggleItem(Icons.TwoTone.FilterAlt, "辅助码",
                        "26 键、14 键打字时 Shift 变「辅」，九键左下角变「辅」；九键、14 键点了换成笔画和声调小键盘",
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
                        "双拼 26 键不按「辅」，打完拼音直接接两个形码字母，候选里多出按形码筛过的几个。打字略慢",
                        checked = auto,
                        lockMessage = if (!keyboardPrefs.doublePinyinAuxCode && !auto) "先在上面选一张形码表" else null,
                        onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.AUTO_KEY, on).apply()
                            auto = on
                        })
                }
            }
            Column(Modifier.settingsSearchAnchor("数字键直接打声调")) {
                SettingsSection(title = "实体键盘") {
                    SettingsToggleItem(Icons.TwoTone.Dialpad, "数字键直接打声调",
                        "打字中直接按 1–5 给刚打完的字补声调（5 是轻声），不再按数字选候选，用空格、方向键选。" +
                            "关着时先按 ` 再按 1–5",
                        checked = toneDigits, onCheckedChange = { on ->
                            prefs.edit().putBoolean(AuxCodeController.TONE_DIGITS_KEY, on).apply()
                            toneDigits = on
                        })
                }
            }
            SettingsSection(title = "怎么用") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "26 键选了形码：打完拼音按「辅」，再打两个形码字母，自动收起接着打下一个字",
                        "开了双拼自动识别：不按「辅」也行，拼音后面直接打两个形码字母，选候选时形码一起吃掉",
                        "九键、14 键、没选形码的 26 键：按「辅」后点 横竖撇点折 和 1–4 声，点「完成」接着打",
                        "实体键盘：` 后字母是形码（没选形码时 h s p n z 是笔画），1–5 是声调",
                        "退格先退辅助码；候选栏拼音后面显示补了什么，如“辅 nz·ˇ”",
                    ).forEach { line ->
                        Text("· $line", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
