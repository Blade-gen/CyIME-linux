package com.kingzcheung.xime.ui.keyboard

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.settings.SettingsPreferences

/**
 * 工具栏按钮不满一行时怎么放。默认 [SPREAD]：每个按钮占等宽一格铺满（和 1.15 一样）；
 * 其余三种每格固定 [PACKED_SLOT] 宽，整组靠左、居中或靠右。按钮多到要横滑时都照旧。
 */
internal enum class ToolbarAlignment(val value: String, val label: String) {
    SPREAD("spread", "均分"),
    START("start", "靠左"),
    CENTER("center", "居中"),
    END("end", "靠右");

    val arrangement: Arrangement.Horizontal get() = when (this) {
        SPREAD -> Arrangement.SpaceEvenly
        START -> Arrangement.Start
        CENTER -> Arrangement.Center
        END -> Arrangement.End
    }

    companion object {
        /** 靠边时每个按钮占的宽：胶囊 44dp 宽（见 toolbarPillSize），左右各留 6dp。 */
        val PACKED_SLOT: Dp = 56.dp

        fun of(value: String?): ToolbarAlignment = entries.firstOrNull { it.value == value } ?: SPREAD

        /** 不满一行、不是均分时每格的宽；挤不下 [PACKED_SLOT] 时和均分一样宽。 */
        fun packedSlot(available: Dp, count: Int): Dp = minOf(available / count.coerceAtLeast(1), PACKED_SLOT)
    }
}

/** 设置页改了键盘立刻跟。 */
@Composable
internal fun rememberToolbarAlignment(): ToolbarAlignment {
    val context = LocalContext.current
    var value by remember(context) { mutableStateOf(ToolbarAlignment.of(SettingsPreferences.toolbarAlignment(context))) }
    DisposableEffect(context) {
        val prefs = SettingsPreferences.getPrefsPublic(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == SettingsPreferences.KEY_TOOLBAR_ALIGNMENT)
                value = ToolbarAlignment.of(SettingsPreferences.toolbarAlignment(context))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}
